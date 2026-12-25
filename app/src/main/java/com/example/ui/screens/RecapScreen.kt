package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Assessment
import com.example.domain.GradingEngine
import com.example.ui.components.LishBadgeTone
import com.example.ui.components.LishEmptyState
import com.example.ui.components.LishStatusBadge
import com.example.ui.theme.LishThemeTokens
import com.example.ui.viewmodel.LishNilaiViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RecapScreen(
    viewModel: LishNilaiViewModel
) {
    val context = LocalContext.current
    val ext = LishThemeTokens.colors
    val allClasses by viewModel.allClasses.collectAsState()
    val selectedClass by viewModel.selectedClass.collectAsState()
    val students by viewModel.classStudents.collectAsState()
    val assessments by viewModel.classAssessments.collectAsState()
    val classAllScores by viewModel.classAllScores.collectAsState()
    val displayScale by viewModel.displayScale.collectAsState()

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilterAssessmentId by remember { mutableStateOf<Long?>(null) }
    var customKkm by remember { mutableStateOf(selectedClass?.defaultKkm ?: 75) }
    var showKkmDialog by remember { mutableStateOf(false) }
    var classDropdownExpanded by remember { mutableStateOf(false) }

    LaunchedEffect(selectedClass) {
        selectedClass?.defaultKkm?.let { customKkm = it }
    }

    LaunchedEffect(assessments) {
        if (selectedFilterAssessmentId != null && assessments.none { it.id == selectedFilterAssessmentId }) {
            selectedFilterAssessmentId = null
        }
    }

    val allClassScoresMap = remember(classAllScores) {
        classAllScores.associateBy { Pair(it.assessmentId, it.studentId) }
    }

    val activeAssessments = remember(assessments, selectedFilterAssessmentId) {
        if (selectedFilterAssessmentId == null) assessments
        else assessments.filter { it.id == selectedFilterAssessmentId }
    }

    val classAggregation = remember(students, activeAssessments, allClassScoresMap, displayScale, customKkm) {
        GradingEngine.aggregateClass(
            students = students,
            assessments = activeAssessments,
            scoresMap = allClassScoresMap,
            displayScale = displayScale,
            classDefaultKkm = customKkm
        )
    }

    val filteredAggregations = remember(classAggregation, searchQuery) {
        if (searchQuery.isBlank()) classAggregation.studentAggregations
        else classAggregation.studentAggregations.filter { agg ->
            agg.student.name.contains(searchQuery, ignoreCase = true) ||
                agg.student.nis.contains(searchQuery)
        }
    }

    val classAvg = GradingEngine.formatScore(classAggregation.classAverage, displayScale)
    val highestScore = GradingEngine.formatScore(classAggregation.highestScore, displayScale)
    val lowestScore = GradingEngine.formatScore(classAggregation.lowestScore, displayScale)
    val passRate = classAggregation.passRatePercent?.let { "$it%" } ?: "-"
    val kkmConvertedDisplay = GradingEngine.formatScore(
        GradingEngine.convertKkm(customKkm, GradingEngine.SCALE_0_100, displayScale),
        displayScale
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        // === HEADER & ACTION BAR ===
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, ext.softDivider),
            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
        ) {
            Column(
                modifier = Modifier.padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (selectedFilterAssessmentId == null) "Rekapitulasi Nilai" else "Rekap Penilaian Terpilih",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Box {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { classDropdownExpanded = true }
                                    .padding(vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${selectedClass?.name ?: "Pilih Kelas"} • ${selectedClass?.subject ?: "Mata Pelajaran"}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 200.dp)
                                )
                                Icon(
                                    Icons.Default.ArrowDropDown,
                                    contentDescription = "Ganti Kelas",
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = classDropdownExpanded,
                                onDismissRequest = { classDropdownExpanded = false }
                            ) {
                                allClasses.forEach { c ->
                                    DropdownMenuItem(
                                        text = { Text("${c.name} — ${c.subject}") },
                                        onClick = {
                                            viewModel.selectClass(c.id)
                                            classDropdownExpanded = false
                                        }
                                    )
                                }
                            }
                        }
                    }

                    OutlinedButton(
                        onClick = { showKkmDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp),
                        modifier = Modifier.heightIn(min = 48.dp)
                    ) {
                        Icon(
                            Icons.Default.Tune,
                            contentDescription = "Atur KKM",
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = "KKM $kkmConvertedDisplay",
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }

                // Skala Hasil Toggle (0-100 vs 1-5)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Skala:",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FilterChip(
                        selected = displayScale == GradingEngine.SCALE_0_100,
                        onClick = { viewModel.setDisplayScale(GradingEngine.SCALE_0_100) },
                        label = { Text("0–100", fontWeight = FontWeight.SemiBold) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = displayScale == GradingEngine.SCALE_1_5,
                        onClick = { viewModel.setDisplayScale(GradingEngine.SCALE_1_5) },
                        label = { Text("1–5", fontWeight = FontWeight.SemiBold) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }

                // Export Actions
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = { viewModel.exportPdf(context) },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("export_pdf_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Ekspor PDF", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = { viewModel.exportExcel(context) },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("export_excel_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Default.TableView, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Ekspor Excel", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // === ASSESSMENT FILTER CHIPS ===
        if (assessments.isNotEmpty()) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                item {
                    FilterChip(
                        selected = selectedFilterAssessmentId == null,
                        onClick = { selectedFilterAssessmentId = null },
                        label = { Text("Semua (${assessments.size})", fontWeight = FontWeight.SemiBold) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
                items(assessments, key = { it.id }) { a ->
                    FilterChip(
                        selected = selectedFilterAssessmentId == a.id,
                        onClick = { selectedFilterAssessmentId = a.id },
                        label = { Text(a.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }

        // === STATS SUMMARY BAR ===
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SummaryMetricBox(
                label = "Rerata",
                value = classAvg,
                valueColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
            SummaryMetricBox(
                label = "Tertinggi",
                value = highestScore,
                valueColor = ext.onGoldContainer,
                containerColor = ext.goldContainer,
                modifier = Modifier.weight(1f)
            )
            SummaryMetricBox(
                label = "Terendah",
                value = lowestScore,
                valueColor = if (classAggregation.totalBelowKkmCases > 0) ext.alertRed else MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            SummaryMetricBox(
                label = "Tuntas",
                value = passRate,
                valueColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier.weight(1f)
            )
        }

        if (classAggregation.unscoredStudentCount > 0) {
            Spacer(modifier = Modifier.height(8.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "${classAggregation.unscoredStudentCount} siswa belum memiliki nilai (tidak dihitung sebagai 0).",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            placeholder = { Text("Cari nama atau NIS siswa...") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { searchQuery = "" },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Clear, contentDescription = "Hapus pencarian")
                    }
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(8.dp))

        // === STUDENTS RECAP LIST ===
        if (students.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, ext.softDivider)
            ) {
                LishEmptyState(
                    icon = Icons.Default.TableChart,
                    title = "Belum Ada Siswa",
                    description = "Tambahkan siswa di tab Kelola untuk melihat rekapitulasi nilai."
                )
            }
        } else if (filteredAggregations.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, ext.softDivider)
            ) {
                LishEmptyState(
                    icon = Icons.Default.SearchOff,
                    title = "Siswa Tidak Ditemukan",
                    description = "Coba kata kunci pencarian lain."
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 88.dp)
            ) {
                items(filteredAggregations, key = { it.student.id }) { agg ->
                    StudentRecapCard(
                        studentAggregation = agg,
                        assessments = activeAssessments,
                        displayScale = displayScale
                    )
                }
            }
        }
    }

    if (showKkmDialog) {
        var kkmInput by remember { mutableStateOf(customKkm.toString()) }
        AlertDialog(
            onDismissRequest = { showKkmDialog = false },
            title = { Text("Atur Nilai Standar KKM", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Masukkan KKM dalam skala 0–100. Siswa dengan nilai di bawah KKM akan ditandai perlu remedial. Nilai kosong tidak dihitung sebagai 0.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = kkmInput,
                        onValueChange = { if (it.all { c -> c.isDigit() }) kkmInput = it },
                        label = { Text("Nilai KKM (0–100)") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("kkm_dialog_input"),
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val parsed = (kkmInput.toIntOrNull() ?: 75).coerceIn(0, 100)
                        customKkm = parsed
                        selectedClass?.let { cls ->
                            viewModel.updateClass(cls.copy(defaultKkm = parsed))
                        }
                        showKkmDialog = false
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Terapkan")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showKkmDialog = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Batal")
                }
            }
        )
    }
}

@Composable
private fun SummaryMetricBox(
    label: String,
    value: String,
    valueColor: Color,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    modifier: Modifier = Modifier
) {
    val ext = LishThemeTokens.colors
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(1.dp, ext.softDivider)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                value,
                fontSize = 15.sp,
                fontWeight = FontWeight.ExtraBold,
                color = valueColor,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StudentRecapCard(
    studentAggregation: GradingEngine.StudentAggregation,
    assessments: List<Assessment>,
    displayScale: String
) {
    val ext = LishThemeTokens.colors
    val student = studentAggregation.student
    val average = studentAggregation.averageScore
    val hasAnyScore = average != null
    val isUnderKkm = hasAnyScore && studentAggregation.isBelowKkm

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
            width = 1.dp,
            color = if (isUnderKkm) ext.alertRed.copy(alpha = 0.28f) else ext.softDivider
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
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
                            fontSize = 15.sp
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Column {
                        Text(
                            text = student.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = buildString {
                                if (student.nis.isNotBlank()) append("NIS ${student.nis} • ")
                                append("${studentAggregation.scoredCount}/${assessments.size} dinilai")
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = when {
                        !hasAnyScore -> MaterialTheme.colorScheme.surfaceVariant
                        isUnderKkm -> ext.alertRed
                        else -> MaterialTheme.colorScheme.primary
                    }
                ) {
                    Text(
                        text = if (hasAnyScore) GradingEngine.formatScore(average, displayScale) else "Belum",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = when {
                            !hasAnyScore -> MaterialTheme.colorScheme.onSurfaceVariant
                            isUnderKkm -> Color.White
                            else -> MaterialTheme.colorScheme.onPrimary
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            if (assessments.isEmpty()) {
                Text(
                    text = "Belum ada penilaian dibuat",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                // FlowRow prevents awkward horizontal scrolling on mobile phones
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    assessments.forEach { assessment ->
                        val convertedScore = studentAggregation.assessmentScores[assessment.id]
                        val isScored = convertedScore != null
                        val kkmConverted = GradingEngine.convertKkm(
                            assessment.kkm,
                            assessment.resultScale.ifBlank { GradingEngine.SCALE_0_100 },
                            displayScale
                        )
                        val isScoreUnder = isScored && convertedScore < kkmConverted

                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = when {
                                !isScored -> MaterialTheme.colorScheme.surfaceVariant
                                isScoreUnder -> ext.alertRedContainer
                                else -> MaterialTheme.colorScheme.primaryContainer
                            },
                            border = BorderStroke(
                                0.5.dp,
                                if (isScoreUnder) ext.alertRed.copy(alpha = 0.35f) else ext.softDivider
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Text(
                                    text = if (assessment.title.length > 14) assessment.title.take(13) + "…" else assessment.title,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        !isScored -> MaterialTheme.colorScheme.onSurfaceVariant
                                        isScoreUnder -> ext.onAlertRedContainer
                                        else -> MaterialTheme.colorScheme.onPrimaryContainer
                                    },
                                    maxLines = 1
                                )
                                Text(
                                    text = GradingEngine.formatScore(convertedScore, displayScale),
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = when {
                                        !isScored -> MaterialTheme.colorScheme.onSurfaceVariant
                                        isScoreUnder -> ext.alertRed
                                        else -> MaterialTheme.colorScheme.primary
                                    },
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }

            if (studentAggregation.belowKkmCount > 0) {
                LishStatusBadge(
                    text = "${studentAggregation.belowKkmCount} penilaian di bawah KKM",
                    tone = LishBadgeTone.ALERT
                )
            }
        }
    }
}
