package com.example

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.Assessment
import com.example.data.model.SchoolClass
import com.example.data.model.Student
import com.example.data.model.StudentScore
import com.example.data.repository.GradeRepository
import com.example.domain.GradingEngine
import com.example.util.ColumnMapping
import com.example.util.CsvParserAndWriter
import com.example.util.ExportHelper
import com.example.util.ImportRowIssueType
import com.example.util.SheetConflictAction
import com.example.util.SpreadsheetImportEngine
import com.example.util.XlsxWorkbookReader
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase3ImportExportTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var repository: GradeRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        repository = GradeRepository(
            dao = database.appDao(),
            runInTransaction = { block -> database.withTransaction { block() } }
        )
    }

    @After
    fun tearDown() {
        database.close()
    }

    // === 1. REAL MULTI-SHEET .XLSX PARSING & IMPORT ===

    @Test
    fun `xlsx multi-sheet import reads all sheets and imports only selected sheets`() = runTest {
        val xlsxBytes = buildMinimalXlsx(
            sharedStrings = listOf(
                "No", "NISN", "Peserta Didik", "Jenis Kelamin",
                "Anis Rahmawati", "Danis Pratama", "Nisa Kurnia",
                "Nomor", "NIS", "Nama Lengkap", "L/P",
                "Denisa Putri", "Hanis Setiawan",
                "Nama", "Abaikan Saya"
            ),
            sheets = listOf(
                TestSheet(
                    name = "7A - Matematika",
                    xml = """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                          <sheetData>
                            <row r="1">
                              <c r="A1" t="s"><v>0</v></c>
                              <c r="B1" t="s"><v>1</v></c>
                              <c r="C1" t="s"><v>2</v></c>
                              <c r="D1" t="s"><v>3</v></c>
                            </row>
                            <row r="2">
                              <c r="A2"><v>1</v></c>
                              <c r="B2"><v>1001.0</v></c>
                              <c r="C2" t="s"><v>4</v></c>
                              <c r="D2" t="inlineStr"><is><t>Perempuan</t></is></c>
                            </row>
                            <row r="3">
                              <c r="A3"><v>2</v></c>
                              <c r="B3"><v>1002</v></c>
                              <c r="C3" t="s"><v>5</v></c>
                              <c r="D3" t="inlineStr"><is><t>Laki-laki</t></is></c>
                            </row>
                            <row r="4"></row>
                            <row r="5">
                              <c r="A5"><v>3</v></c>
                              <c r="B5"><v>1003</v></c>
                              <c r="C5" t="s"><v>6</v></c>
                              <c r="D5" t="inlineStr"><is><t>P</t></is></c>
                            </row>
                          </sheetData>
                        </worksheet>
                    """.trimIndent()
                ),
                TestSheet(
                    name = "7B - IPA",
                    xml = """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                          <sheetData>
                            <row r="1">
                              <c r="A1" t="s"><v>7</v></c>
                              <c r="B1" t="s"><v>8</v></c>
                              <c r="C1" t="s"><v>9</v></c>
                              <c r="D1" t="s"><v>10</v></c>
                            </row>
                            <row r="2">
                              <c r="A2"><v>1</v></c>
                              <c r="B2" t="inlineStr"><is><t>00201</t></is></c>
                              <c r="C2" t="s"><v>11</v></c>
                              <c r="D2" t="inlineStr"><is><t>P</t></is></c>
                            </row>
                            <row r="3">
                              <c r="A3"><v>2</v></c>
                              <c r="B3" t="inlineStr"><is><t>00202</t></is></c>
                              <c r="C3" t="s"><v>12</v></c>
                              <c r="D3" t="inlineStr"><is><t>L</t></is></c>
                            </row>
                          </sheetData>
                        </worksheet>
                    """.trimIndent()
                ),
                TestSheet(
                    name = "Catatan",
                    xml = """
                        <?xml version="1.0" encoding="UTF-8"?>
                        <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                          <sheetData>
                            <row r="1"><c r="A1" t="s"><v>13</v></c></row>
                            <row r="2"><c r="A2" t="s"><v>14</v></c></row>
                          </sheetData>
                        </worksheet>
                    """.trimIndent()
                )
            )
        )

        val workbook = XlsxWorkbookReader.readWorkbook(ByteArrayInputStream(xlsxBytes), "daftar_kelas.xlsx")
        assertEquals(3, workbook.sheets.size)
        assertEquals("7A - Matematika", workbook.sheets[0].name)
        assertEquals("7B - IPA", workbook.sheets[1].name)
        assertEquals("Catatan", workbook.sheets[2].name)

        val previews = SpreadsheetImportEngine.buildWorkbookPreviews(
            workbook = workbook,
            existingClasses = emptyList(),
            existingStudentsByClass = emptyMap()
        )
        assertEquals(3, previews.size)

        // Verify different headers recognized + numeric NIS stripped .0 + leading zero kept
        val sheet0 = previews[0]
        assertEquals("7A", sheet0.targetClassName)
        assertEquals("Matematika", sheet0.targetSubject)
        assertEquals(1, sheet0.emptyRowCount)
        assertEquals(3, sheet0.parsedRows.size)
        assertEquals("1001", sheet0.parsedRows[0].nis)
        assertEquals("Anis Rahmawati", sheet0.parsedRows[0].name)
        assertEquals("P", sheet0.parsedRows[0].gender)
        assertEquals("Danis Pratama", sheet0.parsedRows[1].name)
        assertEquals("Nisa Kurnia", sheet0.parsedRows[2].name)

        val sheet1 = previews[1]
        assertEquals("7B", sheet1.targetClassName)
        assertEquals("IPA", sheet1.targetSubject)
        assertEquals("00201", sheet1.parsedRows[0].nis)
        assertEquals("Denisa Putri", sheet1.parsedRows[0].name)
        assertEquals("Hanis Setiawan", sheet1.parsedRows[1].name)

        // Select only sheets 0 and 1, deselect sheet 2 ("Catatan")
        val selected = previews.mapIndexed { idx, p -> p.copy(isSelected = idx != 2) }
        val summary = repository.importPreparedSheets(selected)

        assertEquals(2, summary.totalSheetsProcessed)
        assertEquals(2, summary.classesCreated)
        assertEquals(5, summary.totalInserted)

        val dbClasses = repository.getAllClassesDirect()
        assertEquals(2, dbClasses.size)
        assertFalse(dbClasses.any { it.name == "Catatan" })
    }

    // === 2. HEADERLESS SPREADSHEET & MANUAL COLUMN MAPPING ===

    @Test
    fun `headerless sheet keeps Anis Danis Nisa Denisa Hanis and supports manual column mapping`() {
        val rows = listOf(
            listOf("1", "2001", "Anis", "P"),
            listOf("2", "2002", "Danis", "L"),
            listOf("3", "2003", "Nisa", "P"),
            listOf("4", "2004", "Denisa", "P"),
            listOf("5", "2005", "Hanis", "L")
        )
        val (headerRow, detectedMapping) = SpreadsheetImportEngine.detectHeaderAndMapping(rows)
        assertNull("Headerless data must not treat student rows as header", headerRow)
        assertFalse(detectedMapping.hasHeader)
        assertEquals(0, detectedMapping.startRowIndex)
        assertEquals(2, detectedMapping.nameColumn)

        val workbook = com.example.util.RawSpreadsheetWorkbook(
            fileType = com.example.util.ImportFileType.XLSX,
            fileName = "tanpa_header.xlsx",
            sheets = listOf(com.example.util.RawSpreadsheetSheet(0, "VIII A", rows))
        )
        val preview = SpreadsheetImportEngine.buildWorkbookPreviews(workbook, emptyList(), emptyMap()).first()
        assertEquals(5, preview.parsedRows.size)
        assertEquals(listOf("Anis", "Danis", "Nisa", "Denisa", "Hanis"), preview.parsedRows.map { it.name })

        // Verify manual column remapping (e.g., start from row 2)
        val remapped = SpreadsheetImportEngine.recomputeSheetPreview(
            preview = preview.copy(
                columnMapping = ColumnMapping(hasHeader = false, startRowIndex = 1, nisColumn = 1, nameColumn = 2, genderColumn = 3)
            ),
            existingClasses = emptyList(),
            existingStudentsByClass = emptyMap()
        )
        assertEquals(4, remapped.parsedRows.size)
        assertEquals("Danis", remapped.parsedRows[0].name)
    }

    // === 3. DUPLICATES & EMPTY ROWS DETECTION ===

    @Test
    fun `detects empty rows empty names and intra-file plus existing-class duplicates`() = runTest {
        val classId = repository.addClass(SchoolClass(name = "9A", subject = "IPS"))
        repository.addStudent(Student(classId = classId, nis = "9001", name = "Anis Wulandari", gender = "P"))

        val existingClasses = repository.getAllClassesDirect()
        val existingStudents = repository.getAllStudentsGroupedByClassDirect()

        val rows = listOf(
            listOf("NIS", "Nama Siswa", "L/P"),
            listOf("9001", "Anis Wulandari", "P"), // duplicate in class (name + NIS)
            listOf("", "", ""),                     // completely empty row
            listOf("9002", "", "L"),                // empty name
            listOf("9003", "Budi Santoso", "L"),    // valid
            listOf("9004", "budi santoso", "L")     // duplicate name in file
        )
        val workbook = com.example.util.RawSpreadsheetWorkbook(
            fileType = com.example.util.ImportFileType.XLSX,
            fileName = "duplikat.xlsx",
            sheets = listOf(com.example.util.RawSpreadsheetSheet(0, "9A - IPS", rows))
        )
        val preview = SpreadsheetImportEngine.buildWorkbookPreviews(
            workbook = workbook,
            existingClasses = existingClasses,
            existingStudentsByClass = existingStudents
        ).first()

        assertEquals(classId, preview.existingClassId)
        assertEquals(1, preview.emptyRowCount)
        assertEquals(1, preview.emptyNameCount)
        assertEquals(2, preview.duplicateCount)

        val rowAnis = preview.parsedRows[0]
        assertTrue(ImportRowIssueType.DUPLICATE_IN_CLASS in rowAnis.issues)
        assertTrue(ImportRowIssueType.DUPLICATE_NIS_IN_CLASS in rowAnis.issues)
        assertFalse(rowAnis.isSelected)

        val rowEmptyName = preview.parsedRows[1]
        assertTrue(ImportRowIssueType.EMPTY_NAME in rowEmptyName.issues)
        assertFalse(rowEmptyName.isSelected)

        val rowBudi1 = preview.parsedRows[2]
        assertTrue(rowBudi1.isSelected)

        val rowBudi2 = preview.parsedRows[3]
        assertTrue(ImportRowIssueType.DUPLICATE_IN_FILE in rowBudi2.issues)
        assertFalse(rowBudi2.isSelected)
    }

    // === 4. CSV QUOTES, COMMAS, NEWLINES, INDONESIAN NAMES & "nis" BUGFIX ===

    @Test
    fun `csv import handles quotes commas newlines Indonesian chars and nis substrings`() = runTest {
        val classId = repository.addClass(SchoolClass(name = "X-1", subject = "Bahasa Indonesia"))
        val csv = """
            NIS,Nama Siswa,Jenis Kelamin
            101,"Anis, S.Pd. (Calon)",P
            102,"Danis ""Dodo"" Pratama",L
            103,"Nisa
            Kurnia",P
            104,Denisa,P
            105,Hanis Ma'ruf,L
        """.trimIndent()

        val imported = repository.importStudentsFromCsv(classId, csv)
        assertEquals(5, imported)

        val students = repository.getStudentsByClassDirect(classId).sortedBy { it.nis }
        assertEquals("Anis, S.Pd. (Calon)", students[0].name)
        assertEquals("Danis \"Dodo\" Pratama", students[1].name)
        assertEquals("Nisa\nKurnia", students[2].name)
        assertEquals("Denisa", students[3].name)
        assertEquals("Hanis Ma'ruf", students[4].name)
    }

    // === 5. CSV EXPORT: FULL DATA, EMPTY VS ZERO, ESCAPING, FORMULA INJECTION ===

    @Test
    fun `csv export escapes quotes prevents formula injection and distinguishes empty from zero`() {
        val schoolClass = SchoolClass(id = 1, name = "XI IPA 1", subject = "Matematika", defaultKkm = 75)
        val students = listOf(
            Student(id = 1, classId = 1, nis = "001", name = "Anis, \"Bintang\"", gender = "P"),
            Student(id = 2, classId = 1, nis = "=CMD|' /C calc'!A0", name = "+SUM(1,1)", gender = "L"),
            Student(id = 3, classId = 1, nis = "003", name = "@alert", gender = "L")
        )
        val assessments = (1..6).map { i ->
            Assessment(id = i.toLong(), classId = 1, title = "Tugas $i", kkm = 75, resultScale = GradingEngine.SCALE_0_100)
        }
        val scoresMap = mapOf(
            // Student 1 has real ZERO on Tugas 1 and EMPTY on Tugas 2..6
            Pair(1L, 1L) to StudentScore(assessmentId = 1, studentId = 1, finalScore = 0.0, resultScaleSnapshot = GradingEngine.SCALE_0_100),
            // Student 2 has 80 on Tugas 1 and 90 on Tugas 6
            Pair(1L, 2L) to StudentScore(assessmentId = 1, studentId = 2, finalScore = 80.0, resultScaleSnapshot = GradingEngine.SCALE_0_100),
            Pair(6L, 2L) to StudentScore(assessmentId = 6, studentId = 2, finalScore = 90.0, resultScaleSnapshot = GradingEngine.SCALE_0_100)
        )

        val csv = ExportHelper.buildCsvContent(
            schoolClass = schoolClass,
            students = students,
            assessments = assessments,
            scoresMap = scoresMap,
            displayScale = GradingEngine.SCALE_0_100,
            delimiter = ';'
        )

        // All 6 assessment headers present
        (1..6).forEach { i ->
            assertTrue("Missing Tugas $i header", csv.contains("Tugas $i (KKM 75.0)"))
        }

        // Formula injection neutralized with leading single quote
        assertTrue(csv.contains("'=CMD|' /C calc'!A0"))
        assertTrue(csv.contains("'+SUM(1,1)"))
        assertTrue(csv.contains("'@alert"))

        // Quotes escaped properly (RFC 4180)
        assertTrue(csv.contains("\"Anis, \"\"Bintang\"\"\""))

        // Parse back with our RFC 4180 parser to verify exact empty vs 0.0 distinction
        val parsed = CsvParserAndWriter.parseToRows(csv, forcedDelimiter = ';')
        val headerIdx = parsed.indexOfFirst { it.firstOrNull() == "No" }
        assertTrue(headerIdx >= 0)

        val rowStudent1 = parsed[headerIdx + 1]
        assertEquals("0.0", rowStudent1[4])  // Tugas 1 real zero
        assertEquals("", rowStudent1[5])     // Tugas 2 truly EMPTY (NOT 0.0)
        assertEquals("0.0", rowStudent1[10]) // Average of single 0.0 score

        val rowStudent3 = parsed[headerIdx + 3]
        assertEquals("", rowStudent3[4])                // Unscored stays empty
        assertEquals("", rowStudent3[10])               // Unscored average stays empty
        assertEquals("BELUM DINILAI", rowStudent3[11])  // Clear status label
    }

    // === 6. PDF EXPORT: > 28 STUDENTS & > 4 ASSESSMENTS (LANDSCAPE + MULTI-BAND + MULTI-PAGE) ===

    @Test
    fun `pdf export layout handles more than 28 students and more than 4 assessments without truncation`() {
        val schoolClass = SchoolClass(id = 1, name = "XII RPL", subject = "Pemrograman", defaultKkm = 75)
        val students = (1..42).map { i ->
            Student(id = i.toLong(), classId = 1, nis = "2025${i.toString().padStart(3, '0')}", name = "Siswa Ke-$i Anis", gender = if (i % 2 == 0) "P" else "L")
        }
        val assessments = (1..12).map { i ->
            Assessment(id = i.toLong(), classId = 1, title = "Penilaian $i", kkm = 75, resultScale = GradingEngine.SCALE_0_100)
        }
        val scoresMap = mapOf(
            Pair(1L, 1L) to StudentScore(assessmentId = 1, studentId = 1, finalScore = 88.5, resultScaleSnapshot = GradingEngine.SCALE_0_100),
            Pair(12L, 42L) to StudentScore(assessmentId = 12, studentId = 42, finalScore = 92.0, resultScaleSnapshot = GradingEngine.SCALE_0_100)
        )

        val agg = GradingEngine.aggregateClass(students, assessments, scoresMap, GradingEngine.SCALE_0_100, 75)
        val plan = ExportHelper.buildPdfLayoutPlan(agg.studentAggregations, assessments)

        // > 4 assessments automatically switches to Landscape A4
        assertTrue(plan.isLandscape)
        assertEquals(842, plan.pageWidth)
        assertEquals(595, plan.pageHeight)

        // All 12 assessments must appear across bands (zero dropped columns)
        val distinctAssessmentIds = plan.pages.flatMap { it.assessmentsInBand }.map { it.id }.toSet()
        assertEquals((1L..12L).toSet(), distinctAssessmentIds)

        // Within every band, ALL 42 students must appear (zero dropped rows)
        for (bandIdx in 0 until plan.totalBands) {
            val studentsInBand = plan.pages
                .filter { it.bandIndex == bandIdx }
                .flatMap { it.studentsOnPage }
                .map { it.student.id }
            assertEquals("Band $bandIdx must contain all 42 students", (1L..42L).toList(), studentsInBand)
        }

        // Multiple pages produced with sequential numbering & signature on final page
        assertTrue("Expected multi-page PDF for 42 students & 12 assessments", plan.pages.size >= 4)
        assertTrue(plan.pages.last().drawSignature)
        assertEquals(plan.pages.size, plan.pages.last().pageNumber)
        plan.pages.forEachIndexed { idx, p ->
            assertEquals(idx + 1, p.pageNumber)
            assertEquals(plan.pages.size, p.totalPages)
        }

        // Verify empty/unscored values are null in aggregation and format to "-" (never "0")
        val unscoredStudentAgg = agg.studentAggregations.first { it.student.id == 2L }
        assertNull(unscoredStudentAgg.averageScore)
        assertNull(unscoredStudentAgg.assessmentScores[1L])
        assertEquals("-", GradingEngine.formatScore(unscoredStudentAgg.assessmentScores[1L], GradingEngine.SCALE_0_100))
        assertEquals("-", GradingEngine.formatScore(unscoredStudentAgg.averageScore, GradingEngine.SCALE_0_100))

        // Verify Portrait A4 when assessments <= 4
        val portraitPlan = ExportHelper.buildPdfLayoutPlan(agg.studentAggregations, assessments.take(4))
        assertFalse(portraitPlan.isLandscape)
        assertEquals(595, portraitPlan.pageWidth)
        assertEquals(842, portraitPlan.pageHeight)
        assertEquals(
            (1L..42L).toList(),
            portraitPlan.pages.flatMap { it.studentsOnPage }.map { it.student.id }
        )
    }

    // === 7. ROOM TRANSACTION ROLLBACK ON FAILURE & SAFE EXISTING DATA PROTECTION ===

    @Test
    fun `failed multi-sheet import rolls back atomically leaving existing data untouched`() = runTest {
        val existingClassId = repository.addClass(SchoolClass(name = "7A", subject = "Matematika"))
        repository.addStudent(Student(classId = existingClassId, nis = "0001", name = "Anis Lama", gender = "P"))

        val failingRepo = GradeRepository(
            dao = database.appDao(),
            runInTransaction = { block ->
                database.withTransaction {
                    block()
                    throw IllegalStateException("Simulasi kegagalan disk saat transaksi impor")
                }
            }
        )

        val rows = listOf(
            listOf("NIS", "Nama Siswa", "L/P"),
            listOf("0101", "Siswa Baru A", "L"),
            listOf("0102", "Siswa Baru B", "P")
        )
        val workbook = com.example.util.RawSpreadsheetWorkbook(
            fileType = com.example.util.ImportFileType.XLSX,
            fileName = "fail_test.xlsx",
            sheets = listOf(
                com.example.util.RawSpreadsheetSheet(0, "8A - IPA", rows),
                com.example.util.RawSpreadsheetSheet(1, "8B - IPS", rows)
            )
        )
        val previews = SpreadsheetImportEngine.buildWorkbookPreviews(
            workbook = workbook,
            existingClasses = repository.getAllClassesDirect(),
            existingStudentsByClass = repository.getAllStudentsGroupedByClassDirect()
        )

        var caught = false
        try {
            failingRepo.importPreparedSheets(previews)
        } catch (_: IllegalStateException) {
            caught = true
        }
        assertTrue("Expected transaction exception", caught)

        // Verify database is completely untouched!
        val classesAfter = repository.getAllClassesDirect()
        assertEquals(1, classesAfter.size)
        assertEquals("7A", classesAfter.first().name)
        val studentsAfter = repository.getStudentsByClassDirect(existingClassId)
        assertEquals(1, studentsAfter.size)
        assertEquals("Anis Lama", studentsAfter.first().name)
    }

    @Test
    fun `legacy xls header is rejected with clear Indonesian message`() {
        val fakeXlsHeader = byteArrayOf(
            0xD0.toByte(), 0xCF.toByte(), 0x11, 0xE0.toByte(),
            0xA1.toByte(), 0xB1.toByte(), 0x1A, 0xE1.toByte(),
            0x00, 0x00, 0x00, 0x00
        )
        var message = ""
        try {
            XlsxWorkbookReader.readWorkbook(ByteArrayInputStream(fakeXlsHeader), "lama.xls")
        } catch (e: XlsxWorkbookReader.XlsxReadException) {
            message = e.message.orEmpty()
        }
        assertTrue(message.contains(".xls"))
        assertTrue(message.contains(".xlsx"))
    }

    @Test
    fun `merge update preserves student id and existing scores`() = runTest {
        val classId = repository.addClass(SchoolClass(name = "7C", subject = "Matematika"))
        val studentId = repository.addStudent(Student(classId = classId, nis = "777", name = "Anis", gender = "L"))
        val assessmentId = repository.addAssessment(Assessment(classId = classId, title = "UH 1", kkm = 75))
        repository.saveStudentScore(
            assessment = repository.getAssessmentDirect(assessmentId)!!,
            studentId = studentId,
            aspect1 = 4, aspect2 = 4, aspect3 = 4, aspect4 = 0, aspect5 = 0, aspect6 = 0, aspect7 = 0,
            bonusScore = 0
        )

        val rows = listOf(
            listOf("NIS", "Nama Siswa", "L/P"),
            listOf("777", "Anis", "P") // Update gender L -> P
        )
        val wb = com.example.util.RawSpreadsheetWorkbook(
            fileType = com.example.util.ImportFileType.XLSX,
            fileName = "update.xlsx",
            sheets = listOf(com.example.util.RawSpreadsheetSheet(0, "7C - Matematika", rows))
        )
        val preview = SpreadsheetImportEngine.buildWorkbookPreviews(
            workbook = wb,
            existingClasses = repository.getAllClassesDirect(),
            existingStudentsByClass = repository.getAllStudentsGroupedByClassDirect()
        ).first().copy(conflictAction = SheetConflictAction.MERGE_UPDATE_EXISTING)

        val revalidated = SpreadsheetImportEngine.recomputeSheetPreview(
            preview = preview,
            existingClasses = repository.getAllClassesDirect(),
            existingStudentsByClass = repository.getAllStudentsGroupedByClassDirect()
        )
        val summary = repository.importPreparedSheets(listOf(revalidated))
        assertEquals(0, summary.totalInserted)
        assertEquals(1, summary.totalUpdated)

        val afterStudents = repository.getStudentsByClassDirect(classId)
        assertEquals(1, afterStudents.size)
        assertEquals(studentId, afterStudents.first().id)
        assertEquals("P", afterStudents.first().gender)
        // Score must remain completely intact!
        val scoresAfter = repository.getScoresByAssessmentDirect(assessmentId)
        assertEquals(1, scoresAfter.size)
        assertEquals(studentId, scoresAfter.first().studentId)
    }

    // === Minimal Real OOXML .xlsx Generator for Unit Testing ===

    private data class TestSheet(val name: String, val xml: String)

    private fun buildMinimalXlsx(sharedStrings: List<String>, sheets: List<TestSheet>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zos ->
            fun putEntry(path: String, content: String) {
                zos.putNextEntry(ZipEntry(path))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val sheetsXml = sheets.mapIndexed { idx, s ->
                """<sheet name="${escapeXml(s.name)}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>"""
            }.joinToString("")
            putEntry(
                "xl/workbook.xml",
                """<?xml version="1.0" encoding="UTF-8"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>$sheetsXml</sheets></workbook>"""
            )

            val relsXml = sheets.mapIndexed { idx, _ ->
                """<Relationship Id="rId${idx + 1}" Target="worksheets/sheet${idx + 1}.xml"/>"""
            }.joinToString("")
            putEntry(
                "xl/_rels/workbook.xml.rels",
                """<?xml version="1.0" encoding="UTF-8"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">$relsXml<Relationship Id="rId${sheets.size + 1}" Target="sharedStrings.xml"/></Relationships>"""
            )

            val siXml = sharedStrings.joinToString("") { s ->
                """<si><t xml:space="preserve">${escapeXml(s)}</t></si>"""
            }
            putEntry(
                "xl/sharedStrings.xml",
                """<?xml version="1.0" encoding="UTF-8"?><sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" count="${sharedStrings.size}" uniqueCount="${sharedStrings.size}">$siXml</sst>"""
            )

            sheets.forEachIndexed { idx, s ->
                putEntry("xl/worksheets/sheet${idx + 1}.xml", s.xml.trimStart())
            }
        }
        return out.toByteArray()
    }

    private fun escapeXml(raw: String): String {
        return raw
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
            .replace("\"", "&quot;")
    }
}
