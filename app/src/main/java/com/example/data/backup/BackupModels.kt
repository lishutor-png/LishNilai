package com.example.data.backup

import android.content.Context
import com.example.data.model.Assessment
import com.example.data.model.AssessmentIndicator
import com.example.data.model.GroupMember
import com.example.data.model.GroupScore
import com.example.data.model.SchoolClass
import com.example.data.model.Student
import com.example.data.model.StudentGroup
import com.example.data.model.StudentIndicatorScore
import com.example.data.model.StudentScore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object BackupConstants {
    const val APP_ID = "com.aistudio.lishnilai.app"
    const val FORMAT_NAME = "lishnilai_backup"
    const val FORMAT_VERSION = 2
    const val MIN_SUPPORTED_FORMAT_VERSION = 1
    const val MAX_BACKUP_FILE_SIZE_BYTES = 20 * 1024 * 1024 // 20 MB

    private const val PREFS_NAME = "lishnilai_prefs"
    private const val KEY_LAST_BACKUP_AT = "last_backup_at"
    private const val KEY_LAST_BACKUP_SUMMARY = "last_backup_summary"

    fun formatTimestampId(millis: Long): String {
        val formatter = SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.forLanguageTag("id-ID"))
        return formatter.format(Date(millis))
    }

    fun formatIsoTimestamp(millis: Long): String {
        val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US)
        return formatter.format(Date(millis))
    }

    fun generateBackupFileName(millis: Long = System.currentTimeMillis()): String {
        val formatter = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US)
        return "LishNilai_Backup_${formatter.format(Date(millis))}.json"
    }

    fun saveLastBackupMetadata(context: Context, summary: BackupSummary) {
        val summaryText = "${summary.classCount} kelas, ${summary.studentCount} siswa, ${summary.groupCount} kelompok, ${summary.assessmentCount} penilaian, ${summary.scoreCount} skor"
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putLong(KEY_LAST_BACKUP_AT, summary.createdAt)
            .putString(KEY_LAST_BACKUP_SUMMARY, summaryText)
            .apply()
    }

    fun loadLastBackupMetadata(context: Context): LastBackupInfo? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val timestamp = prefs.getLong(KEY_LAST_BACKUP_AT, 0L)
        if (timestamp <= 0L) return null
        val summary = prefs.getString(KEY_LAST_BACKUP_SUMMARY, "") ?: ""
        return LastBackupInfo(timestampMillis = timestamp, summaryText = summary)
    }
}

data class LastBackupInfo(
    val timestampMillis: Long,
    val summaryText: String
)

data class LishNilaiBackup(
    val appId: String,
    val format: String,
    val formatVersion: Int,
    val dbVersion: Int,
    val createdAt: Long,
    val createdAtIso: String,
    val classes: List<SchoolClass>,
    val students: List<Student>,
    val groups: List<StudentGroup>,
    val groupMembers: List<GroupMember>,
    val assessments: List<Assessment>,
    val scores: List<StudentScore>,
    val indicators: List<AssessmentIndicator> = emptyList(),
    val indicatorScores: List<StudentIndicatorScore> = emptyList(),
    val groupScores: List<GroupScore> = emptyList()
) {
    fun toSummary(): BackupSummary = BackupSummary(
        classCount = classes.size,
        studentCount = students.size,
        groupCount = groups.size,
        groupMemberCount = groupMembers.size,
        assessmentCount = assessments.size,
        scoreCount = scores.size,
        indicatorCount = indicators.size,
        groupScoreCount = groupScores.size,
        createdAt = createdAt,
        createdAtIso = createdAtIso,
        dbVersion = dbVersion,
        formatVersion = formatVersion
    )
}

data class BackupSummary(
    val classCount: Int,
    val studentCount: Int,
    val groupCount: Int,
    val groupMemberCount: Int,
    val assessmentCount: Int,
    val scoreCount: Int,
    val indicatorCount: Int = 0,
    val groupScoreCount: Int = 0,
    val createdAt: Long,
    val createdAtIso: String,
    val dbVersion: Int,
    val formatVersion: Int
)

sealed class RestoreValidationResult {
    data class Valid(
        val backup: LishNilaiBackup,
        val summary: BackupSummary
    ) : RestoreValidationResult()

    data class Invalid(
        val reason: String
    ) : RestoreValidationResult()
}
