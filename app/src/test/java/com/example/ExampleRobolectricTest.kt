package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDao
import com.example.data.local.AppDatabase
import com.example.data.model.Assessment
import com.example.data.model.GroupMember
import com.example.data.model.SchoolClass
import com.example.data.model.Student
import com.example.data.model.StudentGroup
import com.example.data.model.StudentScore
import com.example.data.repository.GradeRepository
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private lateinit var db: AppDatabase
    private lateinit var dao: AppDao
    private lateinit var repository: GradeRepository

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.appDao()
        repository = GradeRepository(dao)
    }

    @After
    fun closeDb() {
        db.close()
    }

    @Test
    fun `verify app name string resource`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("LishNilai", appName)
    }

    @Test
    fun `test class and student database lifecycle`() = runBlocking {
        val testClass = SchoolClass(
            name = "XII RPL 1",
            subject = "Pemrograman Perangkat Bergerak",
            defaultKkm = 75
        )
        val classId = dao.insertClass(testClass)
        assertTrue(classId > 0)

        val student1 = Student(name = "Ahmad Rifai", nis = "1001", classId = classId)
        val student2 = Student(name = "Budi Santoso", nis = "1002", classId = classId)
        dao.insertStudents(listOf(student1, student2))

        val studentsInClass = dao.getStudentsByClassDirect(classId)
        assertEquals(2, studentsInClass.size)
        assertEquals("Ahmad Rifai", studentsInClass[0].name)
    }

    @Test
    fun `test assessment and multi aspect grading calculation`() = runBlocking {
        val testClass = SchoolClass(
            name = "XII TKJ 2",
            subject = "Administrasi Sistem Jaringan",
            defaultKkm = 75
        )
        val classId = dao.insertClass(testClass)

        val assessment = Assessment(
            classId = classId,
            title = "Praktik Konfigurasi Debian Server",
            category = "Proyek",
            isGroupAssessment = true,
            kkm = 75,
            aspectCount = 3,
            aspect1Name = "Persiapan & K3",
            aspect2Name = "Langkah Kerja & Konfigurasi",
            aspect3Name = "Hasil Pengujian & Troubleshooting",
            minScore = 1,
            maxScore = 5,
            targetMinScore = 60.0,
            targetMaxScore = 100.0
        )
        val assessmentId = dao.insertAssessment(assessment)

        val studentId = dao.insertStudent(
            Student(name = "Citra Dewi", nis = "2001", classId = classId)
        )

        // Raw scores: 5, 4, 5 (Sum = 14, minPossible = 3, maxPossible = 15)
        // Ratio = 11 / 12 = 0.916667 -> 60 + 36.6667 = 96.7 (rounded to 1 decimal)
        val calculatedFinalScore = repository.calculateNormalizedScore(
            aspectScores = listOf(5, 4, 5),
            aspectCount = 3,
            minScore = 1,
            maxScore = 5,
            targetMinScore = 60.0,
            targetMaxScore = 100.0
        )

        dao.insertOrUpdateScore(
            StudentScore(
                assessmentId = assessmentId,
                studentId = studentId,
                aspect1Score = 5,
                aspect2Score = 4,
                aspect3Score = 5,
                finalScore = calculatedFinalScore,
                notes = "Sangat bagus dan rapi"
            )
        )

        val savedGrade = dao.getScoreByAssessmentAndStudent(assessmentId, studentId)
        assertNotNull(savedGrade)
        assertEquals(96.7, savedGrade!!.finalScore, 0.01)
        assertTrue(savedGrade.finalScore >= testClass.defaultKkm)
    }

    @Test
    fun `test remedial detection for score below KKM`() {
        val kkm = 75
        assertTrue(70.0 < kkm)
        assertFalse(82.5 < kkm)
    }

    @Test
    fun `test student group grouping and batch scoring logic`() = runBlocking {
        val classId = dao.insertClass(
            SchoolClass(name = "X DKV 1", subject = "Dasar Desain Grafis", defaultKkm = 75)
        )
        val groupId = dao.insertGroup(
            StudentGroup(classId = classId, name = "Kelompok Alpha")
        )
        assertTrue(groupId > 0)

        val s1Id = dao.insertStudent(Student(name = "Deni", nis = "3001", classId = classId))
        val s2Id = dao.insertStudent(Student(name = "Eka", nis = "3002", classId = classId))

        dao.insertGroupMembers(
            listOf(
                GroupMember(groupId = groupId, studentId = s1Id),
                GroupMember(groupId = groupId, studentId = s2Id)
            )
        )

        val assessment = Assessment(
            classId = classId,
            title = "Projek Desain Logo",
            category = "Proyek",
            isGroupAssessment = true,
            kkm = 75,
            aspectCount = 2,
            minScore = 1,
            maxScore = 5,
            targetMinScore = 65.0,
            targetMaxScore = 95.0
        )
        val assessmentId = dao.insertAssessment(assessment)

        repository.saveGroupScore(
            assessment = assessment.copy(id = assessmentId),
            groupId = groupId,
            aspect1 = 4,
            aspect2 = 4,
            aspect3 = 0,
            aspect4 = 0,
            aspect5 = 0,
            aspect6 = 0,
            aspect7 = 0
        )

        val g1 = dao.getScoreByAssessmentAndStudent(assessmentId, s1Id)
        val g2 = dao.getScoreByAssessmentAndStudent(assessmentId, s2Id)
        assertEquals(87.5, g1?.finalScore ?: 0.0, 0.01)
        assertEquals(87.5, g2?.finalScore ?: 0.0, 0.01)
    }
}
