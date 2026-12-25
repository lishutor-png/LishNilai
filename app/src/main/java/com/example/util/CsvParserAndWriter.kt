package com.example.util

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * RFC 4180-compliant CSV parser and spreadsheet-safe CSV writer.
 *
 * Features:
 * - Encoding detection: UTF-8 BOM, UTF-16LE/BE BOM, strict UTF-8 with Windows-1252/ISO-8859-1 fallback.
 * - Smart delimiter auto-detection (comma, semicolon, tab) ignoring delimiters inside quotes.
 * - Supports quoted values containing commas/semicolons, escaped quotes (""), and embedded newlines.
 * - CSV formula injection neutralization for Excel/LibreOffice/Sheets exports.
 */
object CsvParserAndWriter {

    private val UTF8_BOM = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
    private val UTF16_LE_BOM = byteArrayOf(0xFF.toByte(), 0xFE.toByte())
    private val UTF16_BE_BOM = byteArrayOf(0xFE.toByte(), 0xFF.toByte())
    private val FORMULA_PREFIXES = charArrayOf('=', '+', '-', '@', '\t', '\r')

    /**
     * Decodes raw CSV bytes accurately for Indonesian names & Excel exports.
     */
    fun decodeBytes(bytes: ByteArray): String {
        if (bytes.isEmpty()) return ""
        return when {
            bytes.size >= 3 &&
                bytes[0] == UTF8_BOM[0] &&
                bytes[1] == UTF8_BOM[1] &&
                bytes[2] == UTF8_BOM[2] -> String(bytes, 3, bytes.size - 3, Charsets.UTF_8)

            bytes.size >= 2 &&
                bytes[0] == UTF16_LE_BOM[0] &&
                bytes[1] == UTF16_LE_BOM[1] -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)

            bytes.size >= 2 &&
                bytes[0] == UTF16_BE_BOM[0] &&
                bytes[1] == UTF16_BE_BOM[1] -> String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)

            else -> {
                try {
                    val decoder = Charsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)
                    decoder.decode(ByteBuffer.wrap(bytes)).toString()
                } catch (_: CharacterCodingException) {
                    val fallback = runCatching { Charset.forName("windows-1252") }.getOrElse { Charsets.ISO_8859_1 }
                    String(bytes, fallback)
                }
            }
        }
    }

    /**
     * Parses CSV text into a rectangular list of rows (preserving empty rows/cells properly).
     */
    fun parseToRows(rawContent: String, forcedDelimiter: Char? = null): List<List<String>> {
        val cleaned = rawContent.removePrefix("\uFEFF")
        if (cleaned.isEmpty()) return emptyList()

        val delimiter = forcedDelimiter ?: detectDelimiter(cleaned)
        val rows = mutableListOf<List<String>>()
        val currentRow = mutableListOf<String>()
        val currentField = StringBuilder()

        var inQuotes = false
        var i = 0
        val len = cleaned.length

        while (i < len) {
            val ch = cleaned[i]
            if (inQuotes) {
                if (ch == '"') {
                    if (i + 1 < len && cleaned[i + 1] == '"') {
                        currentField.append('"')
                        i += 2
                    } else {
                        inQuotes = false
                        i++
                    }
                } else {
                    currentField.append(ch)
                    i++
                }
            } else {
                when (ch) {
                    '"' -> {
                        if (currentField.isEmpty()) {
                            inQuotes = true
                        } else {
                            // Literal quote inside unquoted field
                            currentField.append(ch)
                        }
                        i++
                    }
                    delimiter -> {
                        currentRow.add(currentField.toString())
                        currentField.setLength(0)
                        i++
                    }
                    '\r' -> {
                        currentRow.add(currentField.toString())
                        currentField.setLength(0)
                        rows.add(currentRow.toList())
                        currentRow.clear()
                        if (i + 1 < len && cleaned[i + 1] == '\n') i += 2 else i++
                    }
                    '\n' -> {
                        currentRow.add(currentField.toString())
                        currentField.setLength(0)
                        rows.add(currentRow.toList())
                        currentRow.clear()
                        i++
                    }
                    else -> {
                        currentField.append(ch)
                        i++
                    }
                }
            }
        }

        // Flush trailing field/row if non-empty or if line ended with a delimiter
        if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
            currentRow.add(currentField.toString())
            rows.add(currentRow.toList())
        }

        // Trim trailing completely empty rows caused by trailing newline
        while (rows.isNotEmpty() && rows.last().all { it.isBlank() }) {
            rows.removeAt(rows.lastIndex)
        }

        // Normalize row widths
        val maxCols = rows.maxOfOrNull { it.size } ?: 0
        if (maxCols == 0) return emptyList()
        return rows.map { row ->
            if (row.size == maxCols) row else row + List(maxCols - row.size) { "" }
        }
    }

    /**
     * Counts candidate delimiters outside quoted fields across the first 10 non-empty lines.
     */
    internal fun detectDelimiter(content: String): Char {
        val candidates = listOf(';', ',', '\t')
        val sampleLines = content.lineSequence()
            .filter { it.isNotBlank() }
            .take(10)
            .toList()
        if (sampleLines.isEmpty()) return ','

        // Respect Excel "sep=X" hint line if present
        val firstLine = sampleLines.first().trim()
        if (firstLine.startsWith("sep=", ignoreCase = true) && firstLine.length == 5) {
            val hint = firstLine[4]
            if (hint in candidates) return hint
        }

        val scores = candidates.associateWith { delim ->
            var totalCount = 0
            for (line in sampleLines) {
                var inQuotes = false
                for (ch in line) {
                    if (ch == '"') inQuotes = !inQuotes
                    else if (!inQuotes && ch == delim) totalCount++
                }
            }
            totalCount
        }

        val best = scores.maxByOrNull { it.value }
        return if (best != null && best.value > 0) best.key else ','
    }

    /**
     * Escapes a single CSV field following RFC 4180 and optionally neutralizes formula injection
     * (values beginning with '=', '+', '-', '@', tab, or CR are prefixed with a single quote).
     */
    fun escapeCsvField(
        value: String,
        delimiter: Char = ';',
        preventFormulaInjection: Boolean = true
    ): String {
        val neutralized = if (preventFormulaInjection && needsFormulaNeutralization(value)) {
            "'$value"
        } else {
            value
        }

        val mustQuote = neutralized.indexOf(delimiter) >= 0 ||
            neutralized.indexOf('"') >= 0 ||
            neutralized.indexOf('\n') >= 0 ||
            neutralized.indexOf('\r') >= 0

        return if (mustQuote) {
            "\"${neutralized.replace("\"", "\"\"")}\""
        } else {
            neutralized
        }
    }

    /**
     * Escapes a numeric score cell without formula-prefixing negative numbers like "-5.0"
     * or standalone empty dash "-".
     */
    fun escapeNumericOrEmptyCsvField(
        value: String,
        delimiter: Char = ';'
    ): String {
        if (value.isEmpty() || value == "-") return escapeCsvField(value, delimiter, preventFormulaInjection = false)
        val parsed = value.toDoubleOrNull()
        if (parsed != null && parsed.isFinite()) {
            return escapeCsvField(value, delimiter, preventFormulaInjection = false)
        }
        return escapeCsvField(value, delimiter, preventFormulaInjection = true)
    }

    internal fun needsFormulaNeutralization(value: String): Boolean {
        if (value.isEmpty()) return false
        val first = value[0]
        if (first in FORMULA_PREFIXES) return true
        // Also guard leading whitespace followed by dangerous formula characters
        val trimmedStart = value.trimStart()
        return trimmedStart.isNotEmpty() && trimmedStart[0] in charArrayOf('=', '+', '-', '@')
    }

    fun formatCsvRow(
        cells: List<String>,
        delimiter: Char = ';',
        preventFormulaInjection: Boolean = true
    ): String {
        return cells.joinToString(delimiter.toString()) {
            escapeCsvField(it, delimiter, preventFormulaInjection)
        }
    }
}
