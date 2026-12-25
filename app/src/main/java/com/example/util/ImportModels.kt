package com.example.util

/**
 * Data models for Phase 3 real multi-sheet Excel (.xlsx) & RFC 4180 CSV import workflows.
 */
enum class ImportFileType {
    XLSX,
    CSV
}

/**
 * Safe conflict resolution strategy when an imported sheet matches an existing class
 * or when importing rows containing duplicates into an existing class.
 */
enum class SheetConflictAction {
    CREATE_NEW,
    MERGE_SKIP_DUPLICATES,
    MERGE_UPDATE_EXISTING,
    SKIP_SHEET
}

data class RawSpreadsheetSheet(
    val index: Int,
    val name: String,
    val rows: List<List<String>>,
    val isHidden: Boolean = false
)

data class RawSpreadsheetWorkbook(
    val fileType: ImportFileType,
    val fileName: String,
    val sheets: List<RawSpreadsheetSheet>
)

data class ColumnMapping(
    val hasHeader: Boolean = true,
    val startRowIndex: Int = 1, // 0-based index of first data row
    val noColumn: Int? = null,
    val nisColumn: Int? = null,
    val nameColumn: Int? = null,
    val genderColumn: Int? = null
)

enum class ImportRowIssueType(val label: String) {
    EMPTY_ROW("Baris kosong"),
    EMPTY_NAME("Nama kosong"),
    DUPLICATE_IN_FILE("Duplikat nama di file"),
    DUPLICATE_NIS_IN_FILE("Duplikat NIS di file"),
    DUPLICATE_IN_CLASS("Sudah ada di kelas"),
    DUPLICATE_NIS_IN_CLASS("NIS sudah ada di kelas")
}

data class ParsedStudentRow(
    val id: String,
    val excelRowNumber: Int, // 1-based row number in original sheet/CSV
    val nis: String,
    val name: String,
    val gender: String,
    val rawValues: List<String>,
    val issues: List<ImportRowIssueType> = emptyList(),
    val isSelected: Boolean = true,
    val isFixed: Boolean = false
) {
    val hasBlockingIssue: Boolean
        get() = issues.any { it == ImportRowIssueType.EMPTY_NAME || it == ImportRowIssueType.EMPTY_ROW }

    val isDuplicate: Boolean
        get() = issues.any {
            it == ImportRowIssueType.DUPLICATE_IN_FILE ||
                it == ImportRowIssueType.DUPLICATE_NIS_IN_FILE ||
                it == ImportRowIssueType.DUPLICATE_IN_CLASS ||
                it == ImportRowIssueType.DUPLICATE_NIS_IN_CLASS
        }
}

data class SheetImportPreview(
    val sheetIndex: Int,
    val sheetName: String,
    val isSelected: Boolean,
    val targetClassName: String,
    val targetSubject: String,
    val academicYear: String = "2025/2026",
    val semester: String = "Ganjil",
    val defaultKkm: Int = 75,
    val existingClassId: Long? = null,
    val existingClassName: String? = null,
    val conflictAction: SheetConflictAction = SheetConflictAction.CREATE_NEW,
    val columnMapping: ColumnMapping,
    val availableHeaders: List<String>,
    val maxColumnCount: Int,
    val rawRows: List<List<String>>,
    val parsedRows: List<ParsedStudentRow>,
    val emptyRowCount: Int,
    val emptyNameCount: Int,
    val duplicateCount: Int,
    val autoDetectedHeaderRow: Int?
) {
    val selectedValidRowCount: Int
        get() = parsedRows.count { it.isSelected && it.name.isNotBlank() }

    val totalIssueCount: Int
        get() = emptyNameCount + duplicateCount
}

data class ImportSessionState(
    val fileType: ImportFileType,
    val fileName: String,
    val targetSingleClassId: Long? = null, // Non-null when importing CSV directly into an active class
    val sheets: List<SheetImportPreview>,
    val activeSheetIndex: Int = 0
)

data class SheetImportResult(
    val sheetName: String,
    val className: String,
    val subject: String,
    val insertedCount: Int,
    val updatedCount: Int,
    val skippedCount: Int,
    val actionTaken: SheetConflictAction
)

data class ImportSummaryResult(
    val totalSheetsProcessed: Int,
    val totalInserted: Int,
    val totalUpdated: Int,
    val totalSkipped: Int,
    val classesCreated: Int,
    val sheetResults: List<SheetImportResult>
)
