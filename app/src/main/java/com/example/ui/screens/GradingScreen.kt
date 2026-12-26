package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import com.example.data.model.*
import com.example.data.repository.GradeRepository
import com.example.domain.GradingEngine
import com.example.ui.components.AssessmentDialog
import com.example.ui.components.CopyAssessmentDialog
import com.example.ui.components.QuickScoreRangeDialog
import com.example.ui.theme.*
import com.example.ui.viewmodel.LishNilaiViewModel
import kotlinx.coroutines.launch

enum class GradingFilter(val label: String) {
    ALL("Semua"),
    UNGRADED("Belum Dinilai"),
    PASSED("Tuntas KKM"),
    REMEDIAL("Di Bawah KKM")
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun GradingScreen(
    viewModel: LishNilaiViewModel
) {
    val coroutineScope = rememberCoroutineScope()
    val selectedClass by viewModel.selectedClass.collectAsState()
    val students by viewModel.classStudents.collectAsState()
    val assessments by viewModel.classAssessments.collectAsState()
    val groups by viewModel.classGroups.collectAsState()
    val allGroupMembers by viewModel.classAllGroupMembers.collectAsState()
    val selectedAssessment by viewModel.selectedAssessment.collectAsState()
    val currentScores by viewModel.currentScores.collectAsState()
    val assessmentIndicators by viewModel.selectedAssessmentIndicators.collectAsState()
    val currentIndicatorScores by viewModel.currentIndicatorScores.collectAsState()
    val currentGroupScores by viewModel.currentGroupScores.collectAsState()
    val displayScale by viewModel.displayScale.collectAsState()
    val allClasses by viewModel.allClasses.collectAsState()
    val studentCountsByClass by viewModel.studentCountsByClass.collectAsState()

    var showEditAssessmentDialog by remember { mutableStateOf(false) }
    var showNewAssessmentDialog by remember { mutableStateOf(false) }
    var showCopyAssessmentDialog by remember { mutableStateOf(false) }
    var showScoreRangeDialog by remember { mutableStateOf(false) }
    var editInitialIndicators by remember { mutableStateOf<List<AssessmentIndicator>>(emptyList()) }

    // State for Individual Grading Modal Sheet (track by studentId to avoid index drift on UNGRADED filter!)
    var gradingStudentId by remember { mutableStateOf<Long?>(null) }

    // State for Group Grading Modal Sheet
    var gradingGroup by remember { mutableStateOf<StudentGroup?>(null) }

    // For COMBINED mode, let teacher toggle quickly between Group and Individual views
    var combinedSubTab by remember { mutableStateOf("GROUP") }

    var searchQuery by remember { mutableStateOf("") }
    var selectedFilter by remember { mutableStateOf(GradingFilter.ALL) }

    // Map scores by studentId and groupId
    val scoresByStudent = remember(currentScores) {
        currentScores.associateBy { it.studentId }
    }
    val groupScoresByGroupId = remember(currentGroupScores) {
        currentGroupScores.associateBy { it.groupId }
    }
    val activeIndicators = remember(assessmentIndicators) {
        assessmentIndicators.filter { it.isActive }.sortedBy { it.sortOrder }
    }

    // Reactive group members map synced directly with Room Flow
    val groupMembersMap = remember(groups, students, allGroupMembers) {
        val studentMap = students.associateBy { it.id }
        val membersByGroup = allGroupMembers.groupBy { it.groupId }
        groups.associate { g ->
            g.id to (membersByGroup[g.id].orEmpty()
                .distinctBy { it.studentId }
                .mapNotNull { studentMap[it.studentId] }
                .sortedBy { it.name })
        }
    }

    val activeAssessment = selectedAssessment ?: assessments.firstOrNull()

    val ext = LishThemeTokens.colors
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            if (selectedClass != null) {
                ExtendedFloatingActionButton(
                    onClick = { showNewAssessmentDialog = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(16.dp),
                    icon = { Icon(Icons.Default.Add, contentDescription = null) },
                    text = { Text("Penilaian Baru", fontWeight = FontWeight.Bold) },
                    modifier = Modifier.testTag("create_assessment_fab")
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            // === TOP: Assessment Selector Tabs ===
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 1.dp
            ) {
                Column(modifier = Modifier.padding(top = 10.dp, bottom = 8.dp)) {
                    Text(
                        text = "${selectedClass?.name ?: "Kelas"} • ${selectedClass?.subject ?: "Mata Pelajaran"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp)
                    )

                    if (assessments.isEmpty()) {
                        Text(
                            text = "Belum ada penilaian untuk kelas ini.",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)
                        )
                    } else {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(assessments) { a ->
                                val isSelected = a.id == activeAssessment?.id
                                FilterChip(
                                    selected = isSelected,
                                    onClick = { viewModel.selectAssessment(a.id) },
                                    label = {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Text(a.title, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                                            if (a.isGroupAssessment) {
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Surface(
                                                    shape = CircleShape,
                                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                                    modifier = Modifier.size(8.dp)
                                                ) {}
                                            }
                                        }
                                    },
                                    leadingIcon = if (isSelected) {
                                        { Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }

            if (activeAssessment != null) {
                // Assessment Meta Info Card with Edit & Settings button
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, ext.softDivider),
                    elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = activeAssessment.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                if (activeAssessment.topic.isNotBlank()) {
                                    Text(
                                        text = "Topik: ${activeAssessment.topic}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = { showCopyAssessmentDialog = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("copy_assessment_button")
                                ) {
                                    Icon(
                                        Icons.Default.ContentCopy,
                                        contentDescription = "Salin Penilaian ke Kelas Lain",
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(
                                    onClick = { showEditAssessmentDialog = true },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("edit_assessment_button")
                                ) {
                                    Icon(Icons.Default.Edit, contentDescription = "Edit Penilaian", tint = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Badges Row (FlowRow prevents clipping on narrow phones)
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            val modeLabel = when (activeAssessment.scoringMode) {
                                GradingEngine.MODE_GROUP_ONLY -> "Kelompok"
                                GradingEngine.MODE_COMBINED -> "Gabungan"
                                else -> if (activeAssessment.isGroupAssessment) "Kelompok" else "Individu"
                            }
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = "Mode $modeLabel",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant
                            ) {
                                Text(
                                    text = "${activeAssessment.aspectCount} Aspek • ${activeAssessment.weightType}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { showScoreRangeDialog = true }
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = "Rentang ${activeAssessment.targetMinScore.toInt()}–${activeAssessment.targetMaxScore.toInt()}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = "Ubah Rentang",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                }
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = ext.goldContainer
                            ) {
                                Text(
                                    text = "KKM ${activeAssessment.kkm}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ext.onGoldContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }
                    }
                }

                // Search Box
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Cari nama siswa atau NIS...") },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        { IconButton(onClick = { searchQuery = "" }) { Icon(Icons.Default.Clear, contentDescription = null) } }
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )

                // Mode Rendering: Individual / Group / Combined
                val effectiveMode = activeAssessment.scoringMode.ifBlank {
                    if (activeAssessment.isGroupAssessment) GradingEngine.MODE_GROUP_ONLY else GradingEngine.MODE_INDIVIDUAL_ONLY
                }
                if (effectiveMode == GradingEngine.MODE_COMBINED) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = combinedSubTab == "GROUP",
                            onClick = { combinedSubTab = "GROUP" },
                            label = {
                                Text(
                                    "Nilai Kelompok (${activeAssessment.groupWeight.toInt()}%)",
                                    fontSize = 12.sp
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = combinedSubTab == "INDIVIDUAL",
                            onClick = { combinedSubTab = "INDIVIDUAL" },
                            label = {
                                Text(
                                    "Nilai Individu (${activeAssessment.individualWeight.toInt()}%)",
                                    fontSize = 12.sp
                                )
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                val showGroupView = effectiveMode == GradingEngine.MODE_GROUP_ONLY ||
                    (effectiveMode == GradingEngine.MODE_COMBINED && combinedSubTab == "GROUP")

                if (showGroupView) {
                    // === GROUP SCORING VIEW ===
                    val filteredGroups = remember(groups, searchQuery) {
                        if (searchQuery.isBlank()) groups
                        else groups.filter { g ->
                            g.name.contains(searchQuery, ignoreCase = true) ||
                                (groupMembersMap[g.id]?.any { it.name.contains(searchQuery, ignoreCase = true) } == true)
                        }
                    }

                    if (groups.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "Belum ada kelompok dibuat. Buka tab 'Kelola' untuk membuat kelompok.",
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp)
                        ) {
                            items(filteredGroups) { group ->
                                val members = groupMembersMap[group.id] ?: emptyList()
                                GroupScoringCard(
                                    group = group,
                                    members = members,
                                    assessment = activeAssessment,
                                    groupScore = groupScoresByGroupId[group.id],
                                    scoresByStudent = scoresByStudent,
                                    displayScale = displayScale,
                                    onGradeGroupClick = { gradingGroup = group },
                                    onBonusScoreChange = { student, bonus ->
                                        viewModel.updateStudentBonus(activeAssessment, student.id, bonus.toDouble())
                                    }
                                )
                            }
                        }
                    }
                } else {
                    // === INDIVIDUAL SCORING VIEW ===
                    val assessmentScale = activeAssessment.resultScale.ifBlank { GradingEngine.SCALE_0_100 }
                    val kkmConverted = GradingEngine.convertKkm(activeAssessment.kkm, assessmentScale, displayScale)
                    val totalCount = students.size
                    val gradedCount = students.count { scoresByStudent.containsKey(it.id) }
                    val passedCount = students.count { s ->
                        val sc = scoresByStudent[s.id] ?: return@count false
                        val scScale = sc.resultScaleSnapshot.ifBlank { assessmentScale }
                        GradingEngine.convertScore(sc.finalScore, scScale, displayScale) >= kkmConverted
                    }
                    val remedialCount = students.count { s ->
                        val sc = scoresByStudent[s.id] ?: return@count false
                        val scScale = sc.resultScaleSnapshot.ifBlank { assessmentScale }
                        GradingEngine.convertScore(sc.finalScore, scScale, displayScale) < kkmConverted
                    }
                    val ungradedCount = (totalCount - gradedCount).coerceAtLeast(0)

                    // Grading Progress Bar
                    val progressRatio = if (totalCount > 0) gradedCount.toFloat() / totalCount.toFloat() else 0f
                    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Progres: $gradedCount/$totalCount Siswa (${(progressRatio * 100).toInt()}%)",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            if (ungradedCount > 0) {
                                Text(
                                    text = "$ungradedCount Belum Dinilai",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            } else {
                                Text(
                                    text = "Semua Selesai",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = ext.onGoldContainer
                                )
                            }
                        }
                        Spacer(modifier = Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { progressRatio },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp)),
                            color = if (progressRatio >= 1.0f) ext.goldAccent else MaterialTheme.colorScheme.primary,
                            trackColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    }

                    // Quick Filter Chips (LazyRow so chips never overflow on small phones)
                    LazyRow(
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            FilterChip(
                                selected = selectedFilter == GradingFilter.ALL,
                                onClick = { selectedFilter = GradingFilter.ALL },
                                label = { Text("Semua ($totalCount)", fontWeight = FontWeight.SemiBold) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                        item {
                            FilterChip(
                                selected = selectedFilter == GradingFilter.UNGRADED,
                                onClick = { selectedFilter = GradingFilter.UNGRADED },
                                label = { Text("Belum ($ungradedCount)", fontWeight = if (ungradedCount > 0) FontWeight.Bold else FontWeight.Normal) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                        item {
                            FilterChip(
                                selected = selectedFilter == GradingFilter.PASSED,
                                onClick = { selectedFilter = GradingFilter.PASSED },
                                label = { Text("Tuntas ($passedCount)") },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                        item {
                            FilterChip(
                                selected = selectedFilter == GradingFilter.REMEDIAL,
                                onClick = { selectedFilter = GradingFilter.REMEDIAL },
                                label = { Text("Remedial ($remedialCount)", color = if (remedialCount > 0) ext.alertRed else Color.Unspecified) },
                                modifier = Modifier.heightIn(min = 48.dp)
                            )
                        }
                    }

                    val filteredStudents = remember(students, searchQuery, selectedFilter, scoresByStudent, activeAssessment) {
                        students.filter { student ->
                            val matchesSearch = if (searchQuery.isBlank()) true
                            else student.name.contains(searchQuery, ignoreCase = true) || student.nis.contains(searchQuery)

                            val hasScore = scoresByStudent.containsKey(student.id)
                            val scoreVal = scoresByStudent[student.id]?.finalScore ?: 0.0

                            val matchesFilter = when (selectedFilter) {
                                GradingFilter.ALL -> true
                                GradingFilter.UNGRADED -> !hasScore
                                GradingFilter.PASSED -> hasScore && scoreVal >= activeAssessment.kkm
                                GradingFilter.REMEDIAL -> hasScore && scoreVal < activeAssessment.kkm
                            }
                            matchesSearch && matchesFilter
                        }
                    }

                    if (filteredStudents.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "Tidak ada siswa yang cocok dengan filter saat ini.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            contentPadding = PaddingValues(top = 8.dp, bottom = 88.dp)
                        ) {
                            items(filteredStudents, key = { it.id }) { student ->
                                val score = scoresByStudent[student.id]
                                StudentScoringCard(
                                    student = student,
                                    assessment = activeAssessment,
                                    score = score,
                                    displayScale = displayScale,
                                    onClick = { gradingStudentId = student.id }
                                )
                            }
                        }
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Default.PostAdd, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(54.dp))
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Belum Ada Penilaian", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
                        Text(
                            "Silakan buat penilaian baru terlebih dahulu untuk mulai menilai.",
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Button(
                            onClick = { showNewAssessmentDialog = true },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Buat Penilaian Sekarang")
                        }
                    }
                }
            }
        }
    }

    // === MODAL DIALOG: INDIVIDUAL DYNAMIC INDICATOR SCORING ===
    if (gradingStudentId != null && activeAssessment != null) {
        val assessmentScale = activeAssessment.resultScale.ifBlank { GradingEngine.SCALE_0_100 }
        val kkmConverted = GradingEngine.convertKkm(activeAssessment.kkm, assessmentScale, displayScale)
        val filteredList = remember(students, searchQuery, selectedFilter, scoresByStudent, activeAssessment, displayScale) {
            students.filter { student ->
                val matchesSearch = if (searchQuery.isBlank()) true
                else student.name.contains(searchQuery, ignoreCase = true) || student.nis.contains(searchQuery)

                val sc = scoresByStudent[student.id]
                val hasScore = sc != null
                val scoreVal = sc?.let {
                    GradingEngine.convertScore(it.finalScore, it.resultScaleSnapshot.ifBlank { assessmentScale }, displayScale)
                } ?: 0.0

                val matchesFilter = when (selectedFilter) {
                    GradingFilter.ALL -> true
                    GradingFilter.UNGRADED -> !hasScore
                    GradingFilter.PASSED -> hasScore && scoreVal >= kkmConverted
                    GradingFilter.REMEDIAL -> hasScore && scoreVal < kkmConverted
                }
                matchesSearch && matchesFilter
            }
        }

        val currentIndex = filteredList.indexOfFirst { it.id == gradingStudentId }
        val student = if (currentIndex >= 0) filteredList[currentIndex] else students.find { it.id == gradingStudentId }
        if (student != null) {
            val existingScore = scoresByStudent[student.id]
            val studentSavedIndicatorScores = remember(currentIndicatorScores, student.id) {
                currentIndicatorScores.filter { it.studentId == student.id }.associate { it.indicatorId to it.scoreValue }
            }
            var ensuredIndicators by remember(activeAssessment.id, activeIndicators) {
                mutableStateOf(activeIndicators)
            }
            LaunchedEffect(activeAssessment.id) {
                if (ensuredIndicators.isEmpty()) {
                    ensuredIndicators = viewModel.getIndicatorsForAssessmentDirect(activeAssessment)
                }
            }

            val prevId = if (currentIndex > 0) filteredList[currentIndex - 1].id else null
            val nextId = if (currentIndex >= 0 && currentIndex < filteredList.lastIndex) filteredList[currentIndex + 1].id else null

            IndividualScoreDialog(
                student = student,
                assessment = activeAssessment,
                indicators = ensuredIndicators,
                initialScore = existingScore,
                initialIndicatorScores = studentSavedIndicatorScores,
                studentIndex = if (currentIndex >= 0) currentIndex else 0,
                totalStudents = filteredList.size.coerceAtLeast(1),
                onPrevStudent = prevId?.let { id -> { gradingStudentId = id } },
                onNextStudent = nextId?.let { id -> { gradingStudentId = id } },
                onDismiss = { gradingStudentId = null },
                onSave = { indScores, bonus, bonusUnit, notes ->
                    viewModel.saveStudentDynamicScore(
                        assessment = activeAssessment,
                        studentId = student.id,
                        indicators = ensuredIndicators,
                        indicatorScores = indScores,
                        bonusValue = bonus,
                        bonusScale = bonusUnit,
                        notes = notes
                    )
                    gradingStudentId = null
                },
                onSaveAndNext = nextId?.let { targetNextId ->
                    { indScores, bonus, bonusUnit, notes ->
                        viewModel.saveStudentDynamicScore(
                            assessment = activeAssessment,
                            studentId = student.id,
                            indicators = ensuredIndicators,
                            indicatorScores = indScores,
                            bonusValue = bonus,
                            bonusScale = bonusUnit,
                            notes = notes
                        )
                        gradingStudentId = targetNextId
                    }
                }
            )
        } else {
            gradingStudentId = null
        }
    }

    // === MODAL DIALOG: GROUP PERSISTENT DYNAMIC SCORING ===
    if (gradingGroup != null && activeAssessment != null) {
        val group = gradingGroup!!
        val members = groupMembersMap[group.id] ?: emptyList()
        var ensuredIndicators by remember(activeAssessment.id, activeIndicators) {
            mutableStateOf(activeIndicators)
        }
        var existingGroupScore by remember(activeAssessment.id, group.id) {
            mutableStateOf(groupScoresByGroupId[group.id])
        }
        LaunchedEffect(activeAssessment.id, group.id) {
            if (ensuredIndicators.isEmpty()) {
                ensuredIndicators = viewModel.getIndicatorsForAssessmentDirect(activeAssessment)
            }
            existingGroupScore = viewModel.getGroupScoreDirect(activeAssessment.id, group.id)
        }

        GroupScoreDialog(
            group = group,
            members = members,
            assessment = activeAssessment,
            indicators = ensuredIndicators,
            initialGroupScore = existingGroupScore,
            onDismiss = { gradingGroup = null },
            onSaveGroup = { indScores, groupBonus, bonusUnit, notes, applyToMembers, overwriteScores, overwriteNotes ->
                viewModel.saveGroupDynamicScore(
                    assessment = activeAssessment,
                    groupId = group.id,
                    groupName = group.name,
                    indicators = ensuredIndicators,
                    indicatorScores = indScores,
                    groupBonusValue = groupBonus,
                    bonusScale = bonusUnit,
                    groupNotes = notes,
                    applyToMembers = applyToMembers,
                    overwriteExistingIndividualScores = overwriteScores,
                    overwriteExistingNotes = overwriteNotes
                )
                gradingGroup = null
            }
        )
    }

    // Edit Assessment Dialog
    if (showEditAssessmentDialog && activeAssessment != null && selectedClass != null) {
        LaunchedEffect(activeAssessment.id) {
            editInitialIndicators = viewModel.getIndicatorsForAssessmentDirect(activeAssessment)
        }
        AssessmentDialog(
            classId = selectedClass!!.id,
            initialAssessment = activeAssessment,
            initialIndicators = if (editInitialIndicators.isNotEmpty()) editInitialIndicators else activeIndicators,
            onDismiss = { showEditAssessmentDialog = false },
            onConfirmWithIndicators = { updated, indicators ->
                viewModel.saveAssessmentWithIndicators(updated, indicators, isNew = false)
                showEditAssessmentDialog = false
            }
        )
    }

    // New Assessment Dialog
    if (showNewAssessmentDialog && selectedClass != null) {
        AssessmentDialog(
            classId = selectedClass!!.id,
            onDismiss = { showNewAssessmentDialog = false },
            onConfirmWithIndicators = { newAssessment, indicators ->
                viewModel.saveAssessmentWithIndicators(newAssessment, indicators, isNew = true)
                showNewAssessmentDialog = false
            }
        )
    }

    // Quick Score Range Dialog
    if (showScoreRangeDialog && activeAssessment != null) {
        QuickScoreRangeDialog(
            assessment = activeAssessment,
            onDismiss = { showScoreRangeDialog = false },
            onConfirm = { minVal, maxVal ->
                viewModel.updateAssessmentScoreRange(activeAssessment, minVal, maxVal)
                showScoreRangeDialog = false
            }
        )
    }

    // Copy Assessment to Other Classes Dialog
    if (showCopyAssessmentDialog && activeAssessment != null) {
        CopyAssessmentDialog(
            sourceAssessment = activeAssessment,
            allClasses = allClasses,
            studentCountsByClass = studentCountsByClass,
            onDismiss = { showCopyAssessmentDialog = false },
            onConfirmCopy = { targetClasses, newTitle, useTargetDefaultKkm ->
                viewModel.copyAssessmentToClasses(
                    sourceAssessment = activeAssessment,
                    targetClasses = targetClasses,
                    newTitle = newTitle,
                    useTargetClassDefaultKkm = useTargetDefaultKkm
                )
                showCopyAssessmentDialog = false
            }
        )
    }
}

// === COMPONENT: INDIVIDUAL STUDENT SCORING ROW CARD ===
@Composable
private fun StudentScoringCard(
    student: Student,
    assessment: Assessment,
    score: StudentScore?,
    displayScale: String = GradingEngine.SCALE_0_100,
    onClick: () -> Unit
) {
    val isGraded = score != null
    val assessmentScale = assessment.resultScale.ifBlank { GradingEngine.SCALE_0_100 }
    val convertedScore = score?.let {
        GradingEngine.convertScore(it.finalScore, it.resultScaleSnapshot.ifBlank { assessmentScale }, displayScale)
    }
    val kkmConverted = GradingEngine.convertKkm(assessment.kkm, assessmentScale, displayScale)
    val isUnderKkm = convertedScore != null && convertedScore < kkmConverted

    val ext = LishThemeTokens.colors
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .testTag("student_scoring_card_${student.id}"),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isUnderKkm) ext.alertRedContainer.copy(alpha = 0.5f) else MaterialTheme.colorScheme.surface
        ),
        border = BorderStroke(
            1.dp,
            if (isUnderKkm) ext.alertRed.copy(alpha = 0.3f) else ext.softDivider
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(42.dp)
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
                        fontSize = 16.sp
                    )
                }

                Spacer(modifier = Modifier.width(12.dp))

                Column {
                    Text(
                        text = student.name,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (student.nis.isNotBlank()) {
                            Text("NIS ${student.nis}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("(${student.gender})", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }

            if (isGraded && convertedScore != null) {
                Column(horizontalAlignment = Alignment.End) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (isUnderKkm) ext.alertRed else MaterialTheme.colorScheme.primary
                    ) {
                        Text(
                            text = GradingEngine.formatScore(convertedScore, displayScale),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = if (isUnderKkm) Color.White else MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    if (isUnderKkm) {
                        Text(
                            text = "Di Bawah KKM (${GradingEngine.formatScore(kkmConverted, displayScale)})",
                            fontSize = 10.sp,
                            color = ext.alertRed,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    } else {
                        Text(
                            text = "Tuntas",
                            fontSize = 10.sp,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(top = 2.dp)
                        )
                    }
                }
            } else {
                OutlinedButton(
                    onClick = onClick,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Beri Nilai", fontSize = 12.sp)
                }
            }
        }
    }
}

// === COMPONENT: GROUP SCORING CARD WITH BONUS ADJUSTMENTS ===
@Composable
private fun GroupScoringCard(
    group: StudentGroup,
    members: List<Student>,
    assessment: Assessment,
    groupScore: GroupScore?,
    scoresByStudent: Map<Long, StudentScore>,
    displayScale: String = GradingEngine.SCALE_0_100,
    onGradeGroupClick: () -> Unit,
    onBonusScoreChange: (Student, Int) -> Unit
) {
    val ext = LishThemeTokens.colors
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ext.softDivider),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = group.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "${members.size} Anggota" + if (groupScore != null) {
                            val gConv = GradingEngine.convertScore(groupScore.finalScore, assessment.resultScale.ifBlank { GradingEngine.SCALE_0_100 }, displayScale)
                            " • Skor: ${GradingEngine.formatScore(gConv, displayScale)}"
                        } else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Button(
                    onClick = onGradeGroupClick,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("grade_group_button_${group.id}")
                ) {
                    Icon(Icons.Default.Group, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (groupScore != null) "Edit" else "Nilai", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(color = ext.softDivider.copy(alpha = 0.7f))
            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "Anggota & Bonus Individu:",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface
            )

            Spacer(modifier = Modifier.height(6.dp))

            members.forEach { student ->
                val score = scoresByStudent[student.id]
                val currentBonus = score?.bonusScore ?: 0
                val finalScore = score?.finalScore ?: 0.0
                val isUnderKkm = score != null && finalScore < assessment.kkm

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .background(
                            color = if (isUnderKkm) ext.alertRedContainer.copy(alpha = 0.45f) else MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(10.dp)
                        )
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = student.name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        if (score != null) {
                            Text(
                                text = "Akhir: ${finalScore.toInt()} (+$currentBonus)",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isUnderKkm) ext.alertRed else MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Text("Belum dinilai", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text("Bonus:", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

                        listOf(0, 5, 10, 15).forEach { bonusVal ->
                            val isSelected = currentBonus == bonusVal
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (isSelected) ext.goldAccent else MaterialTheme.colorScheme.surface,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable { onBonusScoreChange(student, bonusVal) }
                                    .border(
                                        0.8.dp,
                                        if (isSelected) ext.goldAccent else MaterialTheme.colorScheme.outlineVariant,
                                        RoundedCornerShape(8.dp)
                                    )
                            ) {
                                Text(
                                    text = if (bonusVal == 0) "0" else "+$bonusVal",
                                    fontSize = 11.sp,
                                    fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
                                    color = if (isSelected) Color(0xFF000D37) else MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// === MODAL: INDIVIDUAL DYNAMIC INDICATOR SCORING ===
@Composable
private fun IndividualScoreDialog(
    student: Student,
    assessment: Assessment,
    indicators: List<AssessmentIndicator>,
    initialScore: StudentScore?,
    initialIndicatorScores: Map<Long, Double?>,
    studentIndex: Int = 0,
    totalStudents: Int = 1,
    onPrevStudent: (() -> Unit)? = null,
    onNextStudent: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onSave: (indicatorScores: Map<Long, Double?>, bonus: Double, bonusScale: String, notes: String) -> Unit,
    onSaveAndNext: ((indicatorScores: Map<Long, Double?>, bonus: Double, bonusScale: String, notes: String) -> Unit)? = null
) {
    val activeIndicators = remember(indicators) { indicators.filter { it.isActive }.sortedBy { it.sortOrder } }
    val assessmentScale = assessment.resultScale.ifBlank { GradingEngine.SCALE_0_100 }
    val assessmentInputMethod = assessment.inputMethod.ifBlank { GradingEngine.INPUT_SCALE_1_5 }

    // Pre-populate indicator values from saved StudentIndicatorScore or legacy aspect columns (without silently clamping!)
    var indicatorValues by remember(student.id, assessment.id, activeIndicators, initialIndicatorScores) {
        val map = linkedMapOf<Long, Double?>()
        val legacyValues = listOf(
            initialScore?.aspect1Score,
            initialScore?.aspect2Score,
            initialScore?.aspect3Score,
            initialScore?.aspect4Score,
            initialScore?.aspect5Score,
            initialScore?.aspect6Score,
            initialScore?.aspect7Score
        )
        activeIndicators.forEachIndexed { idx, ind ->
            val saved = initialIndicatorScores[ind.id]
            map[ind.id] = when {
                saved != null -> saved
                initialScore != null && idx < 7 && (legacyValues[idx] ?: 0) > 0 -> legacyValues[idx]?.toDouble()
                else -> null
            }
        }
        mutableStateOf<Map<Long, Double?>>(map)
    }

    var bonusText by remember(student.id, assessment.id) {
        val initialBonus = initialScore?.bonusValue ?: (initialScore?.bonusScore?.toDouble() ?: 0.0)
        mutableStateOf(if (initialBonus % 1.0 == 0.0) initialBonus.toInt().toString() else initialBonus.toString())
    }
    var bonusScale by remember(student.id, assessment.id) {
        mutableStateOf(assessment.bonusScale.ifBlank { assessmentScale })
    }
    var notes by remember(student.id, assessment.id) {
        mutableStateOf(initialScore?.notes ?: "")
    }

    val bonusValue = bonusText.replace(",", ".").toDoubleOrNull() ?: 0.0
    val calcInputs = activeIndicators.map { ind ->
        GradingEngine.IndicatorInput(
            indicatorId = ind.id,
            name = ind.name,
            weight = ind.weight,
            scoreValue = indicatorValues[ind.id]
        )
    }
    val calcResult = GradingEngine.calculateFromIndicators(
        inputs = calcInputs,
        inputMethod = assessmentInputMethod,
        calculationMethod = assessment.calculationMethod.ifBlank { GradingEngine.CALC_AVERAGE },
        resultScale = assessmentScale,
        sourceMinScore = assessment.minScore,
        sourceMaxScore = assessment.maxScore,
        legacyTargetMin = assessment.targetMinScore,
        legacyTargetMax = assessment.targetMaxScore,
        bonusValue = bonusValue,
        bonusScale = bonusScale,
        maxFinalScore = assessment.maxFinalScore
    )
    val previewFinal = calcResult.finalScore
    val isUnderKkm = previewFinal != null && previewFinal < assessment.kkm.toDouble()
    val scaleLabel = if (assessmentScale == GradingEngine.SCALE_1_5) "1–5" else "0–100"
    val maxFinalLabel = if (assessment.maxFinalScore % 1.0 == 0.0) assessment.maxFinalScore.toInt().toString() else assessment.maxFinalScore.toString()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Beri Nilai Siswa", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text(
                        text = "${student.name} • NIS: ${student.nis.ifBlank { "-" }}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (totalStudents > 1) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                        ) {
                            IconButton(
                                onClick = { onPrevStudent?.invoke() },
                                enabled = onPrevStudent != null,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Default.ChevronLeft, contentDescription = "Sebelumnya")
                            }
                            Text(
                                text = "${studentIndex + 1}/$totalStudents",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            IconButton(
                                onClick = { onNextStudent?.invoke() },
                                enabled = onNextStudent != null,
                                modifier = Modifier.minimumInteractiveComponentSize()
                            ) {
                                Icon(Icons.Default.ChevronRight, contentDescription = "Selanjutnya")
                            }
                        }
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val ext = LishThemeTokens.colors
                // Live Score Preview Card
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (previewFinal == null) MaterialTheme.colorScheme.surfaceVariant
                        else if (isUnderKkm) ext.alertRedContainer
                        else MaterialTheme.colorScheme.primaryContainer
                    ),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column {
                                Text(
                                    "Pratinjau Nilai ($scaleLabel, maks $maxFinalLabel):",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isUnderKkm) ext.onAlertRedContainer else MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = GradingEngine.formatScore(previewFinal, assessmentScale),
                                    fontSize = 26.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = if (previewFinal == null) MaterialTheme.colorScheme.onSurfaceVariant
                                    else if (isUnderKkm) ext.alertRed
                                    else MaterialTheme.colorScheme.primary
                                )
                            }

                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = if (previewFinal == null) MaterialTheme.colorScheme.outline
                                else if (isUnderKkm) ext.alertRed
                                else MaterialTheme.colorScheme.primary
                            ) {
                                Text(
                                    text = when {
                                        previewFinal == null -> "Belum Dinilai"
                                        isUnderKkm -> "Di Bawah KKM (${assessment.kkm})"
                                        else -> "Tuntas KKM"
                                    },
                                    color = when {
                                        previewFinal == null -> MaterialTheme.colorScheme.surface
                                        isUnderKkm -> Color.White
                                        else -> MaterialTheme.colorScheme.onPrimary
                                    },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp)
                                )
                            }
                        }
                        if (calcResult.rawBaseScore != null) {
                            Spacer(modifier = Modifier.height(4.dp))
                            val bonusSign = if (calcResult.effectiveBonus >= 0) "+" else ""
                            Text(
                                text = "Dasar: ${GradingEngine.formatScore(calcResult.rawBaseScore, assessmentScale)} • Bonus: $bonusSign${GradingEngine.formatScore(calcResult.effectiveBonus, assessmentScale)} • ${calcResult.scoredIndicatorCount}/${activeIndicators.size} indikator terisi",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                // Dynamic indicators list
                if (activeIndicators.isEmpty()) {
                    Text(
                        "Memuat indikator penilaian...",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    activeIndicators.forEachIndexed { idx, ind ->
                        DynamicIndicatorInputCard(
                            index = idx,
                            indicator = ind,
                            inputMethod = assessmentInputMethod,
                            minScore = assessment.minScore,
                            maxScore = assessment.maxScore,
                            calculationMethod = assessment.calculationMethod,
                            selectedValue = indicatorValues[ind.id],
                            onValueChange = { newVal ->
                                indicatorValues = indicatorValues.toMutableMap().apply {
                                    put(ind.id, newVal)
                                }
                            }
                        )
                    }
                }

                // Bonus (positive or negative) + unit switcher
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Bonus / Penyesuaian Nilai", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            TextButton(
                                onClick = {
                                    bonusScale = if (bonusScale == GradingEngine.SCALE_0_100) GradingEngine.SCALE_1_5 else GradingEngine.SCALE_0_100
                                }
                            ) {
                                Text(
                                    "Satuan: ${if (bonusScale == GradingEngine.SCALE_1_5) "1–5" else "0–100"}",
                                    fontSize = 11.sp
                                )
                            }
                        }
                        OutlinedTextField(
                            value = bonusText,
                            onValueChange = { bonusText = it },
                            label = { Text("Bonus (bisa negatif, contoh: -5 atau 5)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            val quickOptions = if (bonusScale == GradingEngine.SCALE_1_5) listOf("-0.5", "0", "+0.5", "+1")
                            else listOf("-5", "0", "+5", "+10")
                            quickOptions.forEach { label ->
                                FilterChip(
                                    selected = bonusText == label.removePrefix("+"),
                                    onClick = { bonusText = label.removePrefix("+") },
                                    label = { Text(label, fontSize = 11.sp) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Catatan Guru (Opsional)") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2
                )
            }
        },
        confirmButton = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onSaveAndNext != null) {
                    FilledTonalButton(
                        onClick = { onSaveAndNext(indicatorValues, bonusValue, bonusScale, notes) },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.heightIn(min = 48.dp),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Text("Simpan & Lanjut", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                    }
                }

                Button(
                    onClick = { onSave(indicatorValues, bonusValue, bonusScale, notes) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("confirm_individual_score_button"),
                    contentPadding = PaddingValues(horizontal = 14.dp)
                ) {
                    Text("Simpan", fontWeight = FontWeight.Bold, fontSize = 12.sp, maxLines = 1)
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.heightIn(min = 48.dp)
            ) {
                Text("Tutup")
            }
        }
    )
}

// === MODAL: GROUP PERSISTENT DYNAMIC SCORING DIALOG ===
@Composable
private fun GroupScoreDialog(
    group: StudentGroup,
    members: List<Student>,
    assessment: Assessment,
    indicators: List<AssessmentIndicator>,
    initialGroupScore: GroupScore?,
    onDismiss: () -> Unit,
    onSaveGroup: (
        indicatorScores: Map<Long, Double?>,
        groupBonus: Double,
        bonusScale: String,
        notes: String,
        applyToMembers: Boolean,
        overwriteScores: Boolean,
        overwriteNotes: Boolean
    ) -> Unit
) {
    val activeIndicators = remember(indicators) { indicators.filter { it.isActive }.sortedBy { it.sortOrder } }
    val assessmentScale = assessment.resultScale.ifBlank { GradingEngine.SCALE_0_100 }
    val assessmentInputMethod = assessment.inputMethod.ifBlank { GradingEngine.INPUT_SCALE_1_5 }

    var indicatorValues by remember(group.id, assessment.id, activeIndicators, initialGroupScore) {
        val savedMap = initialGroupScore?.let { GradeRepository.parseIndicatorScoresJson(it.indicatorScoresJson) } ?: emptyMap()
        val map = linkedMapOf<Long, Double?>()
        activeIndicators.forEach { ind -> map[ind.id] = savedMap[ind.id] }
        mutableStateOf<Map<Long, Double?>>(map)
    }

    var bonusText by remember(group.id, assessment.id, initialGroupScore) {
        val initialBonus = initialGroupScore?.bonusValue ?: 0.0
        mutableStateOf(if (initialBonus % 1.0 == 0.0) initialBonus.toInt().toString() else initialBonus.toString())
    }
    var bonusScale by remember(group.id, assessment.id) {
        mutableStateOf(assessment.bonusScale.ifBlank { assessmentScale })
    }
    var notes by remember(group.id, assessment.id, initialGroupScore) {
        mutableStateOf(initialGroupScore?.notes ?: "")
    }

    // Explicit non-destructive consent checkboxes
    var applyToMembers by remember(group.id, assessment.id) { mutableStateOf(true) }
    var overwriteExistingScores by remember(group.id, assessment.id) { mutableStateOf(false) }
    var overwriteExistingNotes by remember(group.id, assessment.id) { mutableStateOf(false) }

    val bonusValue = bonusText.replace(",", ".").toDoubleOrNull() ?: 0.0
    val calcInputs = activeIndicators.map { ind ->
        GradingEngine.IndicatorInput(
            indicatorId = ind.id,
            name = ind.name,
            weight = ind.weight,
            scoreValue = indicatorValues[ind.id]
        )
    }
    val calcResult = GradingEngine.calculateFromIndicators(
        inputs = calcInputs,
        inputMethod = assessmentInputMethod,
        calculationMethod = assessment.calculationMethod.ifBlank { GradingEngine.CALC_AVERAGE },
        resultScale = assessmentScale,
        sourceMinScore = assessment.minScore,
        sourceMaxScore = assessment.maxScore,
        legacyTargetMin = assessment.targetMinScore,
        legacyTargetMax = assessment.targetMaxScore,
        bonusValue = bonusValue,
        bonusScale = bonusScale,
        maxFinalScore = assessment.maxFinalScore
    )
    val scaleLabel = if (assessmentScale == GradingEngine.SCALE_1_5) "1–5" else "0–100"

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(
                    if (initialGroupScore != null) "Edit Nilai Kelompok" else "Nilai Kelompok",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp
                )
                Text(
                    text = "${group.name} (${members.size} Siswa)",
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(
                            members.joinToString(", ") { it.name }.ifBlank { "Belum ada anggota kelompok" },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            "Skor Kelompok ($scaleLabel): ${GradingEngine.formatScore(calcResult.finalScore, assessmentScale)}",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp,
                            color = MaterialTheme.colorScheme.primary
                        )
                        if (calcResult.rawBaseScore != null) {
                            val sign = if (calcResult.effectiveBonus >= 0) "+" else ""
                            Text(
                                "Dasar: ${GradingEngine.formatScore(calcResult.rawBaseScore, assessmentScale)} • Bonus Grup: $sign${GradingEngine.formatScore(calcResult.effectiveBonus, assessmentScale)}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }

                activeIndicators.forEachIndexed { idx, ind ->
                    DynamicIndicatorInputCard(
                        index = idx,
                        indicator = ind,
                        inputMethod = assessmentInputMethod,
                        minScore = assessment.minScore,
                        maxScore = assessment.maxScore,
                        calculationMethod = assessment.calculationMethod,
                        selectedValue = indicatorValues[ind.id],
                        onValueChange = { newVal ->
                            indicatorValues = indicatorValues.toMutableMap().apply { put(ind.id, newVal) }
                        }
                    )
                }

                // Group Bonus
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Bonus Kelompok", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            TextButton(
                                onClick = {
                                    bonusScale = if (bonusScale == GradingEngine.SCALE_0_100) GradingEngine.SCALE_1_5 else GradingEngine.SCALE_0_100
                                }
                            ) {
                                Text("Satuan: ${if (bonusScale == GradingEngine.SCALE_1_5) "1–5" else "0–100"}", fontSize = 11.sp)
                            }
                        }
                        OutlinedTextField(
                            value = bonusText,
                            onValueChange = { bonusText = it },
                            label = { Text("Bonus Grup (bisa negatif)") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }
                }

                OutlinedTextField(
                    value = notes,
                    onValueChange = { notes = it },
                    label = { Text("Catatan Projek Kelompok") },
                    modifier = Modifier.fillMaxWidth(),
                    maxLines = 2
                )

                // Safe Apply Options
                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(8.dp)) {
                        Text("Opsi Penerapan ke Anggota:", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth().clickable { applyToMembers = !applyToMembers }
                        ) {
                            Checkbox(checked = applyToMembers, onCheckedChange = { applyToMembers = it })
                            Text("Terapkan ke anggota kelompok", fontSize = 12.sp)
                        }
                        if (applyToMembers) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { overwriteExistingScores = !overwriteExistingScores }
                            ) {
                                Checkbox(checked = overwriteExistingScores, onCheckedChange = { overwriteExistingScores = it })
                                Text("Timpa nilai individu yang sudah ada", fontSize = 12.sp)
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { overwriteExistingNotes = !overwriteExistingNotes }
                            ) {
                                Checkbox(checked = overwriteExistingNotes, onCheckedChange = { overwriteExistingNotes = it })
                                Text("Timpa catatan individu yang sudah ada", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onSaveGroup(
                        indicatorValues,
                        bonusValue,
                        bonusScale,
                        notes,
                        applyToMembers,
                        overwriteExistingScores,
                        overwriteExistingNotes
                    )
                },
                enabled = calcResult.finalScore != null,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("confirm_group_score_button")
            ) {
                Text("Simpan Nilai Kelompok", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

// === COMPONENT: DYNAMIC INDICATOR INPUT (1-5 PRIMARY LABELED SCALE + MANUAL NUMERIC + CLEAR) ===
@Composable
private fun DynamicIndicatorInputCard(
    index: Int,
    indicator: AssessmentIndicator,
    inputMethod: String,
    minScore: Int,
    maxScore: Int,
    calculationMethod: String,
    selectedValue: Double?,
    onValueChange: (Double?) -> Unit
) {
    val isWeighted = calculationMethod == GradingEngine.CALC_WEIGHTED_AVERAGE
    val weightBadge = if (isWeighted) " • Bobot ${if (indicator.weight % 1.0 == 0.0) indicator.weight.toInt() else indicator.weight}" else ""

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(10.dp))
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "${index + 1}. ${indicator.name}$weightBadge",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
            TextButton(
                onClick = { onValueChange(null) },
                enabled = selectedValue != null
            ) {
                Text(
                    if (selectedValue == null) "Belum Dinilai" else "Kosongkan",
                    fontSize = 11.sp
                )
            }
        }

        if (inputMethod == GradingEngine.INPUT_SCALE_1_5) {
            // Primary 1-5 easy-to-tap options with labels
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                GradingEngine.SCALE_1_5_LABELS.forEach { (value, label) ->
                    val isSelected = selectedValue != null && selectedValue.toInt() == value && selectedValue % 1.0 == 0.0
                    val shortLabel = when (value) {
                        1 -> "S.Krg"
                        2 -> "Krg"
                        3 -> "Ckp"
                        4 -> "Bgs"
                        else -> "B.Skl"
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onValueChange(value.toDouble()) }
                            .border(
                                width = if (isSelected) 1.5.dp else 0.8.dp,
                                color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                                shape = RoundedCornerShape(8.dp)
                            )
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.padding(vertical = 6.dp, horizontal = 2.dp)
                        ) {
                            Text(
                                text = "$value",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = shortLabel,
                                fontSize = 9.sp,
                                maxLines = 1,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.9f) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
            if (selectedValue != null) {
                val desc = GradingEngine.SCALE_1_5_LABELS[selectedValue.toInt()]
                if (desc != null) {
                    Text(
                        text = "Terpilih: ${selectedValue.toInt()} = $desc",
                        fontSize = 10.sp,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        } else {
            // Manual numeric input (or legacy range)
            var manualText by remember(indicator.id, selectedValue) {
                mutableStateOf(
                    when {
                        selectedValue == null -> ""
                        selectedValue % 1.0 == 0.0 -> selectedValue.toInt().toString()
                        else -> selectedValue.toString()
                    }
                )
            }
            OutlinedTextField(
                value = manualText,
                onValueChange = { input ->
                    manualText = input
                    onValueChange(input.replace(",", ".").toDoubleOrNull()?.takeIf { it.isFinite() })
                },
                label = { Text("Nilai ($minScore–$maxScore)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            if (inputMethod == GradingEngine.INPUT_LEGACY_RANGE && maxScore - minScore <= 10) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    (minScore..maxScore).forEach { v ->
                        val isSelected = selectedValue != null && selectedValue.toInt() == v
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { onValueChange(v.toDouble()) }
                                .border(0.8.dp, if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp))
                        ) {
                            Text(
                                text = "$v",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.Center,
                                color = if (isSelected) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
