package com.museai.container.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import android.widget.Toast
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SettingsBrightness
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.museai.container.AccountStatsLogic
import com.museai.container.EmailLogic
import java.util.Locale

@Composable
fun AccountSwitcherScreen(
    accounts: List<MuseAccount>,
    activeAccountId: String? = null,
    selectedHomeTab: HomeTab,
    selectedFilter: AccountFilter,
    telemetry: HomeTelemetry,
    dailyActivity: List<DailyActivityPoint>,
    warmAccountIds: Set<String>,
    cookieAccountIds: Set<String>,
    onHomeTabSelected: (HomeTab) -> Unit,
    onFilterSelected: (AccountFilter) -> Unit,
    onRefreshTelemetry: () -> Unit,
    onOpenAccount: (MuseAccount) -> Unit,
    onAddAccountClick: () -> Unit,
    onRenameAccount: (MuseAccount, String) -> Unit,
    onResetSession: (MuseAccount) -> Unit,
    onDeleteAccount: (MuseAccount) -> Unit,
    onCloseWarmTab: (MuseAccount) -> Unit,
    onCloseAllWarmTabs: () -> Unit,
    onSetManualEmail: (MuseAccount, String) -> Unit = { _, _ -> },
    onToggleMute: (MuseAccount) -> Unit = {},
    onTogglePin: (MuseAccount) -> Unit = {},
    onAccentSelected: (MuseAccount, String) -> Unit = { _, _ -> },
    updateStatusText: String = "",
    isCheckingUpdate: Boolean = false,
    isUpdateCheckConfigured: Boolean = false,
    onCheckUpdate: () -> Unit = {},
    onBackupClick: () -> Unit = {},
    onRestoreClick: () -> Unit = {},
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeSelected: (ThemeMode) -> Unit = {},
    modifier: Modifier = Modifier
) {
    var renamingAccount by remember { mutableStateOf<MuseAccount?>(null) }
    var resettingAccount by remember { mutableStateOf<MuseAccount?>(null) }
    var deletingAccount by remember { mutableStateOf<MuseAccount?>(null) }
    var editingEmailAccount by remember { mutableStateOf<MuseAccount?>(null) }
    var coloringAccount by remember { mutableStateOf<MuseAccount?>(null) }

    MonitorCanvasBackground(modifier = modifier) {
        Box(modifier = Modifier.fillMaxSize()) {
            Crossfade(
                targetState = selectedHomeTab,
                animationSpec = tween(durationMillis = 150),
                label = "home_tab_crossfade"
            ) { tab ->
                when (tab) {
                    HomeTab.ACCOUNTS -> AccountsPage(
                        accounts = accounts,
                        selectedFilter = selectedFilter,
                        telemetry = telemetry,
                        warmAccountIds = warmAccountIds,
                        cookieAccountIds = cookieAccountIds,
                        onFilterSelected = onFilterSelected,
                        onRefreshTelemetry = onRefreshTelemetry,
                        onOpenAccount = onOpenAccount,
                        onAddAccountClick = onAddAccountClick,
                        onRename = { renamingAccount = it },
                        onReset = { resettingAccount = it },
                        onDelete = { deletingAccount = it },
                        onEditEmail = { editingEmailAccount = it },
                        onToggleMute = onToggleMute,
                        onTogglePin = onTogglePin,
                        onPickColor = { coloringAccount = it },
                        updateStatusText = updateStatusText,
                        isCheckingUpdate = isCheckingUpdate,
                        isUpdateCheckConfigured = isUpdateCheckConfigured,
                        onCheckUpdate = onCheckUpdate,
                        onBackupClick = onBackupClick,
                        onRestoreClick = onRestoreClick,
                        themeMode = themeMode,
                        onThemeModeSelected = onThemeModeSelected
                    )

                    HomeTab.MONITOR -> MonitorPage(
                        accounts = accounts,
                        activeAccountId = activeAccountId,
                        warmAccountIds = warmAccountIds,
                        telemetry = telemetry,
                        dailyActivity = dailyActivity,
                        onRefreshTelemetry = onRefreshTelemetry,
                        themeMode = themeMode,
                        onThemeModeSelected = onThemeModeSelected
                    )

                    HomeTab.SESSIONS -> SessionsPage(
                        accounts = accounts,
                        telemetry = telemetry,
                        warmAccountIds = warmAccountIds,
                        cookieAccountIds = cookieAccountIds,
                        onRefreshTelemetry = onRefreshTelemetry,
                        onOpenAccount = onOpenAccount,
                        onCloseWarmTab = onCloseWarmTab,
                        onCloseAllWarmTabs = onCloseAllWarmTabs,
                        onResetSession = { resettingAccount = it },
                        themeMode = themeMode,
                        onThemeModeSelected = onThemeModeSelected
                    )
                }
            }

            // Floating Mobile Bottom Nav Dock + Quick Add FAB (on Akun tab)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MobileFloatingNavDock(
                        selectedTab = selectedHomeTab,
                        accountsCount = accounts.size,
                        warmCount = warmAccountIds.size,
                        museOnline = telemetry.museOnline,
                        onTabSelected = onHomeTabSelected,
                        modifier = Modifier.weight(1f)
                    )

                    if (selectedHomeTab == HomeTab.ACCOUNTS) {
                        Surface(
                            onClick = onAddAccountClick,
                            shape = RoundedCornerShape(14.dp),
                            color = MuseColors.Yellow,
                            border = BorderStroke(2.dp, MuseColors.Ink),
                            modifier = Modifier.hardShadow(cornerRadius = 14.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .height(54.dp)
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Add,
                                    contentDescription = "Tambah Akun",
                                    tint = MuseColors.OnAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                                Text(
                                    text = "Tambah",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    color = MuseColors.OnAccent,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    renamingAccount?.let { target ->
        RenameAccountDialog(
            account = target,
            onDismiss = { renamingAccount = null },
            onConfirm = { newLabel ->
                onRenameAccount(target, newLabel)
                renamingAccount = null
            }
        )
    }

    resettingAccount?.let { target ->
        ConfirmActionDialog(
            title = "Reset Sesi Akun?",
            message = "Cookie dan penyimpanan lokal untuk \"${target.label}\" akan dibersihkan. Anda perlu login ulang ke muse.ai pada profil ini.",
            confirmLabel = "Reset Sesi",
            isDestructive = true,
            onDismiss = { resettingAccount = null },
            onConfirm = {
                onResetSession(target)
                resettingAccount = null
            }
        )
    }

    editingEmailAccount?.let { target ->
        EditEmailDialog(
            account = target,
            onDismiss = { editingEmailAccount = null },
            onConfirm = { email ->
                onSetManualEmail(target, email)
                editingEmailAccount = null
            }
        )
    }

    coloringAccount?.let { target ->
        AccentColorDialog(
            account = target,
            onDismiss = { coloringAccount = null },
            onSelect = { accentId ->
                onAccentSelected(target, accentId)
                coloringAccount = null
            }
        )
    }

    deletingAccount?.let { target ->
        ConfirmActionDialog(
            title = "Hapus Profil Akun?",
            message = "Profil \"${target.label}\" beserta seluruh data sesinya akan dihapus permanen dari perangkat ini.",
            confirmLabel = "Hapus",
            isDestructive = true,
            onDismiss = { deletingAccount = null },
            onConfirm = {
                onDeleteAccount(target)
                deletingAccount = null
            }
        )
    }
}

@Composable
private fun AccountsPage(
    accounts: List<MuseAccount>,
    selectedFilter: AccountFilter,
    telemetry: HomeTelemetry,
    warmAccountIds: Set<String>,
    cookieAccountIds: Set<String>,
    onFilterSelected: (AccountFilter) -> Unit,
    onRefreshTelemetry: () -> Unit,
    onOpenAccount: (MuseAccount) -> Unit,
    onAddAccountClick: () -> Unit,
    onRename: (MuseAccount) -> Unit,
    onReset: (MuseAccount) -> Unit,
    onDelete: (MuseAccount) -> Unit,
    onEditEmail: (MuseAccount) -> Unit = {},
    onToggleMute: (MuseAccount) -> Unit = {},
    onTogglePin: (MuseAccount) -> Unit = {},
    onPickColor: (MuseAccount) -> Unit = {},
    updateStatusText: String = "",
    isCheckingUpdate: Boolean = false,
    isUpdateCheckConfigured: Boolean = false,
    onCheckUpdate: () -> Unit = {},
    onBackupClick: () -> Unit = {},
    onRestoreClick: () -> Unit = {},
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeSelected: (ThemeMode) -> Unit = {}
) {
    val activeCount = remember(accounts) { accounts.count { it.status == AccountStatus.ACTIVE } }
    val newCount = remember(accounts) { accounts.count { it.status == AccountStatus.NEW } }
    val maxOpens = remember(accounts) { accounts.maxOfOrNull { it.openCount }?.coerceAtLeast(1) ?: 1 }

    var searchQuery by remember { mutableStateOf("") }
    val filteredAccounts = remember(accounts, selectedFilter, searchQuery) {
        val query = searchQuery.trim().lowercase(Locale.ROOT)
        accounts.filter { account ->
            val matchesFilter = when (selectedFilter) {
                AccountFilter.ALL -> true
                AccountFilter.ACTIVE -> account.status == AccountStatus.ACTIVE
                AccountFilter.NEW -> account.status == AccountStatus.NEW
            }
            val matchesSearch = query.isEmpty() ||
                account.label.lowercase(Locale.ROOT).contains(query) ||
                account.detectedName?.lowercase(Locale.ROOT)?.contains(query) == true ||
                account.email.lowercase(Locale.ROOT).contains(query)
            matchesFilter && matchesSearch
        }.sortedByDescending { it.pinned }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = 12.dp,
            bottom = 112.dp
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "accounts_header", contentType = "header") {
            MonitorHeaderBlock(
                eyebrow = "MUSE MULTI • CONSOLE",
                title = "Muse Multi",
                subtitle = "Multi-Profile Container • muse.ai",
                telemetry = telemetry,
                onRefresh = onRefreshTelemetry,
                themeMode = themeMode,
                onThemeModeSelected = onThemeModeSelected
            )
        }

        item(key = "update_section", contentType = "update_section") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MuseColors.SurfaceWhite,
                border = BorderStroke(2.dp, MuseColors.Ink),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Muse Multi v2.4.0",
                            style = MaterialTheme.typography.labelLarge,
                            color = MuseColors.Ink,
                            maxLines = 1
                        )
                        Text(
                            text = updateStatusText,
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MuseColors.TextMuted
                        )
                    }
                    // Tombol manual hanya aktif bila URL rilis
                    // terkonfigurasi; selain itu status di atas yang tampil.
                    TextButton(
                        onClick = onCheckUpdate,
                        enabled = isUpdateCheckConfigured && !isCheckingUpdate
                    ) {
                        Text(
                            text = if (isCheckingUpdate) "Memeriksa…" else "Periksa update",
                            color = if (isUpdateCheckConfigured) {
                                MuseColors.Teal
                            } else {
                                MuseColors.TextMuted
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        item(key = "backup_section", contentType = "backup_section") {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MuseColors.SurfaceWhite,
                border = BorderStroke(2.dp, MuseColors.Ink),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "Backup & Restore Akun",
                        style = MaterialTheme.typography.labelLarge,
                        color = MuseColors.Ink,
                        maxLines = 1
                    )
                    Text(
                        text = "Simpan daftar akun & pengaturan ke file JSON. " +
                            "Sesi login tidak ikut, jadi akun hasil restore perlu login ulang.",
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                        color = MuseColors.TextMuted
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Surface(
                            onClick = onBackupClick,
                            shape = RoundedCornerShape(14.dp),
                            color = MuseColors.Blue,
                            border = BorderStroke(2.dp, MuseColors.Ink),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Backup,
                                    contentDescription = "Backup akun",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Backup",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = Color.White
                                )
                            }
                        }
                        Surface(
                            onClick = onRestoreClick,
                            shape = RoundedCornerShape(14.dp),
                            color = MuseColors.SurfaceWhite,
                            border = BorderStroke(2.dp, MuseColors.Ink),
                            modifier = Modifier.weight(1f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Restore,
                                    contentDescription = "Restore akun",
                                    tint = MuseColors.Ink,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Restore",
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.SemiBold
                                    ),
                                    color = MuseColors.Ink
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "filter_section", contentType = "filter_section") {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Node Profil Akun",
                        style = MaterialTheme.typography.titleMedium,
                        color = MuseColors.Ink
                    )
                    Surface(
                        shape = CircleShape,
                        color = MuseColors.SurfaceWhite,
                        border = BorderStroke(2.dp, MuseColors.Ink)
                    ) {
                        Text(
                            text = "${filteredAccounts.size}/${accounts.size} profil",
                            style = MaterialTheme.typography.labelMedium,
                            color = MuseColors.TealInk,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    modifier = Modifier.fillMaxWidth().hardShadow(cornerRadius = 20.dp),
                    singleLine = true,
                    placeholder = { Text("Cari nama, nama terdeteksi, atau email…") },
                    leadingIcon = {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(MuseColors.Yellow)
                                .border(2.dp, MuseColors.Ink, RoundedCornerShape(12.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Cari akun",
                                tint = MuseColors.OnAccent,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    },
                    trailingIcon = if (searchQuery.isNotEmpty()) {
                        {
                            IconButton(onClick = { searchQuery = "" }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Hapus pencarian",
                                    tint = MuseColors.TextMuted
                                )
                            }
                        }
                    } else {
                        null
                    },
                    shape = RoundedCornerShape(20.dp),
                    colors = museOutlinedTextFieldColors()
                )

                DarkPillFilterDock(
                    selectedFilter = selectedFilter,
                    allCount = accounts.size,
                    activeCount = activeCount,
                    newCount = newCount,
                    onFilterSelected = onFilterSelected
                )
            }
        }

        if (filteredAccounts.isEmpty()) {
            item(key = "empty_state", contentType = "empty_state") {
                EmptyAccountsCard(
                    isFiltered = selectedFilter != AccountFilter.ALL,
                    searchQuery = searchQuery.trim(),
                    onClearSearch = { searchQuery = "" },
                    onAddClick = onAddAccountClick
                )
            }
        } else {
            items(
                items = filteredAccounts,
                key = { it.id },
                contentType = { "account_card" }
            ) { account ->
                AccountProfileCard(
                    account = account,
                    isWarmInRam = account.id in warmAccountIds,
                    hasSavedCookie = account.id in cookieAccountIds,
                    maxOpens = maxOpens,
                    onOpen = { onOpenAccount(account) },
                    onRename = { onRename(account) },
                    onReset = { onReset(account) },
                    onDelete = { onDelete(account) },
                    onEditEmail = { onEditEmail(account) },
                    onToggleMute = { onToggleMute(account) },
                    onTogglePin = { onTogglePin(account) },
                    onPickColor = { onPickColor(account) }
                )
            }
        }
    }
}

@Composable
private fun MobileFloatingNavDock(
    selectedTab: HomeTab,
    accountsCount: Int,
    warmCount: Int,
    museOnline: Boolean?,
    onTabSelected: (HomeTab) -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.hardShadow(cornerRadius = 28.dp),
        shape = RoundedCornerShape(28.dp),
        color = MuseColors.SurfaceWhite,
        border = BorderStroke(2.dp, MuseColors.Ink)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            HomeTab.entries.forEach { tab ->
                val selected = tab == selectedTab
                val (icon, badgeText) = when (tab) {
                    HomeTab.ACCOUNTS -> Icons.Rounded.Group to "$accountsCount"
                    HomeTab.MONITOR -> Icons.Rounded.QueryStats to when (museOnline) {
                        true -> "OK"
                        false -> "!"
                        null -> null
                    }
                    HomeTab.SESSIONS -> Icons.Rounded.Memory to if (warmCount > 0) "$warmCount" else null
                }

                MobileNavDockItem(
                    label = tab.label,
                    icon = icon,
                    badge = badgeText,
                    selected = selected,
                    onClick = { onTabSelected(tab) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun MobileNavDockItem(
    label: String,
    icon: ImageVector,
    badge: String?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val contentColor = if (selected) MuseColors.OnAccent else MuseColors.TextMuted
    Box(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(if (selected) MuseColors.Yellow else Color.Transparent)
            .then(
                if (selected) Modifier.border(2.dp, MuseColors.Ink, RoundedCornerShape(24.dp))
                else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 4.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Box(contentAlignment = Alignment.TopEnd) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp)
                )
                if (badge != null) {
                    Box(
                        modifier = Modifier
                            .offset(x = 10.dp, y = (-4).dp)
                            .clip(CircleShape)
                            .background(MuseColors.Orange)
                            .border(1.5.dp, MuseColors.Ink, CircleShape)
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = badge,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontSize = 8.sp,
                                lineHeight = 9.sp,
                                fontWeight = FontWeight.SemiBold
                            ),
                            color = Color.White,
                            maxLines = 1
                        )
                    }
                }
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontSize = 10.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Bold
                ),
                color = contentColor,
                maxLines = 1
            )
        }
    }
}

@Composable
internal fun MonitorHeaderBlock(
    eyebrow: String,
    title: String,
    subtitle: String,
    telemetry: HomeTelemetry,
    onRefresh: () -> Unit,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeSelected: (ThemeMode) -> Unit = {}
) {
    // Header sapaan besar bold, status titik warna + teks,
    // tombol ikon lingkaran putih outline + hard shadow.
    val (statusDot, statusText) = when {
        telemetry.isProbing -> MuseColors.Yellow to "Menguji koneksi"
        telemetry.museOnline == true -> MuseColors.Teal to "Online"
        telemetry.museOnline == false -> MuseColors.DangerRed to "Offline"
        else -> MuseColors.TextMuted to "Siap"
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = eyebrow,
                style = MaterialTheme.typography.labelMedium.copy(
                    letterSpacing = 1.4.sp,
                    fontWeight = FontWeight.SemiBold
                ),
                color = MuseColors.TextSecondary
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(statusDot)
                )
                Text(
                    text = if (telemetry.isProbing) {
                        "SYNC"
                    } else {
                        "LIVE ${telemetry.lastUpdatedText}"
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MuseColors.TextSecondary,
                    maxLines = 1
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.displaySmall,
                    color = MuseColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MuseColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "· $statusText",
                        style = MaterialTheme.typography.bodySmall,
                        color = statusDot,
                        maxLines = 1
                    )
                }
            }

            ThemeModeButton(
                themeMode = themeMode,
                onThemeModeSelected = onThemeModeSelected
            )

            Surface(
                onClick = onRefresh,
                shape = CircleShape,
                color = MuseColors.SurfaceWhite,
                border = BorderStroke(2.dp, MuseColors.Ink),
                modifier = Modifier.hardShadow(cornerRadius = 24.dp)
            ) {
                Box(
                    modifier = Modifier.size(48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Segarkan telemetri",
                        tint = MuseColors.Ink,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }

    }
}

@Composable
private fun ThemeModeButton(
    themeMode: ThemeMode,
    onThemeModeSelected: (ThemeMode) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    val icon = when (themeMode) {
        ThemeMode.SYSTEM -> Icons.Rounded.SettingsBrightness
        ThemeMode.LIGHT -> Icons.Rounded.LightMode
        ThemeMode.DARK -> Icons.Rounded.DarkMode
    }
    Box {
        Surface(
            onClick = { expanded = true },
            shape = CircleShape,
            color = MuseColors.SurfaceWhite,
            border = BorderStroke(2.dp, MuseColors.Ink),
            modifier = Modifier.hardShadow(cornerRadius = 24.dp)
        ) {
            Box(
                modifier = Modifier.size(48.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = "Tema: ${themeMode.label}",
                    tint = MuseColors.Ink,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
            containerColor = MuseColors.SurfaceWhite
        ) {
            ThemeMode.entries.forEach { mode ->
                DropdownMenuItem(
                    text = {
                        Text(
                            text = mode.label,
                            color = MuseColors.Ink
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = when (mode) {
                                ThemeMode.SYSTEM ->
                                    Icons.Rounded.SettingsBrightness
                                ThemeMode.LIGHT -> Icons.Rounded.LightMode
                                ThemeMode.DARK -> Icons.Rounded.DarkMode
                            },
                            contentDescription = null,
                            tint = MuseColors.Ink
                        )
                    },
                    trailingIcon = if (mode == themeMode) {
                        {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = "Dipilih",
                                tint = MuseColors.TealDeep
                            )
                        }
                    } else {
                        null
                    },
                    onClick = {
                        expanded = false
                        onThemeModeSelected(mode)
                    }
                )
            }
        }
    }
}

@Composable
private fun DarkPillFilterDock(
    selectedFilter: AccountFilter,
    allCount: Int,
    activeCount: Int,
    newCount: Int,
    onFilterSelected: (AccountFilter) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MuseColors.SurfaceWhite,
        border = BorderStroke(2.dp, MuseColors.Ink),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(5.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            AccountFilter.entries.forEach { filter ->
                val selected = filter == selectedFilter
                val count = when (filter) {
                    AccountFilter.ALL -> allCount
                    AccountFilter.ACTIVE -> activeCount
                    AccountFilter.NEW -> newCount
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) MuseColors.Yellow else Color.Transparent)
                        .then(if (selected) Modifier.border(2.dp, MuseColors.Ink, RoundedCornerShape(12.dp)) else Modifier)
                        .clickable { onFilterSelected(filter) },
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Text(
                            text = filter.label,
                            style = MaterialTheme.typography.labelLarge.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.SemiBold
                            ),
                            color = if (selected) MuseColors.OnAccent else MuseColors.TextSecondary,
                            maxLines = 1
                        )
                        Surface(
                            shape = CircleShape,
                            color = if (selected) MuseColors.OnAccent else MuseColors.SurfaceSand
                        ) {
                            Text(
                                text = "$count",
                                style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                                color = if (selected) Color.White else MuseColors.TextSecondary,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountProfileCard(
    account: MuseAccount,
    isWarmInRam: Boolean,
    hasSavedCookie: Boolean,
    maxOpens: Int,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onReset: () -> Unit,
    onDelete: () -> Unit,
    onEditEmail: () -> Unit = {},
    onToggleMute: () -> Unit = {},
    onTogglePin: () -> Unit = {},
    onPickColor: () -> Unit = {}
) {
    val clipboardManager = LocalClipboardManager.current
    val context = LocalContext.current
    var menuExpanded by remember { mutableStateOf(false) }
    val usageRatio = (account.openCount.toFloat() / maxOpens.coerceAtLeast(1)).coerceIn(0.06f, 1f)

    MuseCard(
        onClick = onOpen,
        shape = RoundedCornerShape(20.dp),
        containerColor = MuseColors.SurfaceWhite,
        borderColor = MuseColors.Ink,
        borderWidth = 2.dp,
        shadowElevation = 0.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(modifier = Modifier.fillMaxWidth()) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 6.dp, top = 14.dp, bottom = 10.dp),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(contentAlignment = Alignment.TopEnd) {
                    Box(
                        modifier = Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(account.accentColor)
                            .border(2.dp, MuseColors.Ink, RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = account.initials,
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = MuseColors.OnAccent
                        )
                    }
                    if (isWarmInRam) {
                        Box(
                            modifier = Modifier
                                .size(13.dp)
                                .clip(CircleShape)
                                .background(MuseColors.SurfaceWhite)
                                .padding(2.dp)
                                .clip(CircleShape)
                                .background(MuseColors.Teal)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = account.label,
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontSize = 17.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = (-0.2).sp
                        ),
                        color = MuseColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    account.detectedName?.takeIf { it.isNotBlank() }?.let { detected ->
                        Text(
                            text = "Terdeteksi: $detected",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MuseColors.TealInk,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Email akun: ketuk untuk menyalin. Kosong tampil
                    // "belum terbaca" (bukan tebakan).
                    val validEmail = EmailLogic.validOrEmpty(account.email)
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = validEmail.isNotEmpty()) {
                                clipboardManager.setText(AnnotatedString(validEmail))
                                Toast.makeText(
                                    context,
                                    "Email disalin",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                            .padding(vertical = 2.dp, horizontal = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Email,
                            contentDescription = null,
                            tint = MuseColors.TextMuted,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = "Email: ${EmailLogic.displayEmail(account.email)}" +
                                if (account.emailSource == EmailLogic.SOURCE_MANUAL &&
                                    validEmail.isNotEmpty()
                                ) {
                                    " (manual)"
                                } else {
                                    ""
                                },
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MuseColors.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (validEmail.isNotEmpty()) {
                            Icon(
                                imageVector = Icons.Rounded.ContentCopy,
                                contentDescription = "Salin email ${account.label}",
                                tint = MuseColors.TextMuted,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        StatusBadge(status = account.status)

                        if (account.pinned) {
                            CompactTagPill(
                                text = "Ter-pin",
                                bg = MuseColors.YellowBg,
                                fg = MuseColors.YellowInk
                            )
                        }

                        if (account.muted) {
                            CompactTagPill(
                                text = "Dibisukan",
                                bg = MuseColors.SurfaceSand,
                                fg = MuseColors.TextSecondary
                            )
                        }

                        // Badge visual tetap tampil walau mute;
                        // mute hanya menekan notifikasi/launcher.
                        if (AccountStatsLogic.shouldShowUnreadBadge(
                                account.unreadCount
                            )
                        ) {
                            CompactTagPill(
                                text = "${account.unreadCount} pesan baru",
                                bg = MuseColors.PinkBg,
                                fg = MuseColors.PinkDeep
                            )
                        }

                        if (!account.muted && (account.pendingApprovalsCount ?: 0) > 0) {
                            CompactTagPill(
                                text = "${account.pendingApprovalsCount} approval",
                                bg = MuseColors.YellowBg,
                                fg = MuseColors.YellowInk
                            )
                        }

                        VmStatePill(
                            vmState = account.vmState,
                            sessionExpired = account.sessionExpired
                        )

                        if (hasSavedCookie) {
                            CompactTagPill(
                                text = "Cookie Tersimpan",
                                bg = MuseColors.LavenderBg,
                                fg = MuseColors.LavenderDeep
                            )
                        }

                        if (isWarmInRam) {
                            CompactTagPill(
                                text = "RAM Aktif",
                                bg = MuseColors.TealSoft,
                                fg = MuseColors.TealInk
                            )
                        }
                    }
                }

                IconButton(onClick = onTogglePin) {
                    Icon(
                        imageVector = Icons.Rounded.PushPin,
                        contentDescription = if (account.pinned) {
                            "Lepas pin ${account.label}"
                        } else {
                            "Pin ${account.label} ke atas"
                        },
                        tint = if (account.pinned) {
                            MuseColors.Orange
                        } else {
                            MuseColors.TextMuted
                        },
                        modifier = Modifier
                            .size(20.dp)
                            .graphicsLayer {
                                rotationZ = if (account.pinned) 0f else 45f
                            }
                    )
                }

                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = "Opsi akun ${account.label}",
                            tint = MuseColors.TextSecondary
                        )
                    }

                    DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                        containerColor = MuseColors.SurfaceWhite
                    ) {
                        DropdownMenuItem(
                            text = { Text("Ubah Nama", color = MuseColors.Ink) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Edit,
                                    contentDescription = null,
                                    tint = MuseColors.TextSecondary
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onRename()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Edit Email", color = MuseColors.Ink) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Email,
                                    contentDescription = null,
                                    tint = MuseColors.TextSecondary
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onEditEmail()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Warna Akun", color = MuseColors.Ink) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Palette,
                                    contentDescription = null,
                                    tint = account.accentColor
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onPickColor()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (account.muted) {
                                        "Aktifkan Notifikasi"
                                    } else {
                                        "Bisukan Notifikasi"
                                    },
                                    color = MuseColors.Ink
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (account.muted) {
                                        Icons.Rounded.VolumeUp
                                    } else {
                                        Icons.Rounded.VolumeOff
                                    },
                                    contentDescription = null,
                                    tint = MuseColors.TextSecondary
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onToggleMute()
                            }
                        )
                        DropdownMenuItem(
                            text = {
                                Text(
                                    if (account.pinned) "Lepas Pin" else "Pin ke Atas",
                                    color = MuseColors.Ink
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.PushPin,
                                    contentDescription = null,
                                    tint = if (account.pinned) {
                                        MuseColors.Teal
                                    } else {
                                        MuseColors.TextSecondary
                                    }
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onTogglePin()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Reset Sesi", color = MuseColors.OrangeInk) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Refresh,
                                    contentDescription = null,
                                    tint = MuseColors.OrangeInk
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onReset()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("Hapus Akun", color = MuseColors.DangerRed) },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = null,
                                    tint = MuseColors.DangerRed
                                )
                            },
                            onClick = {
                                menuExpanded = false
                                onDelete()
                            }
                        )
                    }
                }
            }

            account.usageQuota?.let { quota ->
                AccountUsageQuotaSection(
                    quota = quota,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp)
                        .padding(bottom = 8.dp)
                )
            }

            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MuseColors.CanvasBg,
                border = BorderStroke(2.dp, MuseColors.Ink),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp)
                    .padding(bottom = 12.dp)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = "${account.openCount}x dibuka",
                                style = MaterialTheme.typography.labelMedium,
                                color = MuseColors.Ink,
                                maxLines = 1
                            )
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Schedule,
                                    contentDescription = null,
                                    tint = MuseColors.TextMuted,
                                    modifier = Modifier.size(13.dp)
                                )
                                Text(
                                    text = formatCompactDuration(account.totalSessionSeconds),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MuseColors.TextSecondary,
                                    maxLines = 1
                                )
                            }
                        }

                        Text(
                            text = "Balasan hari ini: ${account.repliesToday}",
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MuseColors.TextSecondary,
                            maxLines = 1
                        )

                        Text(
                            text = if (account.usageQuota == null) {
                                "muse.ai • ${account.lastOpenedText} • Buka akun utk auto-sync"
                            } else {
                                "muse.ai • ${account.lastOpenedText}"
                            },
                            style = MaterialTheme.typography.bodySmall.copy(fontSize = 11.sp),
                            color = MuseColors.TextMuted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Surface(
                        onClick = onOpen,
                        shape = RoundedCornerShape(14.dp),
                        color = MuseColors.Blue,
                        border = BorderStroke(2.dp, MuseColors.Ink)
                    ) {
                        Row(
                            modifier = Modifier
                                .height(36.dp)
                                .padding(horizontal = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = "Buka",
                                style = MaterialTheme.typography.labelLarge,
                                color = Color.White,
                                maxLines = 1
                            )
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = "Buka ${account.label}",
                                tint = Color.White,
                                modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .background(MuseColors.SurfaceSand)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(if (account.openCount > 0) usageRatio else 0f)
                        .fillMaxHeight()
                        .background(account.accentColor)
                )
            }
        }
        }
    }
}

@Composable
private fun AccountUsageQuotaSection(
    quota: MuseUsageQuota,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = MuseColors.TealBg.copy(alpha = 0.55f),
        border = BorderStroke(2.dp, MuseColors.Ink)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = "Kuota Token",
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MuseColors.TealInk
                    )
                    if (quota.planName.isNotEmpty()) {
                        CompactTagPill(
                            text = quota.planName,
                            bg = MuseColors.YellowSoft,
                            fg = MuseColors.YellowInk
                        )
                    }
                }
                if (quota.syncedAtText.isNotEmpty()) {
                    Text(
                        text = "Sync ${quota.syncedAtText}",
                        style = MaterialTheme.typography.labelMedium.copy(fontSize = 10.sp),
                        color = MuseColors.TextMuted,
                        maxLines = 1
                    )
                }
            }

            quota.weeklyUsedPercent?.let { weeklyPct ->
                val barColor = when {
                    weeklyPct >= 90 -> MuseColors.DangerRed
                    weeklyPct >= 70 -> MuseColors.Yellow
                    else -> MuseColors.Teal
                }
                val rightLabel = buildString {
                    append("$weeklyPct% used")
                    if (quota.weeklyResetText.isNotEmpty()) {
                        append(" • Reset ${quota.weeklyResetText}")
                    }
                }
                QuotaBarRow(
                    title = "Weekly",
                    valueText = rightLabel,
                    percent = weeklyPct,
                    barColor = barColor
                )
            }

            if (quota.additionalUsedPercent != null || quota.additionalLeftText.isNotEmpty()) {
                val extraPct = quota.additionalUsedPercent ?: 0
                val rightLabel = buildString {
                    if (quota.additionalUsedPercent != null) {
                        append("${quota.additionalUsedPercent}% used")
                    }
                    if (quota.additionalLeftText.isNotEmpty()) {
                        if (isNotEmpty()) append(" • ")
                        append(quota.additionalLeftText)
                    }
                }
                val title = if (quota.additionalPermanent) "Additional • Permanen" else "Additional"
                QuotaBarRow(
                    title = title,
                    valueText = rightLabel,
                    percent = extraPct,
                    barColor = MuseColors.LavenderDeep
                )
            }
        }
    }
}

@Composable
private fun QuotaBarRow(
    title: String,
    valueText: String,
    percent: Int,
    barColor: Color
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = MuseColors.Ink,
                maxLines = 1
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium.copy(fontSize = 11.sp),
                color = MuseColors.TextSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(12.dp)
                .clip(CircleShape)
                .background(MuseColors.SurfaceWhite)
                .border(1.5.dp, MuseColors.Ink, CircleShape)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((percent.coerceIn(0, 100) / 100f).coerceAtLeast(if (percent > 0) 0.03f else 0f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(barColor)
            )
        }
    }
}

@Composable
private fun StatusBadge(status: AccountStatus) {
    val (bg, fg, dot) = when (status) {
        AccountStatus.ACTIVE -> Triple(MuseColors.TealBg, MuseColors.TealInk, MuseColors.Teal)
        AccountStatus.NEW -> Triple(MuseColors.YellowBg, MuseColors.YellowInk, MuseColors.Yellow)
    }
    Surface(
        shape = CircleShape,
        color = bg,
        border = BorderStroke(1.5.dp, MuseColors.Ink)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dot)
            )
            Text(
                text = status.label,
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun VmStatePill(
    vmState: String?,
    sessionExpired: Boolean
) {
    if (sessionExpired) {
        Surface(shape = CircleShape, color = MuseColors.PinkBg, border = BorderStroke(1.5.dp, MuseColors.Ink)) {
            Row(
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(MuseColors.DangerRed)
                )
                Text(
                    text = "Sesi Kedaluwarsa",
                    style = MaterialTheme.typography.labelMedium,
                    color = MuseColors.DangerInk,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        return
    }

    val state = vmState?.trim()?.lowercase().orEmpty()
    if (state.isEmpty() || state == "unknown") {
        CompactTagPill(
            text = "VM belum terbaca",
            bg = MuseColors.SurfaceSand,
            fg = MuseColors.TextSecondary
        )
        return
    }

    val (bg, fg, dot) = when (state) {
        "live", "running", "active" -> Triple(MuseColors.TealBg, MuseColors.TealInk, MuseColors.Teal)
        "sleeping", "sleep", "idle", "paused" -> Triple(MuseColors.SurfaceSand, MuseColors.Ink, MuseColors.TextMuted)
        "error", "failed", "dead" -> Triple(MuseColors.DangerRed.copy(alpha = 0.14f), MuseColors.DangerInk, MuseColors.DangerRed)
        else -> Triple(MuseColors.YellowBg, MuseColors.YellowInk, MuseColors.Yellow)
    }

    Surface(shape = CircleShape, color = bg, border = BorderStroke(1.5.dp, MuseColors.Ink)) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dot)
            )
            Text(
                text = "VM $state",
                style = MaterialTheme.typography.labelMedium,
                color = fg,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
private fun CompactTagPill(
    text: String,
    bg: Color,
    fg: Color
) {
    Surface(
        shape = CircleShape,
        color = bg,
        border = BorderStroke(1.5.dp, MuseColors.Ink)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelMedium,
            color = fg,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
        )
    }
}

@Composable
private fun EmptyAccountsCard(
    isFiltered: Boolean,
    searchQuery: String = "",
    onClearSearch: () -> Unit = {},
    onAddClick: () -> Unit
) {
    MuseCard(
        modifier = Modifier.fillMaxWidth(),
        containerColor = MuseColors.SurfaceWhite,
        borderColor = MuseColors.Ink,
        shadowElevation = 0.dp
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = when {
                    searchQuery.isNotEmpty() -> "Tidak ada akun yang cocok"
                    isFiltered -> "Tidak ada profil pada filter ini"
                    else -> "Belum ada akun Muse AI"
                },
                style = MaterialTheme.typography.titleMedium,
                color = MuseColors.Ink,
                textAlign = TextAlign.Center
            )
            Text(
                text = if (searchQuery.isNotEmpty()) {
                    "Tidak ada akun yang cocok dengan \"$searchQuery\". Coba kata kunci lain atau hapus pencarian."
                } else if (isFiltered) {
                    "Coba pilih filter Semua atau tambahkan profil baru."
                } else {
                    "Tambahkan profil pertama untuk mulai login ke muse.ai dengan sesi terisolasi."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MuseColors.TextSecondary,
                textAlign = TextAlign.Center
            )
            if (searchQuery.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                TextButton(onClick = onClearSearch) {
                    Text(
                        text = "Hapus pencarian",
                        color = MuseColors.Teal,
                        fontWeight = FontWeight.Bold
                    )
                }
            } else if (!isFiltered) {
                Spacer(modifier = Modifier.height(6.dp))
                TextButton(onClick = onAddClick) {
                    Text(
                        text = "+ Tambah Profil Pertama",
                        color = MuseColors.Teal,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun EditEmailDialog(
    account: MuseAccount,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(account.id) { mutableStateOf(account.email) }
    val trimmed = text.trim()
    val isValid = trimmed.isEmpty() || EmailLogic.isValidEmail(trimmed)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MuseColors.SurfaceWhite,
        title = {
            Text(
                text = "Email Akun",
                style = MaterialTheme.typography.titleMedium,
                color = MuseColors.Ink
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 254) text = it },
                    singleLine = true,
                    label = { Text("Email (manual)") },
                    isError = !isValid,
                    supportingText = {
                        Text(
                            when {
                                !isValid -> "Format email tidak valid"
                                trimmed.isEmpty() ->
                                    "Kosongkan untuk menghapus email manual dan " +
                                        "mengaktifkan deteksi otomatis lagi."
                                else ->
                                    "Email manual tidak akan ditimpa deteksi otomatis."
                            }
                        )
                    },
                    colors = museOutlinedTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmed) },
                enabled = isValid
            ) {
                Text("Simpan", color = MuseColors.Teal, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = MuseColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun AccentColorDialog(
    account: MuseAccount,
    onDismiss: () -> Unit,
    onSelect: (String) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MuseColors.SurfaceWhite,
        title = {
            Text(
                text = "Warna Akun",
                style = MaterialTheme.typography.titleMedium,
                color = MuseColors.Ink
            )
        },
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AccentPreset.entries.forEach { preset ->
                    val isSelected = preset.id == account.accentId
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(preset.color)
                            .border(
                                width = 2.dp,
                                color = MuseColors.Ink,
                                shape = RoundedCornerShape(14.dp)
                            )
                            .clickable { onSelect(preset.id) },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Rounded.Check,
                                contentDescription = preset.label,
                                tint = MuseColors.OnAccent,
                                modifier = Modifier.size(18.dp)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(16.dp)
                                    .clip(CircleShape)
                                    .background(preset.color)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = MuseColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun RenameAccountDialog(
    account: MuseAccount,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var text by remember(account.id) { mutableStateOf(account.label) }
    val trimmed = text.trim()

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MuseColors.SurfaceWhite,
        title = {
            Text(
                text = "Ubah Nama Profil",
                style = MaterialTheme.typography.titleMedium,
                color = MuseColors.Ink
            )
        },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 32) text = it },
                singleLine = true,
                label = { Text("Label Akun") },
                colors = museOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(trimmed) },
                enabled = trimmed.isNotEmpty()
            ) {
                Text("Simpan", color = MuseColors.Teal, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = MuseColors.TextSecondary)
            }
        }
    )
}

@Composable
private fun ConfirmActionDialog(
    title: String,
    message: String,
    confirmLabel: String,
    isDestructive: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MuseColors.SurfaceWhite,
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MuseColors.Ink
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MuseColors.TextSecondary
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    text = confirmLabel,
                    color = if (isDestructive) MuseColors.DangerRed else MuseColors.Teal,
                    fontWeight = FontWeight.Bold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Batal", color = MuseColors.TextSecondary)
            }
        }
    )
}

internal fun formatCompactDuration(totalSeconds: Long): String {
    if (totalSeconds <= 0L) return "0m"
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return when {
        hours > 0L -> "${hours}j ${minutes}m"
        minutes > 0L -> "${minutes}m"
        else -> "${seconds}d"
    }
}

internal fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 KB"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(Locale.US, "%.2f GB", gb)
        mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
        else -> String.format(Locale.US, "%.0f KB", kb)
    }
}
