package com.example.util

import com.example.data.model.SchoolClass
import com.example.data.model.Student
import java.util.Locale

/**
 * Shared spreadsheet intelligence for both Excel (.xlsx) and CSV imports.
 *
 * Guarantees:
 * - Header matching uses EXACT normalized tokens (NEVER substring matching like contains("nis")).
 * - Student names such as Anis, Danis, Nisa, Denisa, Hanis are NEVER mistaken for headers or dropped.
 * - Supports files with or without header rows and manual column mapping override.
 * - Detects empty rows, empty student names, intra-file duplicates, and duplicates against existing classes.
 */
object SpreadsheetImportEngine {

    private val NO_HEADER_SYNONYMS = setOf(
        "no", "nomor", "no urut", "nomor urut", "no absen", "nomor absen", "absen", "urut", "num", "number"
    )

    private val NIS_HEADER_SYNONYMS = setOf(
        "nis", "nisn", "nis nisn", "nis / nisn", "no induk", "nomor induk",
        "no induk siswa", "nomor induk siswa", "id siswa", "kode siswa", "id"
    )

    private val NAME_HEADER_SYNONYMS = setOf(
        "nama", "nama siswa", "nama lengkap", "nama peserta didik",
        "peserta didik", "siswa", "student", "student name", "full name", "name", "nama murid"
    )

    private val GENDER_HEADER_SYNONYMS = setOf(
        "l p", "lp", "jk", "j k", "jenis kelamin", "kelamin", "gender", "sex", "gender l p"
    )

    private val ALL_HEADER_SYNONYMS: Set<String> =
        NO_HEADER_SYNONYMS + NIS_HEADER_SYNONYMS + NAME_HEADER_SYNONYMS + GENDER_HEADER_SYNONYMS

    private val IGNORED_GENDER_TOKENS = setOf("-", "", "?")

    /**
     * Normalizes header cell text strictly for exact synonym comparison.
     */
    fun normalizeHeader(raw: String): String {
        return raw.lowercase(Locale.ROOT)
            .replace("\uFEFF", "")
            .replace('_', ' ')
            .replace('-', ' ')
            .replace('/', ' ')
            .replace('.', ' ')
            .replace(':', ' ')
            .replace(Regex("[^a-z0-9 ]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    /**
     * Normalizes names for duplicate detection.
     */
    fun normalizeNameKey(name: String): String {
        return name.lowercase(Locale.ROOT)
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun normalizeNisKey(nis: String): String {
        return nis.trim().lowercase(Locale.ROOT)
    }

    fun normalizeGender(raw: String): String {
        val cleaned = raw.lowercase(Locale.ROOT).trim()
        if (cleaned in IGNORED_GENDER_TOKENS) return "L"
        return when {
            cleaned == "p" || cleaned == "pr" || cleaned == "perempuan" ||
                cleaned == "wanita" || cleaned == "f" || cleaned == "female" || cleaned == "cewek" -> "P"
            cleaned == "l" || cleaned == "lk" || cleaned == "laki" ||
                cleaned == "laki-laki" || cleaned == "laki laki" || cleaned == "pria" ||
                cleaned == "m" || cleaned == "male" || cleaned == "cowok" -> "L"
            else -> "L"
        }
    }

    /**
     * Infers a clean (className, subject) pair from an Excel sheet name.
     * Example: "7A - Matematika" -> ("7A", "Matematika")
     *          "X RPL 1" -> ("X RPL 1", fallbackSubject)
     */
    fun suggestClassAndSubjectFromSheetName(
        sheetName: String,
        fallbackSubject: String = "Umum"
    ): Pair<String, String> {
        val clean = sheetName.trim().ifBlank { "Kelas Baru" }
        val separators = listOf(" - ", " | ", "_", " : ")
        for (sep in separators) {
            if (clean.contains(sep)) {
                val parts = clean.split(sep, limit = 2).map { it.trim() }
                if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
                    return parts[0] to parts[1]
                }
            }
        }
        return clean to fallbackSubject.ifBlank { "Umum" }
    }

    /**
     * Auto-detects the header row (within first 15 rows) using exact normalized matching.
     * Returns null when the file appears to have no header row.
     */
    fun detectHeaderAndMapping(rows: List<List<String>>): Pair<Int?, ColumnMapping> {
        val maxCols = rows.maxOfOrNull { it.size } ?: 0
        if (rows.isEmpty() || maxCols == 0) {
            return null to ColumnMapping(hasHeader = false, startRowIndex = 0, nameColumn = 0)
        }

        val scanLimit = rows.size.coerceAtMost(15)
        var bestRowIdx = -1
        var bestMatchScore = 0
        var bestMapping: ColumnMapping? = null

        for (r in 0 until scanLimit) {
            val row = rows[r]
            val nonBlank = row.count { it.isNotBlank() }
            if (nonBlank == 0) continue

            var noCol: Int? = null
            var nisCol: Int? = null
            var nameCol: Int? = null
            var genderCol: Int? = null
            var score = 0

            row.forEachIndexed { colIdx, cell ->
                val norm = normalizeHeader(cell)
                if (norm.isEmpty()) return@forEachIndexed
                when {
                    nameCol == null && norm in NAME_HEADER_SYNONYMS -> {
                        nameCol = colIdx
                        score += 3 // Name column is strongest header signal
                    }
                    nisCol == null && norm in NIS_HEADER_SYNONYMS -> {
                        nisCol = colIdx
                        score += 2
                    }
                    genderCol == null && norm in GENDER_HEADER_SYNONYMS -> {
                        genderCol = colIdx
                        score += 2
                    }
                    noCol == null && norm in NO_HEADER_SYNONYMS -> {
                        noCol = colIdx
                        score += 1
                    }
                }
            }

            // Require either a strong multi-column header hit (>= 3) or exact single-column header synonym
            val isRealHeader = (score >= 3) || (nonBlank == 1 && score >= 2) ||
                (row.count { normalizeHeader(it) in ALL_HEADER_SYNONYMS } >= 2)

            if (isRealHeader && score > bestMatchScore) {
                bestMatchScore = score
                bestRowIdx = r
                bestMapping = ColumnMapping(
                    hasHeader = true,
                    startRowIndex = r + 1,
                    noColumn = noCol,
                    nisColumn = nisCol,
                    nameColumn = nameCol,
                    genderColumn = genderCol
                )
            }
        }

        if (bestMapping != null && bestRowIdx >= 0) {
            // If header matched NIS/No but not Name, make a sensible guess for Name column
            val fallbackNameCol = bestMapping.nameColumn ?: inferFallbackNameColumn(rows, bestRowIdx + 1, maxCols, bestMapping)
            return bestRowIdx to bestMapping.copy(nameColumn = fallbackNameCol)
        }

        // No header detected -> infer columns heuristically without skipping any student row!
        val firstNonEmpty = rows.indexOfFirst { r -> r.any { it.isNotBlank() } }.coerceAtLeast(0)
        val inferred = inferHeaderlessMapping(rows, firstNonEmpty, maxCols)
        return null to inferred
    }

    private fun inferFallbackNameColumn(
        rows: List<List<String>>,
        startRow: Int,
        maxCols: Int,
        partial: ColumnMapping
    ): Int? {
        val used = setOfNotNull(partial.noColumn, partial.nisColumn, partial.genderColumn)
        val candidates = (0 until maxCols).filter { it !in used }
        return candidates.maxByOrNull { col ->
            rows.drop(startRow).take(20).count { row ->
                val v = row.getOrNull(col)?.trim().orEmpty()
                v.length >= 2 && v.any { it.isLetter() }
            }
        } ?: candidates.firstOrNull()
    }

    private fun inferHeaderlessMapping(
        rows: List<List<String>>,
        startRow: Int,
        maxCols: Int
    ): ColumnMapping {
        if (maxCols == 1) {
            return ColumnMapping(hasHeader = false, startRowIndex = startRow, nameColumn = 0)
        }

        val sample = rows.drop(startRow).filter { r -> r.any { it.isNotBlank() } }.take(15)
        var nisCol: Int? = null
        var nameCol: Int? = null
        var genderCol: Int? = null
        var noCol: Int? = null

        val colMetrics = (0 until maxCols).map { col ->
            val values = sample.map { it.getOrNull(col)?.trim().orEmpty() }.filter { it.isNotBlank() }
            val numericRatio = if (values.isEmpty()) 0.0 else values.count { it.all { ch -> ch.isDigit() } }.toDouble() / values.size
            val genderRatio = if (values.isEmpty()) 0.0 else values.count {
                val u = it.lowercase(Locale.ROOT)
                u == "l" || u == "p" || u == "laki-laki" || u == "perempuan"
            }.toDouble() / values.size
            val alphaLengthAvg = if (values.isEmpty()) 0.0 else values.map { v -> v.count { it.isLetter() } }.average()
            Triple(col, numericRatio, Pair(genderRatio, alphaLengthAvg))
        }

        // Gender column
        genderCol = colMetrics.firstOrNull { it.third.first >= 0.7 }?.first
        // Name column = highest average alphabetic letter count excluding gender
        nameCol = colMetrics
            .filter { it.first != genderCol && it.third.second >= 2.0 }
            .maxByOrNull { it.third.second }
            ?.first ?: 0
        // Numeric columns before name: if 2 numeric columns exist before name, first is No and second is NIS
        val numericBeforeName = colMetrics
            .filter { it.first != genderCol && it.first != nameCol && it.second >= 0.7 }
            .map { it.first }
        if (numericBeforeName.size >= 2) {
            noCol = numericBeforeName[0]
            nisCol = numericBeforeName[1]
        } else if (numericBeforeName.size == 1) {
            nisCol = numericBeforeName[0]
        }

        return ColumnMapping(
            hasHeader = false,
            startRowIndex = startRow,
            noColumn = noCol,
            nisColumn = nisCol,
            nameColumn = nameCol,
            genderColumn = genderCol
        )
    }

    /**
     * Builds initial SheetImportPreview list for a workbook, matching existing classes safely.
     */
    fun buildWorkbookPreviews(
        workbook: RawSpreadsheetWorkbook,
        existingClasses: List<SchoolClass>,
        existingStudentsByClass: Map<Long, List<Student>>,
        fallbackSubject: String = "Umum",
        targetSingleClassId: Long? = null
    ): List<SheetImportPreview> {
        return workbook.sheets.map { sheet ->
            val (headerRow, mapping) = detectHeaderAndMapping(sheet.rows)
            val maxCols = sheet.rows.maxOfOrNull { it.size } ?: 0
            val headers = buildHeaderLabels(sheet.rows, headerRow, maxCols)

            val (suggestedClass, suggestedSubject) = if (targetSingleClassId != null) {
                val target = existingClasses.firstOrNull { it.id == targetSingleClassId }
                (target?.name ?: sheet.name) to (target?.subject ?: fallbackSubject)
            } else {
                suggestClassAndSubjectFromSheetName(sheet.name, fallbackSubject)
            }

            val matchedClass = if (targetSingleClassId != null) {
                existingClasses.firstOrNull { it.id == targetSingleClassId }
            } else {
                findMatchingClass(existingClasses, suggestedClass, suggestedSubject)
            }

            val conflictAction = when {
                targetSingleClassId != null -> SheetConflictAction.MERGE_SKIP_DUPLICATES
                matchedClass != null -> SheetConflictAction.MERGE_SKIP_DUPLICATES
                else -> SheetConflictAction.CREATE_NEW
            }

            val existingStudents = matchedClass?.let { existingStudentsByClass[it.id].orEmpty() }.orEmpty()
            val preview = SheetImportPreview(
                sheetIndex = sheet.index,
                sheetName = sheet.name,
                isSelected = !sheet.isHidden && sheet.rows.any { row -> row.any { it.isNotBlank() } },
                targetClassName = suggestedClass,
                targetSubject = suggestedSubject,
                existingClassId = matchedClass?.id,
                existingClassName = matchedClass?.name,
                conflictAction = conflictAction,
                columnMapping = mapping,
                availableHeaders = headers,
                maxColumnCount = maxCols,
                rawRows = sheet.rows,
                parsedRows = emptyList(),
                emptyRowCount = 0,
                emptyNameCount = 0,
                duplicateCount = 0,
                autoDetectedHeaderRow = headerRow
            )

            recomputeSheetPreview(
                preview = preview,
                existingClasses = existingClasses,
                existingStudentsByClass = existingStudentsByClass,
                isSingleClassTarget = targetSingleClassId != null
            )
        }
    }

    fun findMatchingClass(
        existingClasses: List<SchoolClass>,
        className: String,
        subject: String
    ): SchoolClass? {
        val normClass = normalizeNameKey(className)
        val normSubject = normalizeNameKey(subject)
        return existingClasses.firstOrNull {
            normalizeNameKey(it.name) == normClass && normalizeNameKey(it.subject) == normSubject
        } ?: existingClasses.firstOrNull {
            normalizeNameKey(it.name) == normClass
        }
    }

    fun buildHeaderLabels(
        rows: List<List<String>>,
        headerRowIndex: Int?,
        maxCols: Int
    ): List<String> {
        val headerRow = if (headerRowIndex != null && headerRowIndex in rows.indices) rows[headerRowIndex] else null
        return (0 until maxCols).map { col ->
            val colLetter = indexToExcelColumnLetter(col)
            val label = headerRow?.getOrNull(col)?.trim().orEmpty()
            if (label.isNotBlank()) "$colLetter: $label" else "Kolom $colLetter"
        }
    }

    fun indexToExcelColumnLetter(index: Int): String {
        var n = index
        val sb = StringBuilder()
        while (n >= 0) {
            sb.append(('A' + (n % 26)))
            n = (n / 26) - 1
        }
        return sb.reverse().toString()
    }

    /**
     * Re-parses rows and re-checks duplicates & issues whenever column mapping,
     * target class name/subject, or edited row values change.
     */
    fun recomputeSheetPreview(
        preview: SheetImportPreview,
        existingClasses: List<SchoolClass>,
        existingStudentsByClass: Map<Long, List<Student>>,
        isSingleClassTarget: Boolean = false,
        preserveEditsByRowId: Map<String, ParsedStudentRow>? = null
    ): SheetImportPreview {
        val matchedClass = if (isSingleClassTarget && preview.existingClassId != null) {
            existingClasses.firstOrNull { it.id == preview.existingClassId }
        } else {
            findMatchingClass(existingClasses, preview.targetClassName, preview.targetSubject)
        }

        val effectiveConflictAction = when {
            isSingleClassTarget -> {
                if (preview.conflictAction == SheetConflictAction.CREATE_NEW) SheetConflictAction.MERGE_SKIP_DUPLICATES
                else preview.conflictAction
            }
            matchedClass == null -> SheetConflictAction.CREATE_NEW
            preview.conflictAction == SheetConflictAction.CREATE_NEW -> SheetConflictAction.CREATE_NEW
            else -> preview.conflictAction
        }

        val checkAgainstExisting = matchedClass != null &&
            (effectiveConflictAction == SheetConflictAction.MERGE_SKIP_DUPLICATES ||
                effectiveConflictAction == SheetConflictAction.MERGE_UPDATE_EXISTING)
        val existingStudents = if (checkAgainstExisting) {
            existingStudentsByClass[matchedClass!!.id].orEmpty()
        } else {
            emptyList()
        }

        val existingNames = existingStudents.map { normalizeNameKey(it.name) }.toSet()
        val existingNis = existingStudents.map { normalizeNisKey(it.nis) }.filter { it.isNotEmpty() }.toSet()

        val startRow = preview.columnMapping.startRowIndex.coerceIn(0, preview.rawRows.size)
        val nameCol = preview.columnMapping.nameColumn
        val nisCol = preview.columnMapping.nisColumn
        val genderCol = preview.columnMapping.genderColumn
        val headerRowForLabels = if (preview.columnMapping.hasHeader) (startRow - 1).takeIf { it >= 0 } else null
        val updatedHeaders = buildHeaderLabels(preview.rawRows, headerRowForLabels, preview.maxColumnCount)

        var emptyRowCount = 0
        val tempRows = mutableListOf<ParsedStudentRow>()

        for (r in startRow until preview.rawRows.size) {
            val rawRow = preview.rawRows[r]
            if (rawRow.all { it.isBlank() }) {
                emptyRowCount++
                continue
            }

            val rowId = "s${preview.sheetIndex}_r$r"
            val previousEdit = preserveEditsByRowId?.get(rowId)

            val rawName = previousEdit?.name ?: (nameCol?.let { rawRow.getOrNull(it)?.trim() } ?: "")
            val rawNis = previousEdit?.nis ?: (nisCol?.let { rawRow.getOrNull(it)?.trim() } ?: "")
            val rawGender = previousEdit?.gender ?: (genderCol?.let { normalizeGender(rawRow.getOrNull(it).orEmpty()) } ?: "L")

            tempRows.add(
                ParsedStudentRow(
                    id = rowId,
                    excelRowNumber = r + 1,
                    nis = rawNis,
                    name = rawName,
                    gender = rawGender,
                    rawValues = rawRow,
                    issues = emptyList(),
                    isSelected = previousEdit?.isSelected ?: true,
                    isFixed = previousEdit?.isFixed ?: false
                )
            )
        }

        // Detect empty names and duplicates across the sheet and target class
        val seenNames = mutableSetOf<String>()
        val seenNis = mutableSetOf<String>()
        var emptyNameCount = 0
        var duplicateCount = 0

        val validatedRows = tempRows.map { row ->
            val issues = mutableListOf<ImportRowIssueType>()
            val normName = normalizeNameKey(row.name)
            val normNis = normalizeNisKey(row.nis)

            if (normName.isEmpty()) {
                issues.add(ImportRowIssueType.EMPTY_NAME)
                emptyNameCount++
            } else {
                if (normName in seenNames) {
                    issues.add(ImportRowIssueType.DUPLICATE_IN_FILE)
                }
                if (checkAgainstExisting && normName in existingNames) {
                    issues.add(ImportRowIssueType.DUPLICATE_IN_CLASS)
                }
                seenNames.add(normName)
            }

            if (normNis.isNotEmpty()) {
                if (normNis in seenNis) {
                    issues.add(ImportRowIssueType.DUPLICATE_NIS_IN_FILE)
                }
                if (checkAgainstExisting && normNis in existingNis) {
                    issues.add(ImportRowIssueType.DUPLICATE_NIS_IN_CLASS)
                }
                seenNis.add(normNis)
            }

            val isDup = issues.any {
                it == ImportRowIssueType.DUPLICATE_IN_FILE ||
                    it == ImportRowIssueType.DUPLICATE_NIS_IN_FILE ||
                    it == ImportRowIssueType.DUPLICATE_IN_CLASS ||
                    it == ImportRowIssueType.DUPLICATE_NIS_IN_CLASS
            }
            if (isDup) duplicateCount++

            // Auto-deselect rows with empty names unless explicitly fixed/selected by user
            val defaultSelected = if (preserveEditsByRowId?.containsKey(row.id) == true) {
                if (normName.isEmpty()) false else row.isSelected
            } else {
                when {
                    normName.isEmpty() -> false
                    ImportRowIssueType.DUPLICATE_IN_FILE in issues -> false
                    effectiveConflictAction == SheetConflictAction.MERGE_SKIP_DUPLICATES &&
                        (ImportRowIssueType.DUPLICATE_IN_CLASS in issues || ImportRowIssueType.DUPLICATE_NIS_IN_CLASS in issues) -> false
                    else -> true
                }
            }

            row.copy(issues = issues, isSelected = defaultSelected)
        }

        return preview.copy(
            existingClassId = matchedClass?.id,
            existingClassName = matchedClass?.name,
            conflictAction = effectiveConflictAction,
            availableHeaders = updatedHeaders,
            parsedRows = validatedRows,
            emptyRowCount = emptyRowCount,
            emptyNameCount = emptyNameCount,
            duplicateCount = duplicateCount
        )
    }

    /**
     * Re-validates a sheet preview keeping user manual row edits & selections intact.
     */
    fun revalidateEditedRows(
        preview: SheetImportPreview,
        existingClasses: List<SchoolClass>,
        existingStudentsByClass: Map<Long, List<Student>>,
        isSingleClassTarget: Boolean = false
    ): SheetImportPreview {
        val editsMap = preview.parsedRows.associateBy { it.id }
        return recomputeSheetPreview(
            preview = preview,
            existingClasses = existingClasses,
            existingStudentsByClass = existingStudentsByClass,
            isSingleClassTarget = isSingleClassTarget,
            preserveEditsByRowId = editsMap
        )
    }
}
