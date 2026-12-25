package com.example.util

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.math.BigDecimal
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory

/**
 * Pure Kotlin/Android offline OOXML (.xlsx) multi-sheet workbook reader.
 *
 * Uses built-in java.util.zip.ZipInputStream + javax.xml.parsers.SAXParserFactory:
 * - Zero external dependencies & zero APK bloat.
 * - Full compatibility with AGP 9.1.1, Kotlin 2.2.10, Android API 24-36+, and Robolectric/JVM tests.
 * - Reads real .xlsx OOXML ZIP packages (never treats .xlsx as CSV).
 * - Preserves sparse columns/rows via exact Excel cell coordinates (e.g., A1, C5, AA12).
 * - Supports sharedStrings (including rich text <r><t>), inlineStr, formula string (<v>/<t>),
 *   numeric cells (strips trailing .0 for whole numbers like NIS), booleans, and hidden sheets.
 */
object XlsxWorkbookReader {

    private const val MAX_ENTRY_BYTES = 15 * 1024 * 1024L // 15 MB per XML entry
    private const val MAX_TOTAL_BYTES = 50 * 1024 * 1024L // 50 MB total uncompressed safeguard
    private const val MAX_SHEETS = 100
    private const val MAX_ROWS_PER_SHEET = 20_000
    private const val MAX_COLS_PER_ROW = 256

    private val ZIP_SIGNATURE = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
    private val ZIP_EMPTY_SIGNATURE = byteArrayOf(0x50, 0x4B, 0x05, 0x06)
    private val OLE2_XLS_SIGNATURE = byteArrayOf(
        0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
        0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte()
    )

    class XlsxReadException(message: String, cause: Throwable? = null) : IOException(message, cause)

    private data class WorkbookSheetRef(
        val name: String,
        val relationId: String,
        val isHidden: Boolean
    )

    fun isZipOrXlsxBytes(header: ByteArray): Boolean {
        if (header.size < 4) return false
        return matchesPrefix(header, ZIP_SIGNATURE) || matchesPrefix(header, ZIP_EMPTY_SIGNATURE)
    }

    fun isLegacyXlsBytes(header: ByteArray): Boolean {
        return header.size >= 8 && matchesPrefix(header, OLE2_XLS_SIGNATURE)
    }

    fun isXlsxFileName(fileName: String): Boolean {
        val lower = fileName.lowercase()
        return lower.endsWith(".xlsx") || lower.endsWith(".xlsm")
    }

    private fun matchesPrefix(data: ByteArray, prefix: ByteArray): Boolean {
        if (data.size < prefix.size) return false
        for (i in prefix.indices) {
            if (data[i] != prefix[i]) return false
        }
        return true
    }

    /**
     * Reads all sheets from an .xlsx InputStream safely offline.
     */
    fun readWorkbook(
        inputStream: InputStream,
        fileName: String = "workbook.xlsx"
    ): RawSpreadsheetWorkbook {
        val rawBytes = readBoundedBytes(inputStream, MAX_TOTAL_BYTES)
        if (rawBytes.isEmpty()) {
            throw XlsxReadException("File Excel kosong atau tidak dapat dibaca.")
        }
        if (isLegacyXlsBytes(rawBytes)) {
            throw XlsxReadException(
                "Format Excel lama (.xls) atau file terproteksi sandi tidak didukung. " +
                    "Buka di Excel lalu simpan ulang sebagai .xlsx tanpa kata sandi."
            )
        }
        if (!isZipOrXlsxBytes(rawBytes)) {
            throw XlsxReadException(
                "File bukan format Excel (.xlsx) yang valid. Pastikan file berekstensi .xlsx dan tidak rusak."
            )
        }

        val entries = linkedMapOf<String, ByteArray>()
        var totalRead = 0L

        try {
            ZipInputStream(ByteArrayInputStream(rawBytes)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val normalizedName = normalizeZipPath(entry.name)
                        if (isRelevantXmlEntry(normalizedName)) {
                            val data = readBoundedBytes(zis, MAX_ENTRY_BYTES)
                            totalRead += data.size
                            if (totalRead > MAX_TOTAL_BYTES) {
                                throw XlsxReadException("Ukuran data Excel melebihi batas aman (50 MB).")
                            }
                            entries[normalizedName] = data
                        }
                    }
                    zis.closeEntry()
                    entry = zis.nextEntry
                }
            }
        } catch (e: XlsxReadException) {
            throw e
        } catch (e: Exception) {
            throw XlsxReadException("File .xlsx rusak atau tidak dapat diekstrak: ${e.message}", e)
        }

        val workbookBytes = entries["xl/workbook.xml"]
            ?: throw XlsxReadException("Struktur file Excel tidak lengkap (xl/workbook.xml tidak ditemukan).")

        val relsBytes = entries["xl/_rels/workbook.xml.rels"]
            ?: throw XlsxReadException("Struktur relasi sheet Excel tidak ditemukan (workbook.xml.rels).")

        val sharedStrings = entries["xl/sharedStrings.xml"]
            ?.let { parseSharedStrings(it) }
            ?: emptyList()

        val relTargets = parseWorkbookRels(relsBytes)
        val sheetRefs = parseWorkbookSheets(workbookBytes)

        if (sheetRefs.isEmpty()) {
            throw XlsxReadException("Tidak ada sheet yang ditemukan di dalam file Excel.")
        }
        if (sheetRefs.size > MAX_SHEETS) {
            throw XlsxReadException("Jumlah sheet (${sheetRefs.size}) melebihi batas maksimal ($MAX_SHEETS).")
        }

        val parsedSheets = mutableListOf<RawSpreadsheetSheet>()
        sheetRefs.forEachIndexed { idx, ref ->
            val rawTarget = relTargets[ref.relationId]
            val resolvedPath = resolveWorksheetPath(rawTarget)
            val sheetBytes = resolvedPath?.let { entries[it] }
                ?: entries["xl/worksheets/sheet${idx + 1}.xml"]

            if (sheetBytes != null) {
                val rows = parseWorksheet(sheetBytes, sharedStrings)
                parsedSheets.add(
                    RawSpreadsheetSheet(
                        index = idx,
                        name = ref.name.ifBlank { "Sheet ${idx + 1}" },
                        rows = rows,
                        isHidden = ref.isHidden
                    )
                )
            }
        }

        if (parsedSheets.isEmpty()) {
            throw XlsxReadException("Tidak ada worksheet yang dapat dibaca di file Excel ini.")
        }

        return RawSpreadsheetWorkbook(
            fileType = ImportFileType.XLSX,
            fileName = fileName,
            sheets = parsedSheets
        )
    }

    private fun isRelevantXmlEntry(path: String): Boolean {
        return path == "xl/workbook.xml" ||
            path == "xl/_rels/workbook.xml.rels" ||
            path == "xl/sharedStrings.xml" ||
            (path.startsWith("xl/worksheets/") && path.endsWith(".xml")) ||
            (path.startsWith("xl/chartsheets/") && false)
    }

    private fun normalizeZipPath(raw: String): String {
        return raw.replace('\\', '/').trimStart('/')
    }

    private fun resolveWorksheetPath(target: String?): String? {
        if (target.isNullOrBlank()) return null
        val cleaned = target.replace('\\', '/').trim()
        val combined = when {
            cleaned.startsWith("/") -> cleaned.trimStart('/')
            cleaned.startsWith("xl/") -> cleaned
            cleaned.startsWith("../") -> {
                // Relative to xl/_rels -> go up to root
                cleaned.removePrefix("../")
            }
            else -> "xl/$cleaned"
        }
        // Collapse any remaining ./ or ../ segments
        val parts = mutableListOf<String>()
        combined.split('/').forEach { segment ->
            when {
                segment.isEmpty() || segment == "." -> Unit
                segment == ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.lastIndex)
                else -> parts.add(segment)
            }
        }
        return parts.joinToString("/")
    }

    private fun createSafeSaxParserFactory(): SAXParserFactory {
        val factory = SAXParserFactory.newInstance()
        factory.isNamespaceAware = true
        runCatching { factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        return factory
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val strings = mutableListOf<String>()
        val parser = createSafeSaxParserFactory().newSAXParser()

        val handler = object : DefaultHandler() {
            private var inSi = false
            private var inText = false
            private var phoneticDepth = 0
            private val current = StringBuilder()

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val tag = effectiveLocalName(localName, qName)
                when (tag) {
                    "si" -> {
                        inSi = true
                        current.setLength(0)
                    }
                    "rPh" -> if (inSi) phoneticDepth++
                    "t" -> if (inSi && phoneticDepth == 0) inText = true
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inSi && inText && phoneticDepth == 0) {
                    current.appendRange(ch, start, start + length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = effectiveLocalName(localName, qName)
                when (tag) {
                    "t" -> inText = false
                    "rPh" -> if (phoneticDepth > 0) phoneticDepth--
                    "si" -> {
                        strings.add(current.toString())
                        inSi = false
                        phoneticDepth = 0
                    }
                }
            }
        }

        parser.parse(InputSource(ByteArrayInputStream(xmlBytes)), handler)
        return strings
    }

    private fun parseWorkbookRels(xmlBytes: ByteArray): Map<String, String> {
        val rels = linkedMapOf<String, String>()
        val parser = createSafeSaxParserFactory().newSAXParser()

        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val tag = effectiveLocalName(localName, qName)
                if (tag == "Relationship" && attributes != null) {
                    val id = attributes.getValue("Id")
                    val target = attributes.getValue("Target")
                    if (!id.isNullOrBlank() && !target.isNullOrBlank()) {
                        rels[id] = target
                    }
                }
            }
        }

        parser.parse(InputSource(ByteArrayInputStream(xmlBytes)), handler)
        return rels
    }

    private fun parseWorkbookSheets(xmlBytes: ByteArray): List<WorkbookSheetRef> {
        val refs = mutableListOf<WorkbookSheetRef>()
        val parser = createSafeSaxParserFactory().newSAXParser()

        val handler = object : DefaultHandler() {
            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val tag = effectiveLocalName(localName, qName)
                if (tag == "sheet" && attributes != null) {
                    val name = attributes.getValue("name") ?: ""
                    val rId = findRelationId(attributes) ?: ""
                    val state = attributes.getValue("state") ?: "visible"
                    val isHidden = state.equals("hidden", ignoreCase = true) ||
                        state.equals("veryHidden", ignoreCase = true)
                    refs.add(WorkbookSheetRef(name = name, relationId = rId, isHidden = isHidden))
                }
            }
        }

        parser.parse(InputSource(ByteArrayInputStream(xmlBytes)), handler)
        return refs
    }

    private fun findRelationId(attributes: Attributes): String? {
        for (i in 0 until attributes.length) {
            val local = attributes.getLocalName(i)
            val q = attributes.getQName(i)
            if (local == "id" || q == "r:id" || q.endsWith(":id")) {
                return attributes.getValue(i)
            }
        }
        return null
    }

    private fun parseWorksheet(xmlBytes: ByteArray, sharedStrings: List<String>): List<List<String>> {
        val rowsMap = sortedMapOf<Int, MutableList<Pair<Int, String>>>()
        var maxRowIdx = -1
        var maxColIdx = -1
        val parser = createSafeSaxParserFactory().newSAXParser()

        val handler = object : DefaultHandler() {
            private var currentRowIdx = -1
            private var nextAutoColIdx = 0
            private var currentCellColIdx = 0
            private var currentCellType = ""
            private var inValue = false
            private var inInlineStr = false
            private var inInlineText = false
            private var phoneticDepth = 0
            private val textBuffer = StringBuilder()

            override fun startElement(uri: String?, localName: String?, qName: String?, attributes: Attributes?) {
                val tag = effectiveLocalName(localName, qName)
                when (tag) {
                    "row" -> {
                        val rAttr = attributes?.getValue("r")?.toIntOrNull()
                        currentRowIdx = if (rAttr != null && rAttr > 0) rAttr - 1 else currentRowIdx + 1
                        nextAutoColIdx = 0
                    }
                    "c" -> {
                        val cellRef = attributes?.getValue("r")
                        currentCellColIdx = if (!cellRef.isNullOrBlank()) {
                            parseColumnIndexFromRef(cellRef) ?: nextAutoColIdx
                        } else {
                            nextAutoColIdx
                        }
                        nextAutoColIdx = currentCellColIdx + 1
                        currentCellType = attributes?.getValue("t") ?: ""
                        textBuffer.setLength(0)
                    }
                    "v" -> {
                        inValue = true
                        textBuffer.setLength(0)
                    }
                    "is" -> {
                        inInlineStr = true
                        phoneticDepth = 0
                        textBuffer.setLength(0)
                    }
                    "rPh" -> if (inInlineStr) phoneticDepth++
                    "t" -> if (inInlineStr && phoneticDepth == 0) inInlineText = true
                }
            }

            override fun characters(ch: CharArray, start: Int, length: Int) {
                if (inValue || (inInlineStr && inInlineText && phoneticDepth == 0)) {
                    textBuffer.appendRange(ch, start, start + length)
                }
            }

            override fun endElement(uri: String?, localName: String?, qName: String?) {
                val tag = effectiveLocalName(localName, qName)
                when (tag) {
                    "v" -> inValue = false
                    "t" -> inInlineText = false
                    "rPh" -> if (phoneticDepth > 0) phoneticDepth--
                    "is" -> inInlineStr = false
                    "c" -> {
                        if (currentRowIdx in 0 until MAX_ROWS_PER_SHEET &&
                            currentCellColIdx in 0 until MAX_COLS_PER_ROW
                        ) {
                            val raw = textBuffer.toString()
                            val value = resolveCellValue(currentCellType, raw, sharedStrings)
                            if (value.isNotEmpty()) {
                                val cells = rowsMap.getOrPut(currentRowIdx) { mutableListOf() }
                                cells.add(currentCellColIdx to value)
                                if (currentRowIdx > maxRowIdx) maxRowIdx = currentRowIdx
                                if (currentCellColIdx > maxColIdx) maxColIdx = currentCellColIdx
                            }
                        }
                        currentCellType = ""
                    }
                }
            }
        }

        parser.parse(InputSource(ByteArrayInputStream(xmlBytes)), handler)

        if (maxRowIdx < 0 || maxColIdx < 0) return emptyList()

        // Reconstruct rectangular matrix preserving empty rows & middle empty columns
        val totalCols = (maxColIdx + 1).coerceAtMost(MAX_COLS_PER_ROW)
        val result = ArrayList<List<String>>(maxRowIdx + 1)
        for (r in 0..maxRowIdx) {
            val rowCells = rowsMap[r]
            if (rowCells.isNullOrEmpty()) {
                result.add(List(totalCols) { "" })
            } else {
                val arr = Array(totalCols) { "" }
                for ((colIdx, text) in rowCells) {
                    if (colIdx in 0 until totalCols) {
                        arr[colIdx] = text
                    }
                }
                result.add(arr.toList())
            }
        }
        return result
    }

    private fun resolveCellValue(
        cellType: String,
        rawText: String,
        sharedStrings: List<String>
    ): String {
        return when (cellType) {
            "s" -> {
                val index = rawText.trim().toIntOrNull()
                if (index != null && index in sharedStrings.indices) sharedStrings[index] else ""
            }
            "inlineStr", "str" -> rawText
            "b" -> if (rawText.trim() == "1") "TRUE" else "FALSE"
            "e" -> ""
            else -> formatExcelNumericValue(rawText)
        }
    }

    /**
     * Converts Excel numeric strings cleanly (e.g., "12345.0" or "1.2345E4" -> "12345").
     * Preserves non-numeric strings as-is.
     */
    internal fun formatExcelNumericValue(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return try {
            val bd = BigDecimal(trimmed)
            val stripped = bd.stripTrailingZeros()
            if (stripped.scale() <= 0) {
                stripped.toPlainString()
            } else {
                stripped.toPlainString()
            }
        } catch (_: Exception) {
            raw
        }
    }

    /**
     * Parses Excel column reference like "A1" -> 0, "B12" -> 1, "AA3" -> 26.
     */
    internal fun parseColumnIndexFromRef(cellRef: String): Int? {
        var col = 0
        var foundLetter = false
        for (ch in cellRef) {
            if (ch in 'A'..'Z') {
                foundLetter = true
                col = col * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                foundLetter = true
                col = col * 26 + (ch - 'a' + 1)
            } else {
                break
            }
        }
        return if (foundLetter && col > 0) col - 1 else null
    }

    private fun effectiveLocalName(localName: String?, qName: String?): String {
        if (!localName.isNullOrBlank()) return localName
        if (!qName.isNullOrBlank()) return qName.substringAfter(':')
        return ""
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw XlsxReadException("Ukuran file melebihi batas aman pemrosesan.")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
