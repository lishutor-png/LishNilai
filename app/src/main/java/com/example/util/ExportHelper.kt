package com.example.util

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.widget.Toast
import androidx.core.content.FileProvider
import com.example.data.model.Assessment
import com.example.data.model.RemedialItem
import com.example.data.model.SchoolClass
import com.example.data.model.Student
import com.example.data.model.StudentScore
import com.example.domain.GradingEngine
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ExportHelper {

    data class PdfPagePlan(
        val pageNumber: Int,
        val totalPages: Int,
        val pageWidth: Int,
        val pageHeight: Int,
        val isLandscape: Boolean,
        val bandIndex: Int,
        val totalBands: Int,
        val assessmentsInBand: List<Assessment>,
        val includeSummaryColumns: Boolean,
        val studentsOnPage: List<GradingEngine.StudentAggregation>,
        val startStudentNumber: Int,
        val drawSignature: Boolean
    )

    data class PdfLayoutPlan(
        val isLandscape: Boolean,
        val pageWidth: Int,
        val pageHeight: Int,
        val totalBands: Int,
        val pages: List<PdfPagePlan>
    )

    // === WHATSAPP BROADCAST GENERATOR & CLIPBOARD ===
    fun generateWhatsAppRemedialMessage(
        schoolClass: SchoolClass,
        assessmentTitle: String,
        remedialList: List<RemedialItem>
    ): String {
        val dateFormat = SimpleDateFormat("dd MMMM yyyy", Locale("id", "ID"))
        val dateStr = dateFormat.format(Date())

        val sb = StringBuilder()
        sb.append("📢 *PEMBERITAHUAN REMEDIAL SISWA*\n")
        sb.append("━━━━━━━━━━━━━━━━━━━━\n")
        sb.append("🏫 *Kelas:* ${schoolClass.name}\n")
        sb.append("📚 *Mata Pelajaran:* ${schoolClass.subject}\n")
        sb.append("📝 *Materi/Penilaian:* $assessmentTitle\n")
        sb.append("📅 *Tanggal:* $dateStr\n")
        sb.append("━━━━━━━━━━━━━━━━━━━━\n\n")

        if (remedialList.isEmpty()) {
            sb.append("Seluruh siswa yang sudah dinilai telah mencapai Kriteria Ketuntasan Minimal (KKM).\n")
        } else {
            sb.append("Berikut daftar siswa yang memperoleh nilai di bawah KKM dan perlu mengikuti program remedial/perbaikan nilai:\n\n")
            remedialList.forEachIndexed { index, item ->
                val diff = item.kkm - item.score
                val scoreFmt = GradingEngine.formatScore(item.score, item.resultScale)
                val diffFmt = GradingEngine.formatScore(diff, item.resultScale)
                sb.append("${index + 1}. *${item.studentName}* (${if (item.nis.isNotBlank()) "NIS: ${item.nis}" else "Siswa"})\n")
                sb.append("   • Nilai: *$scoreFmt* (KKM: *${item.kkm}*) — Selisih: -$diffFmt\n")
                sb.append("   • Topik Materi: ${item.topic}\n\n")
            }
            sb.append("━━━━━━━━━━━━━━━━━━━━\n")
            sb.append("📌 *Catatan Guru:*\n")
            sb.append("Mohon siswa yang bersangkutan segera menghubungi guru pengampu untuk jadwal dan materi tugas perbaikan. Terima kasih.\n")
            sb.append("\n_Dibuat otomatis via Aplikasi LishNilai_")
        }

        return sb.toString()
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText(label, text)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, "Teks berhasil disalin ke Clipboard!", Toast.LENGTH_SHORT).show()
    }

    fun shareToWhatsApp(context: Context, text: String) {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
            setPackage("com.whatsapp")
        }
        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            val shareIntent = Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, text)
                },
                "Bagikan Daftar Remedial"
            )
            context.startActivity(shareIntent)
        }
    }

    // === EXCEL / CSV EXPORT GENERATOR (RFC 4180 + FORMULA INJECTION PROTECTION) ===

    /**
     * Pure testable CSV builder.
     * - Exports ALL students and ALL provided assessments without truncation.
     * - Keeps unscored/null cells truly EMPTY ("") so Excel distinguishes blank from 0 / 0.0.
     * - Escapes quotes, delimiters, and newlines per RFC 4180.
     * - Prevents spreadsheet formula injection on text fields (=, +, -, @, tab, CR).
     */
    fun buildCsvContent(
        schoolClass: SchoolClass,
        students: List<Student>,
        assessments: List<Assessment>,
        scoresMap: Map<Pair<Long, Long>, StudentScore>,
        displayScale: String = GradingEngine.SCALE_0_100,
        delimiter: Char = ';',
        periodLabel: String? = null
    ): String {
        val aggregation = GradingEngine.aggregateClass(
            students = students,
            assessments = assessments,
            scoresMap = scoresMap,
            displayScale = displayScale,
            classDefaultKkm = schoolClass.defaultKkm
        )
        val kkmDisplay = GradingEngine.formatScore(
            GradingEngine.convertKkm(schoolClass.defaultKkm, GradingEngine.SCALE_0_100, displayScale),
            displayScale
        )
        val scaleLabel = if (displayScale == GradingEngine.SCALE_1_5) "1-5" else "0-100"
        val periodText = periodLabel?.takeIf { it.isNotBlank() }
            ?: "${schoolClass.academicYear} - Semester ${schoolClass.semester}"

        val sb = StringBuilder()
        fun appendTextRow(cells: List<String>) {
            sb.append(CsvParserAndWriter.formatCsvRow(cells, delimiter = delimiter, preventFormulaInjection = true))
            sb.append("\r\n")
        }

        appendTextRow(listOf("REKAPITULASI NILAI SISWA"))
        appendTextRow(listOf("Kelas", schoolClass.name))
        appendTextRow(listOf("Mata Pelajaran", schoolClass.subject))
        appendTextRow(listOf("Tahun Ajaran / Periode", periodText))
        appendTextRow(listOf("Skala Nilai", scaleLabel))
        appendTextRow(listOf("KKM Standar", kkmDisplay))
        appendTextRow(listOf("Jumlah Siswa", students.size.toString()))
        appendTextRow(listOf("Jumlah Penilaian", assessments.size.toString()))
        sb.append("\r\n")

        // Header Row
        val headers = mutableListOf("No", "NIS", "Nama Siswa", "L/P")
        assessments.forEach { a ->
            val aKkm = GradingEngine.formatScore(
                GradingEngine.convertKkm(a.kkm, a.resultScale.ifBlank { GradingEngine.SCALE_0_100 }, displayScale),
                displayScale
            )
            headers.add("${a.title} (KKM $aKkm)")
        }
        headers.add("Rata-Rata")
        headers.add("Status KKM")
        headers.add("Keterangan")
        appendTextRow(headers)

        // Student Data Rows (all students, zero truncation)
        aggregation.studentAggregations.forEachIndexed { index, studentAgg ->
            val student = studentAgg.student
            val rowCells = mutableListOf<String>()
            rowCells.add(CsvParserAndWriter.escapeNumericOrEmptyCsvField((index + 1).toString(), delimiter))
            // Keep NIS as formula-safe text so Excel won't evaluate malicious prefixes
            rowCells.add(CsvParserAndWriter.escapeCsvField(student.nis, delimiter, preventFormulaInjection = true))
            rowCells.add(CsvParserAndWriter.escapeCsvField(student.name, delimiter, preventFormulaInjection = true))
            rowCells.add(CsvParserAndWriter.escapeCsvField(student.gender, delimiter, preventFormulaInjection = true))

            // Score cells: NULL stays truly empty "" (clearly distinct from real 0 / 0.0)
            assessments.forEach { assessment ->
                val scoreVal = studentAgg.assessmentScores[assessment.id]
                val cellText = if (scoreVal == null) {
                    ""
                } else {
                    GradingEngine.formatScore(scoreVal, displayScale)
                }
                rowCells.add(CsvParserAndWriter.escapeNumericOrEmptyCsvField(cellText, delimiter))
            }

            val avgText = if (studentAgg.averageScore == null) {
                ""
            } else {
                GradingEngine.formatScore(studentAgg.averageScore, displayScale)
            }
            val status = when {
                studentAgg.averageScore == null -> "BELUM DINILAI"
                studentAgg.isBelowKkm -> "BELUM TUNTAS"
                else -> "TUNTAS"
            }
            val notes = when {
                studentAgg.averageScore == null -> "Belum ada nilai"
                studentAgg.belowKkmCount > 0 -> "Perlu Remedial (${studentAgg.belowKkmCount})"
                studentAgg.unscoredCount > 0 -> "Kompeten (${studentAgg.unscoredCount} belum dinilai)"
                else -> "Kompeten"
            }

            rowCells.add(CsvParserAndWriter.escapeNumericOrEmptyCsvField(avgText, delimiter))
            rowCells.add(CsvParserAndWriter.escapeCsvField(status, delimiter, preventFormulaInjection = true))
            rowCells.add(CsvParserAndWriter.escapeCsvField(notes, delimiter, preventFormulaInjection = true))

            sb.append(rowCells.joinToString(delimiter.toString()))
            sb.append("\r\n")
        }

        // Class Summary Footer Row (clearly separated)
        sb.append("\r\n")
        val summaryRow = mutableListOf("", "", "Ringkasan Kelas (Siswa Dinilai: ${aggregation.scoredStudentCount})", "")
        repeat(assessments.size) { summaryRow.add("") }
        summaryRow.add(aggregation.classAverage?.let { GradingEngine.formatScore(it, displayScale) } ?: "")
        summaryRow.add(aggregation.passRatePercent?.let { "Tuntas $it%" } ?: "-")
        summaryRow.add("Belum Dinilai: ${aggregation.unscoredStudentCount} siswa")
        sb.append(
            summaryRow.mapIndexed { idx, v ->
                if (idx == 4 + assessments.size) {
                    CsvParserAndWriter.escapeNumericOrEmptyCsvField(v, delimiter)
                } else {
                    CsvParserAndWriter.escapeCsvField(v, delimiter, preventFormulaInjection = true)
                }
            }.joinToString(delimiter.toString())
        )
        sb.append("\r\n")

        return sb.toString()
    }

    fun exportToExcelCsv(
        context: Context,
        schoolClass: SchoolClass,
        students: List<Student>,
        assessments: List<Assessment>,
        scoresMap: Map<Pair<Long, Long>, StudentScore>,
        displayScale: String = GradingEngine.SCALE_0_100,
        delimiter: Char = ';',
        periodLabel: String? = null
    ): File? {
        return try {
            val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
            val safeName = schoolClass.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "Kelas" }
            val fileName = "Rekap_Nilai_${safeName}_${System.currentTimeMillis()}.csv"
            val file = File(reportsDir, fileName)

            val csvContent = buildCsvContent(
                schoolClass = schoolClass,
                students = students,
                assessments = assessments,
                scoresMap = scoresMap,
                displayScale = displayScale,
                delimiter = delimiter,
                periodLabel = periodLabel
            )

            FileOutputStream(file).use { fos ->
                // UTF-8 BOM guarantees Microsoft Excel opens Indonesian characters & accents cleanly
                fos.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()))
                fos.write(csvContent.toByteArray(Charsets.UTF_8))
            }
            file
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    // === MULTI-PAGE & MULTI-COLUMN PDF REPORT GENERATOR ===

    private const val A4_PORTRAIT_W = 595
    private const val A4_PORTRAIT_H = 842
    private const val A4_LANDSCAPE_W = 842
    private const val A4_LANDSCAPE_H = 595

    private const val PDF_MARGIN_H = 30f
    private const val PDF_MARGIN_TOP = 30f
    private const val PDF_MARGIN_BOTTOM = 28f
    private const val PDF_FOOTER_H = 20f
    private const val PDF_ROW_H = 18f
    private const val PDF_HEADER_ROW_H = 26f
    private const val PDF_SIGNATURE_BLOCK_H = 92f

    private const val COL_NO_W = 24f
    private const val COL_NIS_W = 54f
    private const val COL_NAME_PORTRAIT_W = 148f
    private const val COL_NAME_LANDSCAPE_W = 158f
    private const val COL_AVG_W = 48f
    private const val COL_STATUS_W = 62f
    private const val MIN_ASSESSMENT_COL_W = 48f

    /**
     * Computes deterministic multi-page and multi-column band pagination plan for PDF export.
     * Guarantees:
     * - Zero truncation of students (even > 28, e.g., 40, 100, 200+).
     * - Zero truncation of assessments (even > 4, e.g., 8, 12, 20+).
     * - Auto-switches to Landscape A4 when assessments > 4.
     * - Splits extra-wide assessment lists into horizontal column bands so columns remain readable.
     */
    fun buildPdfLayoutPlan(
        studentAggregations: List<GradingEngine.StudentAggregation>,
        assessments: List<Assessment>
    ): PdfLayoutPlan {
        val isLandscape = assessments.size > 4
        val pageWidth = if (isLandscape) A4_LANDSCAPE_W else A4_PORTRAIT_W
        val pageHeight = if (isLandscape) A4_LANDSCAPE_H else A4_PORTRAIT_H
        val usableWidth = pageWidth - (PDF_MARGIN_H * 2)
        val nameColW = if (isLandscape) COL_NAME_LANDSCAPE_W else COL_NAME_PORTRAIT_W
        val baseColsW = COL_NO_W + COL_NIS_W + nameColW
        val summaryColsW = COL_AVG_W + COL_STATUS_W

        // How many assessment columns fit comfortably per band (with summary columns on final band)
        val maxColsWithSummary = ((usableWidth - baseColsW - summaryColsW) / MIN_ASSESSMENT_COL_W).toInt().coerceAtLeast(1)
        val maxColsWithoutSummary = ((usableWidth - baseColsW) / MIN_ASSESSMENT_COL_W).toInt().coerceAtLeast(1)

        val bands = mutableListOf<Pair<List<Assessment>, Boolean>>()
        if (assessments.isEmpty()) {
            bands.add(emptyList<Assessment>() to true)
        } else if (assessments.size <= maxColsWithSummary) {
            bands.add(assessments to true)
        } else {
            var cursor = 0
            while (cursor < assessments.size) {
                val remaining = assessments.size - cursor
                if (remaining <= maxColsWithSummary) {
                    bands.add(assessments.subList(cursor, assessments.size) to true)
                    cursor = assessments.size
                } else {
                    val take = remaining.coerceAtMost(maxColsWithoutSummary)
                    // Avoid leaving only summary columns in an awkward empty band if we can fit everything except last chunk
                    val safeTake = if (remaining - take == 0) {
                        maxColsWithoutSummary.coerceAtMost(remaining - 1).coerceAtLeast(1)
                    } else {
                        take
                    }
                    bands.add(assessments.subList(cursor, cursor + safeTake) to false)
                    cursor += safeTake
                }
            }
        }

        // Available vertical rows per page
        val firstPageHeaderH = 104f // Title + metadata + divider
        val contPageHeaderH = 52f // Compact continuation title + divider
        val contentBottom = pageHeight - PDF_MARGIN_BOTTOM - PDF_FOOTER_H

        val rowsOnFirstPage = ((contentBottom - PDF_MARGIN_TOP - firstPageHeaderH - PDF_HEADER_ROW_H) / PDF_ROW_H)
            .toInt().coerceAtLeast(1)
        val rowsOnContPage = ((contentBottom - PDF_MARGIN_TOP - contPageHeaderH - PDF_HEADER_ROW_H) / PDF_ROW_H)
            .toInt().coerceAtLeast(1)

        val rawPages = mutableListOf<PdfPagePlan>()
        bands.forEachIndexed { bandIdx, (bandAssessments, includeSummary) ->
            if (studentAggregations.isEmpty()) {
                rawPages.add(
                    PdfPagePlan(
                        pageNumber = rawPages.size + 1,
                        totalPages = 0,
                        pageWidth = pageWidth,
                        pageHeight = pageHeight,
                        isLandscape = isLandscape,
                        bandIndex = bandIdx,
                        totalBands = bands.size,
                        assessmentsInBand = bandAssessments,
                        includeSummaryColumns = includeSummary,
                        studentsOnPage = emptyList(),
                        startStudentNumber = 1,
                        drawSignature = false
                    )
                )
            } else {
                var rowCursor = 0
                var isFirstInBand = true
                while (rowCursor < studentAggregations.size) {
                    val cap = if (isFirstInBand && bandIdx == 0) rowsOnFirstPage else rowsOnContPage
                    val end = (rowCursor + cap).coerceAtMost(studentAggregations.size)
                    rawPages.add(
                        PdfPagePlan(
                            pageNumber = rawPages.size + 1,
                            totalPages = 0,
                            pageWidth = pageWidth,
                            pageHeight = pageHeight,
                            isLandscape = isLandscape,
                            bandIndex = bandIdx,
                            totalBands = bands.size,
                            assessmentsInBand = bandAssessments,
                            includeSummaryColumns = includeSummary,
                            studentsOnPage = studentAggregations.subList(rowCursor, end),
                            startStudentNumber = rowCursor + 1,
                            drawSignature = false
                        )
                    )
                    rowCursor = end
                    isFirstInBand = false
                }
            }
        }

        // Check if signature fits on the very last page; if not, append a clean signature page
        val last = rawPages.last()
        val lastHeaderH = if (last.pageNumber == 1) firstPageHeaderH else contPageHeaderH
        val lastUsedBottom = PDF_MARGIN_TOP + lastHeaderH + PDF_HEADER_ROW_H + (last.studentsOnPage.size * PDF_ROW_H)
        val signatureFitsOnLast = (contentBottom - lastUsedBottom) >= PDF_SIGNATURE_BLOCK_H + 14f

        val finalRawPages = if (signatureFitsOnLast) {
            rawPages.mapIndexed { idx, p -> if (idx == rawPages.lastIndex) p.copy(drawSignature = true) else p }
        } else {
            rawPages + PdfPagePlan(
                pageNumber = rawPages.size + 1,
                totalPages = 0,
                pageWidth = pageWidth,
                pageHeight = pageHeight,
                isLandscape = isLandscape,
                bandIndex = bands.lastIndex,
                totalBands = bands.size,
                assessmentsInBand = emptyList(),
                includeSummaryColumns = false,
                studentsOnPage = emptyList(),
                startStudentNumber = studentAggregations.size + 1,
                drawSignature = true
            )
        }

        val total = finalRawPages.size
        return PdfLayoutPlan(
            isLandscape = isLandscape,
            pageWidth = pageWidth,
            pageHeight = pageHeight,
            totalBands = bands.size,
            pages = finalRawPages.mapIndexed { idx, p -> p.copy(pageNumber = idx + 1, totalPages = total) }
        )
    }

    fun exportToPdfReport(
        context: Context,
        schoolClass: SchoolClass,
        students: List<Student>,
        assessments: List<Assessment>,
        scoresMap: Map<Pair<Long, Long>, StudentScore>,
        displayScale: String = GradingEngine.SCALE_0_100,
        periodLabel: String? = null
    ): File? {
        val document = PdfDocument()
        return try {
            val reportsDir = File(context.cacheDir, "reports").apply { mkdirs() }
            val safeName = schoolClass.name.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "Kelas" }
            val fileName = "Laporan_Nilai_${safeName}_${System.currentTimeMillis()}.pdf"
            val file = File(reportsDir, fileName)

            val aggregation = GradingEngine.aggregateClass(
                students = students,
                assessments = assessments,
                scoresMap = scoresMap,
                displayScale = displayScale,
                classDefaultKkm = schoolClass.defaultKkm
            )
            val layout = buildPdfLayoutPlan(aggregation.studentAggregations, assessments)
            val dateFmt = SimpleDateFormat("dd MMMM yyyy", Locale("id", "ID"))
            val todayStr = dateFmt.format(Date())
            val periodText = periodLabel?.takeIf { it.isNotBlank() }
                ?: "${schoolClass.academicYear} (${schoolClass.semester})"
            val scaleLabel = if (displayScale == GradingEngine.SCALE_1_5) "1–5" else "0–100"
            val kkmDisplay = GradingEngine.formatScore(
                GradingEngine.convertKkm(schoolClass.defaultKkm, GradingEngine.SCALE_0_100, displayScale),
                displayScale
            )

            // Reusable Paints matching LishNilai neutral slate + teal brand palette
            val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F4C5C")
                textSize = 13.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }
            val subtitlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#475569")
                textSize = 9.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
                textAlign = Paint.Align.CENTER
            }
            val metaLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F4C5C")
                textSize = 8.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val headerTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 7.8f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 7.8f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            val bodyBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 7.8f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val mutedPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#64748B")
                textSize = 7.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            }
            val accentDividerPaint = Paint().apply {
                color = Color.parseColor("#0F4C5C")
                strokeWidth = 1.6f
            }
            val borderPaint = Paint().apply {
                color = Color.parseColor("#CBD5E1")
                strokeWidth = 0.6f
                style = Paint.Style.STROKE
            }
            val headerBgPaint = Paint().apply {
                color = Color.parseColor("#E2EEF2")
                style = Paint.Style.FILL
            }
            val altRowBgPaint = Paint().apply {
                color = Color.parseColor("#F8FAFC")
                style = Paint.Style.FILL
            }
            val footerLeftPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#64748B")
                textSize = 7.5f
                textAlign = Paint.Align.LEFT
            }
            val footerRightPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#334155")
                textSize = 7.5f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.RIGHT
            }
            val sigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#334155")
                textSize = 9f
                textAlign = Paint.Align.CENTER
            }
            val sigBoldPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#0F172A")
                textSize = 9f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
            }

            layout.pages.forEach { pagePlan ->
                val pageInfo = PdfDocument.PageInfo.Builder(
                    pagePlan.pageWidth,
                    pagePlan.pageHeight,
                    pagePlan.pageNumber
                ).create()
                val page = document.startPage(pageInfo)
                val canvas: Canvas = page.canvas

                val width = pagePlan.pageWidth.toFloat()
                val height = pagePlan.pageHeight.toFloat()
                val left = PDF_MARGIN_H
                val right = width - PDF_MARGIN_H
                val usableW = right - left
                var y = PDF_MARGIN_TOP

                // Header section (full on page 1, compact on continuation pages)
                if (pagePlan.pageNumber == 1) {
                    canvas.drawText("LAPORAN REKAPITULASI NILAI SISWA", width / 2f, y + 12f, titlePaint)
                    y += 17f
                    canvas.drawText("LISHNILAI — ADMINISTRASI AKADEMIK DIGITAL", width / 2f, y + 10f, subtitlePaint)
                    y += 17f
                    canvas.drawLine(left, y, right, y, accentDividerPaint)
                    y += 13f

                    val col2X = left + usableW * 0.52f
                    canvas.drawText("Kelas", left, y, metaLabelPaint)
                    canvas.drawText(": ${schoolClass.name}", left + 76f, y, bodyPaint)
                    canvas.drawText("Tahun / Semester", col2X, y, metaLabelPaint)
                    canvas.drawText(": $periodText", col2X + 86f, y, bodyPaint)
                    y += 13f

                    canvas.drawText("Mata Pelajaran", left, y, metaLabelPaint)
                    canvas.drawText(": ${schoolClass.subject}", left + 76f, y, bodyPaint)
                    canvas.drawText("Skala / KKM", col2X, y, metaLabelPaint)
                    canvas.drawText(": $scaleLabel  •  KKM $kkmDisplay", col2X + 86f, y, bodyPaint)
                    y += 13f

                    val bandInfo = if (pagePlan.totalBands > 1) {
                        "  •  Bagian Kolom ${pagePlan.bandIndex + 1}/${pagePlan.totalBands}"
                    } else ""
                    val avgStr = GradingEngine.formatScore(aggregation.classAverage, displayScale)
                    canvas.drawText("Ringkasan", left, y, metaLabelPaint)
                    canvas.drawText(
                        ": ${students.size} siswa • ${assessments.size} penilaian • Rerata: $avgStr$bandInfo",
                        left + 76f,
                        y,
                        bodyPaint
                    )
                    y += 11f
                    canvas.drawText("Dicetak: $todayStr", left, y, mutedPaint)
                    y += 10f
                } else {
                    val bandLabel = if (pagePlan.totalBands > 1) {
                        " (Bagian Kolom ${pagePlan.bandIndex + 1}/${pagePlan.totalBands})"
                    } else ""
                    canvas.drawText(
                        "LANJUTAN REKAP NILAI — ${schoolClass.name} | ${schoolClass.subject}$bandLabel",
                        left,
                        y + 10f,
                        metaLabelPaint
                    )
                    canvas.drawText(
                        "Periode: $periodText  •  Skala: $scaleLabel",
                        left,
                        y + 22f,
                        mutedPaint
                    )
                    y += 28f
                    canvas.drawLine(left, y, right, y, accentDividerPaint)
                    y += 14f
                }

                // Draw Table if this page contains rows (or empty-class notice on page 1)
                val shouldDrawTable = pagePlan.studentsOnPage.isNotEmpty() ||
                    (pagePlan.pageNumber == 1 && students.isEmpty())

                if (shouldDrawTable) {
                    val nameColW = if (pagePlan.isLandscape) COL_NAME_LANDSCAPE_W else COL_NAME_PORTRAIT_W
                    val summaryW = if (pagePlan.includeSummaryColumns) (COL_AVG_W + COL_STATUS_W) else 0f
                    val remainingForAssessments = (usableW - COL_NO_W - COL_NIS_W - nameColW - summaryW).coerceAtLeast(0f)
                    val assessmentColW = if (pagePlan.assessmentsInBand.isNotEmpty()) {
                        remainingForAssessments / pagePlan.assessmentsInBand.size
                    } else 0f

                    val tableStartY = y
                    // Header background
                    canvas.drawRect(left, y, right, y + PDF_HEADER_ROW_H, headerBgPaint)
                    canvas.drawRect(left, y, right, y + PDF_HEADER_ROW_H, borderPaint)

                    var curX = left
                    drawCellText(canvas, "No", curX, y, COL_NO_W, PDF_HEADER_ROW_H, headerTextPaint, center = true)
                    curX += COL_NO_W
                    canvas.drawLine(curX, y, curX, y + PDF_HEADER_ROW_H, borderPaint)

                    drawCellText(canvas, "NIS", curX, y, COL_NIS_W, PDF_HEADER_ROW_H, headerTextPaint, center = true)
                    curX += COL_NIS_W
                    canvas.drawLine(curX, y, curX, y + PDF_HEADER_ROW_H, borderPaint)

                    drawCellText(canvas, "Nama Siswa", curX, y, nameColW, PDF_HEADER_ROW_H, headerTextPaint, center = false)
                    curX += nameColW

                    pagePlan.assessmentsInBand.forEach { assessment ->
                        canvas.drawLine(curX, y, curX, y + PDF_HEADER_ROW_H, borderPaint)
                        val title = ellipsizeToWidth(assessment.title, assessmentColW - 6f, headerTextPaint)
                        val kkmFmt = GradingEngine.formatScore(
                            GradingEngine.convertKkm(
                                assessment.kkm,
                                assessment.resultScale.ifBlank { GradingEngine.SCALE_0_100 },
                                displayScale
                            ),
                            displayScale
                        )
                        drawTwoLineHeaderCell(canvas, title, "KKM $kkmFmt", curX, y, assessmentColW, PDF_HEADER_ROW_H, headerTextPaint, mutedPaint)
                        curX += assessmentColW
                    }

                    if (pagePlan.includeSummaryColumns) {
                        // Fill any slack space when assessments list is empty
                        if (pagePlan.assessmentsInBand.isEmpty()) {
                            curX = right - COL_AVG_W - COL_STATUS_W
                        }
                        canvas.drawLine(curX, y, curX, y + PDF_HEADER_ROW_H, borderPaint)
                        drawCellText(canvas, "Rerata", curX, y, COL_AVG_W, PDF_HEADER_ROW_H, headerTextPaint, center = true)
                        curX += COL_AVG_W
                        canvas.drawLine(curX, y, curX, y + PDF_HEADER_ROW_H, borderPaint)
                        drawCellText(canvas, "Status", curX, y, COL_STATUS_W, PDF_HEADER_ROW_H, headerTextPaint, center = true)
                    }

                    y += PDF_HEADER_ROW_H

                    if (pagePlan.studentsOnPage.isEmpty()) {
                        canvas.drawRect(left, y, right, y + 28f, borderPaint)
                        drawCellText(canvas, "Belum ada data siswa pada kelas ini.", left, y, usableW, 28f, mutedPaint, center = true)
                        y += 28f
                    } else {
                        pagePlan.studentsOnPage.forEachIndexed { offset, studentAgg ->
                            val student = studentAgg.student
                            val rowNumber = pagePlan.startStudentNumber + offset
                            if (offset % 2 == 1) {
                                canvas.drawRect(left, y, right, y + PDF_ROW_H, altRowBgPaint)
                            }
                            canvas.drawLine(left, y + PDF_ROW_H, right, y + PDF_ROW_H, borderPaint)

                            var rx = left
                            drawCellText(canvas, "$rowNumber", rx, y, COL_NO_W, PDF_ROW_H, bodyPaint, center = true)
                            rx += COL_NO_W
                            canvas.drawLine(rx, y, rx, y + PDF_ROW_H, borderPaint)

                            val nisDisplay = ellipsizeToWidth(student.nis.ifBlank { "-" }, COL_NIS_W - 6f, bodyPaint)
                            drawCellText(canvas, nisDisplay, rx, y, COL_NIS_W, PDF_ROW_H, bodyPaint, center = true)
                            rx += COL_NIS_W
                            canvas.drawLine(rx, y, rx, y + PDF_ROW_H, borderPaint)

                            val nameDisplay = ellipsizeToWidth(student.name, nameColW - 8f, bodyPaint)
                            drawCellText(canvas, nameDisplay, rx, y, nameColW, PDF_ROW_H, bodyPaint, center = false)
                            rx += nameColW

                            pagePlan.assessmentsInBand.forEach { assessment ->
                                canvas.drawLine(rx, y, rx, y + PDF_ROW_H, borderPaint)
                                val scoreVal = studentAgg.assessmentScores[assessment.id]
                                // Empty/unscored MUST display "-" (never 0)
                                val scoreStr = GradingEngine.formatScore(scoreVal, displayScale)
                                val aKkm = GradingEngine.convertKkm(
                                    assessment.kkm,
                                    assessment.resultScale.ifBlank { GradingEngine.SCALE_0_100 },
                                    displayScale
                                )
                                val p = when {
                                    scoreVal == null -> mutedPaint
                                    scoreVal < aKkm -> bodyBoldPaint
                                    else -> bodyPaint
                                }
                                drawCellText(canvas, scoreStr, rx, y, assessmentColW, PDF_ROW_H, p, center = true)
                                rx += assessmentColW
                            }

                            if (pagePlan.includeSummaryColumns) {
                                if (pagePlan.assessmentsInBand.isEmpty()) {
                                    rx = right - COL_AVG_W - COL_STATUS_W
                                }
                                canvas.drawLine(rx, y, rx, y + PDF_ROW_H, borderPaint)
                                val avgVal = studentAgg.averageScore
                                drawCellText(
                                    canvas,
                                    GradingEngine.formatScore(avgVal, displayScale),
                                    rx,
                                    y,
                                    COL_AVG_W,
                                    PDF_ROW_H,
                                    if (avgVal == null) mutedPaint else bodyBoldPaint,
                                    center = true
                                )
                                rx += COL_AVG_W
                                canvas.drawLine(rx, y, rx, y + PDF_ROW_H, borderPaint)
                                val statusText = when {
                                    avgVal == null -> "-"
                                    studentAgg.isBelowKkm -> "Remedial"
                                    else -> "Tuntas"
                                }
                                drawCellText(
                                    canvas,
                                    statusText,
                                    rx,
                                    y,
                                    COL_STATUS_W,
                                    PDF_ROW_H,
                                    if (avgVal == null) mutedPaint else bodyBoldPaint,
                                    center = true
                                )
                            }

                            y += PDF_ROW_H
                        }
                    }

                    // Crisp outer border around the rendered table on this page
                    canvas.drawRect(left, tableStartY, right, y, borderPaint)
                }

                // Signature Block at the end of report
                if (pagePlan.drawSignature) {
                    val sigY = (y + 24f).coerceAtMost(height - PDF_MARGIN_BOTTOM - PDF_FOOTER_H - PDF_SIGNATURE_BLOCK_H + 10f)
                    val leftCenterX = left + usableW * 0.22f
                    val rightCenterX = right - usableW * 0.22f

                    canvas.drawText("Mengetahui,", leftCenterX, sigY, sigPaint)
                    canvas.drawText("Tanggal: $todayStr", rightCenterX, sigY, sigPaint)
                    canvas.drawText("Kepala Sekolah", leftCenterX, sigY + 13f, sigPaint)
                    canvas.drawText("Guru Mata Pelajaran", rightCenterX, sigY + 13f, sigPaint)

                    canvas.drawText("(___________________________)", leftCenterX, sigY + 58f, sigBoldPaint)
                    canvas.drawText("(___________________________)", rightCenterX, sigY + 58f, sigBoldPaint)
                    canvas.drawText("NIP. ...................................", leftCenterX, sigY + 71f, mutedPaint.apply { textAlign = Paint.Align.CENTER })
                    canvas.drawText("NIP. ...................................", rightCenterX, sigY + 71f, mutedPaint)
                    mutedPaint.textAlign = Paint.Align.LEFT
                }

                // Page Footer with Page Number
                val footerY = height - 14f
                canvas.drawLine(left, footerY - 10f, right, footerY - 10f, borderPaint)
                canvas.drawText(
                    "LishNilai • ${schoolClass.name} — ${schoolClass.subject} • Nilai kosong ditampilkan \"-\"",
                    left,
                    footerY,
                    footerLeftPaint
                )
                canvas.drawText(
                    "Halaman ${pagePlan.pageNumber} dari ${pagePlan.totalPages}",
                    right,
                    footerY,
                    footerRightPaint
                )

                document.finishPage(page)
            }

            FileOutputStream(file).use { fos ->
                document.writeTo(fos)
            }
            file
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            runCatching { document.close() }
        }
    }

    private fun drawCellText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        paint: Paint,
        center: Boolean
    ) {
        val fm = paint.fontMetrics
        val baselineY = y + (h - (fm.bottom - fm.top)) / 2f - fm.top
        val oldAlign = paint.textAlign
        if (center) {
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(text, x + w / 2f, baselineY, paint)
        } else {
            paint.textAlign = Paint.Align.LEFT
            canvas.drawText(text, x + 4f, baselineY, paint)
        }
        paint.textAlign = oldAlign
    }

    private fun drawTwoLineHeaderCell(
        canvas: Canvas,
        line1: String,
        line2: String,
        x: Float,
        y: Float,
        w: Float,
        h: Float,
        topPaint: Paint,
        bottomPaint: Paint
    ) {
        val oldTopAlign = topPaint.textAlign
        val oldBottomAlign = bottomPaint.textAlign
        topPaint.textAlign = Paint.Align.CENTER
        bottomPaint.textAlign = Paint.Align.CENTER
        canvas.drawText(line1, x + w / 2f, y + h * 0.44f, topPaint)
        canvas.drawText(line2, x + w / 2f, y + h * 0.80f, bottomPaint)
        topPaint.textAlign = oldTopAlign
        bottomPaint.textAlign = oldBottomAlign
    }

    private fun ellipsizeToWidth(text: String, maxWidth: Float, paint: Paint): String {
        if (maxWidth <= 4f || text.isEmpty()) return ""
        if (paint.measureText(text) <= maxWidth) return text
        val suffix = ".."
        val suffixW = paint.measureText(suffix)
        var end = text.length
        while (end > 0 && paint.measureText(text, 0, end) + suffixW > maxWidth) {
            end--
        }
        return if (end <= 0) suffix else text.substring(0, end) + suffix
    }

    // Share File Helper
    fun shareGeneratedFile(context: Context, file: File, mimeType: String, title: String) {
        try {
            val uri: Uri = FileProvider.getUriForFile(
                context,
                "com.aistudio.lishnilai.app.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, title)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, title))
        } catch (e: Exception) {
            Toast.makeText(context, "Gagal membagikan file: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}
