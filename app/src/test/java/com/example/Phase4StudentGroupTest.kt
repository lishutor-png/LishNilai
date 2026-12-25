package com.example

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.Assessment
import com.example.data.model.GroupScore
import com.example.data.model.SchoolClass
import com.example.data.model.Student
import com.example.data.model.StudentGroup
import com.example.data.model.StudentScore
import com.example.data.repository.GradeRepository
import com.example.domain.StudentAndGroupHelper
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4StudentGroupTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var repository: GradeRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = GradeRepository(
            dao = database.appDao(),
            runInTransaction = { block -> database.withTransaction { block() } }
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun batchAdd_detectsDuplicatesInClassAndBatch_andRevalidatesAfterEdit() = runTest {
        val classId = repository.addClass(SchoolClass(name = "X IPA 1", subject = "Biologi"))
        repository.addStudent(Student(classId = classId, nis = "0001", name = "Andi Pratama", gender = "L"))
        val existing = repository.getStudentsByClassDirect(classId)

        val candidates = StudentAndGroupHelper.parseBatchStudentText(
            rawText = "Andi Pratama\nBudi Santoso, budi santoso; Citra Dewi",
            existingStudents = existing
        )

        assertEquals(4, candidates.size)
        assertTrue(candidates[0].isDuplicateInClass)
        assertFalse(candidates[0].isSelected)
        assertFalse(candidates[1].hasDuplicate)
        assertTrue(candidates[1].isSelected)
        assertTrue(candidates[2].isDuplicateInBatch)
        assertFalse(candidates[2].isSelected)
        assertFalse(candidates[3].hasDuplicate)

        // Fix the duplicate in batch inline
        val edited = candidates.mapIndexed { idx, item ->
            if (idx == 2) item.copy(name = "Budi Hartono", isSelected = true) else item
        }
        val revalidated = StudentAndGroupHelper.revalidateBatchCandidates(edited, existing)
        assertFalse(revalidated[2].hasDuplicate)
        assertTrue(revalidated[2].isSelected)

        val inserted = repository.importBatchStudentCandidates(classId, revalidated)
        assertEquals(3, inserted) // Budi Santoso, Budi Hartono, Citra Dewi (Andi Pratama skipped)
        assertEquals(4, repository.getStudentsByClassDirect(classId).size)
    }

    @Test
    fun studentSearch_sort_unassignedFilter_andManualDuplicateCheck() {
        val students = listOf(
            Student(id = 1, classId = 1, nis = "101", name = "Citra", gender = "P", notes = "Absen 3"),
            Student(id = 2, classId = 1, nis = "102", name = "Andi", gender = "L", notes = "Ketua"),
            Student(id = 3, classId = 1, nis = "103", name = "Budi", gender = "L", notes = "Absen 2")
        )

        val asc = StudentAndGroupHelper.filterAndSortStudents(
            students = students,
            query = "",
            sortOrder = StudentAndGroupHelper.StudentSortOrder.NAME_ASC
        )
        assertEquals(listOf("Andi", "Budi", "Citra"), asc.map { it.name })

        val desc = StudentAndGroupHelper.filterAndSortStudents(
            students = students,
            query = "",
            sortOrder = StudentAndGroupHelper.StudentSortOrder.NAME_DESC
        )
        assertEquals(listOf("Citra", "Budi", "Andi"), desc.map { it.name })

        val searchNotes = StudentAndGroupHelper.filterAndSortStudents(
            students = students,
            query = "Ketua",
            sortOrder = StudentAndGroupHelper.StudentSortOrder.NAME_ASC
        )
        assertEquals(listOf("Andi"), searchNotes.map { it.name })

        val searchNis = StudentAndGroupHelper.filterAndSortStudents(
            students = students,
            query = "103",
            sortOrder = StudentAndGroupHelper.StudentSortOrder.NAME_ASC
        )
        assertEquals(listOf("Budi"), searchNis.map { it.name })

        val onlyUnassigned = StudentAndGroupHelper.filterAndSortStudents(
            students = students,
            query = "",
            sortOrder = StudentAndGroupHelper.StudentSortOrder.NAME_ASC,
            onlyUnassigned = true,
            assignedStudentIds = setOf(1L, 3L)
        )
        assertEquals(listOf("Andi"), onlyUnassigned.map { it.name })

        // Duplicate check excludes self when editing
        val selfCheck = StudentAndGroupHelper.checkStudentDuplicate(students, "Andi", "102", excludeStudentId = 2L)
        assertFalse(selfCheck.hasAnyDuplicate)

        val dupNisCheck = StudentAndGroupHelper.checkStudentDuplicate(students, "Deni", "102", excludeStudentId = null)
        assertTrue(dupNisCheck.hasDuplicateNis)
        assertFalse(dupNisCheck.hasDuplicateName)
    }

    @Test
    fun moveStudentsToClass_skipsDuplicates_removesOldGroups_andPreservesHistoricalScores() = runTest {
        val classA = repository.addClass(SchoolClass(name = "VII A", subject = "IPA"))
        val classB = repository.addClass(SchoolClass(name = "VII B", subject = "IPA"))

        val sAndi = repository.addStudent(Student(classId = classA, nis = "01", name = "Andi", gender = "L"))
        val sBudi = repository.addStudent(Student(classId = classA, nis = "02", name = "Budi", gender = "L"))
        // Duplicate already inside classB
        repository.addStudent(Student(classId = classB, nis = "99", name = "Budi", gender = "L"))

        val groupA = repository.createGroupWithMembers(classA, "Tim 1", listOf(sAndi, sBudi))
        val assessmentA = repository.addAssessment(Assessment(classId = classA, title = "UH 1"))
        database.appDao().insertOrUpdateScore(
            StudentScore(assessmentId = assessmentA, studentId = sAndi, finalScore = 88.0)
        )

        val impact = repository.prepareMoveStudentsImpact(listOf(sAndi, sBudi), classA, classB)
        assertNotNull(impact)
        assertEquals(1, impact!!.duplicateInTargetCount)
        assertEquals(2, impact.groupMembershipCountInSource)
        assertEquals(1, impact.historicalScoreCount)

        val result = repository.moveStudentsToClass(
            studentIds = listOf(sAndi, sBudi),
            sourceClassId = classA,
            targetClassId = classB,
            skipDuplicates = true
        )
        assertEquals(1, result.movedCount)
        assertEquals(1, result.skippedDuplicates)
        assertEquals(1, result.removedGroupMemberships)
        assertEquals(1, result.preservedHistoricalScores)

        // Andi moved in-place (ID preserved), removed from classA group, historical score untouched
        val andiAfter = database.appDao().getStudentById(sAndi)
        assertEquals(classB, andiAfter?.classId)
        assertEquals(listOf(sBudi), repository.getGroupMembersDirect(groupA).map { it.studentId })

        val preservedScore = database.appDao().getScoreByAssessmentAndStudent(assessmentA, sAndi)
        assertNotNull(preservedScore)
        assertEquals(88.0, preservedScore!!.finalScore, 0.001)
    }

    @Test
    fun deleteImpact_andUndoSnapshot_restoreStudentAndGroupWithScores() = runTest {
        val classId = repository.addClass(SchoolClass(name = "VIII A", subject = "Matematika"))
        val schoolClass = repository.getClassDirect(classId)!!
        val sId = repository.addStudent(Student(classId = classId, nis = "01", name = "Eka", gender = "P"))
        val student = database.appDao().getStudentById(sId)!!
        val gId = repository.createGroupWithMembers(classId, "Tim Alpha", listOf(sId), description = "Proyek 1")
        val group = database.appDao().getGroupDirect(gId)!!
        val aId = repository.addAssessment(Assessment(classId = classId, title = "Tugas 1"))
        database.appDao().insertOrUpdateScore(StudentScore(assessmentId = aId, studentId = sId, finalScore = 91.5))
        database.appDao().insertOrUpdateGroupScore(GroupScore(assessmentId = aId, groupId = gId, finalScore = 90.0))

        val classImpact = repository.getClassDeleteImpact(schoolClass)
        assertEquals(1, classImpact.studentCount)
        assertEquals(1, classImpact.groupCount)
        assertEquals(1, classImpact.assessmentCount)
        assertEquals(1, classImpact.scoreCount)

        val studentImpact = repository.getStudentDeleteImpact(student)
        assertEquals(1, studentImpact.scoreCount)
        assertEquals(1, studentImpact.groupCount)

        // Delete & undo student
        val studentSnapshot = repository.deleteStudentWithUndoSnapshot(student)
        assertNull(database.appDao().getStudentById(sId))
        assertTrue(repository.restoreUndoSnapshot(studentSnapshot))
        assertNotNull(database.appDao().getStudentById(sId))
        assertEquals(91.5, database.appDao().getScoreByAssessmentAndStudent(aId, sId)!!.finalScore, 0.001)
        assertEquals(1, repository.getGroupMembersDirect(gId).size)

        // Delete & undo group
        val groupImpact = repository.getGroupDeleteImpact(group)
        assertEquals(1, groupImpact.memberCount)
        assertEquals(1, groupImpact.groupScoreCount)

        val groupSnapshot = repository.deleteGroupWithUndoSnapshot(group)
        assertNull(database.appDao().getGroupDirect(gId))
        assertTrue(repository.restoreUndoSnapshot(groupSnapshot))
        val restoredGroup = database.appDao().getGroupDirect(gId)
        assertNotNull(restoredGroup)
        assertEquals("Proyek 1", restoredGroup!!.description)
        assertEquals(1, repository.getGroupMembersDirect(gId).size)
        assertEquals(90.0, database.appDao().getGroupScoreDirect(aId, gId)!!.finalScore, 0.001)
    }

    @Test
    fun autoGroupGenerator_createsBalancedGroups_andReshufflePreservesGroupScores() = runTest {
        val classId = repository.addClass(SchoolClass(name = "IX A", subject = "Informatika"))
        val names = listOf("Andi", "Budi", "Citra", "Deni", "Eka", "Fajar", "Gina", "Hadi", "Indah", "Joko")
        val ids = names.mapIndexed { idx, name ->
            repository.addStudent(Student(classId = classId, nis = "${idx + 1}", name = name, gender = if (idx % 2 == 0) "L" else "P"))
        }
        val students = repository.getStudentsByClassDirect(classId)

        // Mode 1: By group count (10 students into 3 groups -> 4, 3, 3)
        val byCount = StudentAndGroupHelper.generateBalancedGroups(
            students = students,
            mode = StudentAndGroupHelper.GroupDivisionMode.BY_GROUP_COUNT,
            targetValue = 3,
            shuffle = true,
            random = Random(42)
        )
        assertEquals(3, byCount.size)
        val sizes1 = byCount.map { it.members.size }
        assertTrue((sizes1.max() - sizes1.min()) <= 1)
        assertEquals(10, byCount.flatMap { it.members }.distinctBy { it.id }.size)

        // Mode 2: By members per group (10 students, 4 per group -> ceil(10/4) = 3 balanced groups)
        val byMembers = StudentAndGroupHelper.generateBalancedGroups(
            students = students,
            mode = StudentAndGroupHelper.GroupDivisionMode.BY_MEMBERS_PER_GROUP,
            targetValue = 4,
            shuffle = true,
            random = Random(7)
        )
        assertEquals(3, byMembers.size)
        val sizes2 = byMembers.map { it.members.size }
        assertTrue((sizes2.max() - sizes2.min()) <= 1)

        // Persist and attach a historical GroupScore before reshuffling
        repository.createGeneratedGroups(classId, byCount)
        val existingGroups = repository.getGroupsByClassDirect(classId)
        val aId = repository.addAssessment(Assessment(classId = classId, title = "Projek 1"))
        database.appDao().insertOrUpdateGroupScore(GroupScore(assessmentId = aId, groupId = existingGroups[0].id, finalScore = 85.0))

        // Reshuffle preserves group IDs & historical group_scores
        val reshuffledCount = repository.reshuffleExistingGroups(classId, Random(99))
        assertEquals(3, reshuffledCount)
        val afterGroups = repository.getGroupsByClassDirect(classId)
        assertEquals(existingGroups.map { it.id }, afterGroups.map { it.id })
        assertEquals(85.0, database.appDao().getGroupScoreDirect(aId, existingGroups[0].id)!!.finalScore, 0.001)
        val allAssigned = repository.getAllGroupMembersByClassDirect(classId)
        assertEquals(10, allAssigned.map { it.studentId }.toSet().size)

        // Empty group creation & description update
        val emptyGroupId = repository.createGroupWithMembers(classId, "Kelompok Cadangan", emptyList(), "Menunggu anggota")
        val emptyGroup = database.appDao().getGroupDirect(emptyGroupId)!!
        assertEquals("Menunggu anggota", emptyGroup.description)
        assertTrue(repository.getGroupMembersDirect(emptyGroupId).isEmpty())

        // Duplicate prevention in same group vs multi-group allowed across different groups
        assertTrue(repository.addStudentToGroup(emptyGroupId, ids[0]))
        assertFalse(repository.addStudentToGroup(emptyGroupId, ids[0])) // duplicate blocked
        assertEquals(1, repository.getGroupMembersDirect(emptyGroupId).size)

        // Manual move member removes from source and guarantees no duplicate in target
        val targetGroupId = existingGroups[0].id
        assertTrue(repository.moveGroupMember(ids[0], emptyGroupId, targetGroupId))
        assertTrue(repository.getGroupMembersDirect(emptyGroupId).isEmpty())
        assertEquals(1, repository.getGroupMembersDirect(targetGroupId).count { it.studentId == ids[0] })
    }

    @Test
    fun formatGroupsForClipboard_matchesExactWhatsAppFormat() {
        val g1 = StudentGroup(id = 1, classId = 1, name = "Kelompok 1")
        val g2 = StudentGroup(id = 2, classId = 1, name = "Kelompok 2")
        val membersMap = mapOf(
            1L to listOf(
                Student(id = 3, classId = 1, name = "Citra"),
                Student(id = 1, classId = 1, name = "Andi"),
                Student(id = 2, classId = 1, name = "Budi")
            ),
            2L to listOf(
                Student(id = 5, classId = 1, name = "Eka"),
                Student(id = 4, classId = 1, name = "Deni"),
                Student(id = 6, classId = 1, name = "Fajar")
            )
        )

        val formatted = StudentAndGroupHelper.formatGroupsForClipboard(listOf(g1, g2), membersMap)
        val expected = """
            KELOMPOK 1
            1. Andi
            2. Budi
            3. Citra

            KELOMPOK 2
            1. Deni
            2. Eka
            3. Fajar
        """.trimIndent()

        assertEquals(expected, formatted)
    }
}
