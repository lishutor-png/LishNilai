package com.example.util

import android.content.Context
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Pure Kotlin offline OOXML (.xlsx) template generator for LishNilai student import.
 *
 * Produces a valid multi-sheet Excel workbook accepted by Microsoft Excel, Google Sheets,
 * LibreOffice Calc, WPS Office, and LishNilai's own [XlsxWorkbookReader].
 * Zero external dependencies.
 */
object XlsxTemplateWriter {

    const val DEFAULT_TEMPLATE_FILE_NAME = "Template_Import_Siswa_LishNilai.xlsx"
    const val XLSX_MIME_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

    private data class TemplateSheet(
        val name: String,
        val columnWidths: List<Double>,
        val rows: List<List<StyledCell>>
    )

    private data class StyledCell(
        val text: String,
        val styleIndex: Int
    )

    private const val STYLE_BODY = 0
    private const val STYLE_HEADER = 1
    private const val STYLE_TITLE = 2
    private const val STYLE_CELL_BORDERED = 3
    private const val STYLE_CELL_CENTER = 4

    fun buildStudentImportTemplateBytes(): ByteArray {
        val out = ByteArrayOutputStream()
        writeStudentImportTemplateToStream(out)
        return out.toByteArray()
    }

    fun createTemplateFileInCache(context: Context): File {
        val reportsDir = File(context.cacheDir, "reports")
        if (!reportsDir.exists()) reportsDir.mkdirs()
        val file = File(reportsDir, DEFAULT_TEMPLATE_FILE_NAME)
        FileOutputStream(file).use { out ->
            writeStudentImportTemplateToStream(out)
            out.flush()
        }
        return file
    }

    fun writeStudentImportTemplateToStream(outputStream: OutputStream) {
        val sheets = buildTemplateSheets()
        ZipOutputStream(outputStream).use { zos ->
            writeEntry(zos, "[Content_Types].xml", buildContentTypesXml(sheets.size))
            writeEntry(zos, "_rels/.rels", buildRootRelsXml())
            writeEntry(zos, "xl/workbook.xml", buildWorkbookXml(sheets))
            writeEntry(zos, "xl/_rels/workbook.xml.rels", buildWorkbookRelsXml(sheets.size))
            writeEntry(zos, "xl/styles.xml", buildStylesXml())
            sheets.forEachIndexed { idx, sheet ->
                writeEntry(zos, "xl/worksheets/sheet${idx + 1}.xml", buildWorksheetXml(sheet))
            }
        }
    }

    private fun buildTemplateSheets(): List<TemplateSheet> {
        val studentHeaders = listOf(
            StyledCell("No", STYLE_HEADER),
            StyledCell("NIS", STYLE_HEADER),
            StyledCell("Nama Siswa", STYLE_HEADER),
            StyledCell("L/P", STYLE_HEADER)
        )

        val sheet1Rows = listOf(
            studentHeaders,
            listOf(
                StyledCell("1", STYLE_CELL_CENTER),
                StyledCell("25001", STYLE_CELL_CENTER),
                StyledCell("Anis Rahmawati", STYLE_CELL_BORDERED),
                StyledCell("P", STYLE_CELL_CENTER)
            ),
            listOf(
                StyledCell("2", STYLE_CELL_CENTER),
                StyledCell("25002", STYLE_CELL_CENTER),
                StyledCell("Danis Pratama", STYLE_CELL_BORDERED),
                StyledCell("L", STYLE_CELL_CENTER)
            ),
            listOf(
                StyledCell("3", STYLE_CELL_CENTER),
                StyledCell("25003", STYLE_CELL_CENTER),
                StyledCell("Nisa Salsabila", STYLE_CELL_BORDERED),
                StyledCell("P", STYLE_CELL_CENTER)
            )
        )

        val sheet2Rows = listOf(
            studentHeaders,
            listOf(
                StyledCell("1", STYLE_CELL_CENTER),
                StyledCell("25101", STYLE_CELL_CENTER),
                StyledCell("Denisa Putri", STYLE_CELL_BORDERED),
                StyledCell("P", STYLE_CELL_CENTER)
            ),
            listOf(
                StyledCell("2", STYLE_CELL_CENTER),
                StyledCell("25102", STYLE_CELL_CENTER),
                StyledCell("Raka Wijaya", STYLE_CELL_BORDERED),
                StyledCell("L", STYLE_CELL_CENTER)
            )
        )

        val guideRows = listOf(
            listOf(StyledCell("PANDUAN PENGISIAN TEMPLATE IMPORT SISWA LISHNILAI", STYLE_TITLE)),
            listOf(StyledCell("", STYLE_BODY)),
            listOf(StyledCell("No", STYLE_HEADER), StyledCell("Aturan / Langkah", STYLE_HEADER)),
            listOf(
                StyledCell("1", STYLE_CELL_CENTER),
                StyledCell(
                    "Gunakan format nama sheet \"Nama Kelas - Mata Pelajaran\" (contoh: X RPL 1 - Matematika) agar kelas dan mapel otomatis terdeteksi.",
                    STYLE_CELL_BORDERED
                )
            ),
            listOf(
                StyledCell("2", STYLE_CELL_CENTER),
                StyledCell(
                    "Biarkan baris pertama berisi judul kolom: No, NIS, Nama Siswa, dan L/P. Anda boleh menambahkan beberapa sheet untuk kelas berbeda.",
                    STYLE_CELL_BORDERED
                )
            ),
            listOf(
                StyledCell("3", STYLE_CELL_CENTER),
                StyledCell(
                    "Kolom NIS boleh dikosongkan (otomatis dibuat oleh aplikasi). Kolom Nama Siswa wajib diisi lengkap.",
                    STYLE_CELL_BORDERED
                )
            ),
            listOf(
                StyledCell("4", STYLE_CELL_CENTER),
                StyledCell(
                    "Kolom L/P diisi dengan huruf L (Laki-laki) atau P (Perempuan).",
                    STYLE_CELL_BORDERED
                )
            ),
            listOf(
                StyledCell("5", STYLE_CELL_CENTER),
                StyledCell(
                    "Hapus atau ganti baris contoh siswa (Anis, Danis, Nisa, Denisa, Raka) dengan data siswa asli sebelum mengimpor.",
                    STYLE_CELL_BORDERED
                )
            ),
            listOf(
                StyledCell("6", STYLE_CELL_CENTER),
                StyledCell(
                    "Simpan file sebagai Excel Workbook (.xlsx) tanpa kata sandi. Hindari format lama (.xls) atau file terproteksi.",
                    STYLE_CELL_BORDERED
                )
            ),
            listOf(
                StyledCell("7", STYLE_CELL_CENTER),
                StyledCell(
                    "Saat preview impor muncul di LishNilai, hapus centang pada sheet \"Petunjuk\" atau hapus sheet ini sebelum menyimpan.",
                    STYLE_CELL_BORDERED
                )
            )
        )

        return listOf(
            TemplateSheet(
                name = "X RPL 1 - Matematika",
                columnWidths = listOf(8.0, 16.0, 34.0, 10.0),
                rows = sheet1Rows
            ),
            TemplateSheet(
                name = "X RPL 2 - Informatika",
                columnWidths = listOf(8.0, 16.0, 34.0, 10.0),
                rows = sheet2Rows
            ),
            TemplateSheet(
                name = "Petunjuk",
                columnWidths = listOf(8.0, 82.0),
                rows = guideRows
            )
        )
    }

    private fun writeEntry(zos: ZipOutputStream, path: String, content: String) {
        val entry = ZipEntry(path)
        zos.putNextEntry(entry)
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }

    private fun buildContentTypesXml(sheetCount: Int): String {
        val sheetOverrides = (1..sheetCount).joinToString("\n") { idx ->
            """  <Override PartName="/xl/worksheets/sheet$idx.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>"""
        }
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
  <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
  <Default Extension="xml" ContentType="application/xml"/>
  <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>
  <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>
$sheetOverrides
</Types>"""
    }

    private fun buildRootRelsXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
  <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>
</Relationships>"""

    private fun buildWorkbookXml(sheets: List<TemplateSheet>): String {
        val sheetXml = sheets.mapIndexed { idx, sheet ->
            val escapedName = escapeXml(sheet.name)
            """    <sheet name="$escapedName" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>"""
        }.joinToString("\n")

        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
  <sheets>
$sheetXml
  </sheets>
</workbook>"""
    }

    private fun buildWorkbookRelsXml(sheetCount: Int): String {
        val sheetRels = (1..sheetCount).joinToString("\n") { idx ->
            """  <Relationship Id="rId$idx" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet$idx.xml"/>"""
        }
        val stylesRelId = sheetCount + 1
        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
$sheetRels
  <Relationship Id="rId$stylesRelId" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>
</Relationships>"""
    }

    private fun buildStylesXml(): String = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <fonts count="3">
    <font><sz val="11"/><color rgb="FF000D37"/><name val="Calibri"/></font>
    <font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font>
    <font><b/><sz val="12"/><color rgb="FF06328F"/><name val="Calibri"/></font>
  </fonts>
  <fills count="4">
    <fill><patternFill patternType="none"/></fill>
    <fill><patternFill patternType="gray125"/></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FF06328F"/></patternFill></fill>
    <fill><patternFill patternType="solid"><fgColor rgb="FFEEF3FC"/></patternFill></fill>
  </fills>
  <borders count="2">
    <border><left/><right/><top/><bottom/><diagonal/></border>
    <border>
      <left style="thin"><color rgb="FF97ADDE"/></left>
      <right style="thin"><color rgb="FF97ADDE"/></right>
      <top style="thin"><color rgb="FF97ADDE"/></top>
      <bottom style="thin"><color rgb="FF97ADDE"/></bottom>
      <diagonal/>
    </border>
  </borders>
  <cellStyleXfs count="1">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0"/>
  </cellStyleXfs>
  <cellXfs count="5">
    <xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0" applyAlignment="1"><alignment vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="2" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="left" vertical="center" wrapText="1"/></xf>
    <xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1"><alignment horizontal="center" vertical="center" wrapText="1"/></xf>
  </cellXfs>
  <cellStyles count="1">
    <cellStyle name="Normal" xfId="0" builtinId="0"/>
  </cellStyles>
</styleSheet>"""

    private fun buildWorksheetXml(sheet: TemplateSheet): String {
        val colsXml = sheet.columnWidths.mapIndexed { idx, width ->
            """    <col min="${idx + 1}" max="${idx + 1}" width="$width" customWidth="1"/>"""
        }.joinToString("\n")

        val rowsXml = sheet.rows.mapIndexed { rIdx, row ->
            val rowNum = rIdx + 1
            val isGuideSheet = sheet.name == "Petunjuk"
            val heightAttr = when {
                isGuideSheet && rIdx == 0 -> """ ht="28" customHeight="1""""
                isGuideSheet && rIdx >= 3 -> """ ht="30" customHeight="1""""
                rIdx == 0 -> """ ht="24" customHeight="1""""
                else -> """ ht="20" customHeight="1""""
            }
            val cellsXml = row.mapIndexed { cIdx, cell ->
                val ref = "${toColumnLetter(cIdx)}$rowNum"
                val escaped = escapeXml(cell.text)
                """      <c r="$ref" s="${cell.styleIndex}" t="inlineStr"><is><t xml:space="preserve">$escaped</t></is></c>"""
            }.joinToString("\n")
            """    <row r="$rowNum"$heightAttr>
$cellsXml
    </row>"""
        }.joinToString("\n")

        val maxRow = sheet.rows.size.coerceAtLeast(1)
        val maxCol = sheet.columnWidths.size.coerceAtLeast(1)
        val dimRef = "A1:${toColumnLetter(maxCol - 1)}$maxRow"

        return """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
  <dimension ref="$dimRef"/>
  <sheetViews>
    <sheetView workbookViewId="0"/>
  </sheetViews>
  <cols>
$colsXml
  </cols>
  <sheetData>
$rowsXml
  </sheetData>
</worksheet>"""
    }

    private fun toColumnLetter(zeroBasedIndex: Int): String {
        var idx = zeroBasedIndex + 1
        val sb = StringBuilder()
        while (idx > 0) {
            val rem = (idx - 1) % 26
            sb.append(('A'.code + rem).toChar())
            idx = (idx - 1) / 26
        }
        return sb.reverse().toString()
    }

    private fun escapeXml(input: String): String {
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                '&' -> sb.append("&amp;")
                '<' -> sb.append("&lt;")
                '>' -> sb.append("&gt;")
                '"' -> sb.append("&quot;")
                '\'' -> sb.append("&apos;")
                else -> if (ch.code >= 0x20 || ch == '\t' || ch == '\n' || ch == '\r') {
                    sb.append(ch)
                }
            }
        }
        return sb.toString()
    }
}
