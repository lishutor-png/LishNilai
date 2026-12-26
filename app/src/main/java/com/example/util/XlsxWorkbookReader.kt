package com.example.util

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.StringReader
import java.math.BigDecimal
import java.net.URLDecoder
import java.util.Locale
import java.util.zip.ZipFile
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory

/**
 * Pure Kotlin/Android offline OOXML (.xlsx) multi-sheet workbook reader.
 *
 * Uses built-in java.util.zip.ZipFile (on a bounded temp file) + javax.xml.parsers.SAXParserFactory:
 * - Zero external dependencies & zero APK bloat.
 * - Avoids loading the entire .xlsx archive (e.g. embedded media/styles/themes) into heap memory.
 * - Handles real-world Excel / Google Sheets / WPS ZIP central directories and data descriptors.
 * - Sanitizes UTF-8 BOM and illegal XML 1.0 control characters before parsing.
 * - Full compatibility with Android API 24-36+ and Robolectric/JVM tests.
 */
object XlsxWorkbookReader {

    const val MAX_IMPORT_FILE_BYTES = 25 * 1024 * 1024L // 25 MB compressed input limit
    private const val MAX_ENTRY_BYTES = 15 * 1024 * 1024L // 15 MB per XML entry
    private const val MAX_TOTAL_BYTES = 50 * 1024 * 1024L // 50 MB total uncompressed XML safeguard
    private const val MAX_SHEETS = 100
    private const val MAX_ROWS_PER_SHEET = 20_000
    private const val MAX_COLS_PER_ROW = 256
    private const val MAX_NUMERIC_PLAIN_LENGTH = 128
    private const val MAX_NUMERIC_MAGNITUDE = 100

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
        val lower = fileName.lowercase(Locale.ROOT)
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
     * Copies an input stream to a destination file with a strict byte ceiling.
     * Throws [XlsxReadException] if the file exceeds [maxBytes].
     */
    fun copyStreamToTempFile(
        inputStream: InputStream,
        destination: File,
        maxBytes: Long = MAX_IMPORT_FILE_BYTES
    ): Long {
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        FileOutputStream(destination).use { out ->
            while (true) {
                val read = inputStream.read(buffer)
                if (read == -1) break
                if (read == 0) continue
                total += read
                if (total > maxBytes) {
                    throw XlsxReadException(
                        "Ukuran file terlalu besar (maksimal ${maxBytes / (1024 * 1024)} MB). " +
                            "Hapus gambar atau objek berat di Excel lalu coba lagi."
                    )
                }
                out.write(buffer, 0, read)
            }
            out.flush()
        }
        return total
    }

    /**
     * Reads all sheets from an .xlsx InputStream safely offline via a bounded temp file.
     */
    fun readWorkbook(
        inputStream: InputStream,
        fileName: String = "workbook.xlsx"
    ): RawSpreadsheetWorkbook {
        val tempFile = File.createTempFile("lishnilai_xlsx_", ".tmp")
        return try {
            val size = copyStreamToTempFile(inputStream, tempFile, MAX_IMPORT_FILE_BYTES)
            if (size == 0L) {
                throw XlsxReadException("File Excel kosong atau tidak dapat dibaca.")
            }
            readWorkbookFromFile(tempFile, fileName)
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    /**
     * Reads all sheets from a local .xlsx File using [ZipFile] so only relevant XML entries
     * are decompressed into memory.
     */
    fun readWorkbookFromFile(
        file: File,
        fileName: String = file.name.ifBlank { "workbook.xlsx" }
    ): RawSpreadsheetWorkbook {
        if (!file.exists() || file.length() == 0L) {
            throw XlsxReadException("File Excel kosong atau tidak dapat dibaca.")
        }
        if (file.length() > MAX_IMPORT_FILE_BYTES) {
            throw XlsxReadException(
                "Ukuran file terlalu besar (maksimal ${MAX_IMPORT_FILE_BYTES / (1024 * 1024)} MB). " +
                    "Kurangi ukuran file Excel lalu coba lagi."
            )
        }

        val header = readHeaderBytes(file, 8)
        if (isLegacyXlsBytes(header)) {
            throw XlsxReadException(
                "Format Excel lama (.xls) atau file terproteksi sandi tidak didukung. " +
                    "Buka di Excel lalu simpan ulang sebagai .xlsx tanpa kata sandi."
            )
        }
        if (!isZipOrXlsxBytes(header)) {
            throw XlsxReadException(
                "File bukan format Excel (.xlsx) yang valid. Pastikan file berekstensi .xlsx dan tidak rusak."
            )
        }

        val entries = linkedMapOf<String, ByteArray>()
        var totalRead = 0L

        try {
            ZipFile(file).use { zipFile ->
                val enumeration = zipFile.entries()
                while (enumeration.hasMoreElements()) {
                    val entry = enumeration.nextElement()
                    if (entry.isDirectory) continue

                    val normalizedLower = normalizeZipPath(entry.name).lowercase(Locale.ROOT)
                    if (!isRelevantXmlEntry(normalizedLower)) continue

                    if (entry.size > MAX_ENTRY_BYTES) {
                        throw XlsxReadException("Salah satu bagian XML Excel terlalu besar (maksimal 15 MB).")
                    }

                    zipFile.getInputStream(entry).use { entryStream ->
                        val data = readBoundedBytes(entryStream, MAX_ENTRY_BYTES)
                        totalRead += data.size
                        if (totalRead > MAX_TOTAL_BYTES) {
                            throw XlsxReadException("Ukuran data XML Excel melebihi batas aman (50 MB).")
                        }
                        entries[normalizedLower] = data
                    }
                }
            }
        } catch (e: XlsxReadException) {
            throw e
        } catch (e: OutOfMemoryError) {
            throw XlsxReadException("Memori perangkat tidak cukup untuk membaca file Excel ini.", e)
        } catch (e: Exception) {
            throw XlsxReadException(
                "File .xlsx rusak atau tidak dapat dibuka: ${e.message ?: "format tidak dikenal"}",
                e
            )
        }

        val workbookBytes = entries["xl/workbook.xml"]
            ?: throw XlsxReadException("Struktur file Excel tidak lengkap (xl/workbook.xml tidak ditemukan).")

        val relsBytes = entries["xl/_rels/workbook.xml.rels"]
            ?: throw XlsxReadException("Struktur relasi sheet Excel tidak ditemukan (workbook.xml.rels).")

        val sharedStrings = entries["xl/sharedstrings.xml"]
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
            val resolvedLower = resolveWorksheetPath(rawTarget)?.lowercase(Locale.ROOT)
            val sheetBytes = resolvedLower?.let { entries[it] }
                ?: entries["xl/worksheets/sheet${idx + 1}.xml"]

            if (sheetBytes != null) {
                val rows = parseWorksheet(sheetBytes, sharedStrings, ref.name.ifBlank { "Sheet ${idx + 1}" })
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

    private fun readHeaderBytes(file: File, count: Int): ByteArray {
        val buffer = ByteArray(count)
        return file.inputStream().use { input ->
            var offset = 0
            while (offset < count) {
                val read = input.read(buffer, offset, count - offset)
                if (read == -1) break
                if (read > 0) offset += read
            }
            if (offset == count) buffer else buffer.copyOf(offset)
        }
    }

    private fun isRelevantXmlEntry(lowerPath: String): Boolean {
        return lowerPath == "xl/workbook.xml" ||
            lowerPath == "xl/_rels/workbook.xml.rels" ||
            lowerPath == "xl/sharedstrings.xml" ||
            (lowerPath.startsWith("xl/worksheets/") && lowerPath.endsWith(".xml"))
    }

    private fun normalizeZipPath(raw: String): String {
        return raw.replace('\\', '/').trimStart('/')
    }

    internal fun resolveWorksheetPath(target: String?): String? {
        if (target.isNullOrBlank()) return null
        val decoded = decodePercentPath(target)
        val cleaned = decoded.replace('\\', '/').trim()
        val combined = when {
            cleaned.startsWith("/") -> cleaned.trimStart('/')
            cleaned.startsWith("xl/", ignoreCase = true) -> cleaned
            cleaned.startsWith("../") -> cleaned.removePrefix("../")
            else -> "xl/$cleaned"
        }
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

    private fun decodePercentPath(raw: String): String {
        if (!raw.contains('%')) return raw
        return runCatching {
            URLDecoder.decode(raw.replace("+", "%2B"), Charsets.UTF_8.name())
        }.getOrDefault(raw)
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

    /**
     * Strips UTF-8 BOM and illegal XML 1.0 control characters so SAX parsers on Android/Harmony
     * do not crash when reading Excel files exported by WPS Office, Google Sheets, or legacy tools.
     */
    internal fun sanitizeXmlToInputSource(xmlBytes: ByteArray): InputSource {
        val offset = if (
            xmlBytes.size >= 3 &&
            xmlBytes[0] == 0xEF.toByte() &&
            xmlBytes[1] == 0xBB.toByte() &&
            xmlBytes[2] == 0xBF.toByte()
        ) 3 else 0

        val rawText = String(xmlBytes, offset, xmlBytes.size - offset, Charsets.UTF_8)
        var needsSanitize = false
        for (ch in rawText) {
            if (isIllegalXmlChar(ch)) {
                needsSanitize = true
                break
            }
        }
        if (!needsSanitize) {
            return InputSource(ByteArrayInputStream(xmlBytes, offset, xmlBytes.size - offset))
        }

        val cleaned = StringBuilder(rawText.length)
        for (ch in rawText) {
            if (!isIllegalXmlChar(ch)) {
                cleaned.append(ch)
            }
        }
        return InputSource(StringReader(cleaned.toString()))
    }

    private fun isIllegalXmlChar(ch: Char): Boolean {
        val code = ch.code
        return code == 0x00 ||
            (code in 0x01..0x08) ||
            code == 0x0B ||
            code == 0x0C ||
            (code in 0x0E..0x1F)
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val strings = mutableListOf<String>()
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

        try {
            val parser = createSafeSaxParserFactory().newSAXParser()
            parser.parse(sanitizeXmlToInputSource(xmlBytes), handler)
        } catch (e: OutOfMemoryError) {
            throw XlsxReadException("Memori tidak cukup saat membaca daftar teks (sharedStrings) Excel.", e)
        } catch (e: Exception) {
            throw XlsxReadException(
                "Data teks di dalam file Excel rusak (sharedStrings.xml): ${e.message ?: "format XML tidak valid"}",
                e
            )
        }
        return strings
    }

    private fun parseWorkbookRels(xmlBytes: ByteArray): Map<String, String> {
        val rels = linkedMapOf<String, String>()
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

        try {
            val parser = createSafeSaxParserFactory().newSAXParser()
            parser.parse(sanitizeXmlToInputSource(xmlBytes), handler)
        } catch (e: Exception) {
            throw XlsxReadException(
                "Relasi worksheet Excel tidak valid (workbook.xml.rels): ${e.message ?: "format XML tidak valid"}",
                e
            )
        }
        return rels
    }

    private fun parseWorkbookSheets(xmlBytes: ByteArray): List<WorkbookSheetRef> {
        val refs = mutableListOf<WorkbookSheetRef>()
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

        try {
            val parser = createSafeSaxParserFactory().newSAXParser()
            parser.parse(sanitizeXmlToInputSource(xmlBytes), handler)
        } catch (e: Exception) {
            throw XlsxReadException(
                "Daftar sheet Excel rusak (workbook.xml): ${e.message ?: "format XML tidak valid"}",
                e
            )
        }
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

    private fun parseWorksheet(
        xmlBytes: ByteArray,
        sharedStrings: List<String>,
        sheetName: String
    ): List<List<String>> {
        val rowsMap = sortedMapOf<Int, MutableList<Pair<Int, String>>>()
        var maxRowIdx = -1
        var maxColIdx = -1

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

        try {
            val parser = createSafeSaxParserFactory().newSAXParser()
            parser.parse(sanitizeXmlToInputSource(xmlBytes), handler)
        } catch (e: OutOfMemoryError) {
            throw XlsxReadException("Memori tidak cukup saat membaca sheet '$sheetName'.", e)
        } catch (e: Exception) {
            throw XlsxReadException(
                "Isi sheet '$sheetName' rusak atau tidak valid: ${e.message ?: "format XML tidak sesuai"}",
                e
            )
        }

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
     * Guards against extreme exponents (e.g., "1E999999999") that could cause ArithmeticException or OOM.
     * Preserves non-numeric strings as-is.
     */
    internal fun formatExcelNumericValue(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > MAX_NUMERIC_PLAIN_LENGTH) return raw
        return try {
            val bd = BigDecimal(trimmed)
            val stripped = bd.stripTrailingZeros()
            val scale = stripped.scale()
            val precision = stripped.precision()
            val integerDigits = precision - scale
            if (kotlin.math.abs(scale) > MAX_NUMERIC_MAGNITUDE ||
                kotlin.math.abs(integerDigits) > MAX_NUMERIC_MAGNITUDE
            ) {
                trimmed
            } else {
                val plain = stripped.toPlainString()
                if (plain.length > MAX_NUMERIC_PLAIN_LENGTH) trimmed else plain
            }
        } catch (_: ArithmeticException) {
            trimmed
        } catch (_: NumberFormatException) {
            raw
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
            if (read == -1) break
            if (read == 0) continue
            total += read
            if (total > maxBytes) {
                throw XlsxReadException("Ukuran file melebihi batas aman pemrosesan.")
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
