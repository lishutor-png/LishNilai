package com.example.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.components.ClassDialog
import com.example.ui.components.LishLogoBadge
import com.example.ui.screens.*
import com.example.ui.theme.LishThemeTokens
import com.example.ui.viewmodel.LishNilaiViewModel
import com.example.ui.viewmodel.MainTab

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainApp(
    viewModel: LishNilaiViewModel = viewModel()
) {
    val isAuthenticated by viewModel.isAuthenticated.collectAsState()
    val currentTab by viewModel.currentTab.collectAsState()
    val selectedClass by viewModel.selectedClass.collectAsState()
    val remedialList by viewModel.remedialList.collectAsState()
    val uiMessage by viewModel.uiMessage.collectAsState()
    val isDarkMode by viewModel.isDarkMode.collectAsState()
    val systemDark = isSystemInDarkTheme()
    val isCurrentDark = isDarkMode ?: systemDark
    val ext = LishThemeTokens.colors

    val allClasses by viewModel.allClasses.collectAsState()
    var topBarClassDropdownExpanded by remember { mutableStateOf(false) }
    var showTopBarAddClassDialog by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(uiMessage) {
        uiMessage?.let { msg ->
            snackbarHostState.showSnackbar(
                message = msg.text,
                duration = SnackbarDuration.Short
            )
            viewModel.clearUiMessage()
        }
    }

    if (!isAuthenticated) {
        LoginScreen(
            onLoginSuccess = { viewModel.authenticate(true) }
        )
    } else {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            topBar = {
                Surface(
                    color = ext.appBar,
                    shadowElevation = 0.dp
                ) {
                    Column {
                        TopAppBar(
                            title = {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    LishLogoBadge(
                                        size = 38.dp,
                                        cornerRadius = 11.dp,
                                        innerPadding = 2.dp
                                    )
                                    Spacer(modifier = Modifier.width(10.dp))
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.Center
                                    ) {
                                        Text(
                                            text = "LishNilai",
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 17.sp,
                                            color = ext.onAppBar,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            letterSpacing = 0.2.sp
                                        )
                                        Box {
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                border = BorderStroke(1.dp, ext.softDivider),
                                                modifier = Modifier
                                                    .padding(top = 2.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable { topBarClassDropdownExpanded = true }
                                                    .testTag("topbar_class_switcher")
                                            ) {
                                                Row(
                                                    verticalAlignment = Alignment.CenterVertically,
                                                    modifier = Modifier.padding(start = 8.dp, end = 4.dp, top = 2.dp, bottom = 2.dp)
                                                ) {
                                                    Text(
                                                        text = selectedClass?.name ?: "Pilih Kelas",
                                                        fontSize = 11.sp,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        fontWeight = FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis,
                                                        modifier = Modifier.widthIn(max = 140.dp)
                                                    )
                                                    Icon(
                                                        Icons.Default.ArrowDropDown,
                                                        contentDescription = "Ganti Kelas",
                                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }

                                            DropdownMenu(
                                                expanded = topBarClassDropdownExpanded,
                                                onDismissRequest = { topBarClassDropdownExpanded = false }
                                            ) {
                                                Text(
                                                    "Pilih Kelas Aktif",
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                                                )
                                                if (allClasses.isEmpty()) {
                                                    DropdownMenuItem(
                                                        text = {
                                                            Text(
                                                                "Belum ada kelas",
                                                                style = MaterialTheme.typography.bodySmall,
                                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                                            )
                                                        },
                                                        onClick = { topBarClassDropdownExpanded = false }
                                                    )
                                                } else {
                                                    allClasses.forEach { c ->
                                                        val isCurrent = c.id == selectedClass?.id
                                                        DropdownMenuItem(
                                                            text = {
                                                                Row(
                                                                    verticalAlignment = Alignment.CenterVertically,
                                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                                    modifier = Modifier.fillMaxWidth()
                                                                ) {
                                                                    Column(modifier = Modifier.weight(1f)) {
                                                                        Text(
                                                                            c.name,
                                                                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Medium,
                                                                            color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                                                        )
                                                                        Text(
                                                                            c.subject,
                                                                            style = MaterialTheme.typography.bodySmall,
                                                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                                                        )
                                                                    }
                                                                    if (isCurrent) {
                                                                        Spacer(modifier = Modifier.width(8.dp))
                                                                        Icon(
                                                                            Icons.Default.CheckCircle,
                                                                            contentDescription = null,
                                                                            tint = MaterialTheme.colorScheme.primary,
                                                                            modifier = Modifier.size(18.dp)
                                                                        )
                                                                    }
                                                                }
                                                            },
                                                            onClick = {
                                                                viewModel.selectClass(c.id)
                                                                topBarClassDropdownExpanded = false
                                                            }
                                                        )
                                                    }
                                                }
                                                HorizontalDivider(color = ext.softDivider)
                                                DropdownMenuItem(
                                                    text = {
                                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                                            Icon(
                                                                Icons.Default.AddCircleOutline,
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
                                                        topBarClassDropdownExpanded = false
                                                        showTopBarAddClassDialog = true
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            },
                            actions = {
                                IconButton(
                                    onClick = { viewModel.toggleDarkMode(systemDark) },
                                    modifier = Modifier.testTag("theme_toggle_button")
                                ) {
                                    Icon(
                                        imageVector = if (isCurrentDark) Icons.Default.LightMode else Icons.Default.DarkMode,
                                        contentDescription = if (isCurrentDark) "Aktifkan Mode Terang" else "Aktifkan Mode Gelap",
                                        tint = ext.onAppBar
                                    )
                                }
                                IconButton(
                                    onClick = { viewModel.logout() },
                                    modifier = Modifier.testTag("logout_button")
                                ) {
                                    Icon(
                                        Icons.Default.Lock,
                                        contentDescription = "Kunci Aplikasi",
                                        tint = ext.onAppBar
                                    )
                                }
                            },
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = ext.appBar,
                                titleContentColor = ext.onAppBar,
                                actionIconContentColor = ext.onAppBar
                            )
                        )
                        HorizontalDivider(color = ext.softDivider, thickness = 1.dp)
                    }
                }
            },
            bottomBar = {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 6.dp
                ) {
                    Column {
                        HorizontalDivider(color = ext.softDivider, thickness = 1.dp)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                            tonalElevation = 0.dp,
                            windowInsets = WindowInsets.navigationBars
                        ) {
                            val navItemColors = NavigationBarItemDefaults.colors(
                                selectedIconColor = MaterialTheme.colorScheme.primary,
                                selectedTextColor = MaterialTheme.colorScheme.primary,
                                unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer
                            )

                            NavigationBarItem(
                                selected = currentTab == MainTab.DASHBOARD,
                                onClick = { viewModel.setTab(MainTab.DASHBOARD) },
                                icon = {
                                    Icon(
                                        imageVector = if (currentTab == MainTab.DASHBOARD) Icons.Filled.Dashboard else Icons.Outlined.Dashboard,
                                        contentDescription = "Dasbor"
                                    )
                                },
                                label = {
                                    Text(
                                        "Dasbor",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (currentTab == MainTab.DASHBOARD) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = navItemColors,
                                modifier = Modifier.testTag("tab_dashboard")
                            )

                            NavigationBarItem(
                                selected = currentTab == MainTab.PENILAIAN,
                                onClick = { viewModel.setTab(MainTab.PENILAIAN) },
                                icon = {
                                    Icon(
                                        imageVector = if (currentTab == MainTab.PENILAIAN) Icons.Filled.EditNote else Icons.Outlined.EditNote,
                                        contentDescription = "Penilaian"
                                    )
                                },
                                label = {
                                    Text(
                                        "Penilaian",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (currentTab == MainTab.PENILAIAN) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = navItemColors,
                                modifier = Modifier.testTag("tab_penilaian")
                            )

                            NavigationBarItem(
                                selected = currentTab == MainTab.REKAP,
                                onClick = { viewModel.setTab(MainTab.REKAP) },
                                icon = {
                                    Icon(
                                        imageVector = if (currentTab == MainTab.REKAP) Icons.Filled.TableChart else Icons.Outlined.TableChart,
                                        contentDescription = "Rekap"
                                    )
                                },
                                label = {
                                    Text(
                                        "Rekap",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (currentTab == MainTab.REKAP) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = navItemColors,
                                modifier = Modifier.testTag("tab_rekap")
                            )

                            NavigationBarItem(
                                selected = currentTab == MainTab.REMEDIAL,
                                onClick = { viewModel.setTab(MainTab.REMEDIAL) },
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (remedialList.isNotEmpty()) {
                                                Badge(
                                                    containerColor = ext.alertRed,
                                                    contentColor = Color.White
                                                ) {
                                                    Text(
                                                        text = if (remedialList.size > 99) "99+" else "${remedialList.size}",
                                                        fontSize = 10.sp
                                                    )
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (currentTab == MainTab.REMEDIAL) Icons.Filled.Warning else Icons.Outlined.WarningAmber,
                                            contentDescription = "Remedial"
                                        )
                                    }
                                },
                                label = {
                                    Text(
                                        "Remedial",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (currentTab == MainTab.REMEDIAL) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = if (remedialList.isNotEmpty()) ext.alertRed else MaterialTheme.colorScheme.primary,
                                    selectedTextColor = if (remedialList.isNotEmpty()) ext.alertRed else MaterialTheme.colorScheme.primary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = if (remedialList.isNotEmpty()) ext.alertRedContainer else MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag("tab_remedial")
                            )

                            NavigationBarItem(
                                selected = currentTab == MainTab.KELOLA,
                                onClick = { viewModel.setTab(MainTab.KELOLA) },
                                icon = {
                                    Icon(
                                        imageVector = if (currentTab == MainTab.KELOLA) Icons.Filled.Settings else Icons.Outlined.Settings,
                                        contentDescription = "Kelola"
                                    )
                                },
                                label = {
                                    Text(
                                        "Kelola",
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (currentTab == MainTab.KELOLA) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = navItemColors,
                                modifier = Modifier.testTag("tab_kelola")
                            )
                        }
                    }
                }
            }
        ) { paddingValues ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) {
                Crossfade(targetState = currentTab, label = "tab_transition") { tab ->
                    when (tab) {
                        MainTab.DASHBOARD -> DashboardScreen(viewModel)
                        MainTab.PENILAIAN -> GradingScreen(viewModel)
                        MainTab.REKAP -> RecapScreen(viewModel)
                        MainTab.REMEDIAL -> RemedialScreen(viewModel)
                        MainTab.KELOLA -> ManagementScreen(viewModel)
                    }
                }
            }
        }

        if (showTopBarAddClassDialog) {
            ClassDialog(
                onDismiss = { showTopBarAddClassDialog = false },
                onConfirm = { name, subject, year, semester, kkm ->
                    viewModel.addClass(name, subject, year, semester, kkm)
                    showTopBarAddClassDialog = false
                }
            )
        }
    }
}
