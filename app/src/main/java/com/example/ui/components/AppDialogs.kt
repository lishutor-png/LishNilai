package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.example.data.model.Assessment
import com.example.data.model.AssessmentIndicator
import com.example.data.model.SchoolClass
import com.example.data.model.Student
import com.example.domain.GradingEngine
import com.example.domain.StudentAndGroupHelper
import com.example.ui.theme.*

// === DIALOG ADD / EDIT CLASS ===
@Composable
fun ClassDialog(
    initialClass: SchoolClass? = null,
    onDismiss: () -> Unit,
    onConfirm: (name: String, subject: String, year: String, semester: String, kkm: Int) -> Unit
) {
    var name by remember { mutableStateOf(initialClass?.name ?: "") }
    var subject by remember { mutableStateOf(initialClass?.subject ?: "Pemrograman Web") }
    var academicYear by remember { mutableStateOf(initialClass?.academicYear ?: "2025/2026") }
    var semester by remember { mutableStateOf(initialClass?.semester ?: "Ganjil") }
    var kkmText by remember { mutableStateOf(initialClass?.defaultKkm?.toString() ?: "75") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initialClass == null) "Tambah Kelas Baru" else "Edit Data Kelas",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama Kelas (Contoh: X RPL 1)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("class_name_input"),
                    singleLine = true
                )

                OutlinedTextField(
                    value = subject,
                    onValueChange = { subject = it },
                    label = { Text("Mata Pelajaran") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("class_subject_input"),
                    singleLine = true
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = academicYear,
                        onValueChange = { academicYear = it },
                        label = { Text("Tahun Ajaran") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = semester,
                        onValueChange = { semester = it },
                        label = { Text("Semester") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }

                OutlinedTextField(
                    value = kkmText,
                    onValueChange = { if (it.all { char -> char.isDigit() }) kkmText = it },
                    label = { Text("Nilai Standar KKM (Contoh: 75)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("class_kkm_input"),
                    singleLine = true
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        val kkm = kkmText.toIntOrNull() ?: 75
                        onConfirm(name, subject, academicYear, semester, kkm)
                    }
                },
                enabled = name.isNotBlank(),
                modifier = Modifier.testTag("save_class_button")
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

private data class EditableIndicatorRow(
    val uid: Long,
    val dbId: Long = 0L,
    val name: String,
    val weightText: String
)

// === DIALOG ADD / EDIT ASSESSMENT (UNLIMITED INDICATORS, PHASE 2 GRADING ENGINE) ===
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AssessmentDialog(
    classId: Long,
    initialAssessment: Assessment? = null,
    initialIndicators: List<AssessmentIndicator> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (Assessment) -> Unit = {},
    onConfirmWithIndicators: ((Assessment, List<AssessmentIndicator>) -> Unit)? = null
) {
    var title by remember { mutableStateOf(initialAssessment?.title ?: "") }
    var topic by remember { mutableStateOf(initialAssessment?.topic ?: "") }
    var category by remember { mutableStateOf(initialAssessment?.category ?: "Tugas") }

    var scoringMode by remember {
        mutableStateOf(
            initialAssessment?.scoringMode?.ifBlank {
                if (initialAssessment.isGroupAssessment) GradingEngine.MODE_GROUP_ONLY else GradingEngine.MODE_INDIVIDUAL_ONLY
            } ?: GradingEngine.MODE_INDIVIDUAL_ONLY
        )
    }
    var indWeightText by remember {
        mutableStateOf(formatWeightInput(initialAssessment?.individualWeight ?: 50.0))
    }
    var grpWeightText by remember {
        mutableStateOf(formatWeightInput(initialAssessment?.groupWeight ?: 50.0))
    }

    var inputMethod by remember {
        mutableStateOf(initialAssessment?.inputMethod?.ifBlank { GradingEngine.INPUT_SCALE_1_5 } ?: GradingEngine.INPUT_SCALE_1_5)
    }
    var calculationMethod by remember {
        mutableStateOf(initialAssessment?.calculationMethod?.ifBlank { GradingEngine.CALC_AVERAGE } ?: GradingEngine.CALC_AVERAGE)
    }
    var resultScale by remember {
        mutableStateOf(initialAssessment?.resultScale?.ifBlank { GradingEngine.SCALE_0_100 } ?: GradingEngine.SCALE_0_100)
    }
    var bonusScale by remember {
        mutableStateOf(initialAssessment?.bonusScale?.ifBlank { resultScale } ?: resultScale)
    }

    var kkmText by remember { mutableStateOf(initialAssessment?.kkm?.toString() ?: "75") }
    var maxFinalScoreText by remember {
        mutableStateOf(
            formatWeightInput(
                initialAssessment?.maxFinalScore ?: if (resultScale == GradingEngine.SCALE_1_5) 5.0 else 100.0
            )
        )
    }

    // Legacy range bounds (shown when inputMethod == LEGACY_RANGE or MANUAL_NUMERIC)
    var minScoreText by remember { mutableStateOf(initialAssessment?.minScore?.toString() ?: "1") }
    var maxScoreText by remember { mutableStateOf(initialAssessment?.maxScore?.toString() ?: if (initialAssessment?.weightType == "1-10") "10" else "5") }
    var targetMinScoreText by remember { mutableStateOf(initialAssessment?.targetMinScore?.toInt()?.toString() ?: "67") }
    var targetMaxScoreText by remember { mutableStateOf(initialAssessment?.targetMaxScore?.toInt()?.toString() ?: "90") }

    // Dynamic unlimited indicators list
    var nextUid by remember { mutableStateOf(1000L) }
    val startingRows = remember(initialAssessment, initialIndicators) {
        val activeInit = initialIndicators.filter { it.isActive }.sortedBy { it.sortOrder }
        when {
            activeInit.isNotEmpty() -> activeInit.mapIndexed { idx, ind ->
                EditableIndicatorRow(
                    uid = idx.toLong() + 1L,
                    dbId = ind.id,
                    name = ind.name,
                    weightText = formatWeightInput(ind.weight)
                )
            }
            initialAssessment != null -> GradingEngine.getLegacyAspectNames(initialAssessment).mapIndexed { idx, name ->
                EditableIndicatorRow(
                    uid = idx.toLong() + 1L,
                    dbId = 0L,
                    name = name,
                    weightText = "1"
                )
            }
            else -> listOf(
                EditableIndicatorRow(uid = 1L, name = "Pemahaman Konsep", weightText = "1"),
                EditableIndicatorRow(uid = 2L, name = "Keterampilan / Kerapian", weightText = "1"),
                EditableIndicatorRow(uid = 3L, name = "Ketepatan Waktu", weightText = "1")
            )
        }
    }
    var indicatorRows by remember { mutableStateOf(startingRows) }

    // Live validation
    val parsedIndicators = indicatorRows.mapIndexed { idx, row ->
        AssessmentIndicator(
            id = row.dbId,
            assessmentId = initialAssessment?.id ?: 0L,
            name = row.name.trim(),
            weight = row.weightText.replace(",", ".").toDoubleOrNull() ?: -1.0,
            sortOrder = idx,
            isActive = true
        )
    }
    val totalWeight = parsedIndicators.filter { it.weight >= 0.0 && it.weight.isFinite() }.sumOf { it.weight }
    val parsedMinScore = if (inputMethod == GradingEngine.INPUT_SCALE_1_5) 1 else (minScoreText.toIntOrNull() ?: 1)
    val parsedMaxScore = if (inputMethod == GradingEngine.INPUT_SCALE_1_5) 5 else (maxScoreText.toIntOrNull() ?: 100)
    val parsedTargetMin = targetMinScoreText.replace(",", ".").toDoubleOrNull() ?: 67.0
    val parsedTargetMax = targetMaxScoreText.replace(",", ".").toDoubleOrNull() ?: 90.0
    val parsedKkm = kkmText.toIntOrNull() ?: -1
    val parsedMaxFinal = maxFinalScoreText.replace(",", ".").toDoubleOrNull() ?: -1.0
    val parsedIndW = indWeightText.replace(",", ".").toDoubleOrNull() ?: -1.0
    val parsedGrpW = grpWeightText.replace(",", ".").toDoubleOrNull() ?: -1.0

    val weightValidation = GradingEngine.validateIndicatorWeights(parsedIndicators)
    val configValidation = GradingEngine.validateAssessmentConfig(
        minScore = parsedMinScore,
        maxScore = parsedMaxScore,
        targetMinScore = parsedTargetMin,
        targetMaxScore = parsedTargetMax,
        kkm = parsedKkm,
        resultScale = resultScale,
        maxFinalScore = parsedMaxFinal,
        scoringMode = scoringMode,
        individualWeight = parsedIndW,
        groupWeight = parsedGrpW
    )
    val validationError = when {
        title.isBlank() -> "Judul penilaian tidak boleh kosong."
        !configValidation.isValid -> configValidation.errorMessage
        !weightValidation.isValid -> weightValidation.errorMessage
        else -> null
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initialAssessment == null) "Buat Penilaian Baru" else "Edit Penilaian",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (initialAssessment != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Default.Shield,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                "Perubahan indikator atau bobot tidak akan mengubah nilai historis siswa yang sudah tersimpan.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Judul Penilaian (Contoh: UH 1 / Projek 1)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("assessment_title_input"),
                    singleLine = true
                )

                OutlinedTextField(
                    value = topic,
                    onValueChange = { topic = it },
                    label = { Text("Materi / Topik Pembelajaran") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )

                // Category & KKM
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val categories = listOf("Tugas", "Ulangan", "Proyek", "Praktik")
                    var expandedCategory by remember { mutableStateOf(false) }

                    ExposedDropdownMenuBox(
                        expanded = expandedCategory,
                        onExpandedChange = { expandedCategory = it },
                        modifier = Modifier.weight(1f)
                    ) {
                        OutlinedTextField(
                            value = category,
                            onValueChange = {},
                            readOnly = true,
                            label = { Text("Kategori") },
                            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expandedCategory) },
                            modifier = Modifier.menuAnchor()
                        )
                        ExposedDropdownMenu(
                            expanded = expandedCategory,
                            onDismissRequest = { expandedCategory = false }
                        ) {
                            categories.forEach { cat ->
                                DropdownMenuItem(
                                    text = { Text(cat) },
                                    onClick = {
                                        category = cat
                                        expandedCategory = false
                                    }
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = kkmText,
                        onValueChange = { if (it.all { c -> c.isDigit() }) kkmText = it },
                        label = { Text(if (resultScale == GradingEngine.SCALE_1_5) "KKM (1–5)" else "KKM") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(0.8f),
                        singleLine = true
                    )
                }

                // Mode Penilaian: Individu / Kelompok / Gabungan
                Text(
                    "Mode Penilaian:",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        GradingEngine.MODE_INDIVIDUAL_ONLY to "Individu",
                        GradingEngine.MODE_GROUP_ONLY to "Kelompok",
                        GradingEngine.MODE_COMBINED to "Gabungan"
                    ).forEach { (mode, label) ->
                        FilterChip(
                            selected = scoringMode == mode,
                            onClick = { scoringMode = mode },
                            label = { Text(label, fontSize = 12.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (scoringMode == GradingEngine.MODE_COMBINED) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                "Bobot Gabungan Individu + Kelompok:",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = indWeightText,
                                    onValueChange = { indWeightText = it },
                                    label = { Text("Bobot Individu") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = grpWeightText,
                                    onValueChange = { grpWeightText = it },
                                    label = { Text("Bobot Kelompok") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                            }
                        }
                    }
                }

                // Metode Input Penilaian
                Text(
                    "Metode Input Nilai:",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = inputMethod == GradingEngine.INPUT_SCALE_1_5,
                        onClick = {
                            inputMethod = GradingEngine.INPUT_SCALE_1_5
                            minScoreText = "1"
                            maxScoreText = "5"
                        },
                        label = { Text("Skala 1–5 (Utama)", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = inputMethod == GradingEngine.INPUT_MANUAL_NUMERIC,
                        onClick = {
                            inputMethod = GradingEngine.INPUT_MANUAL_NUMERIC
                            if (maxScoreText == "5") maxScoreText = "100"
                        },
                        label = { Text("Angka Manual", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }

                if (inputMethod == GradingEngine.INPUT_LEGACY_RANGE) {
                    Text(
                        "Aktivitas lama menggunakan rentang konversi kustom. Skor lama tidak diubah secara diam-diam.",
                        fontSize = 11.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = targetMinScoreText,
                            onValueChange = { if (it.all { c -> c.isDigit() }) targetMinScoreText = it },
                            label = { Text("Target Min") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = targetMaxScoreText,
                            onValueChange = { if (it.all { c -> c.isDigit() }) targetMaxScoreText = it },
                            label = { Text("Target Max") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                } else if (inputMethod == GradingEngine.INPUT_MANUAL_NUMERIC) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = minScoreText,
                            onValueChange = { if (it.all { c -> c.isDigit() }) minScoreText = it },
                            label = { Text("Input Min") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = maxScoreText,
                            onValueChange = { if (it.all { c -> c.isDigit() }) maxScoreText = it },
                            label = { Text("Input Max") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f),
                            singleLine = true
                        )
                    }
                }

                // Metode Perhitungan: Rata-rata Biasa vs Berbobot
                Text(
                    "Metode Perhitungan Nilai:",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = calculationMethod == GradingEngine.CALC_AVERAGE,
                        onClick = { calculationMethod = GradingEngine.CALC_AVERAGE },
                        label = { Text("Rata-rata Biasa", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = calculationMethod == GradingEngine.CALC_WEIGHTED_AVERAGE,
                        onClick = { calculationMethod = GradingEngine.CALC_WEIGHTED_AVERAGE },
                        label = { Text("Berbobot", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Skala Hasil & Batas Maksimum
                Text(
                    "Skala Hasil & Batas Akhir:",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = resultScale == GradingEngine.SCALE_0_100,
                        onClick = {
                            if (resultScale != GradingEngine.SCALE_0_100) {
                                resultScale = GradingEngine.SCALE_0_100
                                bonusScale = GradingEngine.SCALE_0_100
                                maxFinalScoreText = "100"
                                kkmText = (parsedKkm.coerceAtLeast(0).let { if (it <= 5) (it * 20) else it }).coerceIn(0, 100).toString()
                            }
                        },
                        label = { Text("Skala 0–100", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = resultScale == GradingEngine.SCALE_1_5,
                        onClick = {
                            if (resultScale != GradingEngine.SCALE_1_5) {
                                resultScale = GradingEngine.SCALE_1_5
                                bonusScale = GradingEngine.SCALE_1_5
                                maxFinalScoreText = "5"
                                kkmText = (parsedKkm.coerceAtLeast(0).let { if (it > 5) (it / 20) else it }).coerceIn(1, 5).toString()
                            }
                        },
                        label = { Text("Skala 1–5", fontSize = 11.sp) },
                        modifier = Modifier.weight(1f)
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = maxFinalScoreText,
                        onValueChange = { maxFinalScoreText = it },
                        label = { Text("Maks Nilai Akhir") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = if (bonusScale == GradingEngine.SCALE_1_5) "1–5" else "0–100",
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Satuan Bonus") },
                        modifier = Modifier
                            .weight(1f)
                            .clickable {
                                bonusScale = if (bonusScale == GradingEngine.SCALE_0_100) GradingEngine.SCALE_1_5 else GradingEngine.SCALE_0_100
                            },
                        singleLine = true,
                        trailingIcon = {
                            IconButton(
                                onClick = {
                                    bonusScale = if (bonusScale == GradingEngine.SCALE_0_100) GradingEngine.SCALE_1_5 else GradingEngine.SCALE_0_100
                                }
                            ) {
                                Icon(Icons.Default.SwapHoriz, contentDescription = "Ubah satuan bonus")
                            }
                        }
                    )
                }

                // Dynamic Unlimited Indicators Section
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            "Indikator Penilaian (${indicatorRows.size})",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(
                            "Total bobot aktif: ${formatWeightInput(totalWeight)}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    FilledTonalButton(
                        onClick = {
                            val newRow = EditableIndicatorRow(
                                uid = nextUid++,
                                name = "Indikator ${indicatorRows.size + 1}",
                                weightText = "1"
                            )
                            indicatorRows = indicatorRows + newRow
                        },
                        modifier = Modifier.testTag("add_indicator_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Tambah", fontSize = 12.sp)
                    }
                }

                indicatorRows.forEachIndexed { index, row ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                OutlinedTextField(
                                    value = row.name,
                                    onValueChange = { updatedName ->
                                        indicatorRows = indicatorRows.map {
                                            if (it.uid == row.uid) it.copy(name = updatedName) else it
                                        }
                                    },
                                    label = { Text("Indikator ${index + 1}") },
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = row.weightText,
                                    onValueChange = { updatedWeight ->
                                        indicatorRows = indicatorRows.map {
                                            if (it.uid == row.uid) it.copy(weightText = updatedWeight) else it
                                        }
                                    },
                                    label = { Text("Bobot") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                    modifier = Modifier.width(78.dp),
                                    singleLine = true
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(
                                    onClick = {
                                        if (index > 0) {
                                            val mutable = indicatorRows.toMutableList()
                                            val item = mutable.removeAt(index)
                                            mutable.add(index - 1, item)
                                            indicatorRows = mutable
                                        }
                                    },
                                    enabled = index > 0
                                ) {
                                    Icon(Icons.Default.ArrowUpward, contentDescription = "Naikkan urutan indikator")
                                }
                                IconButton(
                                    onClick = {
                                        if (index < indicatorRows.lastIndex) {
                                            val mutable = indicatorRows.toMutableList()
                                            val item = mutable.removeAt(index)
                                            mutable.add(index + 1, item)
                                            indicatorRows = mutable
                                        }
                                    },
                                    enabled = index < indicatorRows.lastIndex
                                ) {
                                    Icon(Icons.Default.ArrowDownward, contentDescription = "Turunkan urutan indikator")
                                }
                                IconButton(
                                    onClick = {
                                        if (indicatorRows.size > 1) {
                                            indicatorRows = indicatorRows.filterNot { it.uid == row.uid }
                                        }
                                    },
                                    enabled = indicatorRows.size > 1
                                ) {
                                    Icon(Icons.Default.DeleteOutline, contentDescription = "Hapus indikator")
                                }
                            }
                        }
                    }
                }

                if (validationError != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = validationError,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (validationError == null) {
                        val activeNames = parsedIndicators.map { it.name }
                        val result = Assessment(
                            id = initialAssessment?.id ?: 0L,
                            classId = classId,
                            title = title.trim(),
                            topic = topic.trim(),
                            category = category,
                            isGroupAssessment = scoringMode == GradingEngine.MODE_GROUP_ONLY,
                            kkm = parsedKkm,
                            minScore = parsedMinScore,
                            maxScore = parsedMaxScore,
                            weightType = if (parsedMaxScore == 10) "1-10" else "1-5",
                            targetMinScore = parsedTargetMin,
                            targetMaxScore = parsedTargetMax,
                            aspectCount = activeNames.size.coerceIn(1, 7),
                            aspect1Name = activeNames.getOrNull(0) ?: "Aspek 1",
                            aspect2Name = activeNames.getOrNull(1) ?: "Aspek 2",
                            aspect3Name = activeNames.getOrNull(2) ?: "Aspek 3",
                            aspect4Name = activeNames.getOrNull(3) ?: "Aspek 4",
                            aspect5Name = activeNames.getOrNull(4) ?: "Aspek 5",
                            aspect6Name = activeNames.getOrNull(5) ?: "Aspek 6",
                            aspect7Name = activeNames.getOrNull(6) ?: "Aspek 7",
                            createdAt = initialAssessment?.createdAt ?: System.currentTimeMillis(),
                            inputMethod = inputMethod,
                            calculationMethod = calculationMethod,
                            resultScale = resultScale,
                            scoringMode = scoringMode,
                            individualWeight = if (scoringMode == GradingEngine.MODE_COMBINED) parsedIndW else 50.0,
                            groupWeight = if (scoringMode == GradingEngine.MODE_COMBINED) parsedGrpW else 50.0,
                            maxFinalScore = parsedMaxFinal,
                            bonusScale = bonusScale,
                            indicatorsConfigured = true
                        )
                        if (onConfirmWithIndicators != null) {
                            onConfirmWithIndicators(result, parsedIndicators)
                        } else {
                            onConfirm(result)
                        }
                    }
                },
                enabled = validationError == null,
                modifier = Modifier.testTag("save_assessment_button")
            ) {
                Text("Simpan Penilaian")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

private fun formatWeightInput(value: Double): String {
    return if (value % 1.0 == 0.0) value.toInt().toString() else value.toString()
}

// === QUICK SCORE RANGE DIALOG (PENGATURAN CEPAT RENTANG NILAI MIN - MAX) ===
@Composable
fun QuickScoreRangeDialog(
    assessment: Assessment,
    onDismiss: () -> Unit,
    onConfirm: (min: Double, max: Double) -> Unit
) {
    var minText by remember { mutableStateOf(assessment.targetMinScore.toInt().toString()) }
    var maxText by remember { mutableStateOf(assessment.targetMaxScore.toInt().toString()) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Atur Rentang Nilai", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text(
                    text = assessment.title,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Konversi otomatis bobot ke rentang nilai siswa:",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = minText,
                        onValueChange = { if (it.all { c -> c.isDigit() }) minText = it },
                        label = { Text("Nilai Min (Cth: 67)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = maxText,
                        onValueChange = { if (it.all { c -> c.isDigit() }) maxText = it },
                        label = { Text("Nilai Max (Cth: 90)") },
                        modifier = Modifier.weight(1f),
                        singleLine = true
                    )
                }

                // Presets
                Text("Pilihan Cepat Rentang:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf("67-90" to (67 to 90), "70-95" to (70 to 95), "60-100" to (60 to 100), "0-100" to (0 to 100)).forEach { (label, range) ->
                        val isSelected = minText == range.first.toString() && maxText == range.second.toString()
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    minText = range.first.toString()
                                    maxText = range.second.toString()
                                }
                                .border(
                                    0.8.dp,
                                    if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                    RoundedCornerShape(8.dp)
                                )
                        ) {
                            Text(
                                text = label,
                                fontSize = 11.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                val minVal = minText.toDoubleOrNull() ?: 67.0
                val maxVal = maxText.toDoubleOrNull() ?: 90.0
                val maxWeight = if (assessment.weightType == "1-10") 10 else 5
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text(
                            "Skema Penyesuaian:",
                            fontWeight = FontWeight.Bold,
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Text(
                            "• Bobot 1 = ${minVal.toInt()}\n• Bobot $maxWeight = ${maxVal.toInt()}\n• Semua nilai siswa pada penilaian ini akan otomatis dihitung ulang.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val minVal = minText.toDoubleOrNull() ?: 67.0
                    val maxVal = maxText.toDoubleOrNull() ?: 90.0
                    onConfirm(minVal, maxVal)
                },
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Terapkan Rentang")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Batal")
            }
        }
    )
}

// === DIALOG ADD / EDIT STUDENT ===
@Composable
fun StudentDialog(
    classId: Long,
    initialStudent: Student? = null,
    existingStudents: List<Student> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (nis: String, name: String, gender: String) -> Unit,
    onConfirmWithNotes: ((nis: String, name: String, gender: String, notes: String) -> Unit)? = null
) {
    var nis by remember { mutableStateOf(initialStudent?.nis ?: "") }
    var name by remember { mutableStateOf(initialStudent?.name ?: "") }
    var gender by remember { mutableStateOf(initialStudent?.gender ?: "L") }
    var notes by remember { mutableStateOf(initialStudent?.notes ?: "") }

    val duplicateCheck = remember(name, nis, existingStudents, initialStudent?.id) {
        if (existingStudents.isEmpty()) {
            StudentAndGroupHelper.StudentDuplicateCheckResult(false, false)
        } else {
            StudentAndGroupHelper.checkStudentDuplicate(
                existingStudents = existingStudents,
                name = name,
                nis = nis,
                excludeStudentId = initialStudent?.id
            )
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (initialStudent == null) "Tambah Siswa Baru" else "Edit Data Siswa",
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama Lengkap Siswa") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("student_name_input"),
                    singleLine = true
                )

                OutlinedTextField(
                    value = nis,
                    onValueChange = { nis = it },
                    label = { Text("NIS / Nomor Induk Siswa (Opsional)") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("student_nis_input"),
                    singleLine = true
                )

                if (duplicateCheck.hasAnyDuplicate) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Row(
                            modifier = Modifier.padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                Icons.Default.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            val warning = when {
                                duplicateCheck.hasDuplicateName && duplicateCheck.hasDuplicateNis ->
                                    "Nama dan NIS mirip dengan siswa \"${duplicateCheck.matchedStudentName}\" di kelas ini."
                                duplicateCheck.hasDuplicateNis ->
                                    "NIS sudah dipakai oleh siswa \"${duplicateCheck.matchedStudentName}\"."
                                else ->
                                    "Nama sudah terdaftar di kelas ini (${duplicateCheck.matchedStudentName})."
                            }
                            Text(
                                text = warning,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }

                Text("Jenis Kelamin:", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    FilterChip(
                        selected = gender == "L",
                        onClick = { gender = "L" },
                        label = { Text("Laki-laki (L)") },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = gender == "P",
                        onClick = { gender = "P" },
                        label = { Text("Perempuan (P)") },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    )
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Identitas / Catatan Tambahan (Opsional)") },
                    placeholder = { Text("Contoh: No. Absen 12, NISN, atau catatan khusus") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("student_notes_input"),
                    maxLines = 2
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (name.isNotBlank()) {
                        if (onConfirmWithNotes != null) {
                            onConfirmWithNotes(nis, name, gender, notes)
                        } else {
                            onConfirm(nis, name, gender)
                        }
                    }
                },
                enabled = name.isNotBlank(),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_student_button")
            ) {
                Text("Simpan")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Batal")
            }
        }
    )
}

// === DIALOG CHAT / COMMA-SEPARATED BATCH ADD STUDENTS ===
@Composable
fun ChatCommaStudentDialog(
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var rawText by remember { mutableStateOf("") }
    val parsedNames = remember(rawText) {
        rawText.split(",", "\n", ";")
            .map { it.trim() }
            .filter { it.isNotBlank() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Chat, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Tambah Siswa via Teks Chat", fontWeight = FontWeight.Bold)
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    "Ketik atau tempel (paste) daftar nama siswa yang dipisahkan dengan tanda koma ( , ) seperti di chat WhatsApp:",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = rawText,
                    onValueChange = { rawText = it },
                    placeholder = { Text("Contoh: Ahmad Dani, Budi Santoso, Clara Putri, Dewi Lestari, Eko Prasetyo") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(140.dp)
                        .testTag("chat_comma_input"),
                    maxLines = 6
                )

                if (parsedNames.isNotEmpty()) {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                "Terdeteksi ${parsedNames.size} Siswa:",
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontSize = 12.sp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                parsedNames.joinToString(", "),
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (rawText.isNotBlank()) {
                        onConfirm(rawText)
                    }
                },
                enabled = parsedNames.isNotEmpty(),
                modifier = Modifier.testTag("submit_chat_students_button")
            ) {
                Text("Tambah ${parsedNames.size} Siswa")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

// === DIALOG CREATE / EDIT GROUP WITH STUDENT SELECTOR & FILTERING ===
@Composable
fun GroupDialog(
    classStudents: List<Student>,
    assignedStudentIdsInOtherGroups: Set<Long> = emptySet(),
    initialGroupName: String = "",
    initialDescription: String = "",
    initialSelectedStudentIds: List<Long> = emptyList(),
    onDismiss: () -> Unit,
    onConfirm: (name: String, studentIds: List<Long>) -> Unit,
    onConfirmWithDescription: ((name: String, description: String, studentIds: List<Long>) -> Unit)? = null
) {
    var groupName by remember { mutableStateOf(initialGroupName.ifBlank { "Kelompok Baru" }) }
    var description by remember { mutableStateOf(initialDescription) }
    val selectedIds = remember { mutableStateListOf<Long>().apply { addAll(initialSelectedStudentIds.distinct()) } }
    var searchQuery by remember { mutableStateOf("") }
    var hideAssignedStudents by remember { mutableStateOf(true) }

    // Partition students into available (not in other groups) and already assigned to other groups
    val availableStudents = remember(classStudents, assignedStudentIdsInOtherGroups) {
        classStudents.filter { it.id !in assignedStudentIdsInOtherGroups }
    }
    val assignedInOtherStudents = remember(classStudents, assignedStudentIdsInOtherGroups) {
        classStudents.filter { it.id in assignedStudentIdsInOtherGroups }
    }

    // Displayed students based on hideAssigned toggle and search query
    val displayedStudents = remember(availableStudents, assignedInOtherStudents, hideAssignedStudents, searchQuery) {
        val baseList = if (hideAssignedStudents) availableStudents else classStudents
        if (searchQuery.isBlank()) {
            baseList
        } else {
            baseList.filter {
                it.name.contains(searchQuery, ignoreCase = true) ||
                it.nis.contains(searchQuery, ignoreCase = true) ||
                it.notes.contains(searchQuery, ignoreCase = true)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = if (initialGroupName.isBlank()) Icons.Default.GroupAdd else Icons.Default.Groups,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = if (initialGroupName.isBlank()) "Buat Kelompok Baru" else "Edit Kelompok",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 18.sp,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { groupName = it },
                    label = { Text("Nama Kelompok") },
                    placeholder = { Text("Contoh: Kelompok 1, Tim Alfa") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_name_input"),
                    singleLine = true
                )

                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = { Text("Deskripsi / Topik (Opsional)") },
                    placeholder = { Text("Contoh: Presentasi Bab 2") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_description_input"),
                    singleLine = true
                )

                // Search Bar
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Cari nama siswa atau NIS...") },
                    leadingIcon = {
                        Icon(Icons.Default.Search, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    },
                    trailingIcon = {
                        if (searchQuery.isNotBlank()) {
                            IconButton(
                                onClick = { searchQuery = "" },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.Clear, contentDescription = "Hapus pencarian", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("group_student_search_input"),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = MaterialTheme.colorScheme.onSurface,
                        unfocusedTextColor = MaterialTheme.colorScheme.onSurface
                    )
                )

                val ext = LishThemeTokens.colors
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer
                    ) {
                        Text(
                            text = "Dipilih: ${selectedIds.size}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "Tersedia: ${availableStudents.size}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    if (assignedInOtherStudents.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = if (hideAssignedStudents) MaterialTheme.colorScheme.surfaceVariant else ext.goldContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { hideAssignedStudents = !hideAssignedStudents }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = if (hideAssignedStudents) "+${assignedInOtherStudents.size} lain" else "Tutup lain",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (hideAssignedStudents) MaterialTheme.colorScheme.onSurfaceVariant else ext.onGoldContainer
                                )
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            val toAdd = availableStudents.map { it.id }.filter { it !in selectedIds }
                            selectedIds.addAll(toAdd)
                        },
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Text("Pilih Semua Tersedia", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                    }

                    if (selectedIds.isNotEmpty()) {
                        TextButton(
                            onClick = { selectedIds.clear() },
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Kosongkan Pilihan", fontSize = 11.sp, color = MaterialTheme.colorScheme.secondary)
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                if (classStudents.isEmpty()) {
                    Text(
                        "Belum ada data siswa di kelas ini. Kelompok tetap bisa dibuat kosong dan diisi nanti.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else if (displayedStudents.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (availableStudents.isEmpty()) "Semua siswa sudah masuk ke kelompok lain. Ketuk badge kelompok lain untuk memilih multi-kelompok." else "Tidak ada siswa yang cocok dengan pencarian.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = 240.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(displayedStudents) { student ->
                            val isChecked = selectedIds.contains(student.id)
                            val isInOtherGroup = student.id in assignedStudentIdsInOtherGroups

                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (isChecked) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f) else MaterialTheme.colorScheme.surface,
                                border = androidx.compose.foundation.BorderStroke(
                                    1.dp,
                                    if (isChecked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable {
                                        if (isChecked) selectedIds.remove(student.id)
                                        else selectedIds.add(student.id)
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = isChecked,
                                        onCheckedChange = { checked ->
                                            if (checked) selectedIds.add(student.id)
                                            else selectedIds.remove(student.id)
                                        },
                                        colors = CheckboxDefaults.colors(
                                            checkedColor = MaterialTheme.colorScheme.primary,
                                            checkmarkColor = MaterialTheme.colorScheme.onPrimary
                                        )
                                    )

                                    Box(
                                        modifier = Modifier
                                            .size(30.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (student.gender == "P") MaterialTheme.colorScheme.tertiaryContainer
                                                else MaterialTheme.colorScheme.primaryContainer
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = student.name.take(1).uppercase(),
                                            fontWeight = FontWeight.Bold,
                                            color = if (student.gender == "P") MaterialTheme.colorScheme.onTertiaryContainer
                                            else MaterialTheme.colorScheme.onPrimaryContainer,
                                            fontSize = 12.sp
                                        )
                                    }

                                    Spacer(modifier = Modifier.width(10.dp))

                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = student.name,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Row(
                                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            if (student.nis.isNotBlank()) {
                                                Text("NIS: ${student.nis}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                            Text("(${student.gender})", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                            if (isInOtherGroup) {
                                                Text(
                                                    "• Di kelompok lain",
                                                    fontSize = 10.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = LishThemeTokens.colors.onGoldContainer
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (groupName.isNotBlank()) {
                        val distinctIds = selectedIds.distinct()
                        if (onConfirmWithDescription != null) {
                            onConfirmWithDescription(groupName, description, distinctIds)
                        } else {
                            onConfirm(groupName, distinctIds)
                        }
                    }
                },
                enabled = groupName.isNotBlank(),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("save_group_button")
            ) {
                Text(
                    text = if (initialGroupName.isBlank()) "Buat (${selectedIds.size} Siswa)" else "Simpan (${selectedIds.size})",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Batal")
            }
        }
    )
}
