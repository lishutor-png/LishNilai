package com.example

import android.content.Context
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import com.example.data.local.AppDatabase
import com.example.data.model.Assessment
import com.example.data.model.AssessmentIndicator
import com.example.data.model.SchoolClass
import com.example.data.model.Student
import com.example.data.repository.GradeRepository
import com.example.domain.GradingEngine
import com.example.util.SpreadsheetImportEngine
import com.example.util.XlsxTemplateWriter
import com.example.util.XlsxWorkbookReader
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase7ImportTemplateAndCopyTest {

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

    @Test
    fun excelTemplate_isValidMultiSheetXlsx_andRoundTripsThroughImportEngine() {
        val bytes = XlsxTemplateWriter.buildStudentImportTemplateBytes()
        assertTrue(bytes.isNotEmpty())
        assertTrue(XlsxWorkbookReader.isZipOrXlsxBytes(bytes))

        val workbook = XlsxWorkbookReader.readWorkbook(
            inputStream = ByteArrayInputStream(bytes),
            fileName = XlsxTemplateWriter.DEFAULT_TEMPLATE_FILE_NAME
        )
        assertEquals(3, workbook.sheets.size)
        assertEquals("X RPL 1 - Matematika", workbook.sheets[0].name)
        assertEquals("X RPL 2 - Informatika", workbook.sheets[1].name)
        assertEquals("Petunjuk", workbook.sheets[2].name)

        val previews = SpreadsheetImportEngine.buildWorkbookPreviews(
            workbook = workbook,
            existingClasses = emptyList(),
            existingStudentsByClass = emptyMap(),
            fallbackSubject = "Umum",
            targetSingleClassId = null
        )
        val s1 = previews[0]
        assertEquals("X RPL 1", s1.targetClassName)
        assertEquals("Matematika", s1.targetSubject)
        assertEquals(
            listOf("Anis Rahmawati", "Danis Pratama", "Nisa Salsabila"),
            s1.parsedRows.map { it.name }
        )

        val s2 = previews[1]
        assertEquals("X RPL 2", s2.targetClassName)
        assertEquals("Informatika", s2.targetSubject)
        assertEquals(
            listOf("Denisa Putri", "Raka Wijaya"),
            s2.parsedRows.map { it.name }
        )
    }

    @Test
    fun xlsxReader_handlesUtf8Bom_mixedCasePaths_percentEncodedTarget_andIllegalXmlChars() {
        val tempFile = File.createTempFile("bom_mixed_", ".xlsx", context.cacheDir)
        try {
            val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
            ZipOutputStream(FileOutputStream(tempFile)).use { zos ->
                zos.putNextEntry(ZipEntry("xl/Workbook.xml"))
                zos.write(bom)
                zos.write(
                    """<?xml version="1.0" encoding="UTF-8"?>
                    <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <sheets><sheet name="Kelas A" sheetId="1" r:id="rId1"/></sheets>
                    </workbook>""".toByteArray(Charsets.UTF_8)
                )
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("xl/_rels/workbook.xml.rels"))
                zos.write(bom)
                zos.write(
                    """<?xml version="1.0" encoding="UTF-8"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Target="worksheets/sheet%201.xml"/>
                    </Relationships>""".toByteArray(Charsets.UTF_8)
                )
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("xl/SharedStrings.xml"))
                zos.write(bom)
                zos.write(
                    (
                        """<?xml version="1.0" encoding="UTF-8"?>
                        <sst xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                          <si><t>Nama Siswa</t></si>
                          <si><t>Anis""" + "\u000B" + """ Putri</t></si>
                        </sst>"""
                        ).toByteArray(Charsets.UTF_8)
                )
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("xl/worksheets/sheet 1.xml"))
                zos.write(bom)
                zos.write(
                    """<?xml version="1.0" encoding="UTF-8"?>
                    <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">
                      <sheetData>
                        <row r="1"><c r="A1" t="s"><v>0</v></c></row>
                        <row r="2"><c r="A2" t="s"><v>1</v></c></row>
                      </sheetData>
                    </worksheet>""".toByteArray(Charsets.UTF_8)
                )
                zos.closeEntry()
            }

            val workbook = XlsxWorkbookReader.readWorkbookFromFile(tempFile, "mixed.xlsx")
            assertEquals(1, workbook.sheets.size)
            assertEquals("Kelas A", workbook.sheets[0].name)
            assertEquals("Nama Siswa", workbook.sheets[0].rows[0][0])
            assertEquals("Anis Putri", workbook.sheets[0].rows[1][0])
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun xlsxReader_guardsHugeExponentNumeric_andThrowsReadableExceptionOnCorruptXml() {
        assertEquals("12345", XlsxWorkbookReader.formatExcelNumericValue("12345.0"))
        assertEquals("2.5", XlsxWorkbookReader.formatExcelNumericValue("2.50"))
        assertEquals("1E999999999", XlsxWorkbookReader.formatExcelNumericValue("1E999999999"))
        assertEquals("Budi", XlsxWorkbookReader.formatExcelNumericValue("Budi"))

        val corruptFile = File.createTempFile("corrupt_", ".xlsx", context.cacheDir)
        try {
            ZipOutputStream(FileOutputStream(corruptFile)).use { zos ->
                zos.putNextEntry(ZipEntry("xl/workbook.xml"))
                zos.write(
                    """<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">
                      <sheets><sheet name="Rusak" sheetId="1" r:id="rId1"/></sheets>
                    </workbook>""".toByteArray(Charsets.UTF_8)
                )
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("xl/_rels/workbook.xml.rels"))
                zos.write(
                    """<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                      <Relationship Id="rId1" Target="worksheets/sheet1.xml"/>
                    </Relationships>""".toByteArray(Charsets.UTF_8)
                )
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("xl/worksheets/sheet1.xml"))
                zos.write("<worksheet><sheetData><row><c>".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            assertThrows(XlsxWorkbookReader.XlsxReadException::class.java) {
                XlsxWorkbookReader.readWorkbookFromFile(corruptFile, "corrupt.xlsx")
            }
        } finally {
            corruptFile.delete()
        }
    }

    @Test
    fun copyAssessmentToClasses_clonesConfigAndActiveIndicators_withoutCopyingScores() = runTest {
        val c1 = repository.addClass(SchoolClass(name = "X RPL 1", subject = "Informatika", defaultKkm = 75))
        val c2 = repository.addClass(SchoolClass(name = "X RPL 2", subject = "Informatika", defaultKkm = 80))
        val c3 = repository.addClass(SchoolClass(name = "X RPL 3", subject = "Informatika", defaultKkm = 70))

        val s1 = repository.addStudent(Student(classId = c1, nis = "001", name = "Anis", gender = "P"))

        val sourceAssessment = Assessment(
            classId = c1,
            title = "Proyek Web",
            topic = "HTML & CSS",
            category = "Proyek",
            kkm = 78,
            minScore = 1,
            maxScore = 5,
            inputMethod = GradingEngine.INPUT_SCALE_1_5,
            calculationMethod = GradingEngine.CALC_WEIGHTED_AVERAGE,
            resultScale = GradingEngine.SCALE_0_100,
            scoringMode = GradingEngine.MODE_COMBINED,
            individualWeight = 60.0,
            groupWeight = 40.0,
            maxFinalScore = 100.0,
            bonusScale = GradingEngine.SCALE_0_100
        )
        val indicators = listOf(
            AssessmentIndicator(assessmentId = 0L, name = "Desain UI", weight = 30.0, sortOrder = 0, isActive = true),
            AssessmentIndicator(assessmentId = 0L, name = "Kode Bersih", weight = 50.0, sortOrder = 1, isActive = true),
            AssessmentIndicator(assessmentId = 0L, name = "Presentasi", weight = 20.0, sortOrder = 2, isActive = true),
            AssessmentIndicator(assessmentId = 0L, name = "Indikator Lama", weight = 10.0, sortOrder = 3, isActive = false)
        )
        val sourceId = repository.saveAssessmentWithIndicators(sourceAssessment, indicators, isNew = true)
        val savedSource = repository.getAssessmentDirect(sourceId)!!
        val savedActiveIndicators = repository.getIndicatorsByAssessmentDirect(sourceId).filter { it.isActive }

        repository.saveStudentDynamicScore(
            assessment = savedSource,
            studentId = s1,
            indicators = savedActiveIndicators,
            indicatorScores = savedActiveIndicators.associate { it.id to 4.0 },
            bonusValue = 5.0
        )
        assertEquals(1, repository.getScoresByAssessmentDirect(sourceId).size)

        val copiedIds = repository.copyAssessmentToClasses(
            sourceAssessmentId = sourceId,
            targetClassIds = listOf(c2, c3, 99999L),
            newTitle = "Proyek Web (Salinan)",
            useTargetClassDefaultKkm = true
        )
        assertEquals(2, copiedIds.size)

        val copy2 = repository.getAssessmentDirect(copiedIds[0])!!
        val copy3 = repository.getAssessmentDirect(copiedIds[1])!!

        assertEquals(c2, copy2.classId)
        assertEquals("Proyek Web (Salinan)", copy2.title)
        assertEquals("HTML & CSS", copy2.topic)
        assertEquals("Proyek", copy2.category)
        assertEquals(80, copy2.kkm)
        assertEquals(GradingEngine.INPUT_SCALE_1_5, copy2.inputMethod)
        assertEquals(GradingEngine.CALC_WEIGHTED_AVERAGE, copy2.calculationMethod)
        assertEquals(GradingEngine.SCALE_0_100, copy2.resultScale)
        assertEquals(GradingEngine.MODE_COMBINED, copy2.scoringMode)
        assertEquals(60.0, copy2.individualWeight, 0.001)
        assertEquals(40.0, copy2.groupWeight, 0.001)
        assertEquals(100.0, copy2.maxFinalScore, 0.001)
        assertTrue(copy2.indicatorsConfigured)

        assertEquals(c3, copy3.classId)
        assertEquals(70, copy3.kkm)

        val copy2Indicators = repository.getIndicatorsByAssessmentDirect(copy2.id)
        assertEquals(3, copy2Indicators.size)
        assertEquals(listOf("Desain UI", "Kode Bersih", "Presentasi"), copy2Indicators.map { it.name })
        assertEquals(listOf(30.0, 50.0, 20.0), copy2Indicators.map { it.weight })
        assertTrue(copy2Indicators.all { it.isActive && it.assessmentId == copy2.id })

        // Verify zero scores copied and source untouched
        assertTrue(repository.getScoresByAssessmentDirect(copy2.id).isEmpty())
        assertTrue(repository.getScoresByAssessmentDirect(copy3.id).isEmpty())
        assertEquals(1, repository.getScoresByAssessmentDirect(sourceId).size)
        assertEquals("Proyek Web", repository.getAssessmentDirect(sourceId)!!.title)
    }

    @Test
    fun copyAssessmentToClasses_keepsSourceKkmWhenFlagFalse() = runTest {
        val c1 = repository.addClass(SchoolClass(name = "XI A", subject = "Matematika", defaultKkm = 75))
        val c2 = repository.addClass(SchoolClass(name = "XI B", subject = "Matematika", defaultKkm = 85))

        val sourceId = repository.saveAssessmentWithIndicators(
            Assessment(classId = c1, title = "UH 1", kkm = 72),
            listOf(AssessmentIndicator(assessmentId = 0L, name = "Konsep", weight = 100.0, sortOrder = 0, isActive = true)),
            isNew = true
        )

        val copiedIds = repository.copyAssessmentToClasses(
            sourceAssessmentId = sourceId,
            targetClassIds = listOf(c2),
            newTitle = "",
            useTargetClassDefaultKkm = false
        )
        assertEquals(1, copiedIds.size)
        val copied = repository.getAssessmentDirect(copiedIds[0])!!
        assertEquals("UH 1", copied.title)
        assertEquals(72, copied.kkm)
        assertFalse(copied.id == sourceId)
    }
}
