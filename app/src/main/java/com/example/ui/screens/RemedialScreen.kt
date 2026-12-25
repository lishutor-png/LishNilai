package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import com.example.data.model.RemedialItem
import com.example.domain.GradingEngine
import com.example.ui.components.LishBadgeTone
import com.example.ui.components.LishEmptyState
import com.example.ui.components.LishStatusBadge
import com.example.ui.theme.LishThemeTokens
import com.example.ui.viewmodel.LishNilaiViewModel
import com.example.ui.viewmodel.MainTab

@Composable
fun RemedialScreen(
    viewModel: LishNilaiViewModel
) {
    val context = LocalContext.current
    val ext = LishThemeTokens.colors
    val selectedClass by viewModel.selectedClass.collectAsState()
    val assessments by viewModel.classAssessments.collectAsState()
    val selectedAssessment by viewModel.selectedAssessment.collectAsState()
    val remedialList by viewModel.remedialList.collectAsState()
    val unscoredCount by viewModel.unscoredCount.collectAsState()
    val displayScale by viewModel.displayScale.collectAsState()

    var filterAllAssessments by remember { mutableStateOf(true) }

    LaunchedEffect(selectedClass, selectedAssessment, filterAllAssessments) {
        selectedClass?.let { cls ->
            val aId = if (filterAllAssessments) null else selectedAssessment?.id
            viewModel.loadRemedialList(cls.id, aId)
        }
    }

    val currentAssessmentTitle = if (filterAllAssessments) {
        "Semua Materi / Penilaian"
    } else {
        selectedAssessment?.title ?: "Seluruh Penilaian"
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 16.dp)
    ) {
        Spacer(modifier = Modifier.height(12.dp))

        // === SUMMARY & WHATSAPP ACTION CARD ===
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(
                1.dp,
                if (remedialList.isNotEmpty()) ext.alertRed.copy(alpha = 0.25f) else ext.softDivider
            ),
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
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(
                                    if (remedialList.isNotEmpty()) ext.alertRedContainer
                                    else MaterialTheme.colorScheme.primaryContainer
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (remedialList.isNotEmpty()) Icons.Default.WarningAmber else Icons.Default.CheckCircleOutline,
                                contentDescription = null,
                                tint = if (remedialList.isNotEmpty()) ext.alertRed else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Daftar Remedial",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "${selectedClass?.name ?: "Kelas"} • KKM ${selectedClass?.defaultKkm ?: 75}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    LishStatusBadge(
                        text = "${remedialList.size} Data",
                        tone = if (remedialList.isNotEmpty()) LishBadgeTone.ALERT else LishBadgeTone.PRIMARY
                    )
                }

                if (unscoredCount > 0) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "$unscoredCount entri belum dinilai (tidak dihitung sebagai nilai 0).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            selectedClass?.let { cls ->
                                viewModel.copyRemedialWhatsApp(context, cls, currentAssessmentTitle)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("copy_whatsapp_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Salin WA", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }

                    OutlinedButton(
                        onClick = {
                            selectedClass?.let { cls ->
                                viewModel.shareRemedialWhatsApp(context, cls, currentAssessmentTitle)
                            }
                        },
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("share_whatsapp_button"),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("WhatsApp", style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Text(
            text = "Filter Penilaian",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onBackground
        )

        Spacer(modifier = Modifier.height(6.dp))

        LazyRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                FilterChip(
                    selected = filterAllAssessments,
                    onClick = { filterAllAssessments = true },
                    label = { Text("Semua Penilaian", fontWeight = FontWeight.SemiBold) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }

            items(assessments, key = { it.id }) { a ->
                val isSelected = !filterAllAssessments && a.id == selectedAssessment?.id
                FilterChip(
                    selected = isSelected,
                    onClick = {
                        filterAllAssessments = false
                        viewModel.selectAssessment(a.id)
                    },
                    label = { Text(a.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (remedialList.isEmpty()) {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, ext.softDivider)
            ) {
                LishEmptyState(
                    icon = Icons.Default.Verified,
                    title = "Semua Siswa Tuntas",
                    description = "Tidak ada nilai di bawah KKM pada filter penilaian ini."
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                contentPadding = PaddingValues(bottom = 88.dp)
            ) {
                items(remedialList) { item ->
                    RemedialStudentCard(
                        item = item,
                        displayScale = displayScale,
                        onReGradeClick = {
                            viewModel.selectAssessment(item.assessmentId)
                            viewModel.setTab(MainTab.PENILAIAN)
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun RemedialStudentCard(
    item: RemedialItem,
    displayScale: String,
    onReGradeClick: () -> Unit
) {
    val ext = LishThemeTokens.colors
    val convertedScore = GradingEngine.convertScore(item.score, item.resultScale, displayScale)
    val convertedKkm = GradingEngine.convertKkm(item.kkm, item.resultScale, displayScale)
    val diff = (convertedKkm - convertedScore).coerceAtLeast(0.0)

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, ext.alertRed.copy(alpha = 0.25f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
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
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(ext.alertRedContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = item.studentName.take(1).uppercase(),
                            fontWeight = FontWeight.Bold,
                            color = ext.onAlertRedContainer,
                            fontSize = 16.sp
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column {
                        Text(
                            text = item.studentName,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.assessmentTitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val meta = buildString {
                            if (item.topic.isNotBlank()) append(item.topic)
                            if (item.nis.isNotBlank()) {
                                if (isNotEmpty()) append(" • ")
                                append("NIS ${item.nis}")
                            }
                        }
                        if (meta.isNotBlank()) {
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.width(8.dp))

                Column(horizontalAlignment = Alignment.End) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = ext.alertRed
                    ) {
                        Text(
                            text = GradingEngine.formatScore(convertedScore, displayScale),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.ExtraBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    Text(
                        text = "Nilai Akhir",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp)
                    )
                }
            }

            HorizontalDivider(color = ext.softDivider.copy(alpha = 0.7f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LishStatusBadge(
                        text = "KKM ${GradingEngine.formatScore(convertedKkm, displayScale)}",
                        tone = LishBadgeTone.NEUTRAL
                    )
                    LishStatusBadge(
                        text = "Kurang ${GradingEngine.formatScore(diff, displayScale)}",
                        tone = LishBadgeTone.ALERT
                    )
                }

                FilledTonalButton(
                    onClick = onReGradeClick,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.heightIn(min = 48.dp),
                    contentPadding = PaddingValues(horizontal = 12.dp)
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Perbaiki Nilai", style = MaterialTheme.typography.labelMedium, maxLines = 1)
                }
            }
        }
    }
}
