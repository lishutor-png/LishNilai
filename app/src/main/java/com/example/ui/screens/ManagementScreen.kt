package com.example.ui.screens

import android.content.ActivityNotFoundException
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.backup.BackupConstants
import com.example.data.model.SchoolClass
import com.example.data.model.Student
import com.example.data.model.StudentGroup
import com.example.domain.StudentAndGroupHelper
import com.example.ui.components.*
import com.example.ui.theme.*
import androidx.compose.foundation.BorderStroke
import com.example.BuildConfig
import com.example.data.local.AppDatabase
import com.example.domain.GradingEngine
import com.example.ui.viewmodel.MainTab
import com.example.ui.viewmodel.LishNilaiViewModel
import com.example.util.XlsxTemplateWriter
import kotlinx.coroutines.launch

enum class ManageSubTab {
    SISWA,
    KELOMPOK,
    KELAS,
    IMPOR_EKSPOR,
    PENGATURAN
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ManagementScreen(
    viewModel: LishNilaiViewModel
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    val allClasses by viewModel.allClasses.collectAsState()
    val studentCountsByClass by viewModel.studentCountsByClass.collectAsState()
    val selectedClass by viewModel.selectedClass.collectAsState()
    val students by viewModel.classStudents.collectAsState()
    val groups by viewModel.classGroups.collectAsState()
    val allGroupMembers by viewModel.classAllGroupMembers.collectAsState()
    val undoDeleteSnapshot by viewModel.undoDeleteSnapshot.collectAsState()
    val lastBackupInfo by viewModel.lastBackupInfo.collectAsState()
    val isBackupBusy by viewModel.isBackupBusy.collectAsState()
    val backupProgressLabel by viewModel.backupProgressLabel.collectAsState()
    val backupStatus by viewModel.backupStatus.collectAsState()
    val pendingRestore by viewModel.pendingRestore.collectAsState()
    val importSession by viewModel.importSession.collectAsState()
    val isImportBusy by viewModel.isImportBusy.collectAsState()
    val importSummary by viewModel.importSummary.collectAsState()
    val isDarkMode by viewModel.isDarkMode.collectAsState()
    val displayScale by viewModel.displayScale.collectAsState()
    val ext = LishThemeTokens.colors

    var activeSubTab by remember { mutableStateOf(ManageSubTab.SISWA) }

    // Phase 4 Student search / sort / filter / multi-select state
    var studentSearchQuery by remember { mutableStateOf("") }
    var studentSortOrder by remember { mutableStateOf(StudentAndGroupHelper.StudentSortOrder.NAME_ASC) }
    var filterOnlyUnassigned by remember { mutableStateOf(false) }
    var selectedStudentIdsForAction by remember { mutableStateOf<Set<Long>>(emptySet()) }

    // Clear selection when class changes or deleted students disappear
    LaunchedEffect(selectedClass?.id, students) {
        val validIds = students.map { it.id }.toSet()
        selectedStudentIdsForAction = selectedStudentIdsForAction.intersect(validIds)
    }

    // Dialog state
    var showAddStudentDialog by remember { mutableStateOf(false) }
    var editingStudent by remember { mutableStateOf<Student?>(null) }
    var showBatchStudentDialog by remember { mutableStateOf(false) }
    var showMoveStudentsDialog by remember { mutableStateOf(false) }

    var showAddGroupDialog by remember { mutableStateOf(false) }
    var showAutoGroupDialog by remember { mutableStateOf(false) }
    var showReshuffleConfirmDialog by remember { mutableStateOf(false) }
    var editingGroup by remember { mutableStateOf<StudentGroup?>(null) }
    var editingGroupMemberIds by remember { mutableStateOf<List<Long>>(emptyList()) }
    var movingMemberContext by remember { mutableStateOf<Pair<Student, StudentGroup>?>(null) }

    var showAddClassDialog by remember { mutableStateOf(false) }
    var editingClass by remember { mutableStateOf<SchoolClass?>(null) }

    // Impact-checked delete confirmation dialog states
    var pendingDeleteClassImpact by remember { mutableStateOf<StudentAndGroupHelper.ClassDeleteImpact?>(null) }
    var pendingDeleteStudentImpact by remember { mutableStateOf<StudentAndGroupHelper.StudentDeleteImpact?>(null) }
    var pendingDeleteGroupImpact by remember { mutableStateOf<StudentAndGroupHelper.GroupDeleteImpact?>(null) }

    // Reactive group membership maps synced directly with Room Flow
    val assignedStudentIds = remember(allGroupMembers) {
        allGroupMembers.map { it.studentId }.toSet()
    }
    val unassignedStudents = remember(students, assignedStudentIds) {
        students.filter { it.id !in assignedStudentIds }
            .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
    }
    val groupMembersMap = remember(groups, students, allGroupMembers) {
        val studentMap = students.associateBy { it.id }
        val membersByGroup = allGroupMembers.groupBy { it.groupId }
        groups.associate { g ->
            g.id to (membersByGroup[g.id].orEmpty()
                .distinctBy { it.studentId }
                .mapNotNull { studentMap[it.studentId] }
                .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name }))
        }
    }
    val displayedStudents = remember(students, studentSearchQuery, studentSortOrder, filterOnlyUnassigned, assignedStudentIds) {
        StudentAndGroupHelper.filterAndSortStudents(
            students = students,
            query = studentSearchQuery,
            sortOrder = studentSortOrder,
            onlyUnassigned = filterOnlyUnassigned,
            assignedStudentIds = assignedStudentIds
        )
    }

    // SAF launcher for saving JSON backup
    val backupSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.backupDatabaseToUri(context, uri)
        }
    }

    // SAF launcher for picking JSON backup to validate & restore
    val backupRestoreLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.prepareRestoreFromUri(context, uri)
        }
    }

    // SAF Document Picker for CSV / Excel file import into the active class (with preview)
    val documentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.prepareImportFromUri(
                context = context,
                uri = uri,
                targetSingleClassId = selectedClass?.id
            )
        }
    }

    // SAF Document Picker for Multi-Sheet Excel (.xlsx) workbook import (multiple classes & subjects)
    val multiSheetExcelPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.prepareImportFromUri(
                context = context,
                uri = uri,
                targetSingleClassId = null
            )
        }
    }

    // SAF Document Creator for saving Excel (.xlsx) student import template
    val templateSaveLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(XlsxTemplateWriter.XLSX_MIME_TYPE)
    ) { uri: Uri? ->
        if (uri != null) {
            viewModel.saveExcelTemplateToUri(context, uri)
        }
    }

    fun launchDocumentPickerSafely(
        launcher: androidx.activity.result.ActivityResultLauncher<Array<String>>,
        preferredMimeTypes: Array<String>
    ) {
        try {
            launcher.launch(preferredMimeTypes)
        } catch (_: ActivityNotFoundException) {
            try {
                launcher.launch(arrayOf("*/*"))
            } catch (_: Exception) {
                viewModel.showMessage(
                    "Aplikasi pemilih file tidak ditemukan di perangkat ini.",
                    isError = true
                )
            }
        } catch (e: Exception) {
            viewModel.showMessage(
                "Tidak dapat membuka pemilih file: ${e.message ?: "terjadi kesalahan"}",
                isError = true
            )
        }
    }

    fun launchTemplateSaveSafely() {
        try {
            templateSaveLauncher.launch(XlsxTemplateWriter.DEFAULT_TEMPLATE_FILE_NAME)
        } catch (_: ActivityNotFoundException) {
            viewModel.showMessage(
                "Pemilih lokasi simpan tidak tersedia. Gunakan tombol Bagikan Template.",
                isError = true
            )
        } catch (e: Exception) {
            viewModel.showMessage(
                "Gagal membuka dialog simpan template: ${e.message ?: "terjadi kesalahan"}",
                isError = true
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(10.dp))

        // === SUB TABS ROW ===
        ScrollableTabRow(
            selectedTabIndex = activeSubTab.ordinal,
            edgePadding = 0.dp,
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
        ) {
            Tab(
                selected = activeSubTab == ManageSubTab.SISWA,
                onClick = { activeSubTab = ManageSubTab.SISWA },
                text = { Text("Siswa (${students.size})", fontWeight = FontWeight.Bold) },
                icon = { Icon(Icons.Default.Person, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            Tab(
                selected = activeSubTab == ManageSubTab.KELOMPOK,
                onClick = { activeSubTab = ManageSubTab.KELOMPOK },
                text = { Text("Kelompok (${groups.size})", fontWeight = FontWeight.Bold) },
                icon = { Icon(Icons.Default.Groups, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            Tab(
                selected = activeSubTab == ManageSubTab.KELAS,
                onClick = { activeSubTab = ManageSubTab.KELAS },
                text = { Text("Kelas (${allClasses.size})", fontWeight = FontWeight.Bold) },
                icon = { Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            Tab(
                selected = activeSubTab == ManageSubTab.IMPOR_EKSPOR,
                onClick = { activeSubTab = ManageSubTab.IMPOR_EKSPOR },
                text = { Text("Data", fontWeight = FontWeight.Bold) },
                icon = { Icon(Icons.Default.Storage, contentDescription = null, modifier = Modifier.size(18.dp)) }
            )
            Tab(
                selected = activeSubTab == ManageSubTab.PENGATURAN,
                onClick = { activeSubTab = ManageSubTab.PENGATURAN },
                text = { Text("Pengaturan", fontWeight = FontWeight.Bold) },
                icon = { Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(18.dp)) },
                modifier = Modifier.testTag("manage_tab_settings")
            )
        }

        Spacer(modifier = Modifier.height(10.dp))

        // Lightweight Undo Banner after confirmed deletion
        undoDeleteSnapshot?.let { snapshot ->
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .testTag("undo_delete_banner"),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = snapshot.label,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        TextButton(
                            onClick = { viewModel.restoreLastDeleted() },
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("undo_delete_button")
                        ) {
                            Text("Urungkan", fontWeight = FontWeight.Bold)
                        }
                        IconButton(
                            onClick = { viewModel.dismissUndoDelete() },
                            modifier = Modifier.size(48.dp)
                        ) {
                            Icon(
                                Icons.Default.Close,
                                contentDescription = "Tutup",
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // === SUB TAB CONTENT ===
        when (activeSubTab) {
            ManageSubTab.SISWA -> {
                // Actions Header (neutral M3 colors)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showAddStudentDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("add_student_button"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Siswa", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    FilledTonalButton(
                        onClick = { showBatchStudentDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("add_chat_students_button"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.PlaylistAdd, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Input Teks", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    OutlinedButton(
                        onClick = {
                            launchDocumentPickerSafely(
                                documentPickerLauncher,
                                arrayOf(
                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                    "application/vnd.ms-excel",
                                    "text/csv",
                                    "text/comma-separated-values",
                                    "text/*",
                                    "application/octet-stream"
                                )
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("import_file_button"),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Impor", fontSize = 12.sp)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Search bar
                OutlinedTextField(
                    value = studentSearchQuery,
                    onValueChange = { studentSearchQuery = it },
                    placeholder = { Text("Cari nama, NIS, atau identitas siswa...", fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (studentSearchQuery.isNotBlank()) {
                            IconButton(onClick = { studentSearchQuery = "" }) {
                                Icon(Icons.Default.Clear, contentDescription = "Bersihkan pencarian")
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("student_search_input")
                )

                Spacer(modifier = Modifier.height(6.dp))

                // Sort & unassigned filter row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = studentSortOrder == StudentAndGroupHelper.StudentSortOrder.NAME_ASC,
                        onClick = { studentSortOrder = StudentAndGroupHelper.StudentSortOrder.NAME_ASC },
                        label = { Text("A–Z", fontSize = 11.sp) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = studentSortOrder == StudentAndGroupHelper.StudentSortOrder.NAME_DESC,
                        onClick = { studentSortOrder = StudentAndGroupHelper.StudentSortOrder.NAME_DESC },
                        label = { Text("Z–A", fontSize = 11.sp) },
                        modifier = Modifier.heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = filterOnlyUnassigned,
                        onClick = { filterOnlyUnassigned = !filterOnlyUnassigned },
                        label = { Text("Belum Kelompok (${unassignedStudents.size})", fontSize = 11.sp, maxLines = 1) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    )
                }

                // Multi-select action bar
                if (selectedStudentIdsForAction.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("student_multiselect_bar"),
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "${selectedStudentIdsForAction.size} dipilih",
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                TextButton(
                                    onClick = {
                                        val visibleIds = displayedStudents.map { it.id }.toSet()
                                        selectedStudentIdsForAction = if (visibleIds.all { it in selectedStudentIdsForAction }) {
                                            emptySet()
                                        } else {
                                            selectedStudentIdsForAction + visibleIds
                                        }
                                    },
                                    modifier = Modifier.heightIn(min = 48.dp)
                                ) {
                                    Text("Semua", fontSize = 12.sp)
                                }
                                Button(
                                    onClick = { showMoveStudentsDialog = true },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("move_selected_students_button"),
                                    contentPadding = PaddingValues(horizontal = 12.dp)
                                ) {
                                    Icon(Icons.Default.DriveFileMove, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Pindah Kelas", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (displayedStudents.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Text(
                                text = if (students.isEmpty()) {
                                    "Belum ada data siswa di kelas ${selectedClass?.name ?: ""}. Gunakan tombol di atas untuk menambah siswa atau impor file CSV/Excel."
                                } else {
                                    "Tidak ada siswa yang sesuai dengan pencarian atau filter."
                                },
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                            )
                            if (students.isEmpty()) {
                                OutlinedButton(
                                    onClick = { launchTemplateSaveSafely() },
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("empty_state_download_template_button")
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Download Template Excel (.xlsx)", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        contentPadding = PaddingValues(bottom = 80.dp)
                    ) {
                        items(displayedStudents, key = { it.id }) { student ->
                            val isSelected = student.id in selectedStudentIdsForAction
                            val isUnassigned = student.id !in assignedStudentIds
                            Card(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        selectedStudentIdsForAction = if (isSelected) {
                                            selectedStudentIdsForAction - student.id
                                        } else {
                                            selectedStudentIdsForAction + student.id
                                        }
                                    },
                                shape = RoundedCornerShape(12.dp),
                                colors = CardDefaults.cardColors(
                                    containerColor = if (isSelected) {
                                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                    }
                                ),
                                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 8.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Checkbox(
                                            checked = isSelected,
                                            onCheckedChange = { checked ->
                                                selectedStudentIdsForAction = if (checked) {
                                                    selectedStudentIdsForAction + student.id
                                                } else {
                                                    selectedStudentIdsForAction - student.id
                                                }
                                            }
                                        )

                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.secondaryContainer),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                text = student.name.take(1).uppercase(),
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                fontSize = 13.sp
                                            )
                                        }

                                        Spacer(modifier = Modifier.width(10.dp))

                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = student.name,
                                                fontWeight = FontWeight.Bold,
                                                fontSize = 14.sp,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Text(
                                                text = "NIS: ${student.nis.ifBlank { "-" }} • ${student.gender}",
                                                fontSize = 11.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (student.notes.isNotBlank()) {
                                                Text(
                                                    text = student.notes,
                                                    fontSize = 11.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            }
                                            if (isUnassigned) {
                                                Spacer(modifier = Modifier.height(2.dp))
                                                Surface(
                                                    shape = RoundedCornerShape(6.dp),
                                                    color = MaterialTheme.colorScheme.surfaceVariant
                                                ) {
                                                    Text(
                                                        text = "Belum ada kelompok",
                                                        fontSize = 10.sp,
                                                        fontWeight = FontWeight.Medium,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        IconButton(
                                            onClick = { editingStudent = student },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.Edit,
                                                contentDescription = "Edit ${student.name}",
                                                tint = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                        IconButton(
                                            onClick = {
                                                coroutineScope.launch {
                                                    pendingDeleteStudentImpact = viewModel.prepareStudentDeleteImpact(student)
                                                }
                                            },
                                            modifier = Modifier.size(48.dp)
                                        ) {
                                            Icon(
                                                Icons.Default.DeleteOutline,
                                                contentDescription = "Hapus ${student.name}",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ManageSubTab.KELOMPOK -> {
                val unassignedCount = unassignedStudents.size

                // Group summary & unassigned students preview
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Distribusi Kelompok Siswa",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Total: ${students.size} • Masuk Kelompok: ${assignedStudentIds.size} • Belum Masuk: $unassignedCount",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (unassignedStudents.isNotEmpty()) {
                            val namesPreview = unassignedStudents.take(5).joinToString(", ") { it.name } +
                                if (unassignedStudents.size > 5) " +${unassignedStudents.size - 5} lainnya" else ""
                            Text(
                                text = "Belum ada kelompok: $namesPreview",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Action buttons row 1: Manual + Automatic Generator
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { showAddGroupDialog = true },
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("create_group_button")
                    ) {
                        Icon(Icons.Default.GroupAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Buat Manual", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }

                    FilledTonalButton(
                        onClick = { showAutoGroupDialog = true },
                        enabled = students.isNotEmpty(),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("auto_group_button")
                    ) {
                        Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Bagi Otomatis", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Action buttons row 2: Reshuffle + Copy WhatsApp List
                if (groups.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { showReshuffleConfirmDialog = true },
                            enabled = students.isNotEmpty(),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("reshuffle_groups_button")
                        ) {
                            Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Acak Ulang", fontSize = 12.sp)
                        }

                        OutlinedButton(
                            onClick = {
                                viewModel.copyGroupsToClipboard(
                                    context = context,
                                    groups = groups,
                                    membersByGroupId = groupMembersMap,
                                    unassignedStudents = unassignedStudents,
                                    includeUnassignedFooter = unassignedStudents.isNotEmpty()
                                )
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("copy_groups_button")
                        ) {
                            Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Salin Daftar", fontSize = 12.sp)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))

                if (groups.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Belum ada kelompok dibuat. Gunakan 'Buat Manual' atau 'Bagi Otomatis' untuk membagi siswa secara seimbang.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 80.dp)
                    ) {
                        items(groups, key = { it.id }) { group ->
                            val members = groupMembersMap[group.id] ?: emptyList()
                            Card(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(14.dp),
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                            ) {
                                Column(modifier = Modifier.padding(14.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = group.name,
                                                fontWeight = FontWeight.ExtraBold,
                                                fontSize = 16.sp,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                            if (group.description.isNotBlank()) {
                                                Text(
                                                    text = group.description,
                                                    fontSize = 12.sp,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                            Text(
                                                text = "${members.size} Anggota Siswa",
                                                fontSize = 12.sp,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }

                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            IconButton(
                                                onClick = {
                                                    coroutineScope.launch {
                                                        val mems = viewModel.getGroupMembers(group.id)
                                                        editingGroupMemberIds = mems.map { it.studentId }
                                                        editingGroup = group
                                                    }
                                                },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("edit_group_button_${group.id}")
                                            ) {
                                                Icon(
                                                    Icons.Default.Edit,
                                                    contentDescription = "Edit Isi Kelompok",
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                            }
                                            IconButton(
                                                onClick = {
                                                    coroutineScope.launch {
                                                        pendingDeleteGroupImpact = viewModel.prepareGroupDeleteImpact(group)
                                                    }
                                                },
                                                modifier = Modifier
                                                    .size(48.dp)
                                                    .testTag("delete_group_button_${group.id}")
                                            ) {
                                                Icon(
                                                    Icons.Default.DeleteOutline,
                                                    contentDescription = "Hapus Kelompok",
                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                                    Spacer(modifier = Modifier.height(8.dp))

                                    if (members.isEmpty()) {
                                        Text(
                                            text = "Belum ada anggota. Ketuk 'Edit Anggota' untuk menambahkan siswa.",
                                            fontSize = 12.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    } else {
                                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                            members.forEachIndexed { idx, student ->
                                                Surface(
                                                    shape = RoundedCornerShape(8.dp),
                                                    color = MaterialTheme.colorScheme.surfaceVariant,
                                                    modifier = Modifier.fillMaxWidth()
                                                ) {
                                                    Row(
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .padding(start = 10.dp, end = 2.dp, top = 2.dp, bottom = 2.dp),
                                                        verticalAlignment = Alignment.CenterVertically,
                                                        horizontalArrangement = Arrangement.SpaceBetween
                                                    ) {
                                                        Row(
                                                            verticalAlignment = Alignment.CenterVertically,
                                                            modifier = Modifier.weight(1f)
                                                        ) {
                                                            Text(
                                                                text = "${idx + 1}.",
                                                                fontSize = 12.sp,
                                                                fontWeight = FontWeight.Bold,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                modifier = Modifier.width(22.dp)
                                                            )
                                                            Column(modifier = Modifier.weight(1f)) {
                                                                Text(
                                                                    text = student.name,
                                                                    fontWeight = FontWeight.SemiBold,
                                                                    fontSize = 13.sp,
                                                                    color = MaterialTheme.colorScheme.onSurface
                                                                )
                                                                if (student.nis.isNotBlank()) {
                                                                    Text(
                                                                        text = "NIS: ${student.nis}",
                                                                        fontSize = 11.sp,
                                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                                    )
                                                                }
                                                            }
                                                        }

                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            if (groups.size > 1) {
                                                                IconButton(
                                                                    onClick = { movingMemberContext = Pair(student, group) },
                                                                    modifier = Modifier.size(48.dp)
                                                                ) {
                                                                    Icon(
                                                                        Icons.Default.SwapHoriz,
                                                                        contentDescription = "Pindahkan ${student.name} ke kelompok lain",
                                                                        tint = MaterialTheme.colorScheme.primary,
                                                                        modifier = Modifier.size(18.dp)
                                                                    )
                                                                }
                                                            }
                                                            IconButton(
                                                                onClick = {
                                                                    viewModel.removeStudentFromGroup(group.id, student, group.name)
                                                                },
                                                                modifier = Modifier.size(48.dp)
                                                            ) {
                                                                Icon(
                                                                    Icons.Default.Close,
                                                                    contentDescription = "Keluarkan ${student.name} dari kelompok",
                                                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                                    modifier = Modifier.size(18.dp)
                                                                )
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))

                                    OutlinedButton(
                                        onClick = {
                                            coroutineScope.launch {
                                                val mems = viewModel.getGroupMembers(group.id)
                                                editingGroupMemberIds = mems.map { it.studentId }
                                                editingGroup = group
                                            }
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Edit Nama, Deskripsi & Anggota", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ManageSubTab.KELAS -> {
                Button(
                    onClick = { showAddClassDialog = true },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("add_class_screen_button")
                ) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Tambah Kelas Baru", fontWeight = FontWeight.Bold)
                }

                Spacer(modifier = Modifier.height(10.dp))

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    contentPadding = PaddingValues(bottom = 80.dp)
                ) {
                    items(allClasses, key = { it.id }) { schoolClass ->
                        val isActive = schoolClass.id == selectedClass?.id
                        val classStudentCount = studentCountsByClass[schoolClass.id] ?: 0
                        LishClassCard(
                            schoolClass = schoolClass,
                            studentCount = classStudentCount,
                            isActive = isActive,
                            onSelect = { viewModel.selectClass(schoolClass.id) },
                            onEdit = { editingClass = schoolClass },
                            onDelete = {
                                coroutineScope.launch {
                                    pendingDeleteClassImpact = viewModel.prepareClassDeleteImpact(schoolClass)
                                }
                            }
                        )
                    }
                }
            }

            ManageSubTab.IMPOR_EKSPOR -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 80.dp)
                ) {
                    // Backup & Restore Database Section (Offline JSON via SAF)
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Backup,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        "Cadangan & Pemulihan Data",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }

                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    "Simpan seluruh data kelas, siswa, kelompok, anggota, penilaian, dan skor ke file cadangan JSON offline.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Spacer(modifier = Modifier.height(10.dp))
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Row(
                                        modifier = Modifier.padding(10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            Icons.Default.History,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Column {
                                            Text(
                                                text = "Backup Terakhir",
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            val info = lastBackupInfo
                                            if (info != null) {
                                                Text(
                                                    text = BackupConstants.formatTimestampId(info.timestampMillis),
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.Bold,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                                if (info.summaryText.isNotBlank()) {
                                                    Text(
                                                        text = info.summaryText,
                                                        fontSize = 11.sp,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            } else {
                                                Text(
                                                    text = "Belum pernah membuat cadangan data",
                                                    fontSize = 12.sp,
                                                    color = MaterialTheme.colorScheme.onSurface
                                                )
                                            }
                                        }
                                    }
                                }

                                if (isBackupBusy) {
                                    Spacer(modifier = Modifier.height(10.dp))
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                    if (!backupProgressLabel.isNullOrBlank()) {
                                        Spacer(modifier = Modifier.height(4.dp))
                                        Text(
                                            text = backupProgressLabel ?: "",
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }

                                backupStatus?.let { status ->
                                    Spacer(modifier = Modifier.height(10.dp))
                                    Surface(
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (status.isError) {
                                            MaterialTheme.colorScheme.secondaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.primaryContainer
                                        }
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(10.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            Icon(
                                                imageVector = if (status.isError) Icons.Default.Info else Icons.Default.CheckCircle,
                                                contentDescription = null,
                                                tint = if (status.isError) {
                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                },
                                                modifier = Modifier.size(18.dp)
                                            )
                                            Text(
                                                text = status.text,
                                                fontSize = 12.sp,
                                                color = if (status.isError) {
                                                    MaterialTheme.colorScheme.onSecondaryContainer
                                                } else {
                                                    MaterialTheme.colorScheme.onPrimaryContainer
                                                },
                                                modifier = Modifier.weight(1f)
                                            )
                                            IconButton(onClick = { viewModel.clearBackupStatus() }) {
                                                Icon(
                                                    Icons.Default.Close,
                                                    contentDescription = "Tutup pesan status",
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            backupSaveLauncher.launch(BackupConstants.generateBackupFileName())
                                        },
                                        enabled = !isBackupBusy,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("backup_data_button")
                                    ) {
                                        Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Backup Data", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }

                                    OutlinedButton(
                                        onClick = {
                                            backupRestoreLauncher.launch(
                                                arrayOf("application/json", "text/plain", "application/octet-stream")
                                            )
                                        },
                                        enabled = !isBackupBusy,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("restore_data_button")
                                    ) {
                                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Pulihkan Data", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    // Multi-Sheet Excel (.xlsx) & CSV Import Section
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        Icons.Default.TableChart,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        "Impor Excel (.xlsx) & CSV",
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 15.sp,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    "Pilih file Excel (.xlsx) multi-sheet atau CSV. Anda dapat meninjau sheet, mengatur kelas/mapel, memetakan kolom manual, dan melewati duplikat sebelum disimpan.",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (isImportBusy) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                                }
                                Spacer(modifier = Modifier.height(12.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Button(
                                        onClick = {
                                            launchDocumentPickerSafely(
                                                multiSheetExcelPickerLauncher,
                                                arrayOf(
                                                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                                    "application/vnd.ms-excel",
                                                    "text/csv",
                                                    "text/comma-separated-values",
                                                    "text/*",
                                                    "application/octet-stream"
                                                )
                                            )
                                        },
                                        enabled = !isImportBusy,
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MaterialTheme.colorScheme.primary,
                                            contentColor = MaterialTheme.colorScheme.onPrimary
                                        ),
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("import_excel_multisheet_button")
                                    ) {
                                        Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Impor Excel (.xlsx)", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                    FilledTonalButton(
                                        onClick = {
                                            launchDocumentPickerSafely(
                                                documentPickerLauncher,
                                                arrayOf(
                                                    "text/csv",
                                                    "text/comma-separated-values",
                                                    "text/*",
                                                    "application/octet-stream"
                                                )
                                            )
                                        },
                                        enabled = !isImportBusy && selectedClass != null,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("import_csv_active_class_button")
                                    ) {
                                        Icon(Icons.Default.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Impor CSV", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                                Spacer(modifier = Modifier.height(8.dp))
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    OutlinedButton(
                                        onClick = { launchTemplateSaveSafely() },
                                        enabled = !isImportBusy,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                            .testTag("download_excel_template_button")
                                    ) {
                                        Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Template Excel", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                    TextButton(
                                        onClick = { viewModel.shareExcelTemplate(context) },
                                        enabled = !isImportBusy,
                                        modifier = Modifier
                                            .heightIn(min = 48.dp)
                                            .testTag("share_excel_template_button")
                                    ) {
                                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Bagikan", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    // Export Section (neutral primary/tonal colors — no red/green buttons)
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = androidx.compose.foundation.BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text(
                                    "Ekspor Laporan Administrasi Sekolah",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 15.sp,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    "Unduh dan bagikan rekap lengkap seluruh siswa dan penilaian dalam format PDF (multi-halaman) atau Excel/CSV:",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(vertical = 6.dp)
                                )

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
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Ekspor PDF", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }

                                    FilledTonalButton(
                                        onClick = { viewModel.exportExcel(context) },
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    ) {
                                        Icon(Icons.Default.TableView, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Ekspor CSV", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    // Import Guide Section
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, ext.softDivider)
                        ) {
                            Column(modifier = Modifier.padding(16.dp)) {
                                Text("Panduan Impor Data Siswa", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    "Aplikasi mendukung 3 cara mudah menambah data siswa:",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )

                                Spacer(modifier = Modifier.height(8.dp))
                                Text("1. File CSV / Excel (.csv, .xlsx):", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                Text("Format kolom: NIS, Nama Siswa, Jenis Kelamin (L/P)", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                                Spacer(modifier = Modifier.height(6.dp))
                                Text("2. Format Teks Chat Koma (WhatsApp Style):", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                Text("Tempel teks: Budi, Citra Dewi, Dimas, Eka", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

                                Spacer(modifier = Modifier.height(6.dp))
                                Text("3. Input Manual:", fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                                Text("Ketik NIS dan nama siswa satu per satu melalui formulir.", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }

            // === SUB-TAB: PENGATURAN & IDENTITAS APLIKASI ===
            ManageSubTab.PENGATURAN -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 88.dp)
                ) {
                    // Official App Identity Card
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(18.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, ext.softDivider),
                            elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(14.dp)
                            ) {
                                LishLogoBadge(
                                    size = 64.dp,
                                    cornerRadius = 16.dp,
                                    innerPadding = 4.dp
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "LishNilai",
                                        style = MaterialTheme.typography.titleLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Aplikasi Penilaian & Rekap Nilai Siswa Offline",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        LishStatusBadge(
                                            text = "v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
                                            tone = LishBadgeTone.GOLD
                                        )
                                        LishStatusBadge(
                                            text = "DB v${AppDatabase.DATABASE_VERSION} Offline",
                                            tone = LishBadgeTone.PRIMARY
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 3-Way Theme Selector Card
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, ext.softDivider)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Tema Tampilan",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Pilih tampilan Terang, Gelap, atau mengikuti pengaturan sistem perangkat.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                LishThemeSelectorRow(
                                    isDarkModePreference = isDarkMode,
                                    onSelect = { pref -> viewModel.setDarkMode(pref) }
                                )
                            }
                        }
                    }

                    // Default Display Scale Card
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, ext.softDivider)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Skala Penilaian Tampilan",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Mengatur format angka pada Dasbor, Rekap, dan Remedial tanpa mengubah data asli.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    FilterChip(
                                        selected = displayScale == GradingEngine.SCALE_0_100,
                                        onClick = { viewModel.setDisplayScale(GradingEngine.SCALE_0_100) },
                                        label = { Text("Skala 0–100", fontWeight = FontWeight.SemiBold) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    )
                                    FilterChip(
                                        selected = displayScale == GradingEngine.SCALE_1_5,
                                        onClick = { viewModel.setDisplayScale(GradingEngine.SCALE_1_5) },
                                        label = { Text("Skala 1–5", fontWeight = FontWeight.SemiBold) },
                                        modifier = Modifier
                                            .weight(1f)
                                            .heightIn(min = 48.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Penilaian & Indikator Shortcut Card
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            border = BorderStroke(1.dp, ext.softDivider)
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "Penilaian & Indikator",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Atur rubrik, indikator, bobot, rentang nilai, dan KKM pada halaman Penilaian.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                LishSecondaryButton(
                                    text = "Buka Tab Penilaian",
                                    icon = Icons.Default.EditNote,
                                    onClick = { viewModel.setTab(MainTab.PENILAIAN) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // === DIALOGS ===
    if (showAddStudentDialog && selectedClass != null) {
        StudentDialog(
            classId = selectedClass!!.id,
            existingStudents = students,
            onDismiss = { showAddStudentDialog = false },
            onConfirm = { nis, name, gender ->
                viewModel.addStudent(selectedClass!!.id, nis, name, gender)
                showAddStudentDialog = false
            },
            onConfirmWithNotes = { nis, name, gender, notes ->
                viewModel.addStudent(selectedClass!!.id, nis, name, gender, notes)
                showAddStudentDialog = false
            }
        )
    }

    if (editingStudent != null && selectedClass != null) {
        StudentDialog(
            classId = selectedClass!!.id,
            initialStudent = editingStudent,
            existingStudents = students,
            onDismiss = { editingStudent = null },
            onConfirm = { nis, name, gender ->
                viewModel.updateStudent(
                    editingStudent!!.copy(
                        nis = nis,
                        name = name,
                        gender = gender
                    )
                )
                editingStudent = null
            },
            onConfirmWithNotes = { nis, name, gender, notes ->
                viewModel.updateStudent(
                    editingStudent!!.copy(
                        nis = nis,
                        name = name,
                        gender = gender,
                        notes = notes
                    )
                )
                editingStudent = null
            }
        )
    }

    if (showBatchStudentDialog && selectedClass != null) {
        EnhancedBatchStudentDialog(
            existingStudents = students,
            onDismiss = { showBatchStudentDialog = false },
            onConfirm = { candidates ->
                viewModel.importBatchStudentCandidates(selectedClass!!.id, candidates)
                showBatchStudentDialog = false
            }
        )
    }

    if (showMoveStudentsDialog && selectedClass != null && selectedStudentIdsForAction.isNotEmpty()) {
        val currentClassId = selectedClass!!.id
        val idsToMove = selectedStudentIdsForAction.toList()
        MoveStudentsDialog(
            selectedStudentsCount = idsToMove.size,
            sourceClassId = currentClassId,
            allClasses = allClasses,
            studentCountsByClass = studentCountsByClass,
            onLoadImpact = { targetClassId ->
                viewModel.prepareMoveStudentsImpact(idsToMove, currentClassId, targetClassId)
            },
            onDismiss = { showMoveStudentsDialog = false },
            onConfirm = { targetClass, skipDuplicates ->
                viewModel.moveStudentsToClass(
                    studentIds = idsToMove,
                    sourceClassId = currentClassId,
                    targetClassId = targetClass.id,
                    targetClassName = targetClass.name,
                    skipDuplicates = skipDuplicates,
                    onComplete = { selectedStudentIdsForAction = emptySet() }
                )
                showMoveStudentsDialog = false
            }
        )
    }

    if (showAddGroupDialog && selectedClass != null) {
        val assignedIds = allGroupMembers.map { it.studentId }.toSet()
        GroupDialog(
            classStudents = students,
            assignedStudentIdsInOtherGroups = assignedIds,
            onDismiss = { showAddGroupDialog = false },
            onConfirm = { groupName, studentIds ->
                viewModel.createGroup(selectedClass!!.id, groupName, studentIds)
                showAddGroupDialog = false
            },
            onConfirmWithDescription = { groupName, description, studentIds ->
                viewModel.createGroup(selectedClass!!.id, groupName, studentIds, description)
                showAddGroupDialog = false
            }
        )
    }

    if (showAutoGroupDialog && selectedClass != null) {
        AutoGroupGeneratorDialog(
            allStudents = students,
            unassignedStudents = unassignedStudents,
            existingGroupCount = groups.size,
            onDismiss = { showAutoGroupDialog = false },
            onConfirm = { pool, mode, targetValue, shuffle, namePrefix, startNumber ->
                viewModel.generateBalancedGroups(
                    classId = selectedClass!!.id,
                    students = pool,
                    mode = mode,
                    targetValue = targetValue,
                    shuffle = shuffle,
                    namePrefix = namePrefix,
                    startNumber = startNumber
                )
                showAutoGroupDialog = false
            }
        )
    }

    if (showReshuffleConfirmDialog && selectedClass != null) {
        ConfirmDeleteImpactDialog(
            title = "Acak Ulang Anggota Kelompok?",
            description = "Seluruh siswa di kelas ${selectedClass!!.name} akan dibagi ulang secara merata ke ${groups.size} kelompok yang sudah ada.",
            impactLines = listOf(
                "Nama & deskripsi kelompok tetap dipertahankan",
                "Nilai historis kelompok & individu tetap aman"
            ),
            confirmLabel = "Acak Ulang",
            onDismiss = { showReshuffleConfirmDialog = false },
            onConfirm = {
                viewModel.reshuffleExistingGroups(selectedClass!!.id)
                showReshuffleConfirmDialog = false
            }
        )
    }

    movingMemberContext?.let { (student, fromGroup) ->
        MoveMemberGroupDialog(
            student = student,
            fromGroup = fromGroup,
            allGroupsInClass = groups,
            memberCountsByGroupId = groupMembersMap.mapValues { it.value.size },
            onDismiss = { movingMemberContext = null },
            onSelectTargetGroup = { targetGroup ->
                viewModel.moveGroupMember(
                    studentId = student.id,
                    fromGroupId = fromGroup.id,
                    toGroupId = targetGroup.id,
                    studentName = student.name,
                    toGroupName = targetGroup.name
                )
                movingMemberContext = null
            }
        )
    }

    if (editingGroup != null && selectedClass != null) {
        val otherGroupAssignedIds = allGroupMembers
            .filter { it.groupId != editingGroup!!.id }
            .map { it.studentId }
            .toSet()

        GroupDialog(
            classStudents = students,
            assignedStudentIdsInOtherGroups = otherGroupAssignedIds,
            initialGroupName = editingGroup!!.name,
            initialDescription = editingGroup!!.description,
            initialSelectedStudentIds = editingGroupMemberIds,
            onDismiss = {
                editingGroup = null
                editingGroupMemberIds = emptyList()
            },
            onConfirm = { groupName, studentIds ->
                viewModel.updateGroup(editingGroup!!.id, selectedClass!!.id, groupName, studentIds)
                editingGroup = null
                editingGroupMemberIds = emptyList()
            },
            onConfirmWithDescription = { groupName, description, studentIds ->
                viewModel.updateGroup(editingGroup!!.id, selectedClass!!.id, groupName, studentIds, description)
                editingGroup = null
                editingGroupMemberIds = emptyList()
            }
        )
    }

    // Impact-confirmed delete dialogs
    pendingDeleteClassImpact?.let { impact ->
        ConfirmDeleteImpactDialog(
            title = "Hapus Kelas ${impact.schoolClass.name}?",
            description = "Menghapus kelas akan menghapus seluruh data terkait di dalamnya secara permanen.",
            impactLines = listOf(
                "${impact.studentCount} siswa akan ikut terhapus",
                "${impact.groupCount} kelompok akan ikut terhapus",
                "${impact.assessmentCount} penilaian akan ikut terhapus",
                "${impact.scoreCount} catatan skor nilai akan ikut terhapus"
            ),
            warningNote = "Disarankan membuat Backup Data terlebih dahulu jika nilai masih diperlukan.",
            confirmLabel = "Hapus Kelas",
            onDismiss = { pendingDeleteClassImpact = null },
            onConfirm = {
                viewModel.deleteClass(impact.schoolClass)
                pendingDeleteClassImpact = null
            }
        )
    }

    pendingDeleteStudentImpact?.let { impact ->
        ConfirmDeleteImpactDialog(
            title = "Hapus Siswa?",
            description = "Apakah Anda yakin ingin menghapus \"${impact.student.name}\" dari kelas ini?",
            impactLines = listOf(
                "${impact.scoreCount} catatan nilai siswa akan terhapus",
                "${impact.groupCount} keanggotaan kelompok akan dilepas"
            ),
            warningNote = "Setelah dihapus, Anda masih dapat memulihkannya lewat tombol Urungkan.",
            confirmLabel = "Hapus Siswa",
            onDismiss = { pendingDeleteStudentImpact = null },
            onConfirm = {
                viewModel.deleteStudent(impact.student)
                pendingDeleteStudentImpact = null
            }
        )
    }

    pendingDeleteGroupImpact?.let { impact ->
        ConfirmDeleteImpactDialog(
            title = "Hapus Kelompok?",
            description = "Apakah Anda yakin ingin menghapus kelompok \"${impact.group.name}\"?",
            impactLines = listOf(
                "${impact.memberCount} siswa akan dilepas dari kelompok ini (data siswa tetap aman)",
                "${impact.groupScoreCount} riwayat skor kelompok akan terhapus",
                "Nilai individu siswa yang sudah tersimpan tetap aman"
            ),
            warningNote = "Setelah dihapus, Anda masih dapat memulihkannya lewat tombol Urungkan.",
            confirmLabel = "Hapus Kelompok",
            onDismiss = { pendingDeleteGroupImpact = null },
            onConfirm = {
                viewModel.deleteGroup(impact.group)
                pendingDeleteGroupImpact = null
            }
        )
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

    if (editingClass != null) {
        ClassDialog(
            initialClass = editingClass,
            onDismiss = { editingClass = null },
            onConfirm = { name, subject, year, semester, kkm ->
                viewModel.updateClass(
                    editingClass!!.copy(
                        name = name,
                        subject = subject,
                        academicYear = year,
                        semester = semester,
                        defaultKkm = kkm
                    )
                )
                editingClass = null
            }
        )
    }

    pendingRestore?.let { (_, summary) ->
        AlertDialog(
            onDismissRequest = { viewModel.cancelPendingRestore() },
            icon = {
                Icon(
                    Icons.Default.Restore,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            },
            title = {
                Text("Konfirmasi Pemulihan Data", fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "File cadangan valid dan siap dipulihkan. Periksa ringkasan berikut sebelum melanjutkan:",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                "Tanggal Backup: ${BackupConstants.formatTimestampId(summary.createdAt)}",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                "Versi Format: v${summary.formatVersion} • Database: v${summary.dbVersion}",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                            Text("• Kelas: ${summary.classCount}", fontSize = 12.sp)
                            Text("• Siswa: ${summary.studentCount}", fontSize = 12.sp)
                            Text("• Kelompok: ${summary.groupCount}", fontSize = 12.sp)
                            Text("• Anggota Kelompok: ${summary.groupMemberCount}", fontSize = 12.sp)
                            Text("• Penilaian: ${summary.assessmentCount}", fontSize = 12.sp)
                            Text("• Skor Nilai: ${summary.scoreCount}", fontSize = 12.sp)
                        }
                    }
                    Text(
                        "Tindakan ini akan mengganti seluruh data saat ini dengan data dari file cadangan. Jika terjadi kegagalan, data sebelumnya tetap aman.",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { viewModel.confirmRestore(context) },
                    modifier = Modifier.testTag("confirm_restore_button")
                ) {
                    Text("Pulihkan Data", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.cancelPendingRestore() }) {
                    Text("Batal")
                }
            }
        )
    }

    importSession?.let { session ->
        ImportPreviewDialog(
            session = session,
            isBusy = isImportBusy,
            onSelectSheet = { viewModel.selectImportSheetTab(it) },
            onToggleSheetSelected = { sheetIdx, checked ->
                viewModel.toggleImportSheetSelected(sheetIdx, checked)
            },
            onUpdateClassInfo = { sheetIdx, clsName, subj ->
                viewModel.updateImportSheetClassInfo(sheetIdx, clsName, subj)
            },
            onUpdateConflictAction = { sheetIdx, action ->
                viewModel.updateImportSheetConflictAction(sheetIdx, action)
            },
            onUpdateColumnMapping = { sheetIdx, mapping ->
                viewModel.updateImportSheetColumnMapping(sheetIdx, mapping)
            },
            onToggleRowSelected = { sheetIdx, rowId, checked ->
                viewModel.toggleImportRowSelected(sheetIdx, rowId, checked)
            },
            onUpdateRowData = { sheetIdx, rowId, nis, name, gender ->
                viewModel.updateImportRowData(sheetIdx, rowId, nis, name, gender)
            },
            onSkipAllIssueRows = { sheetIdx ->
                viewModel.skipAllIssueRows(sheetIdx)
            },
            onConfirmImport = { viewModel.confirmImportSession() },
            onDismiss = { viewModel.cancelImportSession() }
        )
    }

    importSummary?.let { summary ->
        ImportSummaryDialog(
            summary = summary,
            onDismiss = { viewModel.dismissImportSummary() }
        )
    }
}
