package com.example.data.model

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "classes")
data class SchoolClass(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val subject: String = "Umum",
    val academicYear: String = "2025/2026",
    val semester: String = "Ganjil",
    val defaultKkm: Int = 75,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "students",
    foreignKeys = [
        ForeignKey(
            entity = SchoolClass::class,
            parentColumns = ["id"],
            childColumns = ["classId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["classId"])]
)
data class Student(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val classId: Long,
    val nis: String = "",
    val name: String,
    val gender: String = "L", // L or P
    val notes: String = ""
)

@Entity(
    tableName = "student_groups",
    foreignKeys = [
        ForeignKey(
            entity = SchoolClass::class,
            parentColumns = ["id"],
            childColumns = ["classId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["classId"])]
)
data class StudentGroup(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val classId: Long,
    val name: String,
    val description: String = ""
)

@Entity(
    tableName = "group_members",
    foreignKeys = [
        ForeignKey(
            entity = StudentGroup::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Student::class,
            parentColumns = ["id"],
            childColumns = ["studentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["groupId"]),
        Index(value = ["studentId"]),
        Index(value = ["groupId", "studentId"], unique = true)
    ]
)
data class GroupMember(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val groupId: Long,
    val studentId: Long
)

@Entity(
    tableName = "assessments",
    foreignKeys = [
        ForeignKey(
            entity = SchoolClass::class,
            parentColumns = ["id"],
            childColumns = ["classId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index(value = ["classId"])]
)
data class Assessment(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val classId: Long,
    val title: String, // e.g. "Ulangan Harian 1"
    val topic: String = "", // Materi, e.g. "Aljabar & Fungsi"
    val category: String = "Tugas", // Tugas, Ulangan, Proyek, Praktik
    val isGroupAssessment: Boolean = false,
    val kkm: Int = 75,
    val minScore: Int = 1,
    val maxScore: Int = 5, // or 10
    val weightType: String = "1-5", // "1-5" or "1-10"
    val targetMinScore: Double = 67.0, // Skor konversi terendah (legacy mode)
    val targetMaxScore: Double = 90.0, // Skor konversi tertinggi (legacy mode)
    val aspectCount: Int = 3, // Legacy 1-7 count (unlimited indicators stored in assessment_indicators)
    val aspect1Name: String = "Pemahaman Konsep",
    val aspect2Name: String = "Keterampilan / Kerapian",
    val aspect3Name: String = "Ketepatan Waktu",
    val aspect4Name: String = "Kerjasama Tim",
    val aspect5Name: String = "Presentasi & Komunikasi",
    val aspect6Name: String = "Kreativitas / Inovasi",
    val aspect7Name: String = "Kemandirian",
    val createdAt: Long = System.currentTimeMillis(),
    // V4 Grading Engine additive columns
    @ColumnInfo(defaultValue = "LEGACY_RANGE") val inputMethod: String = "SCALE_1_5",
    @ColumnInfo(defaultValue = "AVERAGE") val calculationMethod: String = "AVERAGE",
    @ColumnInfo(defaultValue = "SCALE_0_100") val resultScale: String = "SCALE_0_100",
    @ColumnInfo(defaultValue = "INDIVIDUAL_ONLY") val scoringMode: String = "INDIVIDUAL_ONLY",
    @ColumnInfo(defaultValue = "50.0") val individualWeight: Double = 50.0,
    @ColumnInfo(defaultValue = "50.0") val groupWeight: Double = 50.0,
    @ColumnInfo(defaultValue = "100.0") val maxFinalScore: Double = 100.0,
    @ColumnInfo(defaultValue = "SCALE_0_100") val bonusScale: String = "SCALE_0_100",
    @ColumnInfo(defaultValue = "0") val indicatorsConfigured: Boolean = false
)

@Entity(
    tableName = "student_scores",
    foreignKeys = [
        ForeignKey(
            entity = Assessment::class,
            parentColumns = ["id"],
            childColumns = ["assessmentId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Student::class,
            parentColumns = ["id"],
            childColumns = ["studentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["assessmentId", "studentId"], unique = true),
        Index(value = ["studentId"]),
        Index(value = ["assessmentId"])
    ]
)
data class StudentScore(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val assessmentId: Long,
    val studentId: Long,
    val aspect1Score: Int = 0,
    val aspect2Score: Int = 0,
    val aspect3Score: Int = 0,
    val aspect4Score: Int = 0,
    val aspect5Score: Int = 0,
    val aspect6Score: Int = 0,
    val aspect7Score: Int = 0,
    val bonusScore: Int = 0, // Legacy int bonus field preserved for compatibility
    val finalScore: Double = 0.0,
    val notes: String = "",
    val updatedAt: Long = System.currentTimeMillis(),
    // V4 Grading Engine additive columns (historical protection)
    val rawBaseScore: Double? = null,
    @ColumnInfo(defaultValue = "0.0") val bonusValue: Double = 0.0,
    val individualScore: Double? = null,
    val groupScore: Double? = null,
    @ColumnInfo(defaultValue = "SCALE_0_100") val resultScaleSnapshot: String = "SCALE_0_100",
    @ColumnInfo(defaultValue = "") val configSnapshotJson: String = "",
    @ColumnInfo(defaultValue = "0") val isLockedHistorical: Boolean = false
)

/**
 * Unlimited dynamic assessment indicators (replaces fixed 1-7 aspect cap).
 */
@Entity(
    tableName = "assessment_indicators",
    foreignKeys = [
        ForeignKey(
            entity = Assessment::class,
            parentColumns = ["id"],
            childColumns = ["assessmentId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["assessmentId"]),
        Index(value = ["assessmentId", "sortOrder"])
    ]
)
data class AssessmentIndicator(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val assessmentId: Long,
    val name: String,
    @ColumnInfo(defaultValue = "1.0") val weight: Double = 1.0,
    @ColumnInfo(defaultValue = "0") val sortOrder: Int = 0,
    @ColumnInfo(defaultValue = "1") val isActive: Boolean = true
)

/**
 * Per-student score for each dynamic indicator. Nullable scoreValue = belum dinilai (never 0).
 */
@Entity(
    tableName = "student_indicator_scores",
    foreignKeys = [
        ForeignKey(
            entity = StudentScore::class,
            parentColumns = ["id"],
            childColumns = ["scoreId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Assessment::class,
            parentColumns = ["id"],
            childColumns = ["assessmentId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = Student::class,
            parentColumns = ["id"],
            childColumns = ["studentId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = AssessmentIndicator::class,
            parentColumns = ["id"],
            childColumns = ["indicatorId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["studentId", "indicatorId"], unique = true),
        Index(value = ["scoreId"]),
        Index(value = ["assessmentId"]),
        Index(value = ["indicatorId"])
    ]
)
data class StudentIndicatorScore(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val scoreId: Long,
    val assessmentId: Long,
    val studentId: Long,
    val indicatorId: Long,
    val scoreValue: Double? = null,
    @ColumnInfo(defaultValue = "") val indicatorNameSnapshot: String = "",
    @ColumnInfo(defaultValue = "1.0") val indicatorWeightSnapshot: Double = 1.0
)

/**
 * Persisted group score so reopening GroupScoreDialog loads saved indicators, bonus, and notes.
 */
@Entity(
    tableName = "group_scores",
    foreignKeys = [
        ForeignKey(
            entity = Assessment::class,
            parentColumns = ["id"],
            childColumns = ["assessmentId"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = StudentGroup::class,
            parentColumns = ["id"],
            childColumns = ["groupId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["assessmentId", "groupId"], unique = true),
        Index(value = ["groupId"]),
        Index(value = ["assessmentId"])
    ]
)
data class GroupScore(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val assessmentId: Long,
    val groupId: Long,
    @ColumnInfo(defaultValue = "0.0") val rawBaseScore: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0") val bonusValue: Double = 0.0,
    @ColumnInfo(defaultValue = "0.0") val finalScore: Double = 0.0,
    @ColumnInfo(defaultValue = "") val notes: String = "",
    @ColumnInfo(defaultValue = "{}") val indicatorScoresJson: String = "{}",
    @ColumnInfo(defaultValue = "0") val updatedAt: Long = System.currentTimeMillis()
)

// Helper DTOs for UI
data class StudentWithScore(
    val student: Student,
    val score: StudentScore?,
    val groupName: String? = null
)

data class RemedialItem(
    val studentId: Long,
    val studentName: String,
    val nis: String,
    val className: String,
    val assessmentId: Long,
    val assessmentTitle: String,
    val topic: String,
    val score: Double,
    val kkm: Int,
    val resultScale: String = "SCALE_0_100"
)

data class StudentSemesterRecap(
    val student: Student,
    val assessmentScores: Map<Long, Double?>, // assessmentId -> score (null = belum dinilai)
    val averageScore: Double?,
    val belowKkmCount: Int
)
