package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.room.withTransaction
import androidx.sqlite.db.SupportSQLiteDatabase
import com.example.data.model.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

@Database(
    entities = [
        SchoolClass::class,
        Student::class,
        StudentGroup::class,
        GroupMember::class,
        Assessment::class,
        StudentScore::class,
        AssessmentIndicator::class,
        StudentIndicatorScore::class,
        GroupScore::class
    ],
    version = AppDatabase.DATABASE_VERSION,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun appDao(): AppDao

    companion object {
        const val DATABASE_NAME = "lishnilai_database.db"
        const val DATABASE_VERSION = 4
        private const val PREFS_NAME = "lishnilai_prefs"
        private const val KEY_INITIAL_SEED_COMPLETED = "initial_seed_completed"

        /**
         * Explicit non-destructive migration from v2 to v3:
         * 1. Deduplicates any existing duplicate (groupId, studentId) rows (keeping the earliest id).
         * 2. Adds a unique index on (groupId, studentId) without dropping or recreating any table.
         * All classes, students, groups, assessments, and historical scores remain untouched.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    DELETE FROM group_members
                    WHERE id NOT IN (
                        SELECT MIN(id)
                        FROM group_members
                        GROUP BY groupId, studentId
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE UNIQUE INDEX IF NOT EXISTS `index_group_members_groupId_studentId`
                    ON `group_members` (`groupId`, `studentId`)
                    """.trimIndent()
                )
            }
        }

        /**
         * Explicit non-destructive migration from v3 to v4 (Phase 2 Grading Engine):
         * - Adds grading configuration columns on `assessments` with legacy-safe defaults.
         * - Adds historical snapshot & bonus/component columns on `student_scores` without altering finalScore.
         * - Creates `assessment_indicators`, `student_indicator_scores`, and `group_scores`.
         * - Copies existing assessment aspect names into `assessment_indicators` and marks existing scores protected.
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Additive columns on assessments
                db.execSQL("ALTER TABLE `assessments` ADD COLUMN `inputMethod` TEXT NOT NULL DEFAULT 'LEGACY_RANGE'")
                db.execSQL("ALTER TABLE `assessments` ADD COLUMN `calculationMethod` TEXT NOT NULL DEFAULT 'AVERAGE'")
                db.execSQL("ALTER TABLE `assessments` ADD COLUMN `resultScale` TEXT NOT NULL DEFAULT 'SCALE_0_100'")
                db.execSQL("ALTER TABLE `assessments` ADD COLUMN `scoringMode` TEXT NOT NULL DEFAULT 'INDIVIDUAL_ONLY'")
                db.execSQL("ALTER TABLE `assessments` ADD COLUMN `individualWeight` REAL NOT NULL DEFAULT 50.0")
                db.execSQL("ALTER TABLE `assessments` ADD COLUMN `groupWeight` REAL NOT NULL DEFAULT 50.0")
                db.execSQL("ALTER TABLE `assessments` ADD COLUMN `maxFinalScore` REAL NOT NULL DEFAULT 100.0")
                db.execSQL("ALTER TABLE `assessments` ADD COLUMN `bonusScale` TEXT NOT NULL DEFAULT 'SCALE_0_100'")
                db.execSQL("ALTER TABLE `assessments` ADD COLUMN `indicatorsConfigured` INTEGER NOT NULL DEFAULT 0")

                // Preserve existing group/individual semantics
                db.execSQL("UPDATE `assessments` SET `scoringMode` = 'GROUP_ONLY' WHERE `isGroupAssessment` = 1")

                // 2. Additive columns on student_scores (preserve existing finalScore & notes 100%)
                db.execSQL("ALTER TABLE `student_scores` ADD COLUMN `rawBaseScore` REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE `student_scores` ADD COLUMN `bonusValue` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `student_scores` ADD COLUMN `individualScore` REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE `student_scores` ADD COLUMN `groupScore` REAL DEFAULT NULL")
                db.execSQL("ALTER TABLE `student_scores` ADD COLUMN `resultScaleSnapshot` TEXT NOT NULL DEFAULT 'SCALE_0_100'")
                db.execSQL("ALTER TABLE `student_scores` ADD COLUMN `configSnapshotJson` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `student_scores` ADD COLUMN `isLockedHistorical` INTEGER NOT NULL DEFAULT 0")

                // Copy legacy bonusScore into bonusValue and mark existing rows historical
                db.execSQL(
                    """
                    UPDATE `student_scores`
                    SET `bonusValue` = CAST(`bonusScore` AS REAL),
                        `rawBaseScore` = (`finalScore` - CAST(`bonusScore` AS REAL)),
                        `isLockedHistorical` = 1
                    """.trimIndent()
                )

                // 3. New table: assessment_indicators (unlimited dynamic indicators)
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `assessment_indicators` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `assessmentId` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `weight` REAL NOT NULL DEFAULT 1.0,
                        `sortOrder` INTEGER NOT NULL DEFAULT 0,
                        `isActive` INTEGER NOT NULL DEFAULT 1,
                        FOREIGN KEY(`assessmentId`) REFERENCES `assessments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_assessment_indicators_assessmentId` ON `assessment_indicators` (`assessmentId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_assessment_indicators_assessmentId_sortOrder` ON `assessment_indicators` (`assessmentId`, `sortOrder`)")

                // 4. New table: student_indicator_scores
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `student_indicator_scores` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `scoreId` INTEGER NOT NULL,
                        `assessmentId` INTEGER NOT NULL,
                        `studentId` INTEGER NOT NULL,
                        `indicatorId` INTEGER NOT NULL,
                        `scoreValue` REAL,
                        `indicatorNameSnapshot` TEXT NOT NULL DEFAULT '',
                        `indicatorWeightSnapshot` REAL NOT NULL DEFAULT 1.0,
                        FOREIGN KEY(`scoreId`) REFERENCES `student_scores`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`assessmentId`) REFERENCES `assessments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`studentId`) REFERENCES `students`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`indicatorId`) REFERENCES `assessment_indicators`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_student_indicator_scores_studentId_indicatorId` ON `student_indicator_scores` (`studentId`, `indicatorId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_student_indicator_scores_scoreId` ON `student_indicator_scores` (`scoreId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_student_indicator_scores_assessmentId` ON `student_indicator_scores` (`assessmentId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_student_indicator_scores_indicatorId` ON `student_indicator_scores` (`indicatorId`)")

                // 5. New table: group_scores
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `group_scores` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `assessmentId` INTEGER NOT NULL,
                        `groupId` INTEGER NOT NULL,
                        `rawBaseScore` REAL NOT NULL DEFAULT 0.0,
                        `bonusValue` REAL NOT NULL DEFAULT 0.0,
                        `finalScore` REAL NOT NULL DEFAULT 0.0,
                        `notes` TEXT NOT NULL DEFAULT '',
                        `indicatorScoresJson` TEXT NOT NULL DEFAULT '{}',
                        `updatedAt` INTEGER NOT NULL DEFAULT 0,
                        FOREIGN KEY(`assessmentId`) REFERENCES `assessments`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`groupId`) REFERENCES `student_groups`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_group_scores_assessmentId_groupId` ON `group_scores` (`assessmentId`, `groupId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_group_scores_groupId` ON `group_scores` (`groupId`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_group_scores_assessmentId` ON `group_scores` (`assessmentId`)")

                // 6. Seed assessment_indicators rows from legacy aspect1..aspect7 columns (non-destructive)
                val cursor = db.query("SELECT id, aspectCount, aspect1Name, aspect2Name, aspect3Name, aspect4Name, aspect5Name, aspect6Name, aspect7Name FROM assessments")
                try {
                    while (cursor.moveToNext()) {
                        val aId = cursor.getLong(0)
                        val count = cursor.getInt(1).coerceIn(1, 7)
                        for (i in 0 until count) {
                            val name = cursor.getString(2 + i)?.takeIf { it.isNotBlank() } ?: "Aspek ${i + 1}"
                            db.execSQL(
                                "INSERT INTO `assessment_indicators` (`assessmentId`, `name`, `weight`, `sortOrder`, `isActive`) VALUES (?, ?, 1.0, ?, 1)",
                                arrayOf<Any>(aId, name, i)
                            )
                        }
                        db.execSQL("UPDATE `assessments` SET `indicatorsConfigured` = 1 WHERE `id` = ?", arrayOf<Any>(aId))
                    }
                } finally {
                    cursor.close()
                }
            }
        }

        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_2_3, MIGRATION_3_4)

        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun markInitialSeedCompleted(context: Context) {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_INITIAL_SEED_COMPLETED, true)
                .apply()
        }

        fun isInitialSeedCompleted(context: Context): Boolean {
            return context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getBoolean(KEY_INITIAL_SEED_COMPLETED, false)
        }

        fun getDatabase(context: Context, scope: CoroutineScope): AppDatabase {
            val appContext = context.applicationContext
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    appContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(*ALL_MIGRATIONS)
                    .addCallback(DatabaseCallback(appContext, scope))
                    .build()
                INSTANCE = instance
                instance
            }
        }

        private class DatabaseCallback(
            private val appContext: Context,
            private val scope: CoroutineScope
        ) : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                scope.launch(Dispatchers.IO) {
                    val database = INSTANCE ?: return@launch
                    if (isInitialSeedCompleted(appContext)) return@launch
                    database.withTransaction {
                        val dao = database.appDao()
                        if (dao.getClassCountDirect() == 0 && dao.getTotalStudentCountDirect() == 0) {
                            populateInitialData(dao)
                        }
                    }
                    markInitialSeedCompleted(appContext)
                }
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                // If an existing database already has user data, lock out future sample seeding.
                if (!isInitialSeedCompleted(appContext)) {
                    scope.launch(Dispatchers.IO) {
                        val database = INSTANCE ?: return@launch
                        val hasExistingData = database.appDao().getClassCountDirect() > 0 ||
                            database.appDao().getTotalStudentCountDirect() > 0
                        if (hasExistingData) {
                            markInitialSeedCompleted(appContext)
                        }
                    }
                }
            }
        }

        private suspend fun populateInitialData(dao: AppDao) {
            // Seed 1 default class with realistic student data
            val classId = dao.insertClass(
                SchoolClass(
                    name = "X RPL 1",
                    subject = "Pemrograman Web & Perangkat Bergerak",
                    academicYear = "2025/2026",
                    semester = "Ganjil",
                    defaultKkm = 75
                )
            )

            // Seed second class
            val classId2 = dao.insertClass(
                SchoolClass(
                    name = "XI TKJ 2",
                    subject = "Administrasi Sistem Jaringan",
                    academicYear = "2025/2026",
                    semester = "Ganjil",
                    defaultKkm = 75
                )
            )

            val studentNames = listOf(
                Pair("1021001", "Ahmad Fauzi"),
                Pair("1021002", "Budi Santoso"),
                Pair("1021003", "Clara Amanda"),
                Pair("1021004", "Dewi Sartika"),
                Pair("1021005", "Eko Prasetyo"),
                Pair("1021006", "Fajar Ramadhan"),
                Pair("1021007", "Gita Gutawa"),
                Pair("1021008", "Hendra Gunawan"),
                Pair("1021009", "Indah Permatasari"),
                Pair("1021010", "Joko Widodo")
            )

            val studentIds = mutableListOf<Long>()
            studentNames.forEachIndexed { index, pair ->
                val sId = dao.insertStudent(
                    Student(
                        classId = classId,
                        nis = pair.first,
                        name = pair.second,
                        gender = if (index in listOf(2, 3, 6, 8)) "P" else "L"
                    )
                )
                studentIds.add(sId)
            }

            // Seed sample groups for Class 1
            val g1 = dao.insertGroup(StudentGroup(classId = classId, name = "Kelompok 1 - Frontend Dev"))
            val g2 = dao.insertGroup(StudentGroup(classId = classId, name = "Kelompok 2 - UI/UX Design"))
            val g3 = dao.insertGroup(StudentGroup(classId = classId, name = "Kelompok 3 - Backend API"))

            if (studentIds.size >= 10) {
                dao.insertGroupMember(GroupMember(groupId = g1, studentId = studentIds[0]))
                dao.insertGroupMember(GroupMember(groupId = g1, studentId = studentIds[1]))
                dao.insertGroupMember(GroupMember(groupId = g1, studentId = studentIds[2]))

                dao.insertGroupMember(GroupMember(groupId = g2, studentId = studentIds[3]))
                dao.insertGroupMember(GroupMember(groupId = g2, studentId = studentIds[4]))
                dao.insertGroupMember(GroupMember(groupId = g2, studentId = studentIds[5]))

                dao.insertGroupMember(GroupMember(groupId = g3, studentId = studentIds[6]))
                dao.insertGroupMember(GroupMember(groupId = g3, studentId = studentIds[7]))
                dao.insertGroupMember(GroupMember(groupId = g3, studentId = studentIds[8]))
                dao.insertGroupMember(GroupMember(groupId = g3, studentId = studentIds[9]))
            }

            // Seed 2 Assessments
            val a1Id = dao.insertAssessment(
                Assessment(
                    classId = classId,
                    title = "Ulangan Harian 1",
                    topic = "Konsep Dasar HTML & CSS Layout",
                    category = "Ulangan",
                    isGroupAssessment = false,
                    kkm = 75,
                    minScore = 1,
                    maxScore = 5,
                    weightType = "1-5",
                    targetMinScore = 67.0,
                    targetMaxScore = 90.0,
                    aspectCount = 4,
                    aspect1Name = "Penguasaan Sintaks",
                    aspect2Name = "Ketepatan Tag Semantik",
                    aspect3Name = "Responsivitas Layout",
                    aspect4Name = "Kerapian Kode",
                    inputMethod = "SCALE_1_5",
                    calculationMethod = "AVERAGE",
                    resultScale = "SCALE_0_100",
                    scoringMode = "INDIVIDUAL_ONLY",
                    indicatorsConfigured = true
                )
            )

            dao.insertIndicators(
                listOf(
                    AssessmentIndicator(assessmentId = a1Id, name = "Penguasaan Sintaks", weight = 1.0, sortOrder = 0),
                    AssessmentIndicator(assessmentId = a1Id, name = "Ketepatan Tag Semantik", weight = 1.0, sortOrder = 1),
                    AssessmentIndicator(assessmentId = a1Id, name = "Responsivitas Layout", weight = 1.0, sortOrder = 2),
                    AssessmentIndicator(assessmentId = a1Id, name = "Kerapian Kode", weight = 1.0, sortOrder = 3)
                )
            )

            val a2Id = dao.insertAssessment(
                Assessment(
                    classId = classId,
                    title = "Projek Kelompok 1",
                    topic = "Pembuatan Landing Page Interaktif",
                    category = "Proyek",
                    isGroupAssessment = true,
                    kkm = 75,
                    minScore = 1,
                    maxScore = 5,
                    weightType = "1-5",
                    targetMinScore = 67.0,
                    targetMaxScore = 90.0,
                    aspectCount = 3,
                    aspect1Name = "Kesesuaian Desain & Fungsi",
                    aspect2Name = "Kerjasama & Pembagian Tugas",
                    aspect3Name = "Presentasi Hasil Karya",
                    inputMethod = "SCALE_1_5",
                    calculationMethod = "AVERAGE",
                    resultScale = "SCALE_0_100",
                    scoringMode = "GROUP_ONLY",
                    indicatorsConfigured = true
                )
            )

            dao.insertIndicators(
                listOf(
                    AssessmentIndicator(assessmentId = a2Id, name = "Kesesuaian Desain & Fungsi", weight = 1.0, sortOrder = 0),
                    AssessmentIndicator(assessmentId = a2Id, name = "Kerjasama & Pembagian Tugas", weight = 1.0, sortOrder = 1),
                    AssessmentIndicator(assessmentId = a2Id, name = "Presentasi Hasil Karya", weight = 1.0, sortOrder = 2)
                )
            )

            // Seed scores for a1 (Individual assessment)
            if (studentIds.size >= 6) {
                // High performer
                dao.insertOrUpdateScore(
                    StudentScore(
                        assessmentId = a1Id,
                        studentId = studentIds[0],
                        aspect1Score = 5, aspect2Score = 5, aspect3Score = 4, aspect4Score = 5,
                        finalScore = 95.0
                    )
                )
                // Below KKM student for realistic testing of KKM tab
                dao.insertOrUpdateScore(
                    StudentScore(
                        assessmentId = a1Id,
                        studentId = studentIds[1],
                        aspect1Score = 3, aspect2Score = 2, aspect3Score = 3, aspect4Score = 3,
                        finalScore = 55.0
                    )
                )
                dao.insertOrUpdateScore(
                    StudentScore(
                        assessmentId = a1Id,
                        studentId = studentIds[2],
                        aspect1Score = 4, aspect2Score = 4, aspect3Score = 5, aspect4Score = 4,
                        finalScore = 85.0
                    )
                )
                // Another below KKM
                dao.insertOrUpdateScore(
                    StudentScore(
                        assessmentId = a1Id,
                        studentId = studentIds[3],
                        aspect1Score = 2, aspect2Score = 3, aspect3Score = 3, aspect4Score = 2,
                        finalScore = 50.0
                    )
                )
            }
        }
    }
}
