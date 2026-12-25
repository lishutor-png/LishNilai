package com.example.domain

import com.example.data.model.GroupMember
import com.example.data.model.SchoolClass
import com.example.data.model.Student
import com.example.data.model.StudentGroup
import com.example.data.model.StudentIndicatorScore
import com.example.data.model.StudentScore
import com.example.util.SpreadsheetImportEngine
import kotlin.math.ceil
import kotlin.random.Random

/**
 * Pure Kotlin helper for Phase 4 Student & Group Management:
 * - Duplicate detection for manual add/edit and batch text entry
 * - Safe balanced automatic group generation & reshuffling
 * - Student search & A-Z / Z-A sorting
 * - Clean WhatsApp-ready clipboard formatting for groups
 * - Deletion/transfer impact summaries & lightweight Undo snapshots
 */
object StudentAndGroupHelper {

    enum class StudentSortOrder {
        NAME_ASC,
        NAME_DESC
    }

    enum class GroupDivisionMode {
        BY_GROUP_COUNT,
        BY_MEMBERS_PER_GROUP
    }

    data class BatchStudentCandidate(
        val id: Int,
        val rawText: String,
        val name: String,
        val nis: String = "",
        val gender: String = "L",
        val isDuplicateInBatch: Boolean = false,
        val isDuplicateInClass: Boolean = false,
        val isSelected: Boolean = true
    ) {
        val hasDuplicate: Boolean
            get() = isDuplicateInBatch || isDuplicateInClass
    }

    data class StudentDuplicateCheckResult(
        val hasDuplicateName: Boolean,
        val hasDuplicateNis: Boolean,
        val matchedStudentName: String? = null
    ) {
        val hasAnyDuplicate: Boolean
            get() = hasDuplicateName || hasDuplicateNis
    }

    data class GeneratedGroupPlan(
        val groupName: String,
        val description: String = "",
        val members: List<Student>
    )

    data class ClassDeleteImpact(
        val schoolClass: SchoolClass,
        val studentCount: Int,
        val groupCount: Int,
        val assessmentCount: Int,
        val scoreCount: Int
    )

    data class StudentDeleteImpact(
        val student: Student,
        val scoreCount: Int,
        val groupCount: Int
    )

    data class GroupDeleteImpact(
        val group: StudentGroup,
        val memberCount: Int,
        val groupScoreCount: Int
    )

    data class MoveStudentsImpact(
        val students: List<Student>,
        val sourceClassId: Long,
        val sourceClassName: String,
        val targetClass: SchoolClass,
        val duplicateInTargetCount: Int,
        val groupMembershipCountInSource: Int,
        val historicalScoreCount: Int
    )

    data class MoveStudentsResult(
        val movedCount: Int,
        val skippedDuplicates: Int,
        val removedGroupMemberships: Int,
        val preservedHistoricalScores: Int
    )

    /**
     * Lightweight in-memory snapshot allowing teachers to undo a just-confirmed deletion
     * of a student or group before closing the app.
     */
    sealed class UndoDeleteSnapshot {
        abstract val label: String

        data class DeletedStudentSnapshot(
            val student: Student,
            val scores: List<StudentScore>,
            val indicatorScores: List<StudentIndicatorScore>,
            val groupMemberships: List<GroupMember>
        ) : UndoDeleteSnapshot() {
            override val label: String = "Siswa \"${student.name}\" dihapus"
        }

        data class DeletedGroupSnapshot(
            val group: StudentGroup,
            val members: List<GroupMember>,
            val groupScores: List<com.example.data.model.GroupScore>
        ) : UndoDeleteSnapshot() {
            override val label: String = "Kelompok \"${group.name}\" dihapus"
        }
    }

    // === STUDENT SEARCH, SORT & DUPLICATE DETECTION ===

    fun filterAndSortStudents(
        students: List<Student>,
        query: String,
        sortOrder: StudentSortOrder,
        onlyUnassigned: Boolean = false,
        assignedStudentIds: Set<Long> = emptySet()
    ): List<Student> {
        val cleanQuery = query.trim()
        val filtered = students.filter { student ->
            val matchesAssigned = !onlyUnassigned || student.id !in assignedStudentIds
            val matchesQuery = cleanQuery.isEmpty() ||
                student.name.contains(cleanQuery, ignoreCase = true) ||
                student.nis.contains(cleanQuery, ignoreCase = true) ||
                student.notes.contains(cleanQuery, ignoreCase = true)
            matchesAssigned && matchesQuery
        }
        return when (sortOrder) {
            StudentSortOrder.NAME_ASC -> filtered.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            StudentSortOrder.NAME_DESC -> filtered.sortedWith(compareByDescending(String.CASE_INSENSITIVE_ORDER) { it.name })
        }
    }

    fun checkStudentDuplicate(
        existingStudents: List<Student>,
        name: String,
        nis: String,
        excludeStudentId: Long? = null
    ): StudentDuplicateCheckResult {
        val normName = SpreadsheetImportEngine.normalizeNameKey(name)
        val normNis = SpreadsheetImportEngine.normalizeNisKey(nis)
        val others = if (excludeStudentId != null) {
            existingStudents.filter { it.id != excludeStudentId }
        } else {
            existingStudents
        }

        val dupNameMatch = if (normName.isNotEmpty()) {
            others.firstOrNull { SpreadsheetImportEngine.normalizeNameKey(it.name) == normName }
        } else null

        val dupNisMatch = if (normNis.isNotEmpty()) {
            others.firstOrNull { SpreadsheetImportEngine.normalizeNisKey(it.nis) == normNis }
        } else null

        return StudentDuplicateCheckResult(
            hasDuplicateName = dupNameMatch != null,
            hasDuplicateNis = dupNisMatch != null,
            matchedStudentName = dupNameMatch?.name ?: dupNisMatch?.name
        )
    }

    /**
     * Parses batch text (comma, semicolon, or newline separated) and detects duplicates
     * both inside the batch itself and against existing students in the class.
     */
    fun parseBatchStudentText(
        rawText: String,
        existingStudents: List<Student>
    ): List<BatchStudentCandidate> {
        val tokens = rawText.split(",", "\n", ";", "\r")
            .map { it.trim() }
            .filter { it.isNotBlank() }

        val existingNames = existingStudents.map { SpreadsheetImportEngine.normalizeNameKey(it.name) }.toSet()
        val seenBatchNames = mutableSetOf<String>()

        return tokens.mapIndexed { idx, token ->
            val normName = SpreadsheetImportEngine.normalizeNameKey(token)
            val dupInBatch = normName in seenBatchNames
            val dupInClass = normName in existingNames
            seenBatchNames.add(normName)

            BatchStudentCandidate(
                id = idx,
                rawText = token,
                name = token,
                nis = "",
                gender = "L",
                isDuplicateInBatch = dupInBatch,
                isDuplicateInClass = dupInClass,
                isSelected = !(dupInBatch || dupInClass)
            )
        }
    }

    /**
     * Re-validates user-edited batch candidates so fixing a duplicate name clears the warning.
     */
    fun revalidateBatchCandidates(
        candidates: List<BatchStudentCandidate>,
        existingStudents: List<Student>
    ): List<BatchStudentCandidate> {
        val existingNames = existingStudents.map { SpreadsheetImportEngine.normalizeNameKey(it.name) }.toSet()
        val existingNis = existingStudents
            .map { SpreadsheetImportEngine.normalizeNisKey(it.nis) }
            .filter { it.isNotEmpty() }
            .toSet()

        val seenNames = mutableSetOf<String>()
        val seenNis = mutableSetOf<String>()

        return candidates.map { candidate ->
            val cleanName = candidate.name.trim()
            val normName = SpreadsheetImportEngine.normalizeNameKey(cleanName)
            val normNis = SpreadsheetImportEngine.normalizeNisKey(candidate.nis)

            val dupBatch = (normName.isNotEmpty() && normName in seenNames) ||
                (normNis.isNotEmpty() && normNis in seenNis)
            val dupClass = (normName.isNotEmpty() && normName in existingNames) ||
                (normNis.isNotEmpty() && normNis in existingNis)

            if (normName.isNotEmpty()) seenNames.add(normName)
            if (normNis.isNotEmpty()) seenNis.add(normNis)

            candidate.copy(
                name = cleanName,
                isDuplicateInBatch = dupBatch,
                isDuplicateInClass = dupClass
            )
        }
    }

    // === AUTOMATIC BALANCED GROUP GENERATOR ===

    /**
     * Generates balanced groups either by target number of groups or target members per group.
     * Uses round-robin distribution so group sizes never differ by more than 1 member.
     * Always ensures no student appears twice in the same generated group.
     */
    fun generateBalancedGroups(
        students: List<Student>,
        mode: GroupDivisionMode,
        targetValue: Int,
        shuffle: Boolean = true,
        namePrefix: String = "Kelompok",
        startNumber: Int = 1,
        random: Random = Random.Default
    ): List<GeneratedGroupPlan> {
        val uniqueStudents = students.distinctBy { it.id }
        if (uniqueStudents.isEmpty() || targetValue <= 0) return emptyList()

        val groupCount = when (mode) {
            GroupDivisionMode.BY_GROUP_COUNT -> targetValue.coerceIn(1, uniqueStudents.size)
            GroupDivisionMode.BY_MEMBERS_PER_GROUP -> {
                val perGroup = targetValue.coerceAtLeast(1)
                ceil(uniqueStudents.size.toDouble() / perGroup.toDouble()).toInt().coerceAtLeast(1)
            }
        }

        val ordered = if (shuffle) {
            uniqueStudents.shuffled(random)
        } else {
            uniqueStudents.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
        }

        val buckets = List(groupCount) { mutableListOf<Student>() }
        ordered.forEachIndexed { index, student ->
            buckets[index % groupCount].add(student)
        }

        val cleanPrefix = namePrefix.trim().ifBlank { "Kelompok" }
        return buckets.mapIndexed { idx, members ->
            GeneratedGroupPlan(
                groupName = "$cleanPrefix ${startNumber + idx}",
                description = "",
                members = members.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            )
        }
    }

    /**
     * Reshuffles a pool of students evenly across existing groups (preserving group names & descriptions).
     * Returns Map<groupId, List<studentId>> with distinct studentIds per group.
     */
    fun reshuffleIntoExistingGroups(
        groups: List<StudentGroup>,
        students: List<Student>,
        random: Random = Random.Default
    ): Map<Long, List<Long>> {
        if (groups.isEmpty()) return emptyMap()
        val uniqueStudents = students.distinctBy { it.id }.shuffled(random)
        val buckets = groups.associate { it.id to mutableListOf<Long>() }
        uniqueStudents.forEachIndexed { idx, student ->
            val targetGroup = groups[idx % groups.size]
            buckets[targetGroup.id]?.add(student.id)
        }
        return buckets.mapValues { it.value.toList() }
    }

    // === WHATSAPP-READY CLIPBOARD FORMATTER ===

    /**
     * Formats groups cleanly for WhatsApp sharing:
     *
     * KELOMPOK 1
     * 1. Andi
     * 2. Budi
     * 3. Citra
     *
     * KELOMPOK 2
     * 1. Deni
     * 2. Eka
     * 3. Fajar
     */
    fun formatGroupsForClipboard(
        groups: List<StudentGroup>,
        membersByGroupId: Map<Long, List<Student>>,
        unassignedStudents: List<Student> = emptyList(),
        includeUnassignedFooter: Boolean = false
    ): String {
        if (groups.isEmpty()) return ""
        val sb = StringBuilder()

        groups.forEachIndexed { idx, group ->
            if (idx > 0) sb.append("\n\n")
            sb.append(group.name.trim().uppercase())
            if (group.description.isNotBlank()) {
                sb.append(" (${group.description.trim()})")
            }
            sb.append("\n")

            val members = membersByGroupId[group.id]
                .orEmpty()
                .distinctBy { it.id }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

            if (members.isEmpty()) {
                sb.append("(Belum ada anggota)")
            } else {
                members.forEachIndexed { mIdx, student ->
                    sb.append("${mIdx + 1}. ${student.name.trim()}")
                    if (mIdx < members.lastIndex) sb.append("\n")
                }
            }
        }

        if (includeUnassignedFooter && unassignedStudents.isNotEmpty()) {
            sb.append("\n\nBELUM MASUK KELOMPOK\n")
            unassignedStudents
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                .forEachIndexed { idx, student ->
                    sb.append("${idx + 1}. ${student.name.trim()}")
                    if (idx < unassignedStudents.lastIndex) sb.append("\n")
                }
        }

        return sb.toString()
    }
}
