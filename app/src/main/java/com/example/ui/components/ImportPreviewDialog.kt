package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.util.ColumnMapping
import com.example.util.ImportFileType
import com.example.util.ImportRowIssueType
import com.example.util.ImportSessionState
import com.example.util.ImportSummaryResult
import com.example.util.ParsedStudentRow
import com.example.util.SheetConflictAction
import com.example.util.SheetImportPreview

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImportPreviewDialog(
    session: ImportSessionState,
    isBusy: Boolean,
    onSelectSheet: (Int) -> Unit,
    onToggleSheetSelected: (Int, Boolean) -> Unit,
    onUpdateClassInfo: (Int, String, String) -> Unit,
    onUpdateConflictAction: (Int, SheetConflictAction) -> Unit,
    onUpdateColumnMapping: (Int, ColumnMapping) -> Unit,
    onToggleRowSelected: (Int, String, Boolean) -> Unit,
    onUpdateRowData: (Int, String, String, String, String) -> Unit,
    onSkipAllIssueRows: (Int) -> Unit,
    onConfirmImport: () -> Unit,
    onDismiss: () -> Unit
) {
    val activeSheet = session.sheets.getOrNull(session.activeSheetIndex) ?: session.sheets.firstOrNull()
    var showColumnMapper by remember { mutableStateOf(false) }
    var editingRow by remember { mutableStateOf<Pair<Int, ParsedStudentRow>?>(null) }

    val selectedSheetsCount = remember(session.sheets) {
        session.sheets.count { it.isSelected && it.conflictAction != SheetConflictAction.SKIP_SHEET }
    }
    val totalSelectedStudents = remember(session.sheets) {
        session.sheets
            .filter { it.isSelected && it.conflictAction != SheetConflictAction.SKIP_SHEET }
            .sumOf { it.selectedValidRowCount }
    }

    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 20.dp),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.background,
            tonalElevation = 4.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // === TOP HEADER ===
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 2.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (session.fileType == ImportFileType.XLSX) {
                                    "Preview Impor Excel (${session.sheets.size} Sheet)"
                                } else {
                                    "Preview Impor CSV"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = session.fileName,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = onDismiss,
                            enabled = !isBusy,
                            modifier = Modifier.testTag("import_preview_close_button")
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Tutup Preview Impor")
                        }
                    }
                }

                // === MULTI-SHEET SELECTOR TABS (FOR XLSX) ===
                if (session.sheets.size > 1) {
                    Surface(color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)) {
                        LazyRow(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(session.sheets, key = { it.sheetIndex }) { sheet ->
                                val isCurrent = activeSheet?.sheetIndex == sheet.sheetIndex
                                FilterChip(
                                    selected = isCurrent,
                                    onClick = { onSelectSheet(sheet.sheetIndex) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = if (sheet.isSelected && sheet.conflictAction != SheetConflictAction.SKIP_SHEET) {
                                                Icons.Default.CheckBox
                                            } else {
                                                Icons.Default.CheckBoxOutlineBlank
                                            },
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = {
                                        Text(
                                            text = "${sheet.sheetName} (${sheet.selectedValidRowCount})",
                                            fontSize = 12.sp,
                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal
                                        )
                                    },
                                    modifier = Modifier.testTag("import_sheet_chip_${sheet.sheetIndex}")
                                )
                            }
                        }
                    }
                }

                if (isBusy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }

                // === ACTIVE SHEET BODY ===
                if (activeSheet != null) {
                    LazyColumn(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(vertical = 12.dp)
                    ) {
                        // Sheet toggle + Class / Subject editor
                        item {
                            SheetConfigurationCard(
                                sheet = activeSheet,
                                isSingleClassMode = session.targetSingleClassId != null,
                                onToggleSelected = { onToggleSheetSelected(activeSheet.sheetIndex, it) },
                                onUpdateClassInfo = { cls, subj ->
                                    onUpdateClassInfo(activeSheet.sheetIndex, cls, subj)
                                },
                                onUpdateConflictAction = { action ->
                                    onUpdateConflictAction(activeSheet.sheetIndex, action)
                                }
                            )
                        }

                        // Summary badges + Manual column mapper toggle
                        item {
                            SheetSummaryAndMappingCard(
                                sheet = activeSheet,
                                expanded = showColumnMapper,
                                onToggleExpanded = { showColumnMapper = !showColumnMapper },
                                onUpdateMapping = { mapping ->
                                    onUpdateColumnMapping(activeSheet.sheetIndex, mapping)
                                },
                                onSkipAllIssues = {
                                    onSkipAllIssueRows(activeSheet.sheetIndex)
                                }
                            )
                        }

                        // Preview rows header
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Data Siswa Terdeteksi (${activeSheet.parsedRows.size} baris)",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.sp,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Dipilih: ${activeSheet.selectedValidRowCount}",
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        if (activeSheet.parsedRows.isEmpty()) {
                            item {
                                Surface(
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.surfaceVariant
                                ) {
                                    Text(
                                        text = "Tidak ada data siswa yang terbaca pada sheet ini. Buka 'Atur Kolom Manual' untuk memilih baris awal dan kolom Nama Siswa.",
                                        fontSize = 12.sp,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.padding(14.dp)
                                    )
                                }
                            }
                        } else {
                            items(activeSheet.parsedRows, key = { it.id }) { row ->
                                PreviewStudentRowCard(
                                    row = row,
                                    onToggleSelected = { checked ->
                                        onToggleRowSelected(activeSheet.sheetIndex, row.id, checked)
                                    },
                                    onEditClick = {
                                        editingRow = activeSheet.sheetIndex to row
                                    }
                                )
                            }
                        }
                    }
                }

                // === BOTTOM ACTION BAR ===
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    tonalElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            enabled = !isBusy,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .heightIn(min = 48.dp)
                                .testTag("import_cancel_button")
                        ) {
                            Text("Batal")
                        }
                        Button(
                            onClick = onConfirmImport,
                            enabled = !isBusy && selectedSheetsCount > 0 && totalSelectedStudents > 0,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .testTag("import_confirm_button")
                        ) {
                            Icon(Icons.Default.FileUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = if (session.sheets.size > 1) {
                                    "Impor $selectedSheetsCount Sheet ($totalSelectedStudents Siswa)"
                                } else {
                                    "Impor $totalSelectedStudents Siswa"
                                },
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    // Inline row edit dialog for fixing problematic names/NIS/gender before importing
    editingRow?.let { (sheetIdx, row) ->
        EditImportedRowDialog(
            row = row,
            onDismiss = { editingRow = null },
            onSave = { nis, name, gender ->
                onUpdateRowData(sheetIdx, row.id, nis, name, gender)
                editingRow = null
            }
        )
    }
}

@Composable
private fun SheetConfigurationCard(
    sheet: SheetImportPreview,
    isSingleClassMode: Boolean,
    onToggleSelected: (Boolean) -> Unit,
    onUpdateClassInfo: (String, String) -> Unit,
    onUpdateConflictAction: (SheetConflictAction) -> Unit
) {
    var classNameText by remember(sheet.sheetIndex, sheet.targetClassName) { mutableStateOf(sheet.targetClassName) }
    var subjectText by remember(sheet.sheetIndex, sheet.targetSubject) { mutableStateOf(sheet.targetSubject) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Checkbox(
                        checked = sheet.isSelected,
                        onCheckedChange = onToggleSelected,
                        modifier = Modifier.testTag("toggle_sheet_selected_${sheet.sheetIndex}")
                    )
                    Column {
                        Text(
                            text = "Sheet: ${sheet.sheetName}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${sheet.parsedRows.size} baris terdeteksi • ${sheet.selectedValidRowCount} siap diimpor",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            if (!isSingleClassMode) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = classNameText,
                        onValueChange = {
                            classNameText = it
                            onUpdateClassInfo(it, subjectText)
                        },
                        label = { Text("Nama Kelas") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_sheet_class_input_${sheet.sheetIndex}")
                    )
                    OutlinedTextField(
                        value = subjectText,
                        onValueChange = {
                            subjectText = it
                            onUpdateClassInfo(classNameText, it)
                        },
                        label = { Text("Mata Pelajaran") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_sheet_subject_input_${sheet.sheetIndex}")
                    )
                }
            }

            // Existing class conflict notice & safe options
            if (sheet.existingClassId != null && !isSingleClassMode) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.WarningAmber,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Kelas \"${sheet.existingClassName}\" sudah ada. Data lama tidak akan ditimpa otomatis. Pilih tindakan:",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                }
            }

            // Safe Conflict / Duplicate Strategy Chips
            val options = if (isSingleClassMode) {
                listOf(
                    SheetConflictAction.MERGE_SKIP_DUPLICATES to "Lewati Duplikat",
                    SheetConflictAction.MERGE_UPDATE_EXISTING to "Perbarui Data Duplikat"
                )
            } else if (sheet.existingClassId != null) {
                listOf(
                    SheetConflictAction.MERGE_SKIP_DUPLICATES to "Gabung (Lewati Duplikat)",
                    SheetConflictAction.MERGE_UPDATE_EXISTING to "Gabung (Perbarui Data)",
                    SheetConflictAction.CREATE_NEW to "Buat Kelas Baru",
                    SheetConflictAction.SKIP_SHEET to "Lewati Sheet"
                )
            } else {
                listOf(
                    SheetConflictAction.CREATE_NEW to "Buat Kelas Baru",
                    SheetConflictAction.SKIP_SHEET to "Lewati Sheet"
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                options.forEach { (action, label) ->
                    FilterChip(
                        selected = sheet.conflictAction == action,
                        onClick = { onUpdateConflictAction(action) },
                        label = { Text(label, fontSize = 11.sp) }
                    )
                }
            }
        }
    }
}

@Composable
private fun SheetSummaryAndMappingCard(
    sheet: SheetImportPreview,
    expanded: Boolean,
    onToggleExpanded: () -> Unit,
    onUpdateMapping: (ColumnMapping) -> Unit,
    onSkipAllIssues: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IssueSummaryChip("Baris kosong: ${sheet.emptyRowCount}")
                if (sheet.emptyNameCount > 0) {
                    IssueSummaryChip("Nama kosong: ${sheet.emptyNameCount}")
                }
                if (sheet.duplicateCount > 0) {
                    IssueSummaryChip("Duplikat: ${sheet.duplicateCount}")
                }
            }

            if (sheet.totalIssueCount > 0) {
                Spacer(modifier = Modifier.height(6.dp))
                TextButton(
                    onClick = onSkipAllIssues,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Icon(Icons.Default.FilterListOff, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Lewati Semua Baris Bermasalah / Duplikat", fontSize = 12.sp)
                }
            }

            HorizontalDivider(modifier = Modifier.padding(vertical = 6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable { onToggleExpanded() },
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.Tune, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column {
                        Text("Atur Kolom Manual", fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                        Text(
                            text = if (sheet.columnMapping.hasHeader) {
                                "Header otomatis • Data mulai baris ${sheet.columnMapping.startRowIndex + 1}"
                            } else {
                                "Tanpa header • Data mulai baris ${sheet.columnMapping.startRowIndex + 1}"
                            },
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Icon(
                    imageVector = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Tutup pemetaan kolom" else "Buka pemetaan kolom"
                )
            }

            if (expanded) {
                Spacer(modifier = Modifier.height(8.dp))
                val mapping = sheet.columnMapping

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("File memiliki baris header", fontSize = 12.sp)
                    Switch(
                        checked = mapping.hasHeader,
                        onCheckedChange = { hasHdr ->
                            val newStart = if (hasHdr && mapping.startRowIndex == 0) 1 else if (!hasHdr && mapping.startRowIndex == 1 && sheet.autoDetectedHeaderRow == null) 0 else mapping.startRowIndex
                            onUpdateMapping(mapping.copy(hasHeader = hasHdr, startRowIndex = newStart))
                        }
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Baris awal data siswa:", fontSize = 12.sp)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = {
                                val next = (mapping.startRowIndex - 1).coerceAtLeast(0)
                                onUpdateMapping(mapping.copy(startRowIndex = next))
                            }
                        ) {
                            Icon(Icons.Default.Remove, contentDescription = "Kurangi baris awal")
                        }
                        Text(
                            text = "${mapping.startRowIndex + 1}",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(horizontal = 8.dp)
                        )
                        IconButton(
                            onClick = {
                                val maxIdx = (sheet.rawRows.size - 1).coerceAtLeast(0)
                                val next = (mapping.startRowIndex + 1).coerceAtMost(maxIdx)
                                onUpdateMapping(mapping.copy(startRowIndex = next))
                            }
                        ) {
                            Icon(Icons.Default.Add, contentDescription = "Tambah baris awal")
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                ColumnSelectorRow(
                    label = "Kolom Nama Siswa *",
                    headers = sheet.availableHeaders,
                    selectedIndex = mapping.nameColumn,
                    allowNone = false,
                    onSelect = { onUpdateMapping(mapping.copy(nameColumn = it)) }
                )
                Spacer(modifier = Modifier.height(6.dp))
                ColumnSelectorRow(
                    label = "Kolom NIS / NISN",
                    headers = sheet.availableHeaders,
                    selectedIndex = mapping.nisColumn,
                    allowNone = true,
                    onSelect = { onUpdateMapping(mapping.copy(nisColumn = it)) }
                )
                Spacer(modifier = Modifier.height(6.dp))
                ColumnSelectorRow(
                    label = "Kolom L/P (Gender)",
                    headers = sheet.availableHeaders,
                    selectedIndex = mapping.genderColumn,
                    allowNone = true,
                    onSelect = { onUpdateMapping(mapping.copy(genderColumn = it)) }
                )
            }
        }
    }
}

@Composable
private fun ColumnSelectorRow(
    label: String,
    headers: List<String>,
    selectedIndex: Int?,
    allowNone: Boolean,
    onSelect: (Int?) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (allowNone) {
                FilterChip(
                    selected = selectedIndex == null,
                    onClick = { onSelect(null) },
                    label = { Text("Tidak ada", fontSize = 11.sp) }
                )
            }
            headers.forEachIndexed { idx, title ->
                FilterChip(
                    selected = selectedIndex == idx,
                    onClick = { onSelect(idx) },
                    label = { Text(title, fontSize = 11.sp, maxLines = 1) }
                )
            }
        }
    }
}

@Composable
private fun IssueSummaryChip(text: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun PreviewStudentRowCard(
    row: ParsedStudentRow,
    onToggleSelected: (Boolean) -> Unit,
    onEditClick: () -> Unit
) {
    val containerColor = when {
        row.hasBlockingIssue -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.25f)
        row.isDuplicate -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
        else -> MaterialTheme.colorScheme.surface
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = row.isSelected,
                onCheckedChange = onToggleSelected,
                enabled = row.name.isNotBlank()
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (row.name.isNotBlank()) row.name else "(Nama kosong — baris ${row.excelRowNumber})",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "Baris ${row.excelRowNumber} • NIS: ${row.nis.ifBlank { "otomatis" }} • ${row.gender}",
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (row.issues.isNotEmpty()) {
                    Row(
                        modifier = Modifier.padding(top = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        row.issues.forEach { issue ->
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = if (issue == ImportRowIssueType.EMPTY_NAME) {
                                    MaterialTheme.colorScheme.errorContainer
                                } else {
                                    MaterialTheme.colorScheme.secondaryContainer
                                }
                            ) {
                                Text(
                                    text = issue.label,
                                    fontSize = 10.sp,
                                    color = if (issue == ImportRowIssueType.EMPTY_NAME) {
                                        MaterialTheme.colorScheme.onErrorContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSecondaryContainer
                                    },
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                }
            }
            IconButton(onClick = onEditClick) {
                Icon(
                    Icons.Default.Edit,
                    contentDescription = "Perbaiki baris ${row.excelRowNumber}",
                    tint = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
private fun EditImportedRowDialog(
    row: ParsedStudentRow,
    onDismiss: () -> Unit,
    onSave: (String, String, String) -> Unit
) {
    var nis by remember(row) { mutableStateOf(row.nis) }
    var name by remember(row) { mutableStateOf(row.name) }
    var gender by remember(row) { mutableStateOf(row.gender.ifBlank { "L" }) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Perbaiki Baris ${row.excelRowNumber}", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nama Siswa") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = nis,
                    onValueChange = { nis = it },
                    label = { Text("NIS / NISN (Opsional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = gender == "L",
                        onClick = { gender = "L" },
                        label = { Text("Laki-laki (L)") }
                    )
                    FilterChip(
                        selected = gender == "P",
                        onClick = { gender = "P" },
                        label = { Text("Perempuan (P)") }
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(nis, name, gender) },
                enabled = name.trim().isNotBlank()
            ) {
                Text("Simpan Perbaikan")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal")
            }
        }
    )
}

@Composable
fun ImportSummaryDialog(
    summary: ImportSummaryResult,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(Icons.Default.CheckCircleOutline, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        },
        title = { Text("Ringkasan Hasil Impor", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("Sheet diproses: ${summary.totalSheetsProcessed}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text("Kelas baru dibuat: ${summary.classesCreated}", fontSize = 12.sp)
                        Text("Siswa ditambahkan: ${summary.totalInserted}", fontSize = 12.sp)
                        Text("Siswa diperbarui: ${summary.totalUpdated}", fontSize = 12.sp)
                        Text("Baris dilewati: ${summary.totalSkipped}", fontSize = 12.sp)
                    }
                }
                if (summary.sheetResults.isNotEmpty()) {
                    summary.sheetResults.take(8).forEach { sr ->
                        Text(
                            text = "• ${sr.sheetName} → ${sr.className} (${sr.subject}): +${sr.insertedCount}, ubah ${sr.updatedCount}, lewat ${sr.skippedCount}",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (summary.sheetResults.size > 8) {
                        Text(
                            text = "...dan ${summary.sheetResults.size - 8} sheet lainnya.",
                            fontSize = 11.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                modifier = Modifier.testTag("import_summary_ok_button")
            ) {
                Text("Selesai")
            }
        }
    )
}
