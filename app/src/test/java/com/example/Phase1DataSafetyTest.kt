package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.BackupConstants
import com.example.data.backup.BackupJsonCodec
import com.example.data.backup.BackupManager
import com.example.data.backup.RestoreValidationResult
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase1DataSafetyTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var backupManager: BackupManager
    private lateinit var repository: GradeRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        backupManager = BackupManager(db)
        repository = GradeRepository(
            dao = db.appDao(),
            runInTransaction = { block -> db.withTransaction { block() } }
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun seedSampleUserData(): Long {
        val dao = db.appDao()
        val classId = dao.insertClass(
            SchoolClass(id = 10, name = "XI RPL 2", subject = "Mobile Dev", academicYear = "2026/2027", semester = "Ganjil", defaultKkm = 78)
        )
        val s1 = dao.insertStudent(Student(id = 101, classId = classId, nis = "202601", name = "Anis Rahma", gender = "P", notes = "Ketua kelas"))
        val s2 = dao.insertStudent(Student(id = 102, classId = classId, nis = "202602", name = "Danis Pratama", gender = "L"))
        val g1 = dao.insertGroup(StudentGroup(id = 201, classId = classId, name = "Tim Alpha", description = "Deskripsi penting"))
        val g2 = dao.insertGroup(StudentGroup(id = 202, classId = classId, name = "Tim Beta", description = "Kelompok kedua"))
        dao.insertGroupMembers(
            listOf(
                GroupMember(id = 301, groupId = g1, studentId = s1),
                GroupMember(id = 302, groupId = g1, studentId = s2),
                // Same student may appear in another group if user chose to do so (not globally blocked)
                GroupMember(id = 303, groupId = g2, studentId = s1)
            )
        )
        val a1 = dao.insertAssessment(
            Assessment(id = 401, classId = classId, title = "UH 1", topic = "Room DB", kkm = 78, aspectCount = 3)
        )
        dao.insertOrUpdateScore(
            StudentScore(id = 501, assessmentId = a1, studentId = s1, aspect1Score = 5, aspect2Score = 4, aspect3Score = 5, bonusScore = 2, finalScore = 88.3, notes = "Bagus")
        )
        return classId
    }

    @Test
    fun `backup snapshot encodes and decodes cleanly without losing fields`() = runBlocking {
        seedSampleUserData()

        val snapshot = backupManager.createBackupSnapshot(nowMillis = 1_766_560_000_000L)
        val encoded = BackupJsonCodec.encode(snapshot)
        val validation = BackupJsonCodec.decodeAndValidate(encoded)

        assertTrue("Expected valid backup JSON", validation is RestoreValidationResult.Valid)
        val valid = validation as RestoreValidationResult.Valid
        assertEquals(BackupConstants.APP_ID, valid.backup.appId)
        assertEquals(BackupConstants.FORMAT_NAME, valid.backup.format)
        assertEquals(BackupConstants.FORMAT_VERSION, valid.backup.formatVersion)
        assertEquals(AppDatabase.DATABASE_VERSION, valid.backup.dbVersion)
        assertEquals(1, valid.summary.classCount)
        assertEquals(2, valid.summary.studentCount)
        assertEquals(2, valid.summary.groupCount)
        assertEquals(3, valid.summary.groupMemberCount)
        assertEquals(1, valid.summary.assessmentCount)
        assertEquals(1, valid.summary.scoreCount)
        assertEquals("Deskripsi penting", valid.backup.groups.first { it.id == 201L }.description)
        assertEquals("Ketua kelas", valid.backup.students.first { it.id == 101L }.notes)
        assertEquals(88.3, valid.backup.scores.first().finalScore, 0.001)
    }

    @Test
    fun `restore replaces database accurately and repeated restore creates no duplicates`() = runBlocking {
        seedSampleUserData()
        val encoded = BackupJsonCodec.encode(backupManager.createBackupSnapshot())
        val validBackup = (BackupJsonCodec.decodeAndValidate(encoded) as RestoreValidationResult.Valid).backup

        // Modify active database to simulate newer unwanted data before restore
        val dao = db.appDao()
        val extraClassId = dao.insertClass(SchoolClass(id = 999, name = "Kelas Sementara", subject = "Temp"))
        dao.insertStudent(Student(id = 999, classId = extraClassId, name = "Siswa Sementara"))

        // Restore twice in a row
        val firstRestore = backupManager.restoreFromValidatedBackup(context, validBackup)
        val secondRestore = backupManager.restoreFromValidatedBackup(context, validBackup)

        assertTrue(firstRestore.isSuccess)
        assertTrue(secondRestore.isSuccess)

        assertEquals(1, dao.getAllClassesDirect().size)
        assertEquals(2, dao.getAllStudentsDirect().size)
        assertEquals(2, dao.getAllGroupsDirect().size)
        assertEquals(3, dao.getAllGroupMembersDirect().size)
        assertEquals(1, dao.getAllAssessmentsDirect().size)
        assertEquals(1, dao.getAllScoresDirect().size)
        assertEquals("XI RPL 2", dao.getAllClassesDirect().first().name)
    }

    @Test
    fun `invalid backups are rejected and active database remains untouched`() = runBlocking {
        seedSampleUserData()

        val badJson = "{not-valid-json"
        val wrongApp = """{"appId":"com.other.app","format":"lishnilai_backup","formatVersion":1,"dbVersion":3,"createdAt":1000,"classes":[],"students":[],"groups":[],"groupMembers":[],"assessments":[],"scores":[]}"""
        val missingSection = """{"appId":"com.aistudio.lishnilai.app","format":"lishnilai_backup","formatVersion":1,"dbVersion":3,"createdAt":1000,"classes":[],"students":[],"groups":[],"groupMembers":[],"assessments":[]}"""
        val futureDb = """{"appId":"com.aistudio.lishnilai.app","format":"lishnilai_backup","formatVersion":1,"dbVersion":99,"createdAt":1000,"classes":[],"students":[],"groups":[],"groupMembers":[],"assessments":[],"scores":[]}"""
        val brokenFk = """{"appId":"com.aistudio.lishnilai.app","format":"lishnilai_backup","formatVersion":1,"dbVersion":3,"createdAt":1000,"classes":[],"students":[{"id":1,"classId":999,"name":"Yatim"}],"groups":[],"groupMembers":[],"assessments":[],"scores":[]}"""

        listOf(badJson, wrongApp, missingSection, futureDb, brokenFk).forEach { payload ->
            val result = BackupJsonCodec.decodeAndValidate(payload)
            assertTrue("Expected payload to be rejected: $payload", result is RestoreValidationResult.Invalid)
        }

        // Verify active database data is completely safe
        val dao = db.appDao()
        assertEquals(1, dao.getAllClassesDirect().size)
        assertEquals(2, dao.getAllStudentsDirect().size)
        assertEquals(3, dao.getAllGroupMembersDirect().size)
        assertEquals(1, dao.getAllScoresDirect().size)
    }

    @Test
    fun `migration 2 to 3 preserves all v2 data and deduplicates group members`() = runBlocking {
        val dbFile = File(context.cacheDir, "test_v2_migration.db")
        if (dbFile.exists()) dbFile.delete()

        // Create a real v2 SQLite database with the exact old schema (no unique index on group_members)
        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.version = 2
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `classes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `subject` TEXT NOT NULL, `academicYear` TEXT NOT NULL, `semester` TEXT NOT NULL, `defaultKkm` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `students` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `classId` INTEGER NOT NULL, `nis` TEXT NOT NULL, `name` TEXT NOT NULL, `gender` TEXT NOT NULL, `notes` TEXT NOT NULL, FOREIGN KEY(`classId`) REFERENCES `classes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_students_classId` ON `students` (`classId`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `student_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `classId` INTEGER NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, FOREIGN KEY(`classId`) REFERENCES `classes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_student_groups_classId` ON `student_groups` (`classId`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `group_members` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `groupId` INTEGER NOT NULL, `studentId` INTEGER NOT NULL, FOREIGN KEY(`groupId`) REFERENCES `student_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`studentId`) REFERENCES `students`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_group_members_groupId` ON `group_members` (`groupId`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_group_members_studentId` ON `group_members` (`studentId`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `assessments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `classId` INTEGER NOT NULL, `title` TEXT NOT NULL, `topic` TEXT NOT NULL, `category` TEXT NOT NULL, `isGroupAssessment` INTEGER NOT NULL, `kkm` INTEGER NOT NULL, `minScore` INTEGER NOT NULL, `maxScore` INTEGER NOT NULL, `weightType` TEXT NOT NULL, `targetMinScore` REAL NOT NULL, `targetMaxScore` REAL NOT NULL, `aspectCount` INTEGER NOT NULL, `aspect1Name` TEXT NOT NULL, `aspect2Name` TEXT NOT NULL, `aspect3Name` TEXT NOT NULL, `aspect4Name` TEXT NOT NULL, `aspect5Name` TEXT NOT NULL, `aspect6Name` TEXT NOT NULL, `aspect7Name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`classId`) REFERENCES `classes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_assessments_classId` ON `assessments` (`classId`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `student_scores` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `assessmentId` INTEGER NOT NULL, `studentId` INTEGER NOT NULL, `aspect1Score` INTEGER NOT NULL, `aspect2Score` INTEGER NOT NULL, `aspect3Score` INTEGER NOT NULL, `aspect4Score` INTEGER NOT NULL, `aspect5Score` INTEGER NOT NULL, `aspect6Score` INTEGER NOT NULL, `aspect7Score` INTEGER NOT NULL, `bonusScore` INTEGER NOT NULL, `finalScore` REAL NOT NULL, `notes` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`assessmentId`) REFERENCES `assessments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`studentId`) REFERENCES `students`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_student_scores_assessmentId_studentId` ON `student_scores` (`assessmentId`, `studentId`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_student_scores_studentId` ON `student_scores` (`studentId`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_student_scores_assessmentId` ON `student_scores` (`assessmentId`)")

        // Insert v2 user data INCLUDING a duplicate (groupId=1, studentId=1) row!
        rawDb.execSQL("INSERT INTO classes VALUES (1, 'X RPL Lama', 'Algoritma', '2025/2026', 'Genap', 75, 1000)")
        rawDb.execSQL("INSERT INTO students VALUES (1, 1, '001', 'Budi Lama', 'L', 'Catatan')")
        rawDb.execSQL("INSERT INTO students VALUES (2, 1, '002', 'Siti Lama', 'P', '')")
        rawDb.execSQL("INSERT INTO student_groups VALUES (1, 1, 'Kelompok Lama', 'Ket')")
        rawDb.execSQL("INSERT INTO group_members VALUES (1, 1, 1)")
        rawDb.execSQL("INSERT INTO group_members VALUES (2, 1, 1)") // duplicate!
        rawDb.execSQL("INSERT INTO group_members VALUES (3, 1, 2)")
        rawDb.execSQL("INSERT INTO assessments VALUES (1, 1, 'UTS Lama', 'Logika', 'Ulangan', 0, 75, 1, 5, '1-5', 67.0, 90.0, 3, 'A1', 'A2', 'A3', 'A4', 'A5', 'A6', 'A7', 1000)")
        rawDb.execSQL("INSERT INTO student_scores VALUES (1, 1, 1, 4, 4, 5, 0, 0, 0, 0, 0, 84.3, 'Pertahankan', 1000)")
        rawDb.close()

        // Open with Room v3 and explicit MIGRATION_2_3 (NO fallbackToDestructiveMigration!)
        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*AppDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        val dao = migratedDb.appDao()
        assertEquals(1, dao.getAllClassesDirect().size)
        assertEquals("X RPL Lama", dao.getAllClassesDirect().first().name)
        assertEquals(2, dao.getAllStudentsDirect().size)
        assertEquals(1, dao.getAllGroupsDirect().size)
        assertEquals(2, dao.getAllGroupMembersDirect().size) // duplicate removed!
        assertEquals(1, dao.getAllAssessmentsDirect().size)
        assertEquals(84.3, dao.getAllScoresDirect().first().finalScore, 0.001)

        // Verify unique index now actively blocks duplicate inserts
        val insertDup = dao.insertGroupMember(GroupMember(groupId = 1, studentId = 1))
        assertEquals(-1L, insertDup)
        assertEquals(2, dao.getGroupMembersDirect(1).size)

        migratedDb.close()
        dbFile.delete()
        Unit
    }

    @Test
    fun `atomic group update prevents duplicates and preserves description and other data`() = runBlocking {
        val classId = seedSampleUserData()
        val dao = db.appDao()

        // Direct duplicate insert must be ignored by unique index
        val dupId = dao.insertGroupMember(GroupMember(groupId = 201, studentId = 101))
        assertEquals(-1L, dupId)
        assertEquals(2, dao.getGroupMembersDirect(201).size)

        // Update group 201 with duplicated student IDs + valid student IDs
        repository.updateGroupWithMembers(
            groupId = 201,
            classId = classId,
            groupName = "Tim Alpha Baru",
            studentIds = listOf(101, 101, 102)
        )

        val updatedGroup = dao.getGroupDirect(201)!!
        assertEquals("Tim Alpha Baru", updatedGroup.name)
        assertEquals("Deskripsi penting", updatedGroup.description) // preserved!
        assertEquals(2, dao.getGroupMembersDirect(201).size)

        // Group 202, students, and historical scores are untouched
        assertEquals(1, dao.getGroupMembersDirect(202).size)
        assertEquals(2, dao.getAllStudentsDirect().size)
        assertEquals(1, dao.getAllScoresDirect().size)
    }
}
