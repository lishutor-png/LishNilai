package com.example.data.repository

import com.example.data.local.AppDao
import com.example.data.model.*
import com.example.domain.GradingEngine
import com.example.domain.StudentAndGroupHelper
import com.example.util.CsvParserAndWriter
import com.example.util.ImportSummaryResult
import com.example.util.SheetConflictAction
import com.example.util.SheetImportPreview
import com.example.util.SheetImportResult
import com.example.util.SpreadsheetImportEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.roundToInt
import kotlin.random.Random

class GradeRepository(
    private val dao: AppDao,
    private val runInTransaction: suspend (suspend () -> Unit) -> Unit = { block -> block() }
) {

    // === Class Operations ===
    val allClasses: Flow<List<SchoolClass>> = dao.getAllClasses()
    val classCount: Flow<Int> = dao.getClassCount()
    val totalStudentCount: Flow<Int> = dao.getTotalStudentCount()
    val totalAssessmentCount: Flow<Int> = dao.getTotalAssessmentCount()
    val studentCountsByClass: Flow<Map<Long, Int>> = dao.getStudentCountsByClass()
        .map { rows -> rows.associate { it.classId to it.studentCount } }

    fun getClassById(classId: Long): Flow<SchoolClass?> = dao.getClassById(classId)
    suspend fun getClassDirect(classId: Long): SchoolClass? = dao.getClassDirect(classId)
    suspend fun getAllClassesDirect(): List<SchoolClass> = dao.getAllClassesDirect()
    suspend fun getAllStudentsGroupedByClassDirect(): Map<Long, List<Student>> =
        dao.getAllStudentsDirect().groupBy { it.classId }
    suspend fun addClass(schoolClass: SchoolClass): Long = dao.insertClass(schoolClass)
    suspend fun updateClass(schoolClass: SchoolClass) = dao.updateClass(schoolClass)
    suspend fun deleteClass(schoolClass: SchoolClass) = dao.deleteClass(schoolClass)

    suspend fun getClassDeleteImpact(schoolClass: SchoolClass): StudentAndGroupHelper.ClassDeleteImpact =
        withContext(Dispatchers.IO) {
            StudentAndGroupHelper.ClassDeleteImpact(
                schoolClass = schoolClass,
                studentCount = dao.getStudentCountByClassDirect(schoolClass.id),
                groupCount = dao.getGroupCountByClassDirect(schoolClass.id),
                assessmentCount = dao.getAssessmentCountByClassDirect(schoolClass.id),
                scoreCount = dao.getScoreCountByClassDirect(schoolClass.id)
            )
        }

    // === Student Operations ===
    fun getStudentsByClass(classId: Long): Flow<List<Student>> = dao.getStudentsByClass(classId)
    suspend fun getStudentsByClassDirect(classId: Long): List<Student> = dao.getStudentsByClassDirect(classId)
    suspend fun addStudent(student: Student): Long = dao.insertStudent(student)
    suspend fun addStudents(students: List<Student>): List<Long> = dao.insertStudents(students)
    suspend fun updateStudent(student: Student) = dao.updateStudent(student)
    suspend fun deleteStudent(student: Student) = dao.deleteStudent(student)

    suspend fun getStudentDeleteImpact(student: Student): StudentAndGroupHelper.StudentDeleteImpact =
        withContext(Dispatchers.IO) {
            StudentAndGroupHelper.StudentDeleteImpact(
                student = student,
                scoreCount = dao.getScoreCountByStudentDirect(student.id),
                groupCount = dao.getGroupMembersByStudentDirect(student.id).size
            )
        }

    suspend fun deleteStudentWithUndoSnapshot(student: Student): StudentAndGroupHelper.UndoDeleteSnapshot.DeletedStudentSnapshot =
        withContext(Dispatchers.IO) {
            var snapshot = StudentAndGroupHelper.UndoDeleteSnapshot.DeletedStudentSnapshot(
                student = student,
                scores = emptyList(),
                indicatorScores = emptyList(),
                groupMemberships = emptyList()
            )
            runInTransaction {
                val scores = dao.getScoresByStudentDirect(student.id)
                val indicatorScores = dao.getIndicatorScoresByStudentIdDirect(student.id)
                val memberships = dao.getGroupMembersByStudentDirect(student.id)
                snapshot = StudentAndGroupHelper.UndoDeleteSnapshot.DeletedStudentSnapshot(
                    student = student,
                    scores = scores,
                    indicatorScores = indicatorScores,
                    groupMemberships = memberships
                )
                dao.deleteStudent(student)
            }
            snapshot
        }

    suspend fun restoreUndoSnapshot(snapshot: StudentAndGroupHelper.UndoDeleteSnapshot): Boolean =
        withContext(Dispatchers.IO) {
            var restored = false
            runInTransaction {
                when (snapshot) {
                    is StudentAndGroupHelper.UndoDeleteSnapshot.DeletedStudentSnapshot -> {
                        if (dao.getClassDirect(snapshot.student.classId) != null) {
                            dao.insertStudent(snapshot.student)
                            if (snapshot.groupMemberships.isNotEmpty()) {
                                dao.insertGroupMembers(snapshot.groupMemberships)
                            }
                            if (snapshot.scores.isNotEmpty()) {
                                dao.insertOrUpdateScores(snapshot.scores)
                            }
                            if (snapshot.indicatorScores.isNotEmpty()) {
                                dao.insertOrUpdateIndicatorScores(snapshot.indicatorScores)
                            }
                            restored = true
                        }
                    }
                    is StudentAndGroupHelper.UndoDeleteSnapshot.DeletedGroupSnapshot -> {
                        if (dao.getClassDirect(snapshot.group.classId) != null) {
                            dao.insertGroup(snapshot.group)
                            if (snapshot.members.isNotEmpty()) {
                                val existingStudentIds = dao.getStudentsByClassDirect(snapshot.group.classId)
                                    .map { it.id }.toSet()
                                val validMembers = snapshot.members.filter { it.studentId in existingStudentIds }
                                if (validMembers.isNotEmpty()) {
                                    dao.insertGroupMembers(validMembers)
                                }
                            }
                            if (snapshot.groupScores.isNotEmpty()) {
                                dao.insertOrUpdateGroupScores(snapshot.groupScores)
                            }
                            restored = true
                        }
                    }
                }
            }
            restored
        }

    /**
     * Batch add validated student candidates (skipping unselected/blank/duplicate items).
     */
    suspend fun importBatchStudentCandidates(
        classId: Long,
        candidates: List<StudentAndGroupHelper.BatchStudentCandidate>
    ): Int = withContext(Dispatchers.IO) {
        val selected = candidates.filter { it.isSelected && it.name.trim().isNotBlank() }
        if (selected.isEmpty()) return@withContext 0

        var inserted = 0
        runInTransaction {
            val existing = dao.getStudentsByClassDirect(classId)
            val seenNames = existing.map { SpreadsheetImportEngine.normalizeNameKey(it.name) }.toMutableSet()
            val seenNis = existing.map { SpreadsheetImportEngine.normalizeNisKey(it.nis) }
                .filter { it.isNotEmpty() }.toMutableSet()
            var autoNis = existing.size + 1

            val toInsert = mutableListOf<Student>()
            for (item in selected) {
                val cleanName = item.name.trim()
                val normName = SpreadsheetImportEngine.normalizeNameKey(cleanName)
                val cleanNis = item.nis.trim()
                val normNis = SpreadsheetImportEngine.normalizeNisKey(cleanNis)

                if (normName in seenNames || (normNis.isNotEmpty() && normNis in seenNis)) {
                    continue
                }

                val finalNis = if (cleanNis.isNotBlank()) cleanNis else autoNis.toString().padStart(4, '0').also { autoNis++ }
                val gender = SpreadsheetImportEngine.normalizeGender(item.gender)
                toInsert.add(
                    Student(
                        classId = classId,
                        nis = finalNis,
                        name = cleanName,
                        gender = gender
                    )
                )
                seenNames.add(normName)
                if (finalNis.isNotBlank()) seenNis.add(SpreadsheetImportEngine.normalizeNisKey(finalNis))
            }
            if (toInsert.isNotEmpty()) {
                dao.insertStudents(toInsert)
                inserted = toInsert.size
            }
        }
        inserted
    }

    /**
     * Computes exact impact before moving selected students to another class.
     */
    suspend fun prepareMoveStudentsImpact(
        studentIds: List<Long>,
        sourceClassId: Long,
        targetClassId: Long
    ): StudentAndGroupHelper.MoveStudentsImpact? = withContext(Dispatchers.IO) {
        if (studentIds.isEmpty() || sourceClassId == targetClassId) return@withContext null
        val sourceClass = dao.getClassDirect(sourceClassId) ?: return@withContext null
        val targetClass = dao.getClassDirect(targetClassId) ?: return@withContext null
        val students = dao.getStudentsByIdsDirect(studentIds.distinct()).filter { it.classId == sourceClassId }
        if (students.isEmpty()) return@withContext null

        val targetStudents = dao.getStudentsByClassDirect(targetClassId)
        val targetNames = targetStudents.map { SpreadsheetImportEngine.normalizeNameKey(it.name) }.toSet()
        val targetNis = targetStudents.map { SpreadsheetImportEngine.normalizeNisKey(it.nis) }
            .filter { it.isNotEmpty() }.toSet()

        val dupCount = students.count { s ->
            val normName = SpreadsheetImportEngine.normalizeNameKey(s.name)
            val normNis = SpreadsheetImportEngine.normalizeNisKey(s.nis)
            normName in targetNames || (normNis.isNotEmpty() && normNis in targetNis)
        }

        val sourceGroupIds = dao.getGroupsByClassDirect(sourceClassId).map { it.id }.toSet()
        var membershipCount = 0
        var scoreCount = 0
        students.forEach { s ->
            membershipCount += dao.getGroupMembersByStudentDirect(s.id).count { it.groupId in sourceGroupIds }
            scoreCount += dao.getScoreCountByStudentDirect(s.id)
        }

        StudentAndGroupHelper.MoveStudentsImpact(
            students = students,
            sourceClassId = sourceClassId,
            sourceClassName = sourceClass.name,
            targetClass = targetClass,
            duplicateInTargetCount = dupCount,
            groupMembershipCountInSource = membershipCount,
            historicalScoreCount = scoreCount
        )
    }

    /**
     * Moves students atomically to targetClassId without creating duplicate Student records.
     * - Updates student.classId in-place so student.id stays identical.
     * - Removes group_members belonging to old class groups to prevent cross-class corruption.
     * - Leaves historical student_scores untouched (still tied to original assessmentId & studentId).
     */
    suspend fun moveStudentsToClass(
        studentIds: List<Long>,
        sourceClassId: Long,
        targetClassId: Long,
        skipDuplicates: Boolean = true
    ): StudentAndGroupHelper.MoveStudentsResult = withContext(Dispatchers.IO) {
        if (studentIds.isEmpty() || sourceClassId == targetClassId) {
            return@withContext StudentAndGroupHelper.MoveStudentsResult(0, 0, 0, 0)
        }

        var movedCount = 0
        var skippedDuplicates = 0
        var removedMemberships = 0
        var preservedScores = 0

        runInTransaction {
            val students = dao.getStudentsByIdsDirect(studentIds.distinct()).filter { it.classId == sourceClassId }
            val targetStudents = dao.getStudentsByClassDirect(targetClassId)
            val targetNames = targetStudents.map { SpreadsheetImportEngine.normalizeNameKey(it.name) }.toMutableSet()
            val targetNis = targetStudents.map { SpreadsheetImportEngine.normalizeNisKey(it.nis) }
                .filter { it.isNotEmpty() }.toMutableSet()
            val sourceGroupIds = dao.getGroupsByClassDirect(sourceClassId).map { it.id }.toSet()

            for (student in students) {
                val normName = SpreadsheetImportEngine.normalizeNameKey(student.name)
                val normNis = SpreadsheetImportEngine.normalizeNisKey(student.nis)
                val isDup = normName in targetNames || (normNis.isNotEmpty() && normNis in targetNis)

                if (isDup && skipDuplicates) {
                    skippedDuplicates++
                    continue
                }

                val oldMemberships = dao.getGroupMembersByStudentDirect(student.id).count { it.groupId in sourceGroupIds }
                dao.removeStudentFromAllGroupsInClass(student.id, sourceClassId)
                removedMemberships += oldMemberships

                preservedScores += dao.getScoreCountByStudentDirect(student.id)
                dao.updateStudent(student.copy(classId = targetClassId))

                targetNames.add(normName)
                if (normNis.isNotEmpty()) targetNis.add(normNis)
                movedCount++
            }
        }

        StudentAndGroupHelper.MoveStudentsResult(
            movedCount = movedCount,
            skippedDuplicates = skippedDuplicates,
            removedGroupMemberships = removedMemberships,
            preservedHistoricalScores = preservedScores
        )
    }

    // Import from comma-separated text (Chat-style input)
    suspend fun importStudentsFromCommaSeparated(classId: Long, text: String): Int = withContext(Dispatchers.IO) {
        val names = text.split(",", "\n", ";")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        if (names.isEmpty()) return@withContext 0

        val existingStudents = dao.getStudentsByClassDirect(classId)
        val startNisNum = existingStudents.size + 1

        val newStudents = names.mapIndexed { index, name ->
            Student(
                classId = classId,
                nis = (startNisNum + index).toString().padStart(4, '0'),
                name = name,
                gender = "L"
            )
        }
        dao.insertStudents(newStudents)
        newStudents.size
    }

    // Import from CSV / text data lines using RFC 4180 parser & exact header matching
    suspend fun importStudentsFromCsv(classId: Long, csvContent: String): Int = withContext(Dispatchers.IO) {
        val rows = CsvParserAndWriter.parseToRows(csvContent)
        if (rows.isEmpty()) return@withContext 0

        val (_, mapping) = SpreadsheetImportEngine.detectHeaderAndMapping(rows)
        val nameCol = mapping.nameColumn ?: return@withContext 0
        val nisCol = mapping.nisColumn
        val genderCol = mapping.genderColumn
        val startRow = mapping.startRowIndex.coerceIn(0, rows.size)

        val studentList = mutableListOf<Student>()
        val existingStudents = dao.getStudentsByClassDirect(classId)
        val existingNames = existingStudents.map { SpreadsheetImportEngine.normalizeNameKey(it.name) }.toMutableSet()
        val existingNis = existingStudents.map { SpreadsheetImportEngine.normalizeNisKey(it.nis) }
            .filter { it.isNotEmpty() }.toMutableSet()
        var autoNis = existingStudents.size + 1

        for (r in startRow until rows.size) {
            val row = rows[r]
            if (row.all { it.isBlank() }) continue

            val name = row.getOrNull(nameCol)?.trim().orEmpty()
            if (name.isBlank()) continue

            val normName = SpreadsheetImportEngine.normalizeNameKey(name)
            val rawNis = nisCol?.let { row.getOrNull(it)?.trim() }.orEmpty()
            val normNis = SpreadsheetImportEngine.normalizeNisKey(rawNis)

            // Skip exact duplicates safely inside file/class
            if (normName in existingNames || (normNis.isNotEmpty() && normNis in existingNis)) {
                continue
            }

            val finalNis = if (rawNis.isNotBlank()) rawNis else autoNis.toString().padStart(4, '0').also { autoNis++ }
            val gender = genderCol?.let { SpreadsheetImportEngine.normalizeGender(row.getOrNull(it).orEmpty()) } ?: "L"

            studentList.add(
                Student(
                    classId = classId,
                    nis = finalNis,
                    name = name,
                    gender = gender
                )
            )
            existingNames.add(normName)
            if (finalNis.isNotBlank()) existingNis.add(SpreadsheetImportEngine.normalizeNisKey(finalNis))
        }

        if (studentList.isNotEmpty()) {
            runInTransaction {
                dao.insertStudents(studentList)
            }
        }
        studentList.size
    }

    /**
     * Atomically imports multiple previewed sheets (Excel .xlsx or CSV) inside ONE Room transaction.
     * If any sheet fails, the entire transaction rolls back so existing database data remains intact.
     */
    suspend fun importPreparedSheets(
        sheets: List<SheetImportPreview>,
        targetSingleClassId: Long? = null
    ): ImportSummaryResult = withContext(Dispatchers.IO) {
        val selectedSheets = sheets.filter { it.isSelected && it.conflictAction != SheetConflictAction.SKIP_SHEET }
        if (selectedSheets.isEmpty()) {
            return@withContext ImportSummaryResult(0, 0, 0, 0, 0, emptyList())
        }

        val sheetResults = mutableListOf<SheetImportResult>()
        var classesCreated = 0
        var totalInserted = 0
        var totalUpdated = 0
        var totalSkipped = 0

        runInTransaction {
            val allClasses = dao.getAllClassesDirect().toMutableList()

            for (sheet in selectedSheets) {
                val targetClassName = sheet.targetClassName.trim().ifBlank { sheet.sheetName.trim().ifBlank { "Kelas Baru" } }
                val targetSubject = sheet.targetSubject.trim().ifBlank { "Umum" }

                val destinationClass: SchoolClass = if (targetSingleClassId != null) {
                    dao.getClassDirect(targetSingleClassId)
                        ?: throw IllegalStateException("Kelas tujuan tidak ditemukan.")
                } else {
                    when (sheet.conflictAction) {
                        SheetConflictAction.CREATE_NEW -> {
                            val newId = dao.insertClass(
                                SchoolClass(
                                    name = targetClassName,
                                    subject = targetSubject,
                                    academicYear = sheet.academicYear.ifBlank { "2025/2026" },
                                    semester = sheet.semester.ifBlank { "Ganjil" },
                                    defaultKkm = sheet.defaultKkm.coerceIn(0, 100)
                                )
                            )
                            val created = SchoolClass(
                                id = newId,
                                name = targetClassName,
                                subject = targetSubject,
                                academicYear = sheet.academicYear.ifBlank { "2025/2026" },
                                semester = sheet.semester.ifBlank { "Ganjil" },
                                defaultKkm = sheet.defaultKkm.coerceIn(0, 100)
                            )
                            allClasses.add(created)
                            classesCreated++
                            created
                        }
                        SheetConflictAction.MERGE_SKIP_DUPLICATES,
                        SheetConflictAction.MERGE_UPDATE_EXISTING -> {
                            val matched = sheet.existingClassId?.let { id -> allClasses.firstOrNull { it.id == id } }
                                ?: SpreadsheetImportEngine.findMatchingClass(allClasses, targetClassName, targetSubject)
                            if (matched != null) {
                                matched
                            } else {
                                val newId = dao.insertClass(
                                    SchoolClass(
                                        name = targetClassName,
                                        subject = targetSubject,
                                        academicYear = sheet.academicYear.ifBlank { "2025/2026" },
                                        semester = sheet.semester.ifBlank { "Ganjil" },
                                        defaultKkm = sheet.defaultKkm.coerceIn(0, 100)
                                    )
                                )
                                val created = SchoolClass(
                                    id = newId,
                                    name = targetClassName,
                                    subject = targetSubject,
                                    academicYear = sheet.academicYear.ifBlank { "2025/2026" },
                                    semester = sheet.semester.ifBlank { "Ganjil" },
                                    defaultKkm = sheet.defaultKkm.coerceIn(0, 100)
                                )
                                allClasses.add(created)
                                classesCreated++
                                created
                            }
                        }
                        SheetConflictAction.SKIP_SHEET -> continue
                    }
                }

                val existingStudents = dao.getStudentsByClassDirect(destinationClass.id).toMutableList()
                val existingByName = existingStudents.associateBy { SpreadsheetImportEngine.normalizeNameKey(it.name) }.toMutableMap()
                val existingByNis = existingStudents
                    .filter { it.nis.isNotBlank() }
                    .associateBy { SpreadsheetImportEngine.normalizeNisKey(it.nis) }
                    .toMutableMap()

                val toInsert = mutableListOf<Student>()
                var insertedCount = 0
                var updatedCount = 0
                var skippedCount = 0
                var autoNisCounter = existingStudents.size + 1

                for (row in sheet.parsedRows) {
                    val cleanName = row.name.trim()
                    if (!row.isSelected || cleanName.isBlank()) {
                        skippedCount++
                        continue
                    }

                    val normName = SpreadsheetImportEngine.normalizeNameKey(cleanName)
                    val cleanNis = row.nis.trim()
                    val normNis = SpreadsheetImportEngine.normalizeNisKey(cleanNis)
                    val cleanGender = SpreadsheetImportEngine.normalizeGender(row.gender)

                    val matchedExisting = (if (normNis.isNotEmpty()) existingByNis[normNis] else null)
                        ?: existingByName[normName]

                    if (matchedExisting != null) {
                        if (sheet.conflictAction == SheetConflictAction.MERGE_UPDATE_EXISTING) {
                            val updatedStudent = matchedExisting.copy(
                                nis = if (cleanNis.isNotBlank()) cleanNis else matchedExisting.nis,
                                name = cleanName,
                                gender = cleanGender
                            )
                            dao.updateStudent(updatedStudent)
                            existingByName[normName] = updatedStudent
                            if (updatedStudent.nis.isNotBlank()) {
                                existingByNis[SpreadsheetImportEngine.normalizeNisKey(updatedStudent.nis)] = updatedStudent
                            }
                            updatedCount++
                        } else {
                            skippedCount++
                        }
                    } else {
                        val finalNis = if (cleanNis.isNotBlank()) {
                            cleanNis
                        } else {
                            autoNisCounter.toString().padStart(4, '0').also { autoNisCounter++ }
                        }
                        val newStudent = Student(
                            classId = destinationClass.id,
                            nis = finalNis,
                            name = cleanName,
                            gender = cleanGender
                        )
                        toInsert.add(newStudent)
                        existingByName[normName] = newStudent
                        if (finalNis.isNotBlank()) {
                            existingByNis[SpreadsheetImportEngine.normalizeNisKey(finalNis)] = newStudent
                        }
                        insertedCount++
                    }
                }

                if (toInsert.isNotEmpty()) {
                    dao.insertStudents(toInsert)
                }

                totalInserted += insertedCount
                totalUpdated += updatedCount
                totalSkipped += skippedCount
                sheetResults.add(
                    SheetImportResult(
                        sheetName = sheet.sheetName,
                        className = destinationClass.name,
                        subject = destinationClass.subject,
                        insertedCount = insertedCount,
                        updatedCount = updatedCount,
                        skippedCount = skippedCount,
                        actionTaken = sheet.conflictAction
                    )
                )
            }
        }

        ImportSummaryResult(
            totalSheetsProcessed = sheetResults.size,
            totalInserted = totalInserted,
            totalUpdated = totalUpdated,
            totalSkipped = totalSkipped,
            classesCreated = classesCreated,
            sheetResults = sheetResults
        )
    }

    // === Group Operations ===
    fun getGroupsByClass(classId: Long): Flow<List<StudentGroup>> = dao.getGroupsByClass(classId)
    suspend fun getGroupsByClassDirect(classId: Long): List<StudentGroup> = dao.getGroupsByClassDirect(classId)
    fun getGroupMembers(groupId: Long): Flow<List<GroupMember>> = dao.getGroupMembers(groupId)
    suspend fun getGroupMembersDirect(groupId: Long): List<GroupMember> = dao.getGroupMembersDirect(groupId)
    fun getAllGroupMembersByClass(classId: Long): Flow<List<GroupMember>> = dao.getAllGroupMembersByClass(classId)
    suspend fun getAllGroupMembersByClassDirect(classId: Long): List<GroupMember> = dao.getAllGroupMembersByClassDirect(classId)

    suspend fun createGroupWithMembers(
        classId: Long,
        groupName: String,
        studentIds: List<Long>,
        description: String = ""
    ): Long = withContext(Dispatchers.IO) {
        var createdGroupId = 0L
        runInTransaction {
            val validStudentIds = dao.getStudentsByClassDirect(classId).map { it.id }.toSet()
            val cleanIds = studentIds.distinct().filter { it in validStudentIds }
            createdGroupId = dao.insertGroup(
                StudentGroup(
                    classId = classId,
                    name = groupName.trim(),
                    description = description.trim()
                )
            )
            if (cleanIds.isNotEmpty()) {
                val members = cleanIds.map { GroupMember(groupId = createdGroupId, studentId = it) }
                dao.insertGroupMembers(members)
            }
        }
        createdGroupId
    }

    suspend fun updateGroupWithMembers(
        groupId: Long,
        classId: Long,
        groupName: String,
        studentIds: List<Long>,
        description: String? = null
    ) = withContext(Dispatchers.IO) {
        runInTransaction {
            val existing = dao.getGroupDirect(groupId) ?: return@runInTransaction
            val targetClassId = existing.classId
            val validStudentIds = dao.getStudentsByClassDirect(targetClassId).map { it.id }.toSet()
            val cleanIds = studentIds.distinct().filter { it in validStudentIds }

            dao.updateGroup(
                existing.copy(
                    classId = targetClassId,
                    name = groupName.trim(),
                    description = description?.trim() ?: existing.description
                )
            )
            dao.clearGroupMembers(groupId)
            if (cleanIds.isNotEmpty()) {
                val members = cleanIds.map { GroupMember(groupId = groupId, studentId = it) }
                dao.insertGroupMembers(members)
            }
        }
    }

    suspend fun createGeneratedGroups(
        classId: Long,
        plans: List<StudentAndGroupHelper.GeneratedGroupPlan>
    ): Int = withContext(Dispatchers.IO) {
        if (plans.isEmpty()) return@withContext 0
        var createdCount = 0
        runInTransaction {
            val validStudentIds = dao.getStudentsByClassDirect(classId).map { it.id }.toSet()
            plans.forEach { plan ->
                val groupId = dao.insertGroup(
                    StudentGroup(
                        classId = classId,
                        name = plan.groupName.trim(),
                        description = plan.description.trim()
                    )
                )
                val cleanIds = plan.members.map { it.id }.distinct().filter { it in validStudentIds }
                if (cleanIds.isNotEmpty()) {
                    dao.insertGroupMembers(cleanIds.map { GroupMember(groupId = groupId, studentId = it) })
                }
                createdCount++
            }
        }
        createdCount
    }

    /**
     * Reshuffles students evenly across existing groups inside ONE transaction.
     * Preserves group IDs, names, descriptions, and historical group_scores.
     */
    suspend fun reshuffleExistingGroups(
        classId: Long,
        random: Random = Random.Default
    ): Int = withContext(Dispatchers.IO) {
        var groupCount = 0
        runInTransaction {
            val groups = dao.getGroupsByClassDirect(classId)
            if (groups.isEmpty()) return@runInTransaction
            val students = dao.getStudentsByClassDirect(classId)
            val distribution = StudentAndGroupHelper.reshuffleIntoExistingGroups(groups, students, random)
            groups.forEach { group ->
                dao.clearGroupMembers(group.id)
                val memberIds = distribution[group.id].orEmpty().distinct()
                if (memberIds.isNotEmpty()) {
                    dao.insertGroupMembers(memberIds.map { GroupMember(groupId = group.id, studentId = it) })
                }
            }
            groupCount = groups.size
        }
        groupCount
    }

    /**
     * Manually moves a student from one group to another within the same class.
     * Ensures the student is never duplicated inside the target group.
     */
    suspend fun moveGroupMember(
        studentId: Long,
        fromGroupId: Long,
        toGroupId: Long
    ): Boolean = withContext(Dispatchers.IO) {
        if (fromGroupId == toGroupId) return@withContext false
        var moved = false
        runInTransaction {
            val fromGroup = dao.getGroupDirect(fromGroupId) ?: return@runInTransaction
            val toGroup = dao.getGroupDirect(toGroupId) ?: return@runInTransaction
            if (fromGroup.classId != toGroup.classId) return@runInTransaction
            val student = dao.getStudentById(studentId) ?: return@runInTransaction
            if (student.classId != toGroup.classId) return@runInTransaction

            dao.removeGroupMember(fromGroupId, studentId)
            if (dao.countGroupMembership(toGroupId, studentId) == 0) {
                dao.insertGroupMember(GroupMember(groupId = toGroupId, studentId = studentId))
            }
            moved = true
        }
        moved
    }

    suspend fun getGroupDeleteImpact(group: StudentGroup): StudentAndGroupHelper.GroupDeleteImpact =
        withContext(Dispatchers.IO) {
            StudentAndGroupHelper.GroupDeleteImpact(
                group = group,
                memberCount = dao.getGroupMembersDirect(group.id).size,
                groupScoreCount = dao.getGroupScoreCountByGroupDirect(group.id)
            )
        }

    suspend fun deleteGroupWithUndoSnapshot(group: StudentGroup): StudentAndGroupHelper.UndoDeleteSnapshot.DeletedGroupSnapshot =
        withContext(Dispatchers.IO) {
            var snapshot = StudentAndGroupHelper.UndoDeleteSnapshot.DeletedGroupSnapshot(
                group = group,
                members = emptyList(),
                groupScores = emptyList()
            )
            runInTransaction {
                val members = dao.getGroupMembersDirect(group.id)
                val groupScores = dao.getGroupScoresByGroupDirect(group.id)
                snapshot = StudentAndGroupHelper.UndoDeleteSnapshot.DeletedGroupSnapshot(
                    group = group,
                    members = members,
                    groupScores = groupScores
                )
                dao.deleteGroup(group)
            }
            snapshot
        }

    suspend fun addStudentToGroup(groupId: Long, studentId: Long): Boolean = withContext(Dispatchers.IO) {
        var inserted = false
        runInTransaction {
            val group = dao.getGroupDirect(groupId) ?: return@runInTransaction
            val student = dao.getStudentById(studentId) ?: return@runInTransaction
            if (student.classId != group.classId) return@runInTransaction
            if (dao.countGroupMembership(groupId, studentId) > 0) {
                inserted = false
                return@runInTransaction
            }
            val rowId = dao.insertGroupMember(GroupMember(groupId = groupId, studentId = studentId))
            inserted = rowId != -1L
        }
        inserted
    }

    suspend fun removeStudentFromGroup(groupId: Long, studentId: Long) = withContext(Dispatchers.IO) {
        dao.removeGroupMember(groupId, studentId)
    }

    suspend fun updateGroupMembers(groupId: Long, studentIds: List<Long>) = withContext(Dispatchers.IO) {
        runInTransaction {
            val group = dao.getGroupDirect(groupId) ?: return@runInTransaction
            val validStudentIds = dao.getStudentsByClassDirect(group.classId).map { it.id }.toSet()
            val cleanIds = studentIds.distinct().filter { it in validStudentIds }

            dao.clearGroupMembers(groupId)
            if (cleanIds.isNotEmpty()) {
                val members = cleanIds.map { GroupMember(groupId = groupId, studentId = it) }
                dao.insertGroupMembers(members)
            }
        }
    }

    suspend fun deleteGroup(group: StudentGroup) = dao.deleteGroup(group)

    // === Assessment Operations ===
    fun getAssessmentsByClass(classId: Long): Flow<List<Assessment>> = dao.getAssessmentsByClass(classId)
    suspend fun getAssessmentsByClassDirect(classId: Long): List<Assessment> = dao.getAssessmentsByClassDirect(classId)
    fun getAssessmentById(assessmentId: Long): Flow<Assessment?> = dao.getAssessmentById(assessmentId)
    suspend fun getAssessmentDirect(assessmentId: Long): Assessment? = dao.getAssessmentDirect(assessmentId)
    suspend fun addAssessment(assessment: Assessment): Long = dao.insertAssessment(assessment)
    suspend fun updateAssessment(assessment: Assessment) = dao.updateAssessment(assessment)
    suspend fun deleteAssessment(assessment: Assessment) = dao.deleteAssessment(assessment)

    // === Dynamic Indicator Operations (Unlimited) ===
    fun getIndicatorsByAssessment(assessmentId: Long): Flow<List<AssessmentIndicator>> =
        dao.getIndicatorsByAssessment(assessmentId)

    suspend fun getIndicatorsByAssessmentDirect(assessmentId: Long): List<AssessmentIndicator> =
        dao.getIndicatorsByAssessmentDirect(assessmentId)

    fun getIndicatorScoresByAssessment(assessmentId: Long): Flow<List<StudentIndicatorScore>> =
        dao.getIndicatorScoresByAssessment(assessmentId)

    suspend fun getIndicatorScoresByAssessmentDirect(assessmentId: Long): List<StudentIndicatorScore> =
        dao.getIndicatorScoresByAssessmentDirect(assessmentId)

    suspend fun getIndicatorScoresByStudentDirect(assessmentId: Long, studentId: Long): List<StudentIndicatorScore> =
        dao.getIndicatorScoresByStudentDirect(assessmentId, studentId)

    fun getGroupScoresByAssessment(assessmentId: Long): Flow<List<GroupScore>> =
        dao.getGroupScoresByAssessment(assessmentId)

    suspend fun getGroupScoreDirect(assessmentId: Long, groupId: Long): GroupScore? =
        dao.getGroupScoreDirect(assessmentId, groupId)

    /**
     * Ensures an assessment has dynamic indicator rows matching its legacy aspect1..aspectCount columns.
     */
    suspend fun ensureLegacyIndicators(assessment: Assessment): List<AssessmentIndicator> = withContext(Dispatchers.IO) {
        val existing = dao.getIndicatorsByAssessmentDirect(assessment.id)
        if (existing.isNotEmpty()) return@withContext existing

        val names = GradingEngine.getLegacyAspectNames(assessment)
        val created = mutableListOf<AssessmentIndicator>()
        runInTransaction {
            val fresh = dao.getIndicatorsByAssessmentDirect(assessment.id)
            if (fresh.isNotEmpty()) {
                created.addAll(fresh)
                return@runInTransaction
            }
            val toInsert = names.mapIndexed { idx, name ->
                AssessmentIndicator(
                    assessmentId = assessment.id,
                    name = name.ifBlank { "Indikator ${idx + 1}" },
                    weight = 1.0,
                    sortOrder = idx,
                    isActive = true
                )
            }
            val ids = dao.insertIndicators(toInsert)
            toInsert.forEachIndexed { idx, ind ->
                created.add(ind.copy(id = ids.getOrElse(idx) { 0L }))
            }
            dao.updateAssessment(assessment.copy(indicatorsConfigured = true))
        }
        created
    }

    /**
     * Saves an assessment and its unlimited indicators atomically.
     * IMPORTANT (Phase 2 Historical Safety): Editing an assessment or its indicators
     * NEVER mutates existing student_scores or historical finalScore values.
     * Indicators referenced by historical student_indicator_scores are soft-deactivated (isActive = false)
     * rather than deleted so historical records remain intact.
     */
    suspend fun saveAssessmentWithIndicators(
        assessment: Assessment,
        indicators: List<AssessmentIndicator>,
        isNew: Boolean
    ): Long = withContext(Dispatchers.IO) {
        val cleanedIndicators = indicators.mapIndexed { idx, ind ->
            ind.copy(name = ind.name.trim(), sortOrder = idx)
        }
        val activeIndicators = cleanedIndicators.filter { it.isActive }
        val configValidation = GradingEngine.validateAssessmentConfig(
            minScore = assessment.minScore,
            maxScore = assessment.maxScore,
            targetMinScore = assessment.targetMinScore,
            targetMaxScore = assessment.targetMaxScore,
            kkm = assessment.kkm,
            resultScale = assessment.resultScale,
            maxFinalScore = assessment.maxFinalScore,
            scoringMode = assessment.scoringMode,
            individualWeight = assessment.individualWeight,
            groupWeight = assessment.groupWeight
        )
        require(configValidation.isValid) { configValidation.errorMessage ?: "Konfigurasi penilaian tidak valid." }

        val weightValidation = GradingEngine.validateIndicatorWeights(activeIndicators)
        require(weightValidation.isValid) { weightValidation.errorMessage ?: "Konfigurasi indikator tidak valid." }

        val syncedAssessment = syncLegacyAspectNames(
            assessment.copy(
                title = assessment.title.trim(),
                topic = assessment.topic.trim(),
                isGroupAssessment = assessment.scoringMode == GradingEngine.MODE_GROUP_ONLY,
                indicatorsConfigured = true
            ),
            activeIndicators
        )

        var resultId = assessment.id
        runInTransaction {
            if (isNew) {
                resultId = dao.insertAssessment(syncedAssessment.copy(id = 0L))
                val rows = activeIndicators.mapIndexed { idx, ind ->
                    ind.copy(id = 0L, assessmentId = resultId, sortOrder = idx, isActive = true)
                }
                dao.insertIndicators(rows)
            } else {
                resultId = syncedAssessment.id
                dao.updateAssessment(syncedAssessment)

                val existingIndicators = dao.getIndicatorsByAssessmentDirect(resultId)
                val existingById = existingIndicators.associateBy { it.id }
                val referencedIndicatorIds = dao.getIndicatorScoresByAssessmentDirect(resultId)
                    .map { it.indicatorId }
                    .toSet()

                val keptIds = mutableSetOf<Long>()
                cleanedIndicators.forEachIndexed { idx, incoming ->
                    val normalized = incoming.copy(assessmentId = resultId, sortOrder = idx)
                    if (normalized.id > 0L && existingById.containsKey(normalized.id)) {
                        dao.updateIndicator(normalized)
                        keptIds.add(normalized.id)
                    } else if (normalized.isActive) {
                        val newId = dao.insertIndicator(normalized.copy(id = 0L))
                        keptIds.add(newId)
                    }
                }

                // Soft-deactivate indicators that were removed but have historical scores
                existingIndicators.forEach { old ->
                    if (old.id !in keptIds) {
                        if (old.id in referencedIndicatorIds) {
                            dao.updateIndicator(old.copy(isActive = false))
                        } else {
                            dao.deleteIndicator(old)
                        }
                    }
                }
            }
        }
        resultId
    }

    /**
     * Copies an assessment's configuration and all active dynamic indicators to one or more target
     * classes inside a single atomic Room transaction. Student scores and group scores are never copied,
     * and the source assessment remains untouched.
     */
    suspend fun copyAssessmentToClasses(
        sourceAssessmentId: Long,
        targetClassIds: List<Long>,
        newTitle: String? = null,
        useTargetClassDefaultKkm: Boolean = false
    ): List<Long> = withContext(Dispatchers.IO) {
        val distinctTargets = targetClassIds.distinct().filter { it > 0L }
        if (distinctTargets.isEmpty()) return@withContext emptyList()

        val source = dao.getAssessmentDirect(sourceAssessmentId)
            ?: throw IllegalStateException("Penilaian sumber tidak ditemukan.")

        val activeIndicators = ensureLegacyIndicators(source)
            .filter { it.isActive }
            .sortedBy { it.sortOrder }

        val targetTitle = newTitle?.trim()?.ifBlank { source.title } ?: source.title
        val syncedSource = syncLegacyAspectNames(
            source.copy(
                title = targetTitle,
                isGroupAssessment = source.scoringMode == GradingEngine.MODE_GROUP_ONLY,
                indicatorsConfigured = true
            ),
            activeIndicators
        )

        val now = System.currentTimeMillis()
        val createdIds = mutableListOf<Long>()

        runInTransaction {
            distinctTargets.forEachIndexed { offset, targetClassId ->
                val targetClass = dao.getClassDirect(targetClassId) ?: return@forEachIndexed
                val clone = syncedSource.copy(
                    id = 0L,
                    classId = targetClass.id,
                    title = targetTitle,
                    kkm = if (useTargetClassDefaultKkm) targetClass.defaultKkm else source.kkm,
                    createdAt = now + offset,
                    indicatorsConfigured = true
                )
                val newAssessmentId = dao.insertAssessment(clone)
                if (activeIndicators.isNotEmpty()) {
                    val indicatorClones = activeIndicators.mapIndexed { idx, ind ->
                        AssessmentIndicator(
                            id = 0L,
                            assessmentId = newAssessmentId,
                            name = ind.name,
                            weight = ind.weight,
                            sortOrder = idx,
                            isActive = true
                        )
                    }
                    dao.insertIndicators(indicatorClones)
                }
                createdIds.add(newAssessmentId)
            }
        }
        createdIds
    }

    private fun syncLegacyAspectNames(
        assessment: Assessment,
        activeIndicators: List<AssessmentIndicator>
    ): Assessment {
        val names = activeIndicators.map { it.name }
        return assessment.copy(
            aspectCount = names.size.coerceIn(1, 7),
            aspect1Name = names.getOrNull(0) ?: assessment.aspect1Name,
            aspect2Name = names.getOrNull(1) ?: assessment.aspect2Name,
            aspect3Name = names.getOrNull(2) ?: assessment.aspect3Name,
            aspect4Name = names.getOrNull(3) ?: assessment.aspect4Name,
            aspect5Name = names.getOrNull(4) ?: assessment.aspect5Name,
            aspect6Name = names.getOrNull(5) ?: assessment.aspect6Name,
            aspect7Name = names.getOrNull(6) ?: assessment.aspect7Name
        )
    }

    // === Score Operations ===
    fun getAllScoresByClass(classId: Long): Flow<List<StudentScore>> = dao.getAllScoresByClass(classId)
    suspend fun getAllScoresByClassDirect(classId: Long): List<StudentScore> = dao.getAllScoresByClassDirect(classId)
    fun getScoresByAssessment(assessmentId: Long): Flow<List<StudentScore>> = dao.getScoresByAssessment(assessmentId)
    suspend fun getScoresByAssessmentDirect(assessmentId: Long): List<StudentScore> = dao.getScoresByAssessmentDirect(assessmentId)

    suspend fun getAllScoresMapForClass(classId: Long): Map<Pair<Long, Long>, StudentScore> = withContext(Dispatchers.IO) {
        val scores = dao.getAllScoresByClassDirect(classId)
        scores.associateBy { Pair(it.assessmentId, it.studentId) }
    }

    fun calculateNormalizedScore(
        aspectScores: List<Int>,
        aspectCount: Int,
        minScore: Int,
        maxScore: Int,
        targetMinScore: Double = 67.0,
        targetMaxScore: Double = 90.0,
        bonusScore: Int = 0
    ): Double {
        return GradingEngine.calculateLegacyNormalizedScore(
            aspectScores = aspectScores,
            aspectCount = aspectCount,
            minScore = minScore,
            maxScore = maxScore,
            targetMinScore = targetMinScore,
            targetMaxScore = targetMaxScore,
            bonusScore = bonusScore
        )
    }

    /**
     * Phase 2 dynamic indicator grading for an individual student.
     * Supports unlimited indicators, weighted/unweighted average, empty/unscored (null) indicators,
     * positive/negative bonus with unit alignment, and COMBINED individual+group scoring.
     */
    suspend fun saveStudentDynamicScore(
        assessment: Assessment,
        studentId: Long,
        indicators: List<AssessmentIndicator>,
        indicatorScores: Map<Long, Double?>,
        bonusValue: Double,
        bonusScale: String = assessment.bonusScale,
        notes: String = ""
    ) = withContext(Dispatchers.IO) {
        val activeIndicators = indicators.filter { it.isActive }.sortedBy { it.sortOrder }
        val inputs = activeIndicators.map { ind ->
            GradingEngine.IndicatorInput(
                indicatorId = ind.id,
                name = ind.name,
                weight = ind.weight,
                scoreValue = indicatorScores[ind.id]
            )
        }

        val calc = GradingEngine.calculateFromIndicators(
            inputs = inputs,
            inputMethod = assessment.inputMethod,
            calculationMethod = assessment.calculationMethod,
            resultScale = assessment.resultScale,
            sourceMinScore = assessment.minScore,
            sourceMaxScore = assessment.maxScore,
            legacyTargetMin = assessment.targetMinScore,
            legacyTargetMax = assessment.targetMaxScore,
            bonusValue = bonusValue,
            bonusScale = bonusScale,
            maxFinalScore = assessment.maxFinalScore
        )

        runInTransaction {
            val existing = dao.getScoreByAssessmentAndStudent(assessment.id, studentId)
            val now = System.currentTimeMillis()

            // Handle all indicators cleared (unscored)
            if (calc.finalScore == null) {
                if (existing != null) {
                    if (assessment.scoringMode == GradingEngine.MODE_COMBINED && existing.groupScore != null) {
                        val combinedFinal = GradingEngine.combineIndividualAndGroupScore(
                            scoringMode = assessment.scoringMode,
                            individualScore = null,
                            groupScore = existing.groupScore,
                            individualWeight = assessment.individualWeight,
                            groupWeight = assessment.groupWeight,
                            maxFinalScore = assessment.maxFinalScore
                        ) ?: existing.groupScore
                        dao.insertOrUpdateScore(
                            existing.copy(
                                individualScore = null,
                                finalScore = combinedFinal,
                                notes = notes,
                                updatedAt = now
                            )
                        )
                        dao.deleteIndicatorScoresByScore(existing.id)
                    } else {
                        // Delete score row so student truly becomes "Belum Dinilai" (never 0)
                        dao.deleteScore(existing)
                    }
                }
                return@runInTransaction
            }

            val individualScore = calc.finalScore
            val finalScore = if (assessment.scoringMode == GradingEngine.MODE_COMBINED) {
                GradingEngine.combineIndividualAndGroupScore(
                    scoringMode = assessment.scoringMode,
                    individualScore = individualScore,
                    groupScore = existing?.groupScore,
                    individualWeight = assessment.individualWeight,
                    groupWeight = assessment.groupWeight,
                    maxFinalScore = assessment.maxFinalScore
                ) ?: individualScore
            } else {
                individualScore
            }

            val legacyAspects = activeIndicators.take(7).map { (indicatorScores[it.id]?.roundToInt()) ?: 0 }
            val snapshotJson = buildConfigSnapshotJson(assessment, activeIndicators)

            val scoreEntity = StudentScore(
                id = existing?.id ?: 0L,
                assessmentId = assessment.id,
                studentId = studentId,
                aspect1Score = legacyAspects.getOrElse(0) { 0 },
                aspect2Score = legacyAspects.getOrElse(1) { 0 },
                aspect3Score = legacyAspects.getOrElse(2) { 0 },
                aspect4Score = legacyAspects.getOrElse(3) { 0 },
                aspect5Score = legacyAspects.getOrElse(4) { 0 },
                aspect6Score = legacyAspects.getOrElse(5) { 0 },
                aspect7Score = legacyAspects.getOrElse(6) { 0 },
                bonusScore = calc.effectiveBonus.roundToInt(),
                finalScore = finalScore,
                notes = notes,
                updatedAt = now,
                rawBaseScore = calc.rawBaseScore,
                bonusValue = calc.effectiveBonus,
                individualScore = individualScore,
                groupScore = existing?.groupScore,
                resultScaleSnapshot = assessment.resultScale,
                configSnapshotJson = snapshotJson,
                isLockedHistorical = true
            )

            val scoreId = dao.insertOrUpdateScore(scoreEntity)
            dao.deleteIndicatorScoresByScore(scoreId)

            val indicatorRows = activeIndicators.map { ind ->
                StudentIndicatorScore(
                    scoreId = scoreId,
                    assessmentId = assessment.id,
                    studentId = studentId,
                    indicatorId = ind.id,
                    scoreValue = indicatorScores[ind.id],
                    indicatorNameSnapshot = ind.name,
                    indicatorWeightSnapshot = ind.weight
                )
            }
            if (indicatorRows.isNotEmpty()) {
                dao.insertOrUpdateIndicatorScores(indicatorRows)
            }
        }
    }

    /**
     * Phase 2 persistent group grading.
     * - Saves GroupScore so reopening reloads saved indicator scores, bonus, and notes.
     * - Never overwrites existing individual scores or notes unless explicitly consented.
     * - Supports COMBINED mode (updates groupScore while keeping individualScore intact).
     */
    suspend fun saveGroupDynamicScore(
        assessment: Assessment,
        groupId: Long,
        indicators: List<AssessmentIndicator>,
        indicatorScores: Map<Long, Double?>,
        groupBonusValue: Double,
        bonusScale: String = assessment.bonusScale,
        groupNotes: String = "",
        applyToMembers: Boolean = true,
        overwriteExistingIndividualScores: Boolean = false,
        overwriteExistingNotes: Boolean = false
    ): GroupScore? = withContext(Dispatchers.IO) {
        val activeIndicators = indicators.filter { it.isActive }.sortedBy { it.sortOrder }
        val inputs = activeIndicators.map { ind ->
            GradingEngine.IndicatorInput(
                indicatorId = ind.id,
                name = ind.name,
                weight = ind.weight,
                scoreValue = indicatorScores[ind.id]
            )
        }

        val calc = GradingEngine.calculateFromIndicators(
            inputs = inputs,
            inputMethod = assessment.inputMethod,
            calculationMethod = assessment.calculationMethod,
            resultScale = assessment.resultScale,
            sourceMinScore = assessment.minScore,
            sourceMaxScore = assessment.maxScore,
            legacyTargetMin = assessment.targetMinScore,
            legacyTargetMax = assessment.targetMaxScore,
            bonusValue = groupBonusValue,
            bonusScale = bonusScale,
            maxFinalScore = assessment.maxFinalScore
        )

        val finalGroupScore = calc.finalScore ?: return@withContext null
        val rawBase = calc.rawBaseScore ?: finalGroupScore
        val encodedJson = encodeIndicatorScoresJson(indicatorScores)
        val now = System.currentTimeMillis()
        var savedGroupScore: GroupScore? = null

        runInTransaction {
            val existingGroup = dao.getGroupScoreDirect(assessment.id, groupId)
            val entity = GroupScore(
                id = existingGroup?.id ?: 0L,
                assessmentId = assessment.id,
                groupId = groupId,
                rawBaseScore = rawBase,
                bonusValue = calc.effectiveBonus,
                finalScore = finalGroupScore,
                notes = groupNotes,
                indicatorScoresJson = encodedJson,
                updatedAt = now
            )
            val gsId = dao.insertOrUpdateGroupScore(entity)
            savedGroupScore = entity.copy(id = gsId)

            if (!applyToMembers) return@runInTransaction

            val members = dao.getGroupMembersDirect(groupId)
            val legacyAspects = activeIndicators.take(7).map { (indicatorScores[it.id]?.roundToInt()) ?: 0 }
            val snapshotJson = buildConfigSnapshotJson(assessment, activeIndicators)

            members.forEach { member ->
                val existing = dao.getScoreByAssessmentAndStudent(assessment.id, member.studentId)
                val targetNotes = when {
                    existing == null -> groupNotes
                    overwriteExistingNotes -> groupNotes
                    existing.notes.isBlank() -> groupNotes
                    else -> existing.notes
                }

                if (assessment.scoringMode == GradingEngine.MODE_COMBINED) {
                    val indScore = if (overwriteExistingIndividualScores) finalGroupScore else existing?.individualScore
                    val combinedFinal = GradingEngine.combineIndividualAndGroupScore(
                        scoringMode = assessment.scoringMode,
                        individualScore = indScore,
                        groupScore = finalGroupScore,
                        individualWeight = assessment.individualWeight,
                        groupWeight = assessment.groupWeight,
                        maxFinalScore = assessment.maxFinalScore
                    ) ?: finalGroupScore

                    val updated = if (existing != null) {
                        existing.copy(
                            individualScore = indScore,
                            groupScore = finalGroupScore,
                            finalScore = combinedFinal,
                            notes = targetNotes,
                            resultScaleSnapshot = assessment.resultScale,
                            configSnapshotJson = snapshotJson,
                            isLockedHistorical = true,
                            updatedAt = now
                        )
                    } else {
                        StudentScore(
                            assessmentId = assessment.id,
                            studentId = member.studentId,
                            aspect1Score = legacyAspects.getOrElse(0) { 0 },
                            aspect2Score = legacyAspects.getOrElse(1) { 0 },
                            aspect3Score = legacyAspects.getOrElse(2) { 0 },
                            aspect4Score = legacyAspects.getOrElse(3) { 0 },
                            aspect5Score = legacyAspects.getOrElse(4) { 0 },
                            aspect6Score = legacyAspects.getOrElse(5) { 0 },
                            aspect7Score = legacyAspects.getOrElse(6) { 0 },
                            bonusScore = calc.effectiveBonus.roundToInt(),
                            finalScore = combinedFinal,
                            notes = targetNotes,
                            updatedAt = now,
                            rawBaseScore = rawBase,
                            bonusValue = calc.effectiveBonus,
                            individualScore = indScore,
                            groupScore = finalGroupScore,
                            resultScaleSnapshot = assessment.resultScale,
                            configSnapshotJson = snapshotJson,
                            isLockedHistorical = true
                        )
                    }
                    dao.insertOrUpdateScore(updated)
                } else {
                    // GROUP_ONLY or INDIVIDUAL_ONLY: protect existing individual scores unless explicit overwrite
                    if (existing != null && !overwriteExistingIndividualScores) {
                        if (overwriteExistingNotes && existing.notes != groupNotes) {
                            dao.insertOrUpdateScore(existing.copy(notes = groupNotes, updatedAt = now))
                        }
                        return@forEach
                    }

                    val scoreEntity = StudentScore(
                        id = existing?.id ?: 0L,
                        assessmentId = assessment.id,
                        studentId = member.studentId,
                        aspect1Score = legacyAspects.getOrElse(0) { 0 },
                        aspect2Score = legacyAspects.getOrElse(1) { 0 },
                        aspect3Score = legacyAspects.getOrElse(2) { 0 },
                        aspect4Score = legacyAspects.getOrElse(3) { 0 },
                        aspect5Score = legacyAspects.getOrElse(4) { 0 },
                        aspect6Score = legacyAspects.getOrElse(5) { 0 },
                        aspect7Score = legacyAspects.getOrElse(6) { 0 },
                        bonusScore = calc.effectiveBonus.roundToInt(),
                        finalScore = finalGroupScore,
                        notes = targetNotes,
                        updatedAt = now,
                        rawBaseScore = rawBase,
                        bonusValue = calc.effectiveBonus,
                        individualScore = existing?.individualScore,
                        groupScore = finalGroupScore,
                        resultScaleSnapshot = assessment.resultScale,
                        configSnapshotJson = snapshotJson,
                        isLockedHistorical = true
                    )
                    val scoreId = dao.insertOrUpdateScore(scoreEntity)
                    dao.deleteIndicatorScoresByScore(scoreId)

                    val indicatorRows = activeIndicators.map { ind ->
                        StudentIndicatorScore(
                            scoreId = scoreId,
                            assessmentId = assessment.id,
                            studentId = member.studentId,
                            indicatorId = ind.id,
                            scoreValue = indicatorScores[ind.id],
                            indicatorNameSnapshot = ind.name,
                            indicatorWeightSnapshot = ind.weight
                        )
                    }
                    if (indicatorRows.isNotEmpty()) {
                        dao.insertOrUpdateIndicatorScores(indicatorRows)
                    }
                }
            }
        }

        savedGroupScore
    }

    // Legacy compatibility methods kept for existing callers & ExampleRobolectricTest
    suspend fun saveStudentScore(
        assessment: Assessment,
        studentId: Long,
        aspect1: Int,
        aspect2: Int,
        aspect3: Int,
        aspect4: Int,
        aspect5: Int,
        aspect6: Int,
        aspect7: Int,
        bonusScore: Int,
        notes: String = ""
    ) = withContext(Dispatchers.IO) {
        val aspectList = listOf(aspect1, aspect2, aspect3, aspect4, aspect5, aspect6, aspect7)
        val finalScore = calculateNormalizedScore(
            aspectScores = aspectList,
            aspectCount = assessment.aspectCount,
            minScore = assessment.minScore,
            maxScore = assessment.maxScore,
            targetMinScore = assessment.targetMinScore,
            targetMaxScore = assessment.targetMaxScore,
            bonusScore = bonusScore
        )
        val rawBase = calculateNormalizedScore(
            aspectScores = aspectList,
            aspectCount = assessment.aspectCount,
            minScore = assessment.minScore,
            maxScore = assessment.maxScore,
            targetMinScore = assessment.targetMinScore,
            targetMaxScore = assessment.targetMaxScore,
            bonusScore = 0
        )

        val existing = dao.getScoreByAssessmentAndStudent(assessment.id, studentId)
        val scoreEntity = StudentScore(
            id = existing?.id ?: 0,
            assessmentId = assessment.id,
            studentId = studentId,
            aspect1Score = aspect1,
            aspect2Score = aspect2,
            aspect3Score = aspect3,
            aspect4Score = aspect4,
            aspect5Score = aspect5,
            aspect6Score = aspect6,
            aspect7Score = aspect7,
            bonusScore = bonusScore,
            finalScore = finalScore,
            notes = notes,
            updatedAt = System.currentTimeMillis(),
            rawBaseScore = rawBase,
            bonusValue = bonusScore.toDouble(),
            individualScore = finalScore,
            groupScore = existing?.groupScore,
            resultScaleSnapshot = GradingEngine.SCALE_0_100,
            isLockedHistorical = true
        )
        dao.insertOrUpdateScore(scoreEntity)
    }

    suspend fun saveGroupScore(
        assessment: Assessment,
        groupId: Long,
        aspect1: Int,
        aspect2: Int,
        aspect3: Int,
        aspect4: Int,
        aspect5: Int,
        aspect6: Int,
        aspect7: Int,
        groupNotes: String = ""
    ) = withContext(Dispatchers.IO) {
        val members = dao.getGroupMembersDirect(groupId)
        val aspectList = listOf(aspect1, aspect2, aspect3, aspect4, aspect5, aspect6, aspect7)

        members.forEach { member ->
            val existing = dao.getScoreByAssessmentAndStudent(assessment.id, member.studentId)
            val bonus = existing?.bonusScore ?: 0
            val finalScore = calculateNormalizedScore(
                aspectScores = aspectList,
                aspectCount = assessment.aspectCount,
                minScore = assessment.minScore,
                maxScore = assessment.maxScore,
                targetMinScore = assessment.targetMinScore,
                targetMaxScore = assessment.targetMaxScore,
                bonusScore = bonus
            )
            val scoreEntity = StudentScore(
                id = existing?.id ?: 0,
                assessmentId = assessment.id,
                studentId = member.studentId,
                aspect1Score = aspect1,
                aspect2Score = aspect2,
                aspect3Score = aspect3,
                aspect4Score = aspect4,
                aspect5Score = aspect5,
                aspect6Score = aspect6,
                aspect7Score = aspect7,
                bonusScore = bonus,
                finalScore = finalScore,
                notes = if (existing?.notes?.isNotBlank() == true) existing.notes else groupNotes,
                updatedAt = System.currentTimeMillis(),
                rawBaseScore = finalScore - bonus,
                bonusValue = bonus.toDouble(),
                groupScore = finalScore,
                resultScaleSnapshot = GradingEngine.SCALE_0_100,
                isLockedHistorical = true
            )
            dao.insertOrUpdateScore(scoreEntity)
        }
    }

    suspend fun updateStudentBonusScore(
        assessment: Assessment,
        studentId: Long,
        newBonus: Double
    ) = withContext(Dispatchers.IO) {
        val existing = dao.getScoreByAssessmentAndStudent(assessment.id, studentId) ?: return@withContext
        val savedScale = existing.resultScaleSnapshot.ifBlank { assessment.resultScale.ifBlank { GradingEngine.SCALE_0_100 } }
        val base = existing.rawBaseScore ?: (existing.finalScore - existing.bonusValue)
        val effectiveBonus = GradingEngine.convertBonus(newBonus, assessment.bonusScale.ifBlank { savedScale }, savedScale)
        val cap = GradingEngine.getMaxScaleValue(savedScale, assessment.maxFinalScore)
        val updatedFinal = GradingEngine.round1((base + effectiveBonus).coerceIn(0.0, cap))
        dao.insertOrUpdateScore(
            existing.copy(
                bonusScore = effectiveBonus.roundToInt(),
                bonusValue = effectiveBonus,
                finalScore = updatedFinal,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    // === Remedial / Below KKM Queries ===
    /**
     * Phase 2 consistency rule: unscored students are NEVER fabricated as 0.0 remedial entries.
     */
    suspend fun getRemedialStudents(classId: Long, assessmentId: Long?): List<RemedialItem> = withContext(Dispatchers.IO) {
        val schoolClass = dao.getClassDirect(classId) ?: return@withContext emptyList()
        val students = dao.getStudentsByClassDirect(classId)
        val studentMap = students.associateBy { it.id }

        val assessments = if (assessmentId != null && assessmentId > 0) {
            listOfNotNull(dao.getAssessmentDirect(assessmentId))
        } else {
            dao.getAssessmentsByClassDirect(classId)
        }

        val remedialList = mutableListOf<RemedialItem>()

        for (assessment in assessments) {
            val assessmentScale = assessment.resultScale.ifBlank { GradingEngine.SCALE_0_100 }
            val scores = dao.getScoresByAssessmentDirect(assessment.id)

            for (score in scores) {
                val savedScale = score.resultScaleSnapshot.ifBlank { assessmentScale }
                val comparableScore = GradingEngine.convertScore(score.finalScore, savedScale, assessmentScale)
                if (comparableScore < assessment.kkm.toDouble()) {
                    val student = studentMap[score.studentId]
                    if (student != null) {
                        remedialList.add(
                            RemedialItem(
                                studentId = student.id,
                                studentName = student.name,
                                nis = student.nis,
                                className = schoolClass.name,
                                assessmentId = assessment.id,
                                assessmentTitle = assessment.title,
                                topic = assessment.topic.ifBlank { assessment.title },
                                score = comparableScore,
                                kkm = assessment.kkm,
                                resultScale = assessmentScale
                            )
                        )
                    }
                }
            }
        }

        remedialList.sortedWith(compareBy({ it.studentName }, { it.assessmentTitle }))
    }

    suspend fun getUnscoredCount(classId: Long, assessmentId: Long?): Int = withContext(Dispatchers.IO) {
        val students = dao.getStudentsByClassDirect(classId)
        if (students.isEmpty()) return@withContext 0
        val assessments = if (assessmentId != null && assessmentId > 0) {
            listOfNotNull(dao.getAssessmentDirect(assessmentId))
        } else {
            dao.getAssessmentsByClassDirect(classId)
        }
        var unscored = 0
        for (assessment in assessments) {
            val scoredIds = dao.getScoresByAssessmentDirect(assessment.id).map { it.studentId }.toSet()
            unscored += students.count { it.id !in scoredIds }
        }
        unscored
    }

    // === JSON Snapshot Helpers ===
    private fun buildConfigSnapshotJson(
        assessment: Assessment,
        activeIndicators: List<AssessmentIndicator>
    ): String {
        val root = JSONObject().apply {
            put("inputMethod", assessment.inputMethod)
            put("calculationMethod", assessment.calculationMethod)
            put("resultScale", assessment.resultScale)
            put("scoringMode", assessment.scoringMode)
            put("individualWeight", assessment.individualWeight)
            put("groupWeight", assessment.groupWeight)
            put("maxFinalScore", assessment.maxFinalScore)
            put("bonusScale", assessment.bonusScale)
            val arr = JSONArray()
            activeIndicators.forEach { ind ->
                arr.put(
                    JSONObject().apply {
                        put("id", ind.id)
                        put("name", ind.name)
                        put("weight", ind.weight)
                    }
                )
            }
            put("indicators", arr)
        }
        return root.toString()
    }

    companion object {
        fun encodeIndicatorScoresJson(scores: Map<Long, Double?>): String {
            val obj = JSONObject()
            scores.forEach { (id, value) ->
                if (value == null) {
                    obj.put(id.toString(), JSONObject.NULL)
                } else {
                    obj.put(id.toString(), value)
                }
            }
            return obj.toString()
        }

        fun parseIndicatorScoresJson(json: String): Map<Long, Double?> {
            if (json.isBlank()) return emptyMap()
            return try {
                val obj = JSONObject(json)
                val result = linkedMapOf<Long, Double?>()
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val id = key.toLongOrNull() ?: continue
                    result[id] = if (obj.isNull(key)) null else obj.optDouble(key).takeIf { it.isFinite() }
                }
                result
            } catch (_: Exception) {
                emptyMap()
            }
        }
    }
}
