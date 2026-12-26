package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.example.data.backup.BackupConstants
import com.example.data.backup.BackupManager
import com.example.data.backup.LastBackupInfo
import com.example.data.backup.LishNilaiBackup
import com.example.data.backup.RestoreValidationResult
import com.example.data.backup.BackupSummary
import com.example.data.local.AppDatabase
import com.example.data.model.*
import com.example.data.repository.GradeRepository
import com.example.domain.GradingEngine
import com.example.domain.StudentAndGroupHelper
import com.example.util.ColumnMapping
import com.example.util.CsvParserAndWriter
import com.example.util.ExportHelper
import com.example.util.ImportFileType
import com.example.util.ImportSessionState
import com.example.util.ImportSummaryResult
import com.example.util.RawSpreadsheetSheet
import com.example.util.RawSpreadsheetWorkbook
import com.example.util.SheetConflictAction
import com.example.util.SpreadsheetImportEngine
import com.example.util.XlsxTemplateWriter
import com.example.util.XlsxWorkbookReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class MainTab {
    DASHBOARD,
    PENILAIAN,
    REKAP,
    REMEDIAL,
    KELOLA
}

data class UiMessage(val id: Long = System.currentTimeMillis(), val text: String, val isError: Boolean = false)

class LishNilaiViewModel(application: Application) : AndroidViewModel(application) {

    private val database = AppDatabase.getDatabase(application, viewModelScope)
    private val repository = GradeRepository(
        dao = database.appDao(),
        runInTransaction = { block -> database.withTransaction { block() } }
    )
    private val backupManager = BackupManager(database)
    private val sharedPrefs = application.getSharedPreferences("lishnilai_prefs", Context.MODE_PRIVATE)

    // Backup & Restore State
    private val _lastBackupInfo = MutableStateFlow<LastBackupInfo?>(
        BackupConstants.loadLastBackupMetadata(application)
    )
    val lastBackupInfo: StateFlow<LastBackupInfo?> = _lastBackupInfo.asStateFlow()

    private val _isBackupBusy = MutableStateFlow(false)
    val isBackupBusy: StateFlow<Boolean> = _isBackupBusy.asStateFlow()

    private val _backupProgressLabel = MutableStateFlow<String?>(null)
    val backupProgressLabel: StateFlow<String?> = _backupProgressLabel.asStateFlow()

    private val _backupStatus = MutableStateFlow<UiMessage?>(null)
    val backupStatus: StateFlow<UiMessage?> = _backupStatus.asStateFlow()

    private val _pendingRestore = MutableStateFlow<Pair<LishNilaiBackup, BackupSummary>?>(null)
    val pendingRestore: StateFlow<Pair<LishNilaiBackup, BackupSummary>?> = _pendingRestore.asStateFlow()

    // Phase 3 Multi-Sheet Excel (.xlsx) & CSV Import State
    private val _importSession = MutableStateFlow<ImportSessionState?>(null)
    val importSession: StateFlow<ImportSessionState?> = _importSession.asStateFlow()

    private val _isImportBusy = MutableStateFlow(false)
    val isImportBusy: StateFlow<Boolean> = _isImportBusy.asStateFlow()

    private val _importSummary = MutableStateFlow<ImportSummaryResult?>(null)
    val importSummary: StateFlow<ImportSummaryResult?> = _importSummary.asStateFlow()

    // Cached snapshot used while user edits sheet mapping/conflict actions inside preview dialog
    private var cachedImportClasses: List<SchoolClass> = emptyList()
    private var cachedImportStudentsByClass: Map<Long, List<Student>> = emptyMap()

    // Display Scale: SCALE_0_100 or SCALE_1_5
    private val _displayScale = MutableStateFlow(
        sharedPrefs.getString("display_scale", GradingEngine.SCALE_0_100) ?: GradingEngine.SCALE_0_100
    )
    val displayScale: StateFlow<String> = _displayScale.asStateFlow()

    fun setDisplayScale(scale: String) {
        val valid = if (scale == GradingEngine.SCALE_1_5) GradingEngine.SCALE_1_5 else GradingEngine.SCALE_0_100
        _displayScale.value = valid
        sharedPrefs.edit().putString("display_scale", valid).apply()
    }

    fun toggleDisplayScale() {
        setDisplayScale(
            if (_displayScale.value == GradingEngine.SCALE_0_100) GradingEngine.SCALE_1_5 else GradingEngine.SCALE_0_100
        )
    }

    // Dark Mode: null = follow system, true = dark, false = light (default: light / putih)
    private val _isDarkMode = MutableStateFlow<Boolean?>(
        when {
            sharedPrefs.contains("theme_mode") -> when (sharedPrefs.getString("theme_mode", "light")) {
                "dark" -> true
                "system" -> null
                else -> false
            }
            sharedPrefs.contains("is_dark_mode") -> sharedPrefs.getBoolean("is_dark_mode", false)
            else -> false
        }
    )
    val isDarkMode: StateFlow<Boolean?> = _isDarkMode.asStateFlow()

    fun toggleDarkMode(currentSystemDark: Boolean) {
        val nextMode = when (_isDarkMode.value) {
            null -> !currentSystemDark
            true -> false
            false -> true
        }
        setDarkMode(nextMode)
    }

    fun setDarkMode(dark: Boolean?) {
        _isDarkMode.value = dark
        val modeValue = when (dark) {
            true -> "dark"
            false -> "light"
            null -> "system"
        }
        sharedPrefs.edit()
            .putString("theme_mode", modeValue)
            .apply()
    }

    // Authentication State
    private val _isAuthenticated = MutableStateFlow(false)
    val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    // Navigation State
    private val _currentTab = MutableStateFlow(MainTab.DASHBOARD)
    val currentTab: StateFlow<MainTab> = _currentTab.asStateFlow()

    // Selected Class & Assessment
    private val _selectedClassId = MutableStateFlow<Long?>(null)
    val selectedClassId: StateFlow<Long?> = _selectedClassId.asStateFlow()

    private val _selectedAssessmentId = MutableStateFlow<Long?>(null)
    val selectedAssessmentId: StateFlow<Long?> = _selectedAssessmentId.asStateFlow()

    // Transient UI Message / Toast
    private val _uiMessage = MutableStateFlow<UiMessage?>(null)
    val uiMessage: StateFlow<UiMessage?> = _uiMessage.asStateFlow()

    // Classes Flow
    val allClasses: StateFlow<List<SchoolClass>> = repository.allClasses
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Student counts per class (reactive)
    val studentCountsByClass: StateFlow<Map<Long, Int>> = repository.studentCountsByClass
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    // Lightweight Undo snapshot after confirmed student/group deletion
    private val _undoDeleteSnapshot = MutableStateFlow<StudentAndGroupHelper.UndoDeleteSnapshot?>(null)
    val undoDeleteSnapshot: StateFlow<StudentAndGroupHelper.UndoDeleteSnapshot?> = _undoDeleteSnapshot.asStateFlow()

    // Selected Class Entity
    val selectedClass: StateFlow<SchoolClass?> = _selectedClassId.flatMapLatest { id ->
        if (id != null) repository.getClassById(id) else flowOf(null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // Students in Selected Class
    val classStudents: StateFlow<List<Student>> = _selectedClassId.flatMapLatest { id ->
        if (id != null) repository.getStudentsByClass(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Groups in Selected Class
    val classGroups: StateFlow<List<StudentGroup>> = _selectedClassId.flatMapLatest { id ->
        if (id != null) repository.getGroupsByClass(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // All Group Members in Selected Class
    val classAllGroupMembers: StateFlow<List<GroupMember>> = _selectedClassId.flatMapLatest { id ->
        if (id != null) repository.getAllGroupMembersByClass(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Assessments in Selected Class
    val classAssessments: StateFlow<List<Assessment>> = _selectedClassId.flatMapLatest { id ->
        if (id != null) repository.getAssessmentsByClass(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ALL Scores in Selected Class (fixes single-assessment bug in Dashboard & Recap!)
    val classAllScores: StateFlow<List<StudentScore>> = _selectedClassId.flatMapLatest { id ->
        if (id != null) repository.getAllScoresByClass(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Selected Assessment Entity
    val selectedAssessment: StateFlow<Assessment?> = _selectedAssessmentId.flatMapLatest { id ->
        if (id != null) repository.getAssessmentById(id) else flowOf(null)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // Scores for Selected Assessment
    val currentScores: StateFlow<List<StudentScore>> = _selectedAssessmentId.flatMapLatest { id ->
        if (id != null) repository.getScoresByAssessment(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Dynamic Indicators for Selected Assessment
    val selectedAssessmentIndicators: StateFlow<List<AssessmentIndicator>> = _selectedAssessmentId.flatMapLatest { id ->
        if (id != null) repository.getIndicatorsByAssessment(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Dynamic Indicator Scores for Selected Assessment
    val currentIndicatorScores: StateFlow<List<StudentIndicatorScore>> = _selectedAssessmentId.flatMapLatest { id ->
        if (id != null) repository.getIndicatorScoresByAssessment(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Persisted Group Scores for Selected Assessment
    val currentGroupScores: StateFlow<List<GroupScore>> = _selectedAssessmentId.flatMapLatest { id ->
        if (id != null) repository.getGroupScoresByAssessment(id) else flowOf(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Remedial List for Below KKM tab (strictly scored students < KKM, never fake 0.0!)
    private val _remedialList = MutableStateFlow<List<RemedialItem>>(emptyList())
    val remedialList: StateFlow<List<RemedialItem>> = _remedialList.asStateFlow()

    // Count of unscored student-assessment pairs (shown separately from remedial)
    private val _unscoredCount = MutableStateFlow(0)
    val unscoredCount: StateFlow<Int> = _unscoredCount.asStateFlow()

    // Track whether remedial filter is "selected assessment" or "all class"
    private val _remedialFilterAssessmentId = MutableStateFlow<Long?>(null)
    val remedialFilterAssessmentId: StateFlow<Long?> = _remedialFilterAssessmentId.asStateFlow()

    // Generated Report File
    private val _generatedFile = MutableStateFlow<Pair<File, String>?>(null) // (File, mimeType)
    val generatedFile: StateFlow<Pair<File, String>?> = _generatedFile.asStateFlow()

    init {
        // Auto-select first class when list loads if none selected
        viewModelScope.launch {
            allClasses.collect { classes ->
                if (_selectedClassId.value == null && classes.isNotEmpty()) {
                    _selectedClassId.value = classes.first().id
                }
            }
        }

        // Auto-select first assessment when assessments list loads if none selected
        viewModelScope.launch {
            classAssessments.collect { assessments ->
                if (assessments.isNotEmpty()) {
                    if (_selectedAssessmentId.value == null || !assessments.any { it.id == _selectedAssessmentId.value }) {
                        _selectedAssessmentId.value = assessments.first().id
                    }
                } else {
                    _selectedAssessmentId.value = null
                }
            }
        }

        // Keep Remedial & unscored counts reactively updated from ALL class scores
        viewModelScope.launch {
            combine(_selectedClassId, _remedialFilterAssessmentId, classAllScores, classStudents, classAssessments) { classId, filterAssessmentId, _, _, _ ->
                Pair(classId, filterAssessmentId)
            }.collect { (classId, filterAssessmentId) ->
                if (classId != null) {
                    loadRemedialList(classId, filterAssessmentId)
                } else {
                    _remedialList.value = emptyList()
                    _unscoredCount.value = 0
                }
            }
        }
    }

    // === AUTHENTICATION ===
    fun authenticate(success: Boolean) {
        _isAuthenticated.value = success
    }

    fun logout() {
        _isAuthenticated.value = false
    }

    fun setTab(tab: MainTab) {
        _currentTab.value = tab
    }

    fun selectClass(classId: Long) {
        _selectedClassId.value = classId
    }

    fun selectAssessment(assessmentId: Long) {
        _selectedAssessmentId.value = assessmentId
    }

    fun clearUiMessage() {
        _uiMessage.value = null
    }

    fun showMessage(msg: String, isError: Boolean = false) {
        _uiMessage.value = UiMessage(text = msg, isError = isError)
    }

    // === CLASS MANAGEMENT ===
    fun addClass(name: String, subject: String, year: String, semester: String, kkm: Int) {
        viewModelScope.launch {
            try {
                val id = repository.addClass(
                    SchoolClass(
                        name = name.trim(),
                        subject = subject.trim().ifBlank { "Umum" },
                        academicYear = year.trim().ifBlank { "2025/2026" },
                        semester = semester.trim().ifBlank { "Ganjil" },
                        defaultKkm = kkm
                    )
                )
                _selectedClassId.value = id
                showMessage("Kelas ${name.trim()} berhasil ditambahkan!")
            } catch (e: Exception) {
                showMessage("Gagal menambah kelas: ${e.message}", true)
            }
        }
    }

    fun updateClass(schoolClass: SchoolClass) {
        viewModelScope.launch {
            try {
                repository.updateClass(schoolClass)
                showMessage("Data kelas berhasil diperbarui!")
            } catch (e: Exception) {
                showMessage("Gagal memperbarui kelas: ${e.message}", true)
            }
        }
    }

    fun deleteClass(schoolClass: SchoolClass) {
        viewModelScope.launch {
            try {
                repository.deleteClass(schoolClass)
                if (_selectedClassId.value == schoolClass.id) {
                    _selectedClassId.value = allClasses.value.firstOrNull { it.id != schoolClass.id }?.id
                }
                showMessage("Kelas ${schoolClass.name} berhasil dihapus!")
            } catch (e: Exception) {
                showMessage("Gagal menghapus kelas: ${e.message}", true)
            }
        }
    }

    suspend fun prepareClassDeleteImpact(schoolClass: SchoolClass): StudentAndGroupHelper.ClassDeleteImpact {
        return repository.getClassDeleteImpact(schoolClass)
    }

    suspend fun prepareStudentDeleteImpact(student: Student): StudentAndGroupHelper.StudentDeleteImpact {
        return repository.getStudentDeleteImpact(student)
    }

    suspend fun prepareGroupDeleteImpact(group: StudentGroup): StudentAndGroupHelper.GroupDeleteImpact {
        return repository.getGroupDeleteImpact(group)
    }

    fun dismissUndoDelete() {
        _undoDeleteSnapshot.value = null
    }

    fun restoreLastDeleted() {
        val snapshot = _undoDeleteSnapshot.value ?: return
        _undoDeleteSnapshot.value = null
        viewModelScope.launch {
            try {
                val ok = repository.restoreUndoSnapshot(snapshot)
                if (ok) {
                    showMessage("Data berhasil dipulihkan kembali!")
                } else {
                    showMessage("Kelas asal sudah tidak tersedia untuk pemulihan.", true)
                }
            } catch (e: Exception) {
                showMessage("Gagal memulihkan data: ${e.message}", true)
            }
        }
    }

    // === STUDENT MANAGEMENT ===
    fun addStudent(classId: Long, nis: String, name: String, gender: String, notes: String = "") {
        viewModelScope.launch {
            try {
                repository.addStudent(
                    Student(
                        classId = classId,
                        nis = nis.trim(),
                        name = name.trim(),
                        gender = gender,
                        notes = notes.trim()
                    )
                )
                showMessage("Siswa ${name.trim()} berhasil ditambahkan!")
            } catch (e: Exception) {
                showMessage("Gagal menambah siswa: ${e.message}", true)
            }
        }
    }

    fun updateStudent(student: Student) {
        viewModelScope.launch {
            try {
                repository.updateStudent(student)
                showMessage("Data siswa ${student.name} diperbarui!")
            } catch (e: Exception) {
                showMessage("Gagal memperbarui siswa: ${e.message}", true)
            }
        }
    }

    fun deleteStudent(student: Student) {
        viewModelScope.launch {
            try {
                val snapshot = repository.deleteStudentWithUndoSnapshot(student)
                _undoDeleteSnapshot.value = snapshot
                showMessage("Siswa ${student.name} dihapus. Anda dapat memulihkannya lewat tombol Urungkan.")
            } catch (e: Exception) {
                showMessage("Gagal menghapus siswa: ${e.message}", true)
            }
        }
    }

    // Comma-separated chat-style input
    fun importStudentsFromChat(classId: Long, rawText: String) {
        viewModelScope.launch {
            try {
                val count = repository.importStudentsFromCommaSeparated(classId, rawText)
                if (count > 0) {
                    showMessage("Berhasil menambahkan $count siswa via input teks!")
                } else {
                    showMessage("Tidak ada nama siswa yang valid ditemukan.", true)
                }
            } catch (e: Exception) {
                showMessage("Gagal import siswa: ${e.message}", true)
            }
        }
    }

    // Duplicate-aware batch student import (Phase 4)
    fun importBatchStudentCandidates(
        classId: Long,
        candidates: List<StudentAndGroupHelper.BatchStudentCandidate>
    ) {
        viewModelScope.launch {
            try {
                val inserted = repository.importBatchStudentCandidates(classId, candidates)
                if (inserted > 0) {
                    val skipped = candidates.size - inserted
                    val extra = if (skipped > 0) " ($skipped duplikat/dilewati)" else ""
                    showMessage("Berhasil menambahkan $inserted siswa baru$extra!")
                } else {
                    showMessage("Tidak ada siswa baru yang ditambahkan (semua kosong atau duplikat).", true)
                }
            } catch (e: Exception) {
                showMessage("Gagal menambahkan daftar siswa: ${e.message}", true)
            }
        }
    }

    suspend fun prepareMoveStudentsImpact(
        studentIds: List<Long>,
        sourceClassId: Long,
        targetClassId: Long
    ): StudentAndGroupHelper.MoveStudentsImpact? {
        return repository.prepareMoveStudentsImpact(studentIds, sourceClassId, targetClassId)
    }

    fun moveStudentsToClass(
        studentIds: List<Long>,
        sourceClassId: Long,
        targetClassId: Long,
        targetClassName: String,
        skipDuplicates: Boolean = true,
        onComplete: () -> Unit = {}
    ) {
        viewModelScope.launch {
            try {
                val result = repository.moveStudentsToClass(
                    studentIds = studentIds,
                    sourceClassId = sourceClassId,
                    targetClassId = targetClassId,
                    skipDuplicates = skipDuplicates
                )
                val msg = buildString {
                    append("${result.movedCount} siswa dipindahkan ke $targetClassName")
                    if (result.skippedDuplicates > 0) append(", ${result.skippedDuplicates} duplikat dilewati")
                    if (result.preservedHistoricalScores > 0) append(". ${result.preservedHistoricalScores} nilai historis tetap aman.")
                }
                showMessage(msg)
                onComplete()
            } catch (e: Exception) {
                showMessage("Gagal memindahkan siswa: ${e.message}", true)
            }
        }
    }

    // CSV / Excel file content import (direct helper kept for compatibility)
    fun importStudentsFromCsv(classId: Long, content: String) {
        viewModelScope.launch {
            try {
                val count = repository.importStudentsFromCsv(classId, content)
                if (count > 0) {
                    showMessage("Berhasil mengimpor $count siswa dari file!", false)
                } else {
                    showMessage("Format file tidak sesuai atau kosong.", true)
                }
            } catch (e: Exception) {
                showMessage("Gagal mengimpor file: ${e.message}", true)
            }
        }
    }

    // === PHASE 3: MULTI-SHEET EXCEL (.xlsx) & CSV IMPORT WITH PREVIEW ===

    fun prepareImportFromUri(
        context: Context,
        uri: Uri,
        targetSingleClassId: Long? = null
    ) {
        if (_isImportBusy.value) return
        viewModelScope.launch {
            _isImportBusy.value = true
            try {
                val fileName = resolveDisplayFileName(context, uri)
                val fallbackSubject = selectedClass.value?.subject ?: "Umum"

                val (workbook, existingClasses, existingStudentsByClass, previews) = withContext(Dispatchers.IO) {
                    val tempFile = File.createTempFile("import_temp_", ".tmp", context.cacheDir)
                    try {
                        val size = context.contentResolver.openInputStream(uri)?.use { stream ->
                            XlsxWorkbookReader.copyStreamToTempFile(
                                inputStream = stream,
                                destination = tempFile,
                                maxBytes = XlsxWorkbookReader.MAX_IMPORT_FILE_BYTES
                            )
                        } ?: throw IllegalStateException("Tidak dapat membuka file yang dipilih.")

                        if (size == 0L) {
                            throw IllegalStateException("File kosong atau tidak dapat dibaca.")
                        }

                        val header = tempFile.inputStream().use { input ->
                            val buf = ByteArray(8)
                            var offset = 0
                            while (offset < buf.size) {
                                val read = input.read(buf, offset, buf.size - offset)
                                if (read == -1) break
                                if (read > 0) offset += read
                            }
                            if (offset == buf.size) buf else buf.copyOf(offset)
                        }

                        val parsedWorkbook: RawSpreadsheetWorkbook = when {
                            XlsxWorkbookReader.isLegacyXlsBytes(header) -> {
                                throw XlsxWorkbookReader.XlsxReadException(
                                    "Format Excel lama (.xls) atau terproteksi sandi tidak didukung. Simpan ulang sebagai .xlsx."
                                )
                            }
                            XlsxWorkbookReader.isXlsxFileName(fileName) || XlsxWorkbookReader.isZipOrXlsxBytes(header) -> {
                                XlsxWorkbookReader.readWorkbookFromFile(tempFile, fileName)
                            }
                            else -> {
                                val rawBytes = tempFile.readBytes()
                                val decoded = CsvParserAndWriter.decodeBytes(rawBytes)
                                val rows = CsvParserAndWriter.parseToRows(decoded)
                                if (rows.isEmpty()) {
                                    throw IllegalStateException("Tidak ada baris data yang ditemukan di file CSV.")
                                }
                                val sheetLabel = fileName.substringBeforeLast('.').ifBlank { "Data CSV" }
                                RawSpreadsheetWorkbook(
                                    fileType = ImportFileType.CSV,
                                    fileName = fileName,
                                    sheets = listOf(RawSpreadsheetSheet(index = 0, name = sheetLabel, rows = rows))
                                )
                            }
                        }

                        val classes = repository.getAllClassesDirect()
                        val studentsByClass = repository.getAllStudentsGroupedByClassDirect()
                        val sheetPreviews = SpreadsheetImportEngine.buildWorkbookPreviews(
                            workbook = parsedWorkbook,
                            existingClasses = classes,
                            existingStudentsByClass = studentsByClass,
                            fallbackSubject = fallbackSubject,
                            targetSingleClassId = targetSingleClassId
                        )
                        ImportPrepBundle(parsedWorkbook, classes, studentsByClass, sheetPreviews)
                    } finally {
                        runCatching { tempFile.delete() }
                    }
                }

                if (previews.isEmpty()) {
                    showMessage("Tidak ada sheet berisi data yang dapat diimpor dari file ini.", true)
                    return@launch
                }

                cachedImportClasses = existingClasses
                cachedImportStudentsByClass = existingStudentsByClass

                val initialTab = previews.indexOfFirst { it.isSelected }.takeIf { it >= 0 } ?: 0
                _importSession.value = ImportSessionState(
                    fileType = workbook.fileType,
                    fileName = workbook.fileName,
                    targetSingleClassId = targetSingleClassId,
                    sheets = previews,
                    activeSheetIndex = initialTab
                )
            } catch (_: OutOfMemoryError) {
                showMessage("Memori perangkat tidak cukup untuk memproses file ini. Hapus gambar/sheet kosong di Excel lalu coba lagi.", true)
            } catch (e: SecurityException) {
                showMessage("Izin akses file ditolak. Silakan pilih ulang file melalui pemilih dokumen.", true)
            } catch (e: Exception) {
                showMessage(e.message ?: "Gagal membaca file impor.", true)
            } finally {
                _isImportBusy.value = false
            }
        }
    }

    private data class ImportPrepBundle(
        val workbook: RawSpreadsheetWorkbook,
        val existingClasses: List<SchoolClass>,
        val existingStudentsByClass: Map<Long, List<Student>>,
        val previews: List<com.example.util.SheetImportPreview>
    )

    fun saveExcelTemplateToUri(context: Context, uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        XlsxTemplateWriter.writeStudentImportTemplateToStream(out)
                        out.flush()
                    } ?: throw IllegalStateException("Tidak dapat membuka lokasi penyimpanan.")
                }
                showMessage("Template Excel (.xlsx) berhasil disimpan!")
            } catch (e: Exception) {
                showMessage("Gagal menyimpan template Excel: ${e.message}", true)
            }
        }
    }

    fun shareExcelTemplate(context: Context) {
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) {
                    XlsxTemplateWriter.createTemplateFileInCache(context)
                }
                ExportHelper.shareGeneratedFile(
                    context = context,
                    file = file,
                    mimeType = XlsxTemplateWriter.XLSX_MIME_TYPE,
                    title = "Bagikan Template Import Siswa (.xlsx)"
                )
                showMessage("Template Excel (.xlsx) siap dibagikan!")
            } catch (e: Exception) {
                showMessage("Gagal menyiapkan template Excel: ${e.message}", true)
            }
        }
    }

    private fun resolveDisplayFileName(context: Context, uri: Uri): String {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) return@use cursor.getString(idx)
                }
                null
            } ?: uri.lastPathSegment?.substringAfterLast('/') ?: "import_data"
        } catch (_: Exception) {
            uri.lastPathSegment?.substringAfterLast('/') ?: "import_data"
        }
    }

    fun selectImportSheetTab(sheetIndex: Int) {
        val current = _importSession.value ?: return
        if (sheetIndex in current.sheets.indices) {
            _importSession.value = current.copy(activeSheetIndex = sheetIndex)
        }
    }

    fun toggleImportSheetSelected(sheetIndex: Int, selected: Boolean) {
        updateSheetPreview(sheetIndex) { sheet ->
            sheet.copy(isSelected = selected)
        }
    }

    fun updateImportSheetClassInfo(sheetIndex: Int, className: String, subject: String) {
        val isSingle = _importSession.value?.targetSingleClassId != null
        updateSheetPreview(sheetIndex) { sheet ->
            SpreadsheetImportEngine.recomputeSheetPreview(
                preview = sheet.copy(targetClassName = className, targetSubject = subject),
                existingClasses = cachedImportClasses,
                existingStudentsByClass = cachedImportStudentsByClass,
                isSingleClassTarget = isSingle
            )
        }
    }

    fun updateImportSheetConflictAction(sheetIndex: Int, action: SheetConflictAction) {
        val isSingle = _importSession.value?.targetSingleClassId != null
        updateSheetPreview(sheetIndex) { sheet ->
            SpreadsheetImportEngine.recomputeSheetPreview(
                preview = sheet.copy(conflictAction = action),
                existingClasses = cachedImportClasses,
                existingStudentsByClass = cachedImportStudentsByClass,
                isSingleClassTarget = isSingle
            )
        }
    }

    fun updateImportSheetColumnMapping(sheetIndex: Int, mapping: ColumnMapping) {
        val isSingle = _importSession.value?.targetSingleClassId != null
        updateSheetPreview(sheetIndex) { sheet ->
            SpreadsheetImportEngine.recomputeSheetPreview(
                preview = sheet.copy(columnMapping = mapping),
                existingClasses = cachedImportClasses,
                existingStudentsByClass = cachedImportStudentsByClass,
                isSingleClassTarget = isSingle
            )
        }
    }

    fun toggleImportRowSelected(sheetIndex: Int, rowId: String, selected: Boolean) {
        updateSheetPreview(sheetIndex) { sheet ->
            sheet.copy(
                parsedRows = sheet.parsedRows.map { r ->
                    if (r.id == rowId) r.copy(isSelected = selected) else r
                }
            )
        }
    }

    fun updateImportRowData(sheetIndex: Int, rowId: String, nis: String, name: String, gender: String) {
        val isSingle = _importSession.value?.targetSingleClassId != null
        updateSheetPreview(sheetIndex) { sheet ->
            val updatedRows = sheet.parsedRows.map { r ->
                if (r.id == rowId) {
                    r.copy(
                        nis = nis.trim(),
                        name = name.trim(),
                        gender = SpreadsheetImportEngine.normalizeGender(gender),
                        isSelected = name.trim().isNotBlank(),
                        isFixed = true
                    )
                } else r
            }
            SpreadsheetImportEngine.revalidateEditedRows(
                preview = sheet.copy(parsedRows = updatedRows),
                existingClasses = cachedImportClasses,
                existingStudentsByClass = cachedImportStudentsByClass,
                isSingleClassTarget = isSingle
            )
        }
    }

    fun skipAllIssueRows(sheetIndex: Int) {
        updateSheetPreview(sheetIndex) { sheet ->
            sheet.copy(
                parsedRows = sheet.parsedRows.map { r ->
                    if (r.hasBlockingIssue || r.isDuplicate) r.copy(isSelected = false) else r
                }
            )
        }
    }

    private fun updateSheetPreview(
        sheetIndex: Int,
        transform: (com.example.util.SheetImportPreview) -> com.example.util.SheetImportPreview
    ) {
        val current = _importSession.value ?: return
        val updated = current.sheets.map { if (it.sheetIndex == sheetIndex) transform(it) else it }
        _importSession.value = current.copy(sheets = updated)
    }

    fun cancelImportSession() {
        _importSession.value = null
    }

    fun dismissImportSummary() {
        _importSummary.value = null
    }

    fun confirmImportSession() {
        val session = _importSession.value ?: return
        if (_isImportBusy.value) return
        viewModelScope.launch {
            _isImportBusy.value = true
            try {
                val summary = repository.importPreparedSheets(
                    sheets = session.sheets,
                    targetSingleClassId = session.targetSingleClassId
                )
                _importSession.value = null
                _importSummary.value = summary
                val msg = buildString {
                    append("Impor selesai: ${summary.totalInserted} ditambahkan")
                    if (summary.totalUpdated > 0) append(", ${summary.totalUpdated} diperbarui")
                    if (summary.totalSkipped > 0) append(", ${summary.totalSkipped} dilewati")
                    if (summary.classesCreated > 0) append(" (${summary.classesCreated} kelas baru)")
                }
                showMessage(msg, false)

                // If active class is empty or new classes were created and none selected, auto-select first available
                if (_selectedClassId.value == null) {
                    repository.getAllClassesDirect().firstOrNull()?.let { _selectedClassId.value = it.id }
                }
            } catch (e: Exception) {
                showMessage("Impor dibatalkan, data lama tetap aman: ${e.message}", true)
            } finally {
                _isImportBusy.value = false
            }
        }
    }

    // === GROUP MANAGEMENT ===
    fun createGroup(classId: Long, groupName: String, studentIds: List<Long>, description: String = "") {
        viewModelScope.launch {
            try {
                repository.createGroupWithMembers(classId, groupName.trim(), studentIds, description.trim())
                showMessage("Kelompok ${groupName.trim()} berhasil dibuat (${studentIds.size} siswa)!")
            } catch (e: Exception) {
                showMessage("Gagal membuat kelompok: ${e.message}", true)
            }
        }
    }

    fun updateGroup(
        groupId: Long,
        classId: Long,
        groupName: String,
        studentIds: List<Long>,
        description: String? = null
    ) {
        viewModelScope.launch {
            try {
                repository.updateGroupWithMembers(groupId, classId, groupName.trim(), studentIds, description)
                showMessage("Kelompok '${groupName.trim()}' berhasil diperbarui (${studentIds.size} siswa)!")
            } catch (e: Exception) {
                showMessage("Gagal memperbarui kelompok: ${e.message}", true)
            }
        }
    }

    fun generateBalancedGroups(
        classId: Long,
        students: List<Student>,
        mode: StudentAndGroupHelper.GroupDivisionMode,
        targetValue: Int,
        shuffle: Boolean,
        namePrefix: String,
        startNumber: Int
    ) {
        viewModelScope.launch {
            try {
                val plans = StudentAndGroupHelper.generateBalancedGroups(
                    students = students,
                    mode = mode,
                    targetValue = targetValue,
                    shuffle = shuffle,
                    namePrefix = namePrefix,
                    startNumber = startNumber
                )
                if (plans.isEmpty()) {
                    showMessage("Tidak ada siswa untuk dibagi menjadi kelompok.", true)
                    return@launch
                }
                val created = repository.createGeneratedGroups(classId, plans)
                showMessage("Berhasil membuat $created kelompok otomatis secara seimbang!")
            } catch (e: Exception) {
                showMessage("Gagal membuat kelompok otomatis: ${e.message}", true)
            }
        }
    }

    fun reshuffleExistingGroups(classId: Long) {
        viewModelScope.launch {
            try {
                val count = repository.reshuffleExistingGroups(classId)
                if (count > 0) {
                    showMessage("Anggota pada $count kelompok berhasil diacak ulang secara merata. Nilai historis tetap aman.")
                } else {
                    showMessage("Belum ada kelompok untuk diacak ulang.", true)
                }
            } catch (e: Exception) {
                showMessage("Gagal mengacak ulang kelompok: ${e.message}", true)
            }
        }
    }

    fun moveGroupMember(
        studentId: Long,
        fromGroupId: Long,
        toGroupId: Long,
        studentName: String,
        toGroupName: String
    ) {
        viewModelScope.launch {
            try {
                val moved = repository.moveGroupMember(studentId, fromGroupId, toGroupId)
                if (moved) {
                    showMessage("$studentName dipindahkan ke $toGroupName!")
                } else {
                    showMessage("Gagal memindahkan $studentName.", true)
                }
            } catch (e: Exception) {
                showMessage("Gagal memindahkan anggota: ${e.message}", true)
            }
        }
    }

    fun copyGroupsToClipboard(
        context: Context,
        groups: List<StudentGroup>,
        membersByGroupId: Map<Long, List<Student>>,
        unassignedStudents: List<Student>,
        includeUnassignedFooter: Boolean = false
    ) {
        val text = StudentAndGroupHelper.formatGroupsForClipboard(
            groups = groups,
            membersByGroupId = membersByGroupId,
            unassignedStudents = unassignedStudents,
            includeUnassignedFooter = includeUnassignedFooter
        )
        if (text.isBlank()) {
            showMessage("Belum ada kelompok untuk disalin.", true)
            return
        }
        ExportHelper.copyToClipboard(context, "Daftar Kelompok", text)
        showMessage("Daftar kelompok disalin & siap ditempel ke WhatsApp!")
    }

    fun removeStudentFromGroup(groupId: Long, student: Student, groupName: String) {
        viewModelScope.launch {
            try {
                repository.removeStudentFromGroup(groupId, student.id)
                showMessage("${student.name} dikeluarkan dari $groupName")
            } catch (e: Exception) {
                showMessage("Gagal mengeluarkan siswa: ${e.message}", true)
            }
        }
    }

    fun updateGroupMembers(groupId: Long, studentIds: List<Long>) {
        viewModelScope.launch {
            try {
                repository.updateGroupMembers(groupId, studentIds)
                showMessage("Anggota kelompok berhasil diperbarui!")
            } catch (e: Exception) {
                showMessage("Gagal memperbarui anggota kelompok: ${e.message}", true)
            }
        }
    }

    fun deleteGroup(group: StudentGroup) {
        viewModelScope.launch {
            try {
                val snapshot = repository.deleteGroupWithUndoSnapshot(group)
                _undoDeleteSnapshot.value = snapshot
                showMessage("Kelompok ${group.name} dihapus. Anda dapat memulihkannya lewat tombol Urungkan.")
            } catch (e: Exception) {
                showMessage("Gagal menghapus kelompok: ${e.message}", true)
            }
        }
    }

    suspend fun getGroupMembers(groupId: Long): List<GroupMember> {
        return repository.getGroupMembersDirect(groupId)
    }

    // === ASSESSMENT MANAGEMENT ===
    fun saveAssessment(assessment: Assessment, isNew: Boolean) {
        viewModelScope.launch {
            try {
                if (isNew) {
                    val id = repository.addAssessment(assessment)
                    _selectedAssessmentId.value = id
                    showMessage("Penilaian '${assessment.title}' berhasil dibuat!")
                } else {
                    repository.updateAssessment(assessment)
                    // Phase 2 Historical Safety: do NOT silently recalculate historical scores on edit!
                    showMessage("Penilaian '${assessment.title}' diperbarui. Nilai historis lama tetap aman.")
                }
            } catch (e: Exception) {
                showMessage("Gagal menyimpan penilaian: ${e.message}", true)
            }
        }
    }

    fun saveAssessmentWithIndicators(
        assessment: Assessment,
        indicators: List<AssessmentIndicator>,
        isNew: Boolean
    ) {
        viewModelScope.launch {
            try {
                val id = repository.saveAssessmentWithIndicators(assessment, indicators, isNew)
                if (isNew) {
                    _selectedAssessmentId.value = id
                    showMessage("Penilaian '${assessment.title}' berhasil dibuat dengan ${indicators.count { it.isActive }} indikator!")
                } else {
                    showMessage("Penilaian '${assessment.title}' diperbarui. Nilai historis lama tidak diubah.")
                }
            } catch (e: Exception) {
                showMessage("Gagal menyimpan penilaian: ${e.message}", true)
            }
        }
    }

    suspend fun getIndicatorsForAssessmentDirect(assessment: Assessment): List<AssessmentIndicator> {
        return repository.ensureLegacyIndicators(assessment)
    }

    suspend fun getStudentIndicatorScoresDirect(assessmentId: Long, studentId: Long): List<StudentIndicatorScore> {
        return repository.getIndicatorScoresByStudentDirect(assessmentId, studentId)
    }

    suspend fun getGroupScoreDirect(assessmentId: Long, groupId: Long): GroupScore? {
        return repository.getGroupScoreDirect(assessmentId, groupId)
    }

    fun updateAssessmentScoreRange(assessment: Assessment, targetMin: Double, targetMax: Double) {
        viewModelScope.launch {
            try {
                val updated = assessment.copy(targetMinScore = targetMin, targetMaxScore = targetMax)
                repository.updateAssessment(updated)
                showMessage("Rentang target '${updated.title}' diubah jadi ${targetMin.toInt()} - ${targetMax.toInt()}. Nilai lama tetap aman.")
            } catch (e: Exception) {
                showMessage("Gagal mengubah rentang nilai: ${e.message}", true)
            }
        }
    }

    fun deleteAssessment(assessment: Assessment) {
        viewModelScope.launch {
            try {
                repository.deleteAssessment(assessment)
                if (_selectedAssessmentId.value == assessment.id) {
                    _selectedAssessmentId.value = classAssessments.value.firstOrNull { it.id != assessment.id }?.id
                }
                showMessage("Penilaian '${assessment.title}' dihapus!")
            } catch (e: Exception) {
                showMessage("Gagal menghapus penilaian: ${e.message}", true)
            }
        }
    }

    fun copyAssessmentToClasses(
        sourceAssessment: Assessment,
        targetClasses: List<SchoolClass>,
        newTitle: String,
        useTargetClassDefaultKkm: Boolean
    ) {
        if (targetClasses.isEmpty()) {
            showMessage("Pilih minimal satu kelas tujuan.", true)
            return
        }
        viewModelScope.launch {
            try {
                val createdIds = repository.copyAssessmentToClasses(
                    sourceAssessmentId = sourceAssessment.id,
                    targetClassIds = targetClasses.map { it.id },
                    newTitle = newTitle,
                    useTargetClassDefaultKkm = useTargetClassDefaultKkm
                )
                val indicatorCount = repository.ensureLegacyIndicators(sourceAssessment).count { it.isActive }
                if (createdIds.isNotEmpty()) {
                    val label = if (createdIds.size == 1) {
                        targetClasses.first().name
                    } else {
                        "${createdIds.size} kelas"
                    }
                    showMessage(
                        "Penilaian '${newTitle.trim().ifBlank { sourceAssessment.title }}' " +
                            "($indicatorCount indikator) berhasil disalin ke $label tanpa nilai siswa."
                    )
                } else {
                    showMessage("Tidak ada kelas tujuan yang valid.", true)
                }
            } catch (e: Exception) {
                showMessage("Gagal menyalin penilaian: ${e.message}", true)
            }
        }
    }

    // === SCORING WORKFLOW ===
    fun saveStudentDynamicScore(
        assessment: Assessment,
        studentId: Long,
        indicators: List<AssessmentIndicator>,
        indicatorScores: Map<Long, Double?>,
        bonusValue: Double,
        bonusScale: String = assessment.bonusScale,
        notes: String = ""
    ) {
        viewModelScope.launch {
            try {
                repository.saveStudentDynamicScore(
                    assessment = assessment,
                    studentId = studentId,
                    indicators = indicators,
                    indicatorScores = indicatorScores,
                    bonusValue = bonusValue,
                    bonusScale = bonusScale,
                    notes = notes
                )
                _selectedClassId.value?.let { loadRemedialList(it, _remedialFilterAssessmentId.value) }
            } catch (e: Exception) {
                showMessage("Gagal menyimpan nilai: ${e.message}", true)
            }
        }
    }

    fun saveGroupDynamicScore(
        assessment: Assessment,
        groupId: Long,
        groupName: String,
        indicators: List<AssessmentIndicator>,
        indicatorScores: Map<Long, Double?>,
        groupBonusValue: Double,
        bonusScale: String = assessment.bonusScale,
        groupNotes: String = "",
        applyToMembers: Boolean = true,
        overwriteExistingIndividualScores: Boolean = false,
        overwriteExistingNotes: Boolean = false
    ) {
        viewModelScope.launch {
            try {
                val saved = repository.saveGroupDynamicScore(
                    assessment = assessment,
                    groupId = groupId,
                    indicators = indicators,
                    indicatorScores = indicatorScores,
                    groupBonusValue = groupBonusValue,
                    bonusScale = bonusScale,
                    groupNotes = groupNotes,
                    applyToMembers = applyToMembers,
                    overwriteExistingIndividualScores = overwriteExistingIndividualScores,
                    overwriteExistingNotes = overwriteExistingNotes
                )
                if (saved != null) {
                    val info = if (applyToMembers) {
                        "Nilai kelompok '$groupName' tersimpan (${GradingEngine.formatScore(saved.finalScore, assessment.resultScale)})."
                    } else {
                        "Nilai kelompok '$groupName' disimpan tanpa diterapkan ke anggota."
                    }
                    showMessage(info)
                } else {
                    showMessage("Belum ada indikator yang dinilai untuk kelompok '$groupName'.", true)
                }
                _selectedClassId.value?.let { loadRemedialList(it, _remedialFilterAssessmentId.value) }
            } catch (e: Exception) {
                showMessage("Gagal menyimpan nilai kelompok: ${e.message}", true)
            }
        }
    }

    fun saveStudentScore(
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
    ) {
        viewModelScope.launch {
            try {
                repository.saveStudentScore(
                    assessment = assessment,
                    studentId = studentId,
                    aspect1 = aspect1,
                    aspect2 = aspect2,
                    aspect3 = aspect3,
                    aspect4 = aspect4,
                    aspect5 = aspect5,
                    aspect6 = aspect6,
                    aspect7 = aspect7,
                    bonusScore = bonusScore,
                    notes = notes
                )
                _selectedClassId.value?.let { loadRemedialList(it, _remedialFilterAssessmentId.value) }
            } catch (e: Exception) {
                showMessage("Gagal menyimpan nilai: ${e.message}", true)
            }
        }
    }

    // Legacy batch group scoring fallback
    fun saveGroupScore(
        assessment: Assessment,
        groupId: Long,
        groupName: String,
        aspect1: Int,
        aspect2: Int,
        aspect3: Int,
        aspect4: Int,
        aspect5: Int,
        aspect6: Int,
        aspect7: Int,
        groupNotes: String = ""
    ) {
        viewModelScope.launch {
            try {
                repository.saveGroupScore(
                    assessment = assessment,
                    groupId = groupId,
                    aspect1 = aspect1,
                    aspect2 = aspect2,
                    aspect3 = aspect3,
                    aspect4 = aspect4,
                    aspect5 = aspect5,
                    aspect6 = aspect6,
                    aspect7 = aspect7,
                    groupNotes = groupNotes
                )
                showMessage("Nilai kelompok '$groupName' berhasil diterapkan ke semua anggota!")
                _selectedClassId.value?.let { loadRemedialList(it, _remedialFilterAssessmentId.value) }
            } catch (e: Exception) {
                showMessage("Gagal menyimpan nilai kelompok: ${e.message}", true)
            }
        }
    }

    fun updateStudentBonus(assessment: Assessment, studentId: Long, bonus: Double) {
        viewModelScope.launch {
            try {
                repository.updateStudentBonusScore(assessment, studentId, bonus)
                _selectedClassId.value?.let { loadRemedialList(it, _remedialFilterAssessmentId.value) }
            } catch (e: Exception) {
                showMessage("Gagal update nilai tambahan: ${e.message}", true)
            }
        }
    }

    fun updateStudentBonus(assessment: Assessment, studentId: Long, bonus: Int) {
        updateStudentBonus(assessment, studentId, bonus.toDouble())
    }

    // === REMEDIAL / KKM ===
    fun loadRemedialList(classId: Long, assessmentId: Long?) {
        _remedialFilterAssessmentId.value = assessmentId
        viewModelScope.launch {
            val list = repository.getRemedialStudents(classId, assessmentId)
            val unscored = repository.getUnscoredCount(classId, assessmentId)
            _remedialList.value = list
            _unscoredCount.value = unscored
        }
    }

    fun copyRemedialWhatsApp(context: Context, schoolClass: SchoolClass, assessmentTitle: String) {
        val message = ExportHelper.generateWhatsAppRemedialMessage(
            schoolClass = schoolClass,
            assessmentTitle = assessmentTitle,
            remedialList = _remedialList.value
        )
        ExportHelper.copyToClipboard(context, "Daftar Remedial WhatsApp", message)
    }

    fun shareRemedialWhatsApp(context: Context, schoolClass: SchoolClass, assessmentTitle: String) {
        val message = ExportHelper.generateWhatsAppRemedialMessage(
            schoolClass = schoolClass,
            assessmentTitle = assessmentTitle,
            remedialList = _remedialList.value
        )
        ExportHelper.shareToWhatsApp(context, message)
    }

    // === EXPORT (PDF & EXCEL) ===
    fun exportPdf(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val classId = _selectedClassId.value ?: return@launch
            val currentClass = repository.getClassDirect(classId) ?: return@launch
            val students = repository.getStudentsByClassDirect(classId)
            val assessments = repository.getAssessmentsByClassDirect(classId)
            val scoresMap = repository.getAllScoresMapForClass(classId)
            val scale = _displayScale.value

            val file = ExportHelper.exportToPdfReport(context, currentClass, students, assessments, scoresMap, scale)
            withContext(Dispatchers.Main) {
                if (file != null) {
                    _generatedFile.value = Pair(file, "application/pdf")
                    ExportHelper.shareGeneratedFile(context, file, "application/pdf", "Bagikan Rekap Nilai PDF")
                    showMessage("Laporan PDF berhasil dibuat!")
                } else {
                    showMessage("Gagal membuat file PDF", true)
                }
            }
        }
    }

    fun exportExcel(context: Context) {
        viewModelScope.launch(Dispatchers.IO) {
            val classId = _selectedClassId.value ?: return@launch
            val currentClass = repository.getClassDirect(classId) ?: return@launch
            val students = repository.getStudentsByClassDirect(classId)
            val assessments = repository.getAssessmentsByClassDirect(classId)
            val scoresMap = repository.getAllScoresMapForClass(classId)
            val scale = _displayScale.value

            val file = ExportHelper.exportToExcelCsv(context, currentClass, students, assessments, scoresMap, scale)
            withContext(Dispatchers.Main) {
                if (file != null) {
                    _generatedFile.value = Pair(file, "text/csv")
                    ExportHelper.shareGeneratedFile(context, file, "text/csv", "Bagikan Rekap Nilai Excel/CSV")
                    showMessage("Rekap Excel/CSV berhasil dibuat!")
                } else {
                    showMessage("Gagal membuat file Excel/CSV", true)
                }
            }
        }
    }

    // === BACKUP & RESTORE (OFFLINE JSON VIA SAF) ===
    fun clearBackupStatus() {
        _backupStatus.value = null
    }

    fun cancelPendingRestore() {
        _pendingRestore.value = null
    }

    fun backupDatabaseToUri(context: Context, uri: Uri) {
        if (_isBackupBusy.value) return
        viewModelScope.launch {
            _isBackupBusy.value = true
            _backupProgressLabel.value = "Menyiapkan dan menyimpan cadangan..."
            _backupStatus.value = null

            val result = backupManager.writeBackupToUri(context, uri)
            result.onSuccess { summary ->
                _lastBackupInfo.value = BackupConstants.loadLastBackupMetadata(context)
                val msg = "Backup berhasil (${summary.classCount} kelas, ${summary.studentCount} siswa, ${summary.assessmentCount} penilaian, ${summary.scoreCount} skor)."
                _backupStatus.value = UiMessage(text = msg, isError = false)
                showMessage(msg)
            }.onFailure { error ->
                val msg = error.message ?: "Gagal menyimpan file cadangan."
                _backupStatus.value = UiMessage(text = msg, isError = true)
                showMessage(msg, isError = true)
            }

            _backupProgressLabel.value = null
            _isBackupBusy.value = false
        }
    }

    fun prepareRestoreFromUri(context: Context, uri: Uri) {
        if (_isBackupBusy.value) return
        viewModelScope.launch {
            _isBackupBusy.value = true
            _backupProgressLabel.value = "Memvalidasi file cadangan..."
            _backupStatus.value = null

            when (val validation = backupManager.readAndValidateBackupFromUri(context, uri)) {
                is RestoreValidationResult.Valid -> {
                    _pendingRestore.value = Pair(validation.backup, validation.summary)
                }
                is RestoreValidationResult.Invalid -> {
                    val msg = "File backup tidak valid: ${validation.reason}"
                    _backupStatus.value = UiMessage(text = msg, isError = true)
                    showMessage(msg, isError = true)
                }
            }

            _backupProgressLabel.value = null
            _isBackupBusy.value = false
        }
    }

    fun confirmRestore(context: Context) {
        val pending = _pendingRestore.value ?: return
        if (_isBackupBusy.value) return
        _pendingRestore.value = null

        viewModelScope.launch {
            _isBackupBusy.value = true
            _backupProgressLabel.value = "Memulihkan data secara aman..."
            _backupStatus.value = null

            val result = backupManager.restoreFromValidatedBackup(context, pending.first)
            result.onSuccess { summary ->
                val firstClassId = pending.first.classes.minByOrNull { it.id }?.id
                _selectedClassId.value = firstClassId
                _selectedAssessmentId.value = null
                if (firstClassId != null) {
                    loadRemedialList(firstClassId, null)
                } else {
                    _remedialList.value = emptyList()
                }
                val msg = "Data berhasil dipulihkan (${summary.classCount} kelas, ${summary.studentCount} siswa, ${summary.groupCount} kelompok, ${summary.assessmentCount} penilaian, ${summary.scoreCount} skor)."
                _backupStatus.value = UiMessage(text = msg, isError = false)
                showMessage(msg)
            }.onFailure { error ->
                val msg = error.message ?: "Gagal memulihkan data. Data lama tetap aman."
                _backupStatus.value = UiMessage(text = msg, isError = true)
                showMessage(msg, isError = true)
            }

            _backupProgressLabel.value = null
            _isBackupBusy.value = false
        }
    }
}
