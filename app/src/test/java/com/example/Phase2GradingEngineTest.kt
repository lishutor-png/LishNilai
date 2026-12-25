package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.data.backup.BackupConstants
import com.example.data.backup.BackupJsonCodec
import com.example.data.backup.LishNilaiBackup
import com.example.data.backup.RestoreValidationResult
import com.example.data.local.AppDatabase
import com.example.data.model.*
import com.example.data.repository.GradeRepository
import com.example.domain.GradingEngine
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase2GradingEngineTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var repository: GradeRepository

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = GradeRepository(
            dao = db.appDao(),
            runInTransaction = { block -> db.withTransaction { block() } }
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `scale 1-5 and 0-100 conversion is exact and symmetric`() {
        assertEquals(80.0, GradingEngine.convertScore(4.0, GradingEngine.SCALE_1_5, GradingEngine.SCALE_0_100), 0.01)
        assertEquals(4.0, GradingEngine.convertScore(80.0, GradingEngine.SCALE_0_100, GradingEngine.SCALE_1_5), 0.01)
        assertEquals(100.0, GradingEngine.convertScore(5.0, GradingEngine.SCALE_1_5, GradingEngine.SCALE_0_100), 0.01)
        assertEquals(3.75, GradingEngine.convertKkm(75, GradingEngine.SCALE_0_100, GradingEngine.SCALE_1_5), 0.1)
        assertEquals("-", GradingEngine.formatScore(null, GradingEngine.SCALE_0_100))
    }

    @Test
    fun `weighted and unweighted averages exclude unscored indicators and support over 7 indicators`() {
        // 10 indicators (no fixed 5 or 7 cap)
        val inputs = listOf(
            GradingEngine.IndicatorInput(1, "I1", weight = 2.0, scoreValue = 4.0),
            GradingEngine.IndicatorInput(2, "I2", weight = 1.0, scoreValue = 2.0),
            GradingEngine.IndicatorInput(3, "I3", weight = 5.0, scoreValue = null), // unscored! must be excluded
            GradingEngine.IndicatorInput(4, "I4", weight = 1.0, scoreValue = 5.0),
            GradingEngine.IndicatorInput(5, "I5", weight = 1.0, scoreValue = 3.0),
            GradingEngine.IndicatorInput(6, "I6", weight = 1.0, scoreValue = 4.0),
            GradingEngine.IndicatorInput(7, "I7", weight = 1.0, scoreValue = 4.0),
            GradingEngine.IndicatorInput(8, "I8", weight = 1.0, scoreValue = 4.0),
            GradingEngine.IndicatorInput(9, "I9", weight = 1.0, scoreValue = 4.0),
            GradingEngine.IndicatorInput(10, "I10", weight = 1.0, scoreValue = 4.0)
        )

        val avgResult = GradingEngine.calculateFromIndicators(
            inputs = inputs,
            inputMethod = GradingEngine.INPUT_SCALE_1_5,
            calculationMethod = GradingEngine.CALC_AVERAGE,
            resultScale = GradingEngine.SCALE_1_5,
            maxFinalScore = 5.0
        )
        // Scored values: 4,2,5,3,4,4,4,4,4 -> sum=34 / 9 = 3.777... -> 3.8
        assertEquals(9, avgResult.scoredIndicatorCount)
        assertEquals(3.8, avgResult.finalScore!!, 0.01)

        // Weighted test with explicit easy math: (5*3 + 3*1) / (3+1) = 18/4 = 4.5 -> 90.0 on 0-100 scale
        val weightedInputs = listOf(
            GradingEngine.IndicatorInput(1, "Konsep", weight = 3.0, scoreValue = 5.0),
            GradingEngine.IndicatorInput(2, "Kerapian", weight = 1.0, scoreValue = 3.0),
            GradingEngine.IndicatorInput(3, "Kosong", weight = 10.0, scoreValue = null) // excluded!
        )
        val weighted100 = GradingEngine.calculateFromIndicators(
            inputs = weightedInputs,
            inputMethod = GradingEngine.INPUT_SCALE_1_5,
            calculationMethod = GradingEngine.CALC_WEIGHTED_AVERAGE,
            resultScale = GradingEngine.SCALE_0_100,
            maxFinalScore = 100.0
        )
        assertEquals(2, weighted100.scoredIndicatorCount)
        assertEquals(4.0, weighted100.totalActiveWeightUsed, 0.001)
        assertEquals(90.0, weighted100.rawBaseScore!!, 0.01)
        assertEquals(90.0, weighted100.finalScore!!, 0.01)
    }

    @Test
    fun `positive and negative bonus align units and respect max final score cap`() {
        val baseInputs = listOf(
            GradingEngine.IndicatorInput(1, "A", weight = 1.0, scoreValue = 4.0) // 4.0/5 = 80.0/100
        )
        // +0.5 on 1-5 bonus scale = +10.0 on 0-100 result scale -> 90.0
        val pos = GradingEngine.calculateFromIndicators(
            inputs = baseInputs,
            inputMethod = GradingEngine.INPUT_SCALE_1_5,
            calculationMethod = GradingEngine.CALC_AVERAGE,
            resultScale = GradingEngine.SCALE_0_100,
            bonusValue = 0.5,
            bonusScale = GradingEngine.SCALE_1_5,
            maxFinalScore = 100.0
        )
        assertEquals(80.0, pos.rawBaseScore!!, 0.01)
        assertEquals(10.0, pos.effectiveBonus, 0.01)
        assertEquals(90.0, pos.finalScore!!, 0.01)

        // Negative bonus: -5.0 on 0-100 -> 75.0
        val neg = GradingEngine.calculateFromIndicators(
            inputs = baseInputs,
            inputMethod = GradingEngine.INPUT_SCALE_1_5,
            calculationMethod = GradingEngine.CALC_AVERAGE,
            resultScale = GradingEngine.SCALE_0_100,
            bonusValue = -5.0,
            bonusScale = GradingEngine.SCALE_0_100,
            maxFinalScore = 100.0
        )
        assertEquals(80.0, neg.rawBaseScore!!, 0.01)
        assertEquals(-5.0, neg.effectiveBonus, 0.01)
        assertEquals(75.0, neg.finalScore!!, 0.01)

        // Max cap: 80 + 30 capped at 95.0
        val capped = GradingEngine.calculateFromIndicators(
            inputs = baseInputs,
            inputMethod = GradingEngine.INPUT_SCALE_1_5,
            calculationMethod = GradingEngine.CALC_AVERAGE,
            resultScale = GradingEngine.SCALE_0_100,
            bonusValue = 30.0,
            bonusScale = GradingEngine.SCALE_0_100,
            maxFinalScore = 95.0
        )
        assertEquals(80.0, capped.rawBaseScore!!, 0.01)
        assertEquals(95.0, capped.finalScore!!, 0.01)
    }

    @Test
    fun `full class aggregation never treats unscored as zero and excludes them from remedial`() = runBlocking {
        val classId = repository.addClass(SchoolClass(name = "XI RPL 1", defaultKkm = 75))
        val s1 = repository.addStudent(Student(classId = classId, nis = "01", name = "Andi"))
        val s2 = repository.addStudent(Student(classId = classId, nis = "02", name = "Budi"))
        val s3 = repository.addStudent(Student(classId = classId, nis = "03", name = "Citra")) // unscored!

        val a1Id = repository.saveAssessmentWithIndicators(
            Assessment(classId = classId, title = "UH 1", kkm = 75, inputMethod = GradingEngine.INPUT_SCALE_1_5, resultScale = GradingEngine.SCALE_0_100),
            listOf(AssessmentIndicator(assessmentId = 0, name = "Konsep", weight = 1.0)),
            isNew = true
        )
        val a2Id = repository.saveAssessmentWithIndicators(
            Assessment(classId = classId, title = "UH 2", kkm = 75, inputMethod = GradingEngine.INPUT_SCALE_1_5, resultScale = GradingEngine.SCALE_0_100),
            listOf(AssessmentIndicator(assessmentId = 0, name = "Praktik", weight = 1.0)),
            isNew = true
        )

        val a1 = repository.getAssessmentDirect(a1Id)!!
        val a2 = repository.getAssessmentDirect(a2Id)!!
        val i1 = repository.getIndicatorsByAssessmentDirect(a1Id)
        val i2 = repository.getIndicatorsByAssessmentDirect(a2Id)

        // Andi: UH1 = 4 (80), UH2 = 5 (100) -> avg 90.0
        repository.saveStudentDynamicScore(a1, s1, i1, mapOf(i1[0].id to 4.0), bonusValue = 0.0)
        repository.saveStudentDynamicScore(a2, s1, i2, mapOf(i2[0].id to 5.0), bonusValue = 0.0)

        // Budi: UH1 = 3 (60 < KKM), UH2 = unscored -> avg 60.0 (not 30.0!)
        repository.saveStudentDynamicScore(a1, s2, i1, mapOf(i1[0].id to 3.0), bonusValue = 0.0)

        // Citra: unscored everywhere -> avg null (not 0.0!)

        val students = repository.getStudentsByClassDirect(classId)
        val assessments = repository.getAssessmentsByClassDirect(classId)
        val scoresMap = repository.getAllScoresMapForClass(classId)

        val agg = GradingEngine.aggregateClass(students, assessments, scoresMap, GradingEngine.SCALE_0_100, 75)
        assertEquals(2, agg.scoredStudentCount)
        assertEquals(1, agg.unscoredStudentCount)
        assertEquals(75.0, agg.classAverage!!, 0.01) // (90 + 60)/2
        assertEquals(90.0, agg.highestScore!!, 0.01)
        assertEquals(60.0, agg.lowestScore!!, 0.01)
        assertEquals(50, agg.passRatePercent) // 1 of 2 scored students passed
        assertNull(agg.studentAggregations.first { it.student.id == s3 }.averageScore)
        assertEquals(60.0, agg.studentAggregations.first { it.student.id == s2 }.averageScore!!, 0.01)

        // Remedial MUST only contain Budi (score 60.0), NOT Citra (unscored)
        val remedial = repository.getRemedialStudents(classId, null)
        assertEquals(1, remedial.size)
        assertEquals(s2, remedial[0].studentId)
        assertEquals(60.0, remedial[0].score, 0.01)
        assertEquals(3, repository.getUnscoredCount(classId, null)) // s2@a2, s3@a1, s3@a2
    }

    @Test
    fun `combined mode group persistence and non-destructive apply options work safely`() = runBlocking {
        val classId = repository.addClass(SchoolClass(name = "XII DKV", defaultKkm = 75))
        val s1 = repository.addStudent(Student(classId = classId, nis = "1", name = "Dina"))
        val s2 = repository.addStudent(Student(classId = classId, nis = "2", name = "Eko"))
        val groupId = repository.createGroupWithMembers(classId, "Tim 1", listOf(s1, s2))

        val aId = repository.saveAssessmentWithIndicators(
            Assessment(
                classId = classId,
                title = "Proyek Gabungan",
                scoringMode = GradingEngine.MODE_COMBINED,
                individualWeight = 60.0,
                groupWeight = 40.0,
                inputMethod = GradingEngine.INPUT_SCALE_1_5,
                resultScale = GradingEngine.SCALE_0_100
            ),
            listOf(AssessmentIndicator(assessmentId = 0, name = "Kualitas", weight = 1.0)),
            isNew = true
        )
        val assessment = repository.getAssessmentDirect(aId)!!
        val inds = repository.getIndicatorsByAssessmentDirect(aId)

        // Dina already has individual score = 100.0 (5/5) and personal note
        repository.saveStudentDynamicScore(assessment, s1, inds, mapOf(inds[0].id to 5.0), bonusValue = 0.0, notes = "Catatan individu Dina")

        // Group score = 4/5 (80.0) - 5.0 bonus = 75.0
        repository.saveGroupDynamicScore(
            assessment = assessment,
            groupId = groupId,
            indicators = inds,
            indicatorScores = mapOf(inds[0].id to 4.0),
            groupBonusValue = -5.0,
            groupNotes = "Catatan grup",
            applyToMembers = true,
            overwriteExistingIndividualScores = false,
            overwriteExistingNotes = false
        )

        // Saved GroupScore must reload accurately
        val savedGroup = repository.getGroupScoreDirect(aId, groupId)
        assertNotNull(savedGroup)
        assertEquals(80.0, savedGroup!!.rawBaseScore, 0.01)
        assertEquals(-5.0, savedGroup.bonusValue, 0.01)
        assertEquals(75.0, savedGroup.finalScore, 0.01)
        val parsed = GradeRepository.parseIndicatorScoresJson(savedGroup.indicatorScoresJson)
        assertEquals(4.0, parsed[inds[0].id]!!, 0.01)

        // Dina: 60% * 100 + 40% * 75 = 60 + 30 = 90.0, personal note preserved!
        val dinaScore = db.appDao().getScoreByAssessmentAndStudent(aId, s1)!!
        assertEquals(100.0, dinaScore.individualScore!!, 0.01)
        assertEquals(75.0, dinaScore.groupScore!!, 0.01)
        assertEquals(90.0, dinaScore.finalScore, 0.01)
        assertEquals("Catatan individu Dina", dinaScore.notes)

        // Eko: no individual score yet -> finalScore = groupScore (75.0), NOT weighted with 0!
        val ekoScore = db.appDao().getScoreByAssessmentAndStudent(aId, s2)!!
        assertNull(ekoScore.individualScore)
        assertEquals(75.0, ekoScore.groupScore!!, 0.01)
        assertEquals(75.0, ekoScore.finalScore, 0.01)
    }

    @Test
    fun `editing assessment indicators does not mutate historical scores and soft-deactivates referenced indicators`() = runBlocking {
        val classId = repository.addClass(SchoolClass(name = "X IPA 1", defaultKkm = 75))
        val s1 = repository.addStudent(Student(classId = classId, nis = "1", name = "Fajar"))

        val aId = repository.saveAssessmentWithIndicators(
            Assessment(
                classId = classId,
                title = "Tugas 1",
                calculationMethod = GradingEngine.CALC_WEIGHTED_AVERAGE,
                inputMethod = GradingEngine.INPUT_SCALE_1_5,
                resultScale = GradingEngine.SCALE_0_100
            ),
            listOf(
                AssessmentIndicator(assessmentId = 0, name = "Aspek A", weight = 1.0),
                AssessmentIndicator(assessmentId = 0, name = "Aspek B", weight = 1.0)
            ),
            isNew = true
        )
        val assessment = repository.getAssessmentDirect(aId)!!
        val inds = repository.getIndicatorsByAssessmentDirect(aId)

        // Save score: Aspek A=5, Aspek B=3 -> 80.0
        repository.saveStudentDynamicScore(assessment, s1, inds, mapOf(inds[0].id to 5.0, inds[1].id to 3.0), bonusValue = 0.0)
        val originalScore = db.appDao().getScoreByAssessmentAndStudent(aId, s1)!!
        assertEquals(80.0, originalScore.finalScore, 0.01)

        // Edit assessment: change weight of Aspek A to 10.0 and remove Aspek B
        repository.saveAssessmentWithIndicators(
            assessment,
            listOf(inds[0].copy(weight = 10.0)),
            isNew = false
        )

        // Historical score MUST remain untouched at 80.0!
        val afterEditScore = db.appDao().getScoreByAssessmentAndStudent(aId, s1)!!
        assertEquals(80.0, afterEditScore.finalScore, 0.01)

        // Aspek B must still exist as soft-deactivated (isActive = false) because historical score references it
        val allIndicators = repository.getIndicatorsByAssessmentDirect(aId)
        assertEquals(2, allIndicators.size)
        val removed = allIndicators.first { it.id == inds[1].id }
        assertFalse(removed.isActive)
    }

    @Test
    fun `migration 3 to 4 preserves v3 scores, marks them historical, and seeds indicators`() = runBlocking {
        val dbFile = File(context.cacheDir, "test_v3_to_v4.db")
        if (dbFile.exists()) dbFile.delete()

        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.version = 3
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `classes` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `subject` TEXT NOT NULL, `academicYear` TEXT NOT NULL, `semester` TEXT NOT NULL, `defaultKkm` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `students` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `classId` INTEGER NOT NULL, `nis` TEXT NOT NULL, `name` TEXT NOT NULL, `gender` TEXT NOT NULL, `notes` TEXT NOT NULL, FOREIGN KEY(`classId`) REFERENCES `classes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_students_classId` ON `students` (`classId`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `student_groups` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `classId` INTEGER NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, FOREIGN KEY(`classId`) REFERENCES `classes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_student_groups_classId` ON `student_groups` (`classId`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `group_members` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `groupId` INTEGER NOT NULL, `studentId` INTEGER NOT NULL, FOREIGN KEY(`groupId`) REFERENCES `student_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`studentId`) REFERENCES `students`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_group_members_groupId` ON `group_members` (`groupId`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_group_members_studentId` ON `group_members` (`studentId`)")
        rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_group_members_groupId_studentId` ON `group_members` (`groupId`, `studentId`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `assessments` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `classId` INTEGER NOT NULL, `title` TEXT NOT NULL, `topic` TEXT NOT NULL, `category` TEXT NOT NULL, `isGroupAssessment` INTEGER NOT NULL, `kkm` INTEGER NOT NULL, `minScore` INTEGER NOT NULL, `maxScore` INTEGER NOT NULL, `weightType` TEXT NOT NULL, `targetMinScore` REAL NOT NULL, `targetMaxScore` REAL NOT NULL, `aspectCount` INTEGER NOT NULL, `aspect1Name` TEXT NOT NULL, `aspect2Name` TEXT NOT NULL, `aspect3Name` TEXT NOT NULL, `aspect4Name` TEXT NOT NULL, `aspect5Name` TEXT NOT NULL, `aspect6Name` TEXT NOT NULL, `aspect7Name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, FOREIGN KEY(`classId`) REFERENCES `classes`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_assessments_classId` ON `assessments` (`classId`)")
        rawDb.execSQL("CREATE TABLE IF NOT EXISTS `student_scores` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `assessmentId` INTEGER NOT NULL, `studentId` INTEGER NOT NULL, `aspect1Score` INTEGER NOT NULL, `aspect2Score` INTEGER NOT NULL, `aspect3Score` INTEGER NOT NULL, `aspect4Score` INTEGER NOT NULL, `aspect5Score` INTEGER NOT NULL, `aspect6Score` INTEGER NOT NULL, `aspect7Score` INTEGER NOT NULL, `bonusScore` INTEGER NOT NULL, `finalScore` REAL NOT NULL, `notes` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, FOREIGN KEY(`assessmentId`) REFERENCES `assessments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, FOREIGN KEY(`studentId`) REFERENCES `students`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)")
        rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_student_scores_assessmentId_studentId` ON `student_scores` (`assessmentId`, `studentId`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_student_scores_studentId` ON `student_scores` (`studentId`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_student_scores_assessmentId` ON `student_scores` (`assessmentId`)")

        rawDb.execSQL("INSERT INTO classes VALUES (1, 'X TJKT', 'Jaringan', '2025/2026', 'Ganjil', 75, 1000)")
        rawDb.execSQL("INSERT INTO students VALUES (1, 1, '101', 'Gita', 'P', '')")
        rawDb.execSQL("INSERT INTO assessments VALUES (1, 1, 'Proyek V3', 'Topologi', 'Proyek', 1, 75, 1, 5, '1-5', 67.0, 90.0, 3, 'Desain', 'Kerjasama', 'Presentasi', 'A4', 'A5', 'A6', 'A7', 1000)")
        rawDb.execSQL("INSERT INTO student_scores VALUES (1, 1, 1, 4, 5, 4, 0, 0, 0, 0, 5, 88.5, 'Bagus', 1000)")
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.absolutePath)
            .addMigrations(*AppDatabase.ALL_MIGRATIONS)
            .allowMainThreadQueries()
            .build()

        val dao = migratedDb.appDao()
        val migratedAssessment = dao.getAssessmentDirect(1)!!
        assertEquals(GradingEngine.INPUT_LEGACY_RANGE, migratedAssessment.inputMethod)
        assertEquals(GradingEngine.MODE_GROUP_ONLY, migratedAssessment.scoringMode)
        assertTrue(migratedAssessment.indicatorsConfigured)

        val migratedIndicators = dao.getIndicatorsByAssessmentDirect(1)
        assertEquals(3, migratedIndicators.size)
        assertEquals("Desain", migratedIndicators[0].name)

        val migratedScore = dao.getScoreByAssessmentAndStudent(1, 1)!!
        assertEquals(88.5, migratedScore.finalScore, 0.001)
        assertEquals(5.0, migratedScore.bonusValue, 0.001)
        assertEquals(83.5, migratedScore.rawBaseScore!!, 0.001)
        assertTrue(migratedScore.isLockedHistorical)

        migratedDb.close()
        dbFile.delete()
        Unit
    }

    @Test
    fun `backup codec supports both v1 and v2 formats safely`() {
        val v1Json = """
            {
              "appId": "${BackupConstants.APP_ID}",
              "format": "${BackupConstants.FORMAT_NAME}",
              "formatVersion": 1,
              "dbVersion": 3,
              "createdAt": 1000,
              "classes": [{"id":1,"name":"X A","subject":"MTK","academicYear":"2025/2026","semester":"Ganjil","defaultKkm":75,"createdAt":1000}],
              "students": [{"id":1,"classId":1,"nis":"01","name":"Rina","gender":"P","notes":""}],
              "groups": [],
              "groupMembers": [],
              "assessments": [{"id":1,"classId":1,"title":"UH 1","topic":"","category":"Ulangan","isGroupAssessment":false,"kkm":75,"minScore":1,"maxScore":5,"weightType":"1-5","targetMinScore":67.0,"targetMaxScore":90.0,"aspectCount":2,"aspect1Name":"A1","aspect2Name":"A2","aspect3Name":"A3","aspect4Name":"A4","aspect5Name":"A5","aspect6Name":"A6","aspect7Name":"A7","createdAt":1000}],
              "scores": [{"id":1,"assessmentId":1,"studentId":1,"aspect1Score":4,"aspect2Score":5,"aspect3Score":0,"aspect4Score":0,"aspect5Score":0,"aspect6Score":0,"aspect7Score":0,"bonusScore":2,"finalScore":86.3,"notes":"Lama","updatedAt":1000}]
            }
        """.trimIndent()

        val decodedV1 = BackupJsonCodec.decodeAndValidate(v1Json)
        assertTrue(decodedV1 is RestoreValidationResult.Valid)
        val backupV1 = (decodedV1 as RestoreValidationResult.Valid).backup
        assertEquals(GradingEngine.INPUT_LEGACY_RANGE, backupV1.assessments[0].inputMethod)
        assertTrue(backupV1.scores[0].isLockedHistorical)
        assertEquals(2.0, backupV1.scores[0].bonusValue, 0.001)

        // Round-trip v2 backup with indicators & groupScores
        val v2Backup = LishNilaiBackup(
            appId = BackupConstants.APP_ID,
            format = BackupConstants.FORMAT_NAME,
            formatVersion = BackupConstants.FORMAT_VERSION,
            dbVersion = AppDatabase.DATABASE_VERSION,
            createdAt = 2000L,
            createdAtIso = BackupConstants.formatIsoTimestamp(2000L),
            classes = backupV1.classes,
            students = backupV1.students,
            groups = listOf(StudentGroup(id = 10, classId = 1, name = "Tim 1")),
            groupMembers = listOf(GroupMember(id = 20, groupId = 10, studentId = 1)),
            assessments = backupV1.assessments,
            scores = backupV1.scores,
            indicators = listOf(AssessmentIndicator(id = 30, assessmentId = 1, name = "Kualitas", weight = 2.0)),
            indicatorScores = listOf(StudentIndicatorScore(id = 40, scoreId = 1, assessmentId = 1, studentId = 1, indicatorId = 30, scoreValue = 4.0, indicatorNameSnapshot = "Kualitas", indicatorWeightSnapshot = 2.0)),
            groupScores = listOf(GroupScore(id = 50, assessmentId = 1, groupId = 10, rawBaseScore = 80.0, bonusValue = 5.0, finalScore = 85.0, notes = "Mantap", indicatorScoresJson = "{\"30\":4.0}", updatedAt = 2000L))
        )
        val encodedV2 = BackupJsonCodec.encode(v2Backup)
        val decodedV2 = BackupJsonCodec.decodeAndValidate(encodedV2)
        assertTrue(decodedV2 is RestoreValidationResult.Valid)
        val validV2 = decodedV2 as RestoreValidationResult.Valid
        assertEquals(1, validV2.backup.indicators.size)
        assertEquals(1, validV2.backup.indicatorScores.size)
        assertEquals(1, validV2.backup.groupScores.size)
        assertEquals(85.0, validV2.backup.groupScores[0].finalScore, 0.001)
    }
}
