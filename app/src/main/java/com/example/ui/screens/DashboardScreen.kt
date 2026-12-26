package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Assignment
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.Assessment
import com.example.domain.GradingEngine
import com.example.ui.components.*
import com.example.ui.theme.LishThemeTokens
import com.example.ui.viewmodel.LishNilaiViewModel
import com.example.ui.viewmodel.MainTab

@Composable
fun DashboardScreen(
    viewModel: LishNilaiViewModel
) {
    val context = LocalContext.current
    val ext = LishThemeTokens.colors
    val allClasses by viewModel.allClasses.collectAsState()
    val selectedClass by viewModel.selectedClass.collectAsState()
    val students by viewModel.classStudents.collectAsState()
    val studentCountsByClass by viewModel.studentCountsByClass.collectAsState()
    val assessments by viewModel.classAssessments.collectAsState()
    val classAllScores by viewModel.classAllScores.collectAsState()
    val remedialList by viewModel.remedialList.collectAsState()
    val displayScale by viewModel.displayScale.collectAsState()

    var showAddClassDialog by remember { mutableStateOf(false) }
    var showAddAssessmentDialog by remember { mutableStateOf(false) }
    var copyTargetAssessment by remember { mutableStateOf<Assessment?>(null) }
    var classDropdownExpanded by remember { mutableStateOf(false) }

    val activeClass = selectedClass ?: allClasses.firstOrNull()
    val totalStudentsAllClasses = remember(studentCountsByClass, students) {
        studentCountsByClass.values.sum().takeIf { it > 0 } ?: students.size
    }

    // Aggregate across ALL assessments in this class (never treats unscored as 0.0!)
    val classAggregation = remember(students, assessments, classAllScores, displayScale, activeClass) {
        val scoresMap = classAllScores.associateBy { Pair(it.assessmentId, it.studentId) }
        GradingEngine.aggregateClass(
            students = students,
            assessments = assessments,
            scoresMap = scoresMap,
            displayScale = displayScale,
            classDefaultKkm = activeClass?.defaultKkm ?: 75
        )
    }
    val classAverage = GradingEngine.formatScore(classAggregation.classAverage, displayScale)
    val scaleUnit = if (displayScale == GradingEngine.SCALE_1_5) "/ 5" else "/ 100"

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            FloatingActionButton(
                onClick = {
                    if (activeClass != null) {
                        showAddAssessmentDialog = true
                    } else {
                        showAddClassDialog = true
                    }
                },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.testTag("dashboard_fab")
            ) {
                Icon(Icons.Default.Add, contentDescription = "Tambah Penilaian")
            }
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            contentPadding = PaddingValues(top = 12.dp, bottom = 88.dp)
        ) {
            // === ACTIVE CLASS CARD (Clean White + Subtle Brand Accent) ===
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, ext.softDivider),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(4.dp)
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(MaterialTheme.colorScheme.primary, ext.goldAccent)
                                    )
                                )
                        )
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "KELAS AKTIF",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp
                                )

                                Box {
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                        border = BorderStroke(1.dp, ext.softDivider),
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(10.dp))
                                            .clickable { classDropdownExpanded = true }
                                            .testTag("switch_class_dropdown_button")
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            modifier = Modifier
                                                .heightIn(min = 36.dp)
                                                .padding(start = 12.dp, end = 6.dp)
                                        ) {
                                            Text(
                                                text = "Ganti Kelas",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Icon(
                                                Icons.Default.ArrowDropDown,
                                                contentDescription = "Pilih kelas lain",
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    DropdownMenu(
                                        expanded = classDropdownExpanded,
                                        onDismissRequest = { classDropdownExpanded = false }
                                    ) {
                                        allClasses.forEach { c ->
                                            val isCurrent = c.id == activeClass?.id
                                            DropdownMenuItem(
                                                text = {
                                                    Text(
                                                        "${c.name} — ${c.subject}",
                                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                    )
                                                },
                                                onClick = {
                                                    viewModel.selectClass(c.id)
                                                    classDropdownExpanded = false
                                                }
                                            )
                                        }
                                        HorizontalDivider(color = ext.softDivider)
                                        DropdownMenuItem(
                                            text = {
                                                Row(verticalAlignment = Alignment.CenterVertically) {
                                                    Icon(
                                                        Icons.Default.Add,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.primary,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                    Spacer(modifier = Modifier.width(8.dp))
                                                    Text(
                                                        "Tambah Kelas Baru",
                                                        color = MaterialTheme.colorScheme.primary,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            },
                                            onClick = {
                                                classDropdownExpanded = false
                                                showAddClassDialog = true
                                            }
                                        )
                                    }
                                }
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = activeClass?.name ?: "Belum ada kelas",
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "${activeClass?.subject ?: "Mata Pelajaran"} • TA ${activeClass?.academicYear ?: "-"} (${activeClass?.semester ?: "Ganjil"})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = ext.goldContainer,
                                    border = BorderStroke(1.dp, ext.goldAccent.copy(alpha = 0.55f))
                                ) {
                                    Text(
                                        text = "KKM ${activeClass?.defaultKkm ?: 75}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = ext.onGoldContainer,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    )
                                }

                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                    border = BorderStroke(1.dp, ext.softDivider),
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable {
                                            val next = if (displayScale == GradingEngine.SCALE_0_100) {
                                                GradingEngine.SCALE_1_5
                                            } else {
                                                GradingEngine.SCALE_0_100
                                            }
                                            viewModel.setDisplayScale(next)
                                        }
                                        .testTag("dashboard_scale_toggle")
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.SwapHoriz,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = if (displayScale == GradingEngine.SCALE_1_5) "Skala 1–5" else "Skala 0–100",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // === SUMMARY STATS GRID (ALL REQUIRED METRICS) ===
            item {
                LishSectionHeader(title = "Ringkasan Akademik")
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LishStatCard(
                            title = "Jumlah Kelas",
                            value = "${allClasses.size}",
                            subtitle = "kelas",
                            icon = Icons.Default.Class,
                            tone = LishBadgeTone.PRIMARY,
                            onClick = { viewModel.setTab(MainTab.KELOLA) },
                            modifier = Modifier.weight(1f)
                        )
                        LishStatCard(
                            title = "Jumlah Siswa",
                            value = "${students.size}",
                            subtitle = if (allClasses.size > 1) "total $totalStudentsAllClasses" else "di kelas",
                            icon = Icons.Default.People,
                            tone = LishBadgeTone.PRIMARY,
                            onClick = { viewModel.setTab(MainTab.KELOLA) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LishStatCard(
                            title = "Penilaian",
                            value = "${assessments.size}",
                            subtitle = "materi",
                            icon = Icons.AutoMirrored.Filled.Assignment,
                            tone = LishBadgeTone.NEUTRAL,
                            onClick = { viewModel.setTab(MainTab.PENILAIAN) },
                            modifier = Modifier.weight(1f)
                        )
                        LishStatCard(
                            title = "Rata-rata Nilai",
                            value = classAverage,
                            subtitle = scaleUnit,
                            icon = Icons.AutoMirrored.Filled.TrendingUp,
                            tone = LishBadgeTone.GOLD,
                            onClick = { viewModel.setTab(MainTab.REKAP) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        LishStatCard(
                            title = "Belum Dinilai",
                            value = "${classAggregation.unscoredStudentCount}",
                            subtitle = "siswa",
                            icon = Icons.Default.HourglassEmpty,
                            tone = LishBadgeTone.NEUTRAL,
                            onClick = { viewModel.setTab(MainTab.PENILAIAN) },
                            modifier = Modifier.weight(1f)
                        )
                        LishStatCard(
                            title = "Perlu Remedial",
                            value = "${remedialList.size}",
                            subtitle = if (remedialList.isEmpty()) "aman" else "di bawah KKM",
                            icon = if (remedialList.isEmpty()) Icons.Default.CheckCircleOutline else Icons.Default.WarningAmber,
                            tone = if (remedialList.isNotEmpty()) LishBadgeTone.ALERT else LishBadgeTone.NEUTRAL,
                            onClick = { viewModel.setTab(MainTab.REMEDIAL) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            // === SPOTLIGHT: PENILAIAN TERAKHIR ===
            if (assessments.isNotEmpty()) {
                val currentAssessment = assessments.first()
                item {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                viewModel.selectAssessment(currentAssessment.id)
                                viewModel.setTab(MainTab.PENILAIAN)
                            },
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, ext.softDivider),
                        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                LishStatusBadge(text = "Penilaian Terakhir", tone = LishBadgeTone.PRIMARY)
                                Text(
                                    text = "KKM ${currentAssessment.kkm}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }

                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = currentAssessment.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (currentAssessment.topic.isNotBlank()) {
                                    Text(
                                        text = "Materi: ${currentAssessment.topic}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                InfoPill(
                                    label = "Metode",
                                    value = if (currentAssessment.calculationMethod == GradingEngine.CALC_WEIGHTED_AVERAGE) "Berbobot" else "Rata-rata",
                                    modifier = Modifier.weight(1f)
                                )
                                InfoPill(
                                    label = "Skala",
                                    value = when (currentAssessment.inputMethod) {
                                        GradingEngine.INPUT_SCALE_1_5 -> "Skala 1–5"
                                        GradingEngine.INPUT_MANUAL_NUMERIC -> "Manual"
                                        else -> "${currentAssessment.minScore}–${currentAssessment.maxScore}"
                                    },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }

            // === CONCISE REMEDIAL BANNER (ONLY IF NEEDED) ===
            if (remedialList.isNotEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(containerColor = ext.alertRedContainer),
                        border = BorderStroke(1.dp, ext.alertRed.copy(alpha = 0.25f))
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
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
                                    Icon(
                                        Icons.Default.WarningAmber,
                                        contentDescription = null,
                                        tint = ext.alertRed,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = "${remedialList.size} nilai di bawah KKM",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = ext.onAlertRedContainer
                                    )
                                }
                                TextButton(
                                    onClick = { viewModel.setTab(MainTab.REMEDIAL) },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Lihat", color = ext.alertRed, fontWeight = FontWeight.Bold)
                                }
                            }

                            remedialList.take(2).forEachIndexed { idx, item ->
                                val conv = GradingEngine.convertScore(item.score, item.resultScale, displayScale)
                                Text(
                                    text = "${idx + 1}. ${item.studentName} (${GradingEngine.formatScore(conv, displayScale)}) • ${item.assessmentTitle}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = ext.onAlertRedContainer.copy(alpha = 0.9f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    activeClass?.let { cls ->
                                        viewModel.copyRemedialWhatsApp(context, cls, "Semua Penilaian")
                                    }
                                },
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, ext.alertRed.copy(alpha = 0.4f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = ext.alertRed),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                            ) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Salin Daftar Remedial WA", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                    }
                }
            }

            // === QUICK ACTIONS ===
            item {
                LishSectionHeader(title = "Aksi Cepat")
            }

            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, ext.softDivider),
                    shape = RoundedCornerShape(16.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                        QuickActionRow(
                            icon = Icons.Default.EditNote,
                            title = "Mulai Penilaian",
                            subtitle = "Nilai siswa individu, kelompok, atau gabungan",
                            tone = LishBadgeTone.PRIMARY,
                            onClick = { viewModel.setTab(MainTab.PENILAIAN) }
                        )
                        HorizontalDivider(color = ext.softDivider.copy(alpha = 0.7f))
                        QuickActionRow(
                            icon = Icons.Default.TableChart,
                            title = "Rekapitulasi & Ekspor",
                            subtitle = "Ringkasan seluruh nilai, ekspor Excel & PDF",
                            tone = LishBadgeTone.PRIMARY,
                            onClick = { viewModel.setTab(MainTab.REKAP) }
                        )
                        HorizontalDivider(color = ext.softDivider.copy(alpha = 0.7f))
                        QuickActionRow(
                            icon = Icons.Default.WarningAmber,
                            title = "Tindak Lanjut Remedial",
                            subtitle = "Pantau nilai di bawah KKM & kirim ke WhatsApp",
                            tone = if (remedialList.isNotEmpty()) LishBadgeTone.ALERT else LishBadgeTone.NEUTRAL,
                            onClick = { viewModel.setTab(MainTab.REMEDIAL) }
                        )
                        HorizontalDivider(color = ext.softDivider.copy(alpha = 0.7f))
                        QuickActionRow(
                            icon = Icons.Default.FolderShared,
                            title = "Kelola Data & Backup",
                            subtitle = "Siswa, kelompok, impor Excel, backup & tema",
                            tone = LishBadgeTone.GOLD,
                            onClick = { viewModel.setTab(MainTab.KELOLA) }
                        )
                    }
                }
            }

            // === RECENT ASSESSMENTS ===
            item {
                LishSectionHeader(
                    title = "Daftar Penilaian (${assessments.size})",
                    actionLabel = if (assessments.isNotEmpty()) "Lihat Semua" else null,
                    onActionClick = { viewModel.setTab(MainTab.PENILAIAN) }
                )
            }

            if (assessments.isEmpty()) {
                item {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                        border = BorderStroke(1.dp, ext.softDivider),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        LishEmptyState(
                            icon = Icons.Default.AssignmentLate,
                            title = "Belum Ada Penilaian",
                            description = "Buat penilaian pertama untuk mulai menilai siswa atau kelompok.",
                            actionLabel = "Buat Penilaian Baru",
                            onActionClick = {
                                if (activeClass != null) showAddAssessmentDialog = true else showAddClassDialog = true
                            }
                        )
                    }
                }
            } else {
                items(assessments, key = { it.id }) { assessment ->
                    LishAssessmentCard(
                        assessment = assessment,
                        onOpenClick = {
                            viewModel.selectAssessment(assessment.id)
                            viewModel.setTab(MainTab.PENILAIAN)
                        },
                        onCopyClick = { copyTargetAssessment = assessment }
                    )
                }
            }
        }
    }

    if (showAddClassDialog) {
        ClassDialog(
            onDismiss = { showAddClassDialog = false },
            onConfirm = { name, subject, year, semester, kkm ->
                viewModel.addClass(name, subject, year, semester, kkm)
                showAddClassDialog = false
            }
        )
    }

    if (showAddAssessmentDialog && activeClass != null) {
        AssessmentDialog(
            classId = activeClass.id,
            onDismiss = { showAddAssessmentDialog = false },
            onConfirmWithIndicators = { newAssessment, indicators ->
                viewModel.saveAssessmentWithIndicators(newAssessment, indicators, isNew = true)
                showAddAssessmentDialog = false
            }
        )
    }

    copyTargetAssessment?.let { source ->
        CopyAssessmentDialog(
            sourceAssessment = source,
            allClasses = allClasses,
            studentCountsByClass = studentCountsByClass,
            onDismiss = { copyTargetAssessment = null },
            onConfirmCopy = { targetClasses, newTitle, useTargetDefaultKkm ->
                viewModel.copyAssessmentToClasses(
                    sourceAssessment = source,
                    targetClasses = targetClasses,
                    newTitle = newTitle,
                    useTargetClassDefaultKkm = useTargetDefaultKkm
                )
                copyTargetAssessment = null
            }
        )
    }
}

@Composable
private fun InfoPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun QuickActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    tone: LishBadgeTone,
    onClick: () -> Unit
) {
    val ext = LishThemeTokens.colors
    val badgeBg = when (tone) {
        LishBadgeTone.PRIMARY -> MaterialTheme.colorScheme.primaryContainer
        LishBadgeTone.NEUTRAL -> MaterialTheme.colorScheme.surfaceVariant
        LishBadgeTone.GOLD -> ext.goldContainer
        LishBadgeTone.ALERT -> ext.alertRedContainer
    }
    val iconTint = when (tone) {
        LishBadgeTone.PRIMARY -> MaterialTheme.colorScheme.primary
        LishBadgeTone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
        LishBadgeTone.GOLD -> ext.onGoldContainer
        LishBadgeTone.ALERT -> ext.alertRed
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(RoundedCornerShape(10.dp))
            .clickable { onClick() }
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(badgeBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(20.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.ArrowForward,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(18.dp)
        )
    }
}
