package com.museai.container.ui

import com.museai.container.AccountStatsLogic

import android.content.Context
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.QueryStats
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Workspace akun mode tab (v2.4.0): bar atas persisten berisi tab akun
 * yang bisa digeser horizontal, tombol tambah akun, refresh, dan home,
 * plus quick-bar Chats/Search/Settings terintegrasi ringkas di baris
 * kedua. WebView berada di bawah bar sehingga konten muse.ai tidak
 * tertutup. Floating switcher lama tidak lagi ditampilkan agar tidak
 * dobel dengan tab bar. Pindah tab memakai mekanisme buka akun yang
 * sama, jadi isolasi profil dan batas WebView warm tetap berlaku.
 */
@Composable
fun WebViewWorkspaceScreen(
    activeAccount: MuseAccount,
    allAccounts: List<MuseAccount>,
    renderEpoch: Int,
    webViewFactory: (Context, MuseAccount, (Int) -> Unit) -> WebView,
    onBackToAccounts: () -> Unit,
    onSwitchAccount: (MuseAccount) -> Unit,
    onAddAccount: () -> Unit,
    onSyncUsage: (WebView) -> Unit,
    isQuotaSyncing: Boolean = false,
    onWebAction: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var loadProgress by remember(activeAccount.id) { mutableIntStateOf(0) }
    var showAccountPicker by remember { mutableStateOf(false) }
    var currentWebView by remember(activeAccount.id) { mutableStateOf<WebView?>(null) }
    val latestOnBackToAccounts by rememberUpdatedState(onBackToAccounts)
    val latestOnSwitchAccount by rememberUpdatedState(onSwitchAccount)
    val latestOnAddAccount by rememberUpdatedState(onAddAccount)
    val latestOnSyncUsage by rememberUpdatedState(onSyncUsage)
    val latestOnWebAction by rememberUpdatedState(onWebAction)

    BackHandler {
        val webView = currentWebView
        if (webView != null && webView.canGoBack()) {
            webView.goBack()
        } else {
            latestOnBackToAccounts()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MuseColors.CanvasBg)
            .statusBarsPadding()
    ) {
        AccountTabBar(
            activeAccount = activeAccount,
            allAccounts = allAccounts,
            onHome = { latestOnBackToAccounts() },
            onSwitchAccount = { latestOnSwitchAccount(it) },
            onAddAccount = { latestOnAddAccount() },
            onRefresh = { currentWebView?.reload() },
            onOpenAccountPicker = { showAccountPicker = true },
            onSyncUsage = { currentWebView?.let { latestOnSyncUsage(it) } },
            isQuotaSyncing = isQuotaSyncing,
            onWebAction = { testId -> latestOnWebAction(testId) }
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(MuseColors.ObsidianBg)
        ) {
            key(activeAccount.id, renderEpoch) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        webViewFactory(ctx, activeAccount) { newProgress ->
                            loadProgress = newProgress
                        }.apply {
                            if (url.isNullOrBlank() || url == "about:blank") {
                                loadUrl(activeAccount.targetUrl)
                            }
                            currentWebView = this
                        }
                    },
                    update = { webView ->
                        currentWebView = webView
                        webView.resumeTimers()
                        webView.onResume()
                    },
                    onRelease = { webView ->
                        // Jangan onPause di sini. Release terjadi
                        // setiap pindah tab/dashboard; mempause
                        // WebView warm lama menghentikan observer
                        // balasan dan badge akun itu tidak naik.
                        // Pause hanya saat activity background
                        // (MainActivity.onPause -> pauseAllWebViews).
                        (webView.parent as? ViewGroup)?.removeView(webView)
                    }
                )
            }

            if (isQuotaSyncing) {
                // Sync kuota manual workspace (vc27): panel
                // Pengaturan -> Umum berjalan di WebView yang
                // tetap terpasang/terlihat oleh Chromium di
                // balik overlay native ini (jangan detach/pause,
                // timer/hidrasi/klik programatis harus tetap
                // jalan), tetapi tidak terlihat user dan
                // sentuhan ke WebView diblokir selama sync.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            MuseColors.CanvasBg.copy(alpha = 0.94f)
                        )
                        .clickable(
                            interactionSource = remember {
                                MutableInteractionSource()
                            },
                            indication = null
                        ) { },
                    contentAlignment = Alignment.Center
                ) {
                    Surface(
                        shape = RoundedCornerShape(20.dp),
                        color = if (MuseColors.glass) {
                            MuseColors.CanvasBg.copy(alpha = 0.82f)
                        } else {
                            MuseColors.CanvasBg
                        },
                        border = BorderStroke(1.5.dp, MuseColors.Ink),
                        modifier = Modifier.padding(24.dp)
                    ) {
                        Column(
                            modifier = Modifier.padding(
                                horizontal = 28.dp, vertical = 24.dp
                            ),
                            horizontalAlignment =
                                Alignment.CenterHorizontally
                        ) {
                            CircularProgressIndicator(
                                color = MuseColors.TealDeep,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(Modifier.height(14.dp))
                            Text(
                                text = "Sync kuota ...",
                                style = MaterialTheme.typography
                                    .titleMedium,
                                color = MuseColors.Ink
                            )
                        }
                    }
                }
            }

            if (showAccountPicker) {
                AccountPickerSheet(
                    activeAccount = activeAccount,
                    allAccounts = allAccounts,
                    onDismiss = { showAccountPicker = false },
                    onPick = { picked ->
                        showAccountPicker = false
                        if (picked.id != activeAccount.id) {
                            latestOnSwitchAccount(picked)
                        }
                    }
                )
            }

            if (loadProgress in 1..99) {
                LinearProgressIndicator(
                    progress = { loadProgress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.dp)
                        .align(Alignment.TopCenter),
                    color = MuseColors.MintPrimary,
                    trackColor = MuseColors.ObsidianBg
                )
            }
        }
    }
}

@Composable
private fun AccountTabBar(
    activeAccount: MuseAccount,
    allAccounts: List<MuseAccount>,
    onHome: () -> Unit,
    onSwitchAccount: (MuseAccount) -> Unit,
    onAddAccount: () -> Unit,
    onRefresh: () -> Unit,
    onOpenAccountPicker: () -> Unit,
    onSyncUsage: () -> Unit,
    isQuotaSyncing: Boolean = false,
    onWebAction: (String) -> Unit
) {
    val listState = rememberLazyListState()
    val activeIndex = allAccounts.indexOfFirst { it.id == activeAccount.id }

    // Tab aktif selalu terlihat, termasuk setelah pindah akun dari
    // dashboard/notifikasi atau menambah akun baru.
    LaunchedEffect(activeAccount.id, allAccounts.size) {
        if (activeIndex >= 0) {
            listState.animateScrollToItem(activeIndex)
        }
    }

    Surface(
        color = if (MuseColors.glass) {
            Color.Transparent
        } else {
            MuseColors.CanvasBg
        },
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (MuseColors.glass) {
                    Modifier.background(
                        Brush.horizontalGradient(
                            listOf(
                                MuseColors.Sky.copy(alpha = 0.75f),
                                MuseColors.CanvasBg.copy(alpha = 0.65f),
                                MuseColors.YellowSoft.copy(alpha = 0.70f)
                            )
                        )
                    )
                } else {
                    Modifier
                }
            )
    ) {
        Column {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 4.dp, end = 4.dp, top = 6.dp, bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onHome,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Home,
                        contentDescription = "Kembali ke dashboard akun",
                        tint = MuseColors.Ink
                    )
                }

                LazyRow(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    items(allAccounts, key = { it.id }) { account ->
                        AccountTabChip(
                            account = account,
                            isActive = account.id == activeAccount.id,
                            onClick = {
                                if (account.id != activeAccount.id) {
                                    onSwitchAccount(account)
                                }
                            }
                        )
                    }
                    item(key = "add-account") {
                        AddAccountTabChip(onClick = onAddAccount)
                    }
                }

                IconButton(
                    onClick = onOpenAccountPicker,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Cari dan pilih akun",
                        tint = MuseColors.Ink
                    )
                }

                IconButton(
                    onClick = onRefresh,
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Muat ulang halaman akun aktif",
                        tint = MuseColors.Ink
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 8.dp, end = 8.dp, top = 2.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WebShortcutChip(
                    label = "Chats",
                    icon = Icons.Rounded.ChatBubbleOutline,
                    onClick = { onWebAction("hatch-chat-switcher-trigger") },
                    modifier = Modifier.weight(1f)
                )
                WebShortcutChip(
                    label = "Search",
                    icon = Icons.Rounded.Search,
                    onClick = { onWebAction("hatch-nav-search") },
                    modifier = Modifier.weight(1f)
                )
                WebShortcutChip(
                    label = "Settings",
                    icon = Icons.Rounded.MoreHoriz,
                    onClick = { onWebAction("hatch-dock-more") },
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onSyncUsage,
                    enabled = !isQuotaSyncing,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QueryStats,
                        contentDescription = "Sinkronkan kuota Muse",
                        tint = if (isQuotaSyncing) {
                            MuseColors.TextMuted
                        } else {
                            MuseColors.TealDeep
                        }
                    )
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .background(MuseColors.Ink)
            )
        }
    }
}

@Composable
private fun AccountTabChip(
    account: MuseAccount,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val displayName = account.detectedName?.takeIf { it.isNotBlank() } ?: account.label
    // Mute hanya menekan notifikasi/launcher; badge visual
    // tab tetap tampil agar chat baru terlihat.
    val showBadge = AccountStatsLogic.shouldShowUnreadBadge(account.unreadCount)
    val description = buildString {
        append("Tab akun ")
        append(displayName)
        if (isActive) append(", aktif")
        if (showBadge) append(", ${account.unreadCount} balasan baru")
    }

    val chipScale by animateFloatAsState(
        targetValue = if (MuseColors.glass && isActive) 1.05f else 1f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 380f),
        label = "glass_tab_chip_scale"
    )
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = when {
            isActive && MuseColors.glass ->
                MuseColors.Yellow.copy(alpha = 0.88f)
            isActive -> MuseColors.Yellow
            else -> MuseColors.SurfaceWhite
        },
        border = BorderStroke(
            if (MuseColors.glass) 1.5.dp else 2.dp, MuseColors.Ink
        ),
        shadowElevation = 0.dp,
        modifier = Modifier
            .graphicsLayer {
                scaleX = chipScale
                scaleY = chipScale
            }
            .glassSheen(cornerRadius = 14.dp)
            .semantics { contentDescription = description }
    ) {
        Row(
            modifier = Modifier
                .height(38.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(account.accentColor)
            )
            Text(
                text = displayName,
                style = MaterialTheme.typography.labelLarge,
                color = if (isActive) MuseColors.OnAccent else MuseColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = 120.dp)
            )
            if (showBadge) {
                Surface(
                    shape = CircleShape,
                    color = MuseColors.Orange,
                    border = BorderStroke(1.dp, MuseColors.Ink)
                ) {
                    Text(
                        text = if (account.unreadCount > 99) "99+" else "${account.unreadCount}",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AddAccountTabChip(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        color = MuseColors.Sky,
        border = BorderStroke(2.dp, MuseColors.Ink),
        shadowElevation = 0.dp,
        modifier = Modifier.semantics { contentDescription = "Tambah akun" }
    ) {
        Row(
            modifier = Modifier
                .height(38.dp)
                .padding(horizontal = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Add,
                contentDescription = null,
                tint = MuseColors.Ink,
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = "Tambah",
                style = MaterialTheme.typography.labelLarge,
                color = MuseColors.Ink,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun WebShortcutChip(
    label: String,
    icon: ImageVector,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MuseColors.SurfaceWhite,
        border = BorderStroke(
            if (MuseColors.glass) 1.5.dp else 2.dp, MuseColors.Ink
        ),
        shadowElevation = 0.dp,
        modifier = modifier.glassSheen(cornerRadius = 12.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = MuseColors.Ink,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MuseColors.Ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Pemilih akun skala besar: pencarian label/nama terdeteksi/email/kategori,
 * urutan manual dashboard (pinned dulu lalu sortOrder). LazyColumn agar ringan
 * untuk 100 akun; chip tab tetap untuk akun yang sering dipakai.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountPickerSheet(
    activeAccount: MuseAccount,
    allAccounts: List<MuseAccount>,
    onDismiss: () -> Unit,
    onPick: (MuseAccount) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val filtered = remember(allAccounts, query) {
        AccountStatsLogic.filterAccountsForPicker(allAccounts, query)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MuseColors.SheetSurface,
        contentColor = MuseColors.Ink,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Pilih Akun",
                style = MaterialTheme.typography.headlineSmall,
                color = MuseColors.Ink
            )
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                label = { Text("Cari nama, label, atau email") },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MuseColors.Ink
                    )
                },
                shape = RoundedCornerShape(20.dp),
                colors = museOutlinedTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            if (filtered.isEmpty()) {
                Text(
                    text = "Tidak ada akun yang cocok.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MuseColors.TextSecondary,
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 440.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filtered, key = { it.id }) { account ->
                        AccountPickerRow(
                            account = account,
                            isActive = account.id == activeAccount.id,
                            onClick = { onPick(account) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AccountPickerRow(
    account: MuseAccount,
    isActive: Boolean,
    onClick: () -> Unit
) {
    val displayName = account.detectedName?.takeIf { it.isNotBlank() }
        ?: account.label
    val subtitle = listOf(account.label, account.email, account.lastOpenedText)
        .filter { it.isNotBlank() && it != displayName }
        .distinct()
        .joinToString(" • ")

    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = if (isActive) MuseColors.Yellow else MuseColors.SurfaceWhite,
        border = BorderStroke(2.dp, MuseColors.Ink),
        shadowElevation = 0.dp,
        modifier = Modifier
            .fillMaxWidth()
            .semantics {
                contentDescription = "Pindah ke akun $displayName" +
                    if (isActive) ", aktif" else ""
            }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(account.accentColor)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = displayName,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isActive) MuseColors.OnAccent else MuseColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (subtitle.isNotBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isActive) {
                            MuseColors.OnAccent
                        } else {
                            MuseColors.TextSecondary
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (account.pinned) {
                Icon(
                    imageVector = Icons.Rounded.PushPin,
                    contentDescription = "Ter-pin",
                    tint = if (isActive) {
                        MuseColors.OnAccent
                    } else {
                        MuseColors.TealDeep
                    },
                    modifier = Modifier.size(16.dp)
                )
            }
            if (AccountStatsLogic.shouldShowUnreadBadge(account.unreadCount)) {
                Surface(
                    shape = CircleShape,
                    color = MuseColors.Orange,
                    border = BorderStroke(1.dp, MuseColors.Ink)
                ) {
                    Text(
                        text = if (account.unreadCount > 99) {
                            "99+"
                        } else {
                            "${account.unreadCount}"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                        maxLines = 1,
                        modifier = Modifier.padding(
                            horizontal = 5.dp, vertical = 1.dp
                        )
                    )
                }
            }
            if (isActive) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = MuseColors.OnAccent,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
