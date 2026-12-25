package com.example.data.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.room.withTransaction
import com.example.data.local.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException

class BackupManager(
    private val database: AppDatabase
) {
    private val dao = database.appDao()

    /**
     * Reads a consistent snapshot of all user tables inside a single Room transaction.
     * Never inserts or mixes sample data into the snapshot.
     */
    suspend fun createBackupSnapshot(nowMillis: Long = System.currentTimeMillis()): LishNilaiBackup =
        withContext(Dispatchers.IO) {
            database.withTransaction {
                LishNilaiBackup(
                    appId = BackupConstants.APP_ID,
                    format = BackupConstants.FORMAT_NAME,
                    formatVersion = BackupConstants.FORMAT_VERSION,
                    dbVersion = AppDatabase.DATABASE_VERSION,
                    createdAt = nowMillis,
                    createdAtIso = BackupConstants.formatIsoTimestamp(nowMillis),
                    classes = dao.getAllClassesDirect(),
                    students = dao.getAllStudentsDirect(),
                    groups = dao.getAllGroupsDirect(),
                    groupMembers = dao.getAllGroupMembersDirect().distinctBy { Pair(it.groupId, it.studentId) },
                    assessments = dao.getAllAssessmentsDirect(),
                    scores = dao.getAllScoresDirect(),
                    indicators = dao.getAllIndicatorsDirect(),
                    indicatorScores = dao.getAllIndicatorScoresDirect(),
                    groupScores = dao.getAllGroupScoresDirect()
                )
            }
        }

    /**
     * Encodes the full database snapshot in memory first, then writes the complete payload
     * via SAF OutputStream. If writing fails, attempts to remove the incomplete document.
     */
    suspend fun writeBackupToUri(context: Context, uri: Uri): Result<BackupSummary> =
        withContext(Dispatchers.IO) {
            try {
                val backup = createBackupSnapshot()
                val jsonBytes = BackupJsonCodec.encode(backup).toByteArray(Charsets.UTF_8)

                val outputStream = context.contentResolver.openOutputStream(uri, "wt")
                    ?: return@withContext Result.failure(
                        IOException("Tidak dapat membuka lokasi penyimpanan yang dipilih.")
                    )

                try {
                    outputStream.use { stream ->
                        stream.write(jsonBytes)
                        stream.flush()
                    }
                } catch (writeError: Exception) {
                    runCatching {
                        DocumentsContract.deleteDocument(context.contentResolver, uri)
                    }
                    throw writeError
                }

                val summary = backup.toSummary()
                BackupConstants.saveLastBackupMetadata(context, summary)
                Result.success(summary)
            } catch (e: SecurityException) {
                Result.failure(IOException("Izin penyimpanan ditolak. Silakan pilih lokasi lain.", e))
            } catch (e: Exception) {
                Result.failure(IOException("Gagal membuat cadangan: ${e.message ?: "kesalahan tidak diketahui"}", e))
            }
        }

    /**
     * Reads and validates a backup file selected via SAF without modifying the active database.
     */
    suspend fun readAndValidateBackupFromUri(context: Context, uri: Uri): RestoreValidationResult =
        withContext(Dispatchers.IO) {
            try {
                val inputStream = context.contentResolver.openInputStream(uri)
                    ?: return@withContext RestoreValidationResult.Invalid(
                        "File cadangan tidak dapat dibuka."
                    )

                val rawBytes = inputStream.use { stream ->
                    val buffer = ByteArray(8 * 1024)
                    val out = ByteArrayOutputStream()
                    var totalRead = 0
                    while (true) {
                        val count = stream.read(buffer)
                        if (count == -1) break
                        totalRead += count
                        if (totalRead > BackupConstants.MAX_BACKUP_FILE_SIZE_BYTES) {
                            return@withContext RestoreValidationResult.Invalid(
                                "Ukuran file cadangan terlalu besar (maksimal 20 MB)."
                            )
                        }
                        out.write(buffer, 0, count)
                    }
                    out.toByteArray()
                }

                val rawJson = String(rawBytes, Charsets.UTF_8)
                BackupJsonCodec.decodeAndValidate(rawJson)
            } catch (e: SecurityException) {
                RestoreValidationResult.Invalid("Izin membaca file cadangan ditolak.")
            } catch (e: Exception) {
                RestoreValidationResult.Invalid("Gagal membaca file cadangan: ${e.message ?: "file tidak dapat dibaca"}")
            }
        }

    /**
     * Atomically replaces all database tables with a validated backup inside a single transaction.
     * On any validation or database error, Room rolls back so previous data stays intact.
     */
    suspend fun restoreFromValidatedBackup(
        context: Context?,
        backup: LishNilaiBackup
    ): Result<BackupSummary> = withContext(Dispatchers.IO) {
        val integrityError = BackupJsonCodec.validateIntegrity(backup)
        if (integrityError != null) {
            return@withContext Result.failure(IllegalArgumentException(integrityError))
        }

        val cleanMembers = backup.groupMembers.distinctBy { Pair(it.groupId, it.studentId) }

        try {
            database.withTransaction {
                // Delete child tables before parent tables (FK safe)
                dao.deleteAllIndicatorScores()
                dao.deleteAllGroupScores()
                dao.deleteAllScores()
                dao.deleteAllIndicators()
                dao.deleteAllGroupMembers()
                dao.deleteAllAssessments()
                dao.deleteAllGroups()
                dao.deleteAllStudents()
                dao.deleteAllClasses()

                // Insert parent tables before child tables (FK safe)
                if (backup.classes.isNotEmpty()) dao.insertClasses(backup.classes)
                if (backup.students.isNotEmpty()) dao.insertStudents(backup.students)
                if (backup.groups.isNotEmpty()) dao.insertGroups(backup.groups)
                if (cleanMembers.isNotEmpty()) dao.insertGroupMembers(cleanMembers)
                if (backup.assessments.isNotEmpty()) dao.insertAssessments(backup.assessments)
                if (backup.indicators.isNotEmpty()) dao.insertIndicators(backup.indicators)
                if (backup.scores.isNotEmpty()) dao.insertOrUpdateScores(backup.scores)
                if (backup.indicatorScores.isNotEmpty()) dao.insertOrUpdateIndicatorScores(backup.indicatorScores)
                if (backup.groupScores.isNotEmpty()) dao.insertOrUpdateGroupScores(backup.groupScores)

                // Verify inserted row counts match before committing
                check(dao.getAllClassesDirect().size == backup.classes.size) { "Jumlah kelas tidak sesuai saat pemulihan." }
                check(dao.getAllStudentsDirect().size == backup.students.size) { "Jumlah siswa tidak sesuai saat pemulihan." }
                check(dao.getAllGroupsDirect().size == backup.groups.size) { "Jumlah kelompok tidak sesuai saat pemulihan." }
                check(dao.getAllGroupMembersDirect().size == cleanMembers.size) { "Jumlah anggota kelompok tidak sesuai saat pemulihan." }
                check(dao.getAllAssessmentsDirect().size == backup.assessments.size) { "Jumlah penilaian tidak sesuai saat pemulihan." }
                check(dao.getAllIndicatorsDirect().size == backup.indicators.size) { "Jumlah indikator tidak sesuai saat pemulihan." }
                check(dao.getAllScoresDirect().size == backup.scores.size) { "Jumlah skor tidak sesuai saat pemulihan." }
                check(dao.getAllIndicatorScoresDirect().size == backup.indicatorScores.size) { "Jumlah skor indikator tidak sesuai saat pemulihan." }
                check(dao.getAllGroupScoresDirect().size == backup.groupScores.size) { "Jumlah skor kelompok tidak sesuai saat pemulihan." }
            }

            if (context != null) {
                AppDatabase.markInitialSeedCompleted(context)
            }

            Result.success(backup.copy(groupMembers = cleanMembers).toSummary())
        } catch (e: Exception) {
            Result.failure(
                IOException("Pemulihan dibatalkan dan data lama tetap aman: ${e.message ?: "kesalahan database"}", e)
            )
        }
    }
}
