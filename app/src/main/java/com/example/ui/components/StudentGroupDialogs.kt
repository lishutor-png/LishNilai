package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.SchoolClass
import com.example.data.model.Student
import com.example.data.model.StudentGroup
import com.example.domain.StudentAndGroupHelper

/**
 * Reusable confirmation dialog showing exact database impact before deleting
 * a class, student, or group. Uses neutral Material 3 colors (no red/green buttons).
 */
@Composable
fun ConfirmDeleteImpactDialog(
    title: String,
    description: String,
    impactLines: List<String>,
    warningNote: String? = null,
    confirmLabel: String = "Ya, Hapus",
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Default.WarningAmber,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary
            )
        },
        title = {
            Text(
                text = title,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = description,
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "Dampak penghapusan:",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        impactLines.forEach { line ->
                            Text(
                                text = "• $line",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                if (!warningNote.isNullOrBlank()) {
                    Text(
                        text = warningNote,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        },
        confirmButton = {
            FilledTonalButton(
                onClick = onConfirm,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                ),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_delete_impact_button")
            ) {
                Text(confirmLabel, fontWeight = FontWeight.Bold)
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

/**
 * Dialog for moving one or more selected students to another class safely
 * without duplicating students or altering historical scores.
 */
@Composable
fun MoveStudentsDialog(
    selectedStudentsCount: Int,
    sourceClassId: Long,
    allClasses: List<SchoolClass>,
    studentCountsByClass: Map<Long, Int>,
    onLoadImpact: suspend (targetClassId: Long) -> StudentAndGroupHelper.MoveStudentsImpact?,
    onDismiss: () -> Unit,
    onConfirm: (targetClass: SchoolClass, skipDuplicates: Boolean) -> Unit
) {
    val destinationClasses = remember(allClasses, sourceClassId) {
        allClasses.filter { it.id != sourceClassId }
    }
    var selectedTargetId by remember(destinationClasses) {
        mutableStateOf(destinationClasses.firstOrNull()?.id)
    }
    var skipDuplicates by remember { mutableStateOf(true) }
    var impact by remember { mutableStateOf<StudentAndGroupHelper.MoveStudentsImpact?>(null) }
    var isLoadingImpact by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTargetId) {
        val targetId = selectedTargetId ?: return@LaunchedEffect
        isLoadingImpact = true
        impact = onLoadImpact(targetId)
        isLoadingImpact = false
    }

    val selectedTarget = destinationClasses.firstOrNull { it.id == selectedTargetId }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Default.DriveFileMove,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Pindahkan $selectedStudentsCount Siswa", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (destinationClasses.isEmpty()) {
                    Text(
                        "Belum ada kelas tujuan lain. Buat kelas baru terlebih dahulu pada tab Kelas.",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    Text(
                        "Pilih kelas tujuan:",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        destinationClasses.forEach { target ->
                            val isSelected = target.id == selectedTargetId
                            val count = studentCountsByClass[target.id] ?: 0
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .clickable { selectedTargetId = target.id },
                                shape = RoundedCornerShape(10.dp),
                                color = if (isSelected) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                },
                                border = BorderStroke(
                                    width = if (isSelected) 1.5.dp else 0.5.dp,
                                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f)
                                )
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = target.name,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 13.sp,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "${target.subject} • $count siswa",
                                            fontSize = 11.sp,
                                            color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    RadioButton(
                                        selected = isSelected,
                                        onClick = { selectedTargetId = target.id }
                                    )
                                }
                            }
                        }
                    }

                    if (isLoadingImpact) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else {
                        impact?.let { info ->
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
                                        "Ringkasan perpindahan:",
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text("• Dari ${info.sourceClassName} ke ${info.targetClass.name}", fontSize = 12.sp)
                                    Text("• Keanggotaan kelompok kelas lama dilepas: ${info.groupMembershipCountInSource}", fontSize = 12.sp)
                                    Text("• Nilai historis tetap tersimpan aman: ${info.historicalScoreCount}", fontSize = 12.sp)
                                    if (info.duplicateInTargetCount > 0) {
                                        Text(
                                            "• Terdeteksi ${info.duplicateInTargetCount} nama/NIS yang sudah ada di kelas tujuan.",
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
                                        )
                                    }
                                }
                            }

                            if (info.duplicateInTargetCount > 0) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable { skipDuplicates = !skipDuplicates },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = skipDuplicates,
                                        onCheckedChange = { skipDuplicates = it }
                                    )
                                    Text(
                                        "Lewati siswa duplikat di kelas tujuan (disarankan)",
                                        fontSize = 12.sp
                                    )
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
                    if (selectedTarget != null) {
                        onConfirm(selectedTarget, skipDuplicates)
                    }
                },
                enabled = selectedTarget != null && !isLoadingImpact,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_move_students_button")
            ) {
                Text("Pindahkan", fontWeight = FontWeight.Bold)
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

/**
 * Dialog for automatic balanced group creation by target group count or target members per group.
 */
@Composable
fun AutoGroupGeneratorDialog(
    allStudents: List<Student>,
    unassignedStudents: List<Student>,
    existingGroupCount: Int,
    onDismiss: () -> Unit,
    onConfirm: (
        pool: List<Student>,
        mode: StudentAndGroupHelper.GroupDivisionMode,
        targetValue: Int,
        shuffle: Boolean,
        namePrefix: String,
        startNumber: Int
    ) -> Unit
) {
    var mode by remember { mutableStateOf(StudentAndGroupHelper.GroupDivisionMode.BY_GROUP_COUNT) }
    var targetValueText by remember { mutableStateOf("4") }
    var shuffle by remember { mutableStateOf(true) }
    var onlyUnassigned by remember { mutableStateOf(unassignedStudents.isNotEmpty() && existingGroupCount > 0) }
    var namePrefix by remember { mutableStateOf("Kelompok") }

    val pool = remember(onlyUnassigned, allStudents, unassignedStudents) {
        if (onlyUnassigned) unassignedStudents else allStudents
    }
    val parsedTarget = (targetValueText.toIntOrNull() ?: 0).coerceAtLeast(0)
    val previewPlans = remember(pool, mode, parsedTarget, shuffle, namePrefix, existingGroupCount) {
        if (parsedTarget <= 0 || pool.isEmpty()) emptyList()
        else StudentAndGroupHelper.generateBalancedGroups(
            students = pool,
            mode = mode,
            targetValue = parsedTarget,
            shuffle = false,
            namePrefix = namePrefix,
            startNumber = existingGroupCount + 1
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Default.AutoAwesome,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Buat Kelompok Otomatis", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Metode pembagian:", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = mode == StudentAndGroupHelper.GroupDivisionMode.BY_GROUP_COUNT,
                        onClick = { mode = StudentAndGroupHelper.GroupDivisionMode.BY_GROUP_COUNT },
                        label = { Text("Jumlah Kelompok", fontSize = 11.sp) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    )
                    FilterChip(
                        selected = mode == StudentAndGroupHelper.GroupDivisionMode.BY_MEMBERS_PER_GROUP,
                        onClick = { mode = StudentAndGroupHelper.GroupDivisionMode.BY_MEMBERS_PER_GROUP },
                        label = { Text("Anggota / Kelompok", fontSize = 11.sp) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedIconButton(
                        onClick = {
                            val next = (parsedTarget - 1).coerceAtLeast(1)
                            targetValueText = next.toString()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Remove, contentDescription = "Kurangi")
                    }
                    OutlinedTextField(
                        value = targetValueText,
                        onValueChange = { value ->
                            if (value.all { it.isDigit() } && value.length <= 3) targetValueText = value
                        },
                        label = {
                            Text(
                                if (mode == StudentAndGroupHelper.GroupDivisionMode.BY_GROUP_COUNT) {
                                    "Jumlah Kelompok"
                                } else {
                                    "Anggota per Kelompok"
                                }
                            )
                        },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("auto_group_value_input")
                    )
                    OutlinedIconButton(
                        onClick = {
                            val next = (parsedTarget + 1).coerceAtMost(pool.size.coerceAtLeast(1))
                            targetValueText = next.toString()
                        },
                        modifier = Modifier.size(48.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Tambah")
                    }
                }

                OutlinedTextField(
                    value = namePrefix,
                    onValueChange = { namePrefix = it },
                    label = { Text("Awalan Nama Kelompok") },
                    placeholder = { Text("Contoh: Kelompok / Tim") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clickable { shuffle = !shuffle },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = shuffle, onCheckedChange = { shuffle = it })
                    Text("Acak anggota secara otomatis", fontSize = 12.sp)
                }

                if (existingGroupCount > 0) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { onlyUnassigned = !onlyUnassigned },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Checkbox(checked = onlyUnassigned, onCheckedChange = { onlyUnassigned = it })
                        Text(
                            "Hanya bagi siswa yang belum masuk kelompok (${unassignedStudents.size})",
                            fontSize = 12.sp
                        )
                    }
                }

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
                            text = "Pratinjau Pembagian (${pool.size} siswa)",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (previewPlans.isEmpty()) {
                            Text(
                                text = if (pool.isEmpty()) "Tidak ada siswa tersedia untuk dibagi." else "Masukkan angka minimal 1.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            val sizeSummary = previewPlans.joinToString(", ") { "${it.groupName}: ${it.members.size}" }
                            Text(
                                text = "Terbentuk ${previewPlans.size} kelompok seimbang.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = sizeSummary,
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(pool, mode, parsedTarget, shuffle, namePrefix, existingGroupCount + 1)
                },
                enabled = previewPlans.isNotEmpty(),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("confirm_auto_group_button")
            ) {
                Text("Buat ${previewPlans.size} Kelompok", fontWeight = FontWeight.Bold)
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

/**
 * Dialog for manually moving a single student from one group to another within the same class.
 */
@Composable
fun MoveMemberGroupDialog(
    student: Student,
    fromGroup: StudentGroup,
    allGroupsInClass: List<StudentGroup>,
    memberCountsByGroupId: Map<Long, Int>,
    onDismiss: () -> Unit,
    onSelectTargetGroup: (StudentGroup) -> Unit
) {
    val targetGroups = remember(allGroupsInClass, fromGroup.id) {
        allGroupsInClass.filter { it.id != fromGroup.id }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                Icons.Default.SwapHoriz,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text("Pindahkan Anggota", fontWeight = FontWeight.Bold)
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Pindahkan ${student.name} dari ${fromGroup.name} ke kelompok:",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (targetGroups.isEmpty()) {
                    Text(
                        "Belum ada kelompok tujuan lain di kelas ini.",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    targetGroups.forEach { target ->
                        val count = memberCountsByGroupId[target.id] ?: 0
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable { onSelectTargetGroup(target) },
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(target.name, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text("$count anggota", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                                Icon(Icons.Default.ChevronRight, contentDescription = null)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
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

/**
 * Enhanced batch student text entry (comma, semicolon, or newline separated) with live
 * duplicate detection and inline fix/skip controls before saving to Room.
 */
@Composable
fun EnhancedBatchStudentDialog(
    existingStudents: List<Student>,
    onDismiss: () -> Unit,
    onConfirm: (List<StudentAndGroupHelper.BatchStudentCandidate>) -> Unit
) {
    var rawText by remember { mutableStateOf("") }
    var isReviewStep by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<StudentAndGroupHelper.BatchStudentCandidate>>(emptyList()) }

    val quickParsedCount = remember(rawText, existingStudents) {
        StudentAndGroupHelper.parseBatchStudentText(rawText, existingStudents).size
    }
    val selectedCount = remember(candidates) {
        candidates.count { it.isSelected && it.name.trim().isNotBlank() && !it.hasDuplicate }
    }
    val duplicateCount = remember(candidates) {
        candidates.count { it.hasDuplicate }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.PlaylistAdd,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    if (isReviewStep) "Periksa Daftar Siswa" else "Tambah Banyak Siswa",
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            if (!isReviewStep) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        "Ketik atau tempel daftar nama siswa (satu nama per baris atau dipisahkan koma/titik koma):",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = rawText,
                        onValueChange = { rawText = it },
                        placeholder = {
                            Text("Andi\nBudi Santoso\nCitra Dewi, Dimas")
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp)
                            .testTag("batch_student_input"),
                        maxLines = 8
                    )
                    if (quickParsedCount > 0) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "Terdeteksi $quickParsedCount baris nama. Klik Lanjutkan untuk memeriksa duplikat sebelum disimpan.",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 460.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(
                                text = "Siap simpan: $selectedCount • Duplikat: $duplicateCount",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Ubah nama yang duplikat untuk memperbaikinya, atau hapus centang untuk melewati.",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (duplicateCount > 0) {
                        TextButton(
                            onClick = {
                                candidates = candidates.map { item ->
                                    if (item.hasDuplicate) item.copy(isSelected = false) else item
                                }
                            },
                            modifier = Modifier.heightIn(min = 48.dp)
                        ) {
                            Text("Lewati Semua Duplikat", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .heightIn(max = 300.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        items(candidates, key = { it.id }) { candidate ->
                            Surface(
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                color = if (candidate.hasDuplicate) {
                                    MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceVariant
                                }
                            ) {
                                Column(
                                    modifier = Modifier.padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Checkbox(
                                            checked = candidate.isSelected,
                                            onCheckedChange = { checked ->
                                                candidates = candidates.map { item ->
                                                    if (item.id == candidate.id) item.copy(isSelected = checked) else item
                                                }
                                            }
                                        )
                                        OutlinedTextField(
                                            value = candidate.name,
                                            onValueChange = { newName ->
                                                val updated = candidates.map { item ->
                                                    if (item.id == candidate.id) {
                                                        item.copy(name = newName, isSelected = newName.isNotBlank())
                                                    } else item
                                                }
                                                candidates = StudentAndGroupHelper.revalidateBatchCandidates(
                                                    updated,
                                                    existingStudents
                                                )
                                            },
                                            label = { Text("Nama Siswa") },
                                            singleLine = true,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                    if (candidate.hasDuplicate) {
                                        val reason = when {
                                            candidate.isDuplicateInClass && candidate.isDuplicateInBatch ->
                                                "Duplikat di kelas & dalam daftar input"
                                            candidate.isDuplicateInClass ->
                                                "Nama sudah ada di kelas ini"
                                            else ->
                                                "Nama ganda di daftar input"
                                        }
                                        Text(
                                            text = reason,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(start = 12.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            if (!isReviewStep) {
                Button(
                    onClick = {
                        candidates = StudentAndGroupHelper.parseBatchStudentText(rawText, existingStudents)
                        isReviewStep = true
                    },
                    enabled = quickParsedCount > 0,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("batch_review_button")
                ) {
                    Text("Periksa ($quickParsedCount)", fontWeight = FontWeight.Bold)
                }
            } else {
                Button(
                    onClick = {
                        val safe = StudentAndGroupHelper.revalidateBatchCandidates(candidates, existingStudents)
                        onConfirm(safe)
                    },
                    enabled = selectedCount > 0,
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("batch_save_button")
                ) {
                    Text("Simpan ($selectedCount)", fontWeight = FontWeight.Bold)
                }
            }
        },
        dismissButton = {
            if (isReviewStep) {
                TextButton(
                    onClick = { isReviewStep = false },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Kembali")
                }
            } else {
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Batal")
                }
            }
        }
    )
}
