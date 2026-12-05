package com.museai.container

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.Display
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.core.view.WindowCompat
import androidx.lifecycle.lifecycleScope
import com.museai.container.ui.AccentPreset
import com.museai.container.ui.AccountFilter
import com.museai.container.ui.AccountStatus
import com.museai.container.ui.AccountSwitcherScreen
import com.museai.container.ui.AddAccountSheet
import com.museai.container.ui.DailyActivityPoint
import com.museai.container.ui.HomeTab
import com.museai.container.ui.HomeTelemetry
import com.museai.container.ui.MuseAccount
import com.museai.container.ui.MuseUsageQuota
import com.museai.container.ui.MuseVaultTheme
import com.museai.container.ui.ThemeMode
import com.museai.container.ui.WebViewWorkspaceScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

class MainActivity : ComponentActivity() {
    private lateinit var accountRepository: AccountRepository
    private lateinit var telemetryCollector: TelemetryCollector
    private val webViewManager = MuseWebViewManager()

    private var pendingFileCallback: ValueCallback<Array<Uri>>? = null

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> }

    private val fileChooserLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val callback = pendingFileCallback
        pendingFileCallback = null
        if (callback == null) return@registerForActivityResult

        val data = result.data
        val uris = parseFileChooserResult(result.resultCode, data)
        callback.onReceiveValue(uris)
    }

    // v2.2.0 — backup & restore akun via Storage Access Framework.
    // Snapshot JSON dibuat saat tombol Backup diketuk; cookie/sesi/
    // token tidak pernah ikut diekspor (lihat BackupLogic).
    private var pendingBackupJson: String? = null
    private var pendingRestore by mutableStateOf<List<BackupLogic.BackupAccount>?>(null)

    private val backupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val json = pendingBackupJson
        pendingBackupJson = null
        if (uri == null || json == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri, "wt")?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    } ?: error("output stream null")
                }.isSuccess
            }
            Toast.makeText(
                this@MainActivity,
                if (ok) "Backup akun tersimpan" else "Gagal menyimpan backup",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private val restoreLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val parsed = withContext(Dispatchers.IO) {
                runCatching {
                    val text = contentResolver.openInputStream(uri)?.use { input ->
                        readTextWithLimit(input, MAX_BACKUP_BYTES)
                    } ?: error("input stream null")
                    BackupLogic.parse(text)
                }.getOrNull()
            }
            if (parsed == null) {
                Toast.makeText(
                    this@MainActivity,
                    "File backup tidak valid",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                // Konfirmasi dulu (merge + sesi tidak ikut) sebelum
                // data diubah; lihat dialog pendingRestore di UI.
                pendingRestore = parsed
            }
        }
    }

    private var accounts by mutableStateOf<List<MuseAccount>>(emptyList())
    private var selectedHomeTab by mutableStateOf(HomeTab.ACCOUNTS)
    private var selectedFilter by mutableStateOf(AccountFilter.ALL)
    private var activeAccountId by mutableStateOf<String?>(null)
    private var showAddSheet by mutableStateOf(false)
    private var telemetry by mutableStateOf(HomeTelemetry())
    private var dailyActivity by mutableStateOf<List<DailyActivityPoint>>(emptyList())
    private var cookieAccountIds by mutableStateOf<Set<String>>(emptySet())
    private var warmAccountIds by mutableStateOf<Set<String>>(emptySet())
    private var webViewRenderEpoch by mutableIntStateOf(0)
    private var sessionStartElapsedMs: Long = 0L
    private var updateStatusText by mutableStateOf(
        if (AppConfig.isUpdateCheckConfigured) {
            "Update checker siap. Ketuk Periksa update."
        } else {
            "Update checker belum dikonfigurasi."
        }
    )
    private var isCheckingUpdate by mutableStateOf(false)
    private var themeMode by mutableStateOf(ThemeMode.SYSTEM)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableHighRefreshRate()
        configureSystemBars(isHome = true)

        accountRepository = AccountRepository(this)
        telemetryCollector = TelemetryCollector(this)
        accounts = accountRepository.loadAccounts()
        webViewManager.resolveWarmCapacity(this)
        webViewManager.updatePinnedAccountIds(
            accounts.filter { it.pinned }.map { it.id }.toSet()
        )
        themeMode = accountRepository.loadThemeMode()
        dailyActivity = accountRepository.loadRecentDailyActivity()
        MuseNotificationHelper.ensureChannels(this)
        requestNotificationPermissionIfNeeded()
        handleNotificationIntent(intent)

        if (!webViewManager.isMultiProfileSupported) {
            Toast.makeText(
                this,
                "WebView perangkat tidak mendukung Multi-Profile terisolasi.",
                Toast.LENGTH_LONG
            ).show()
        }

        setContent {
            val systemDark = isSystemInDarkTheme()
            val effectiveDark = when (themeMode) {
                ThemeMode.SYSTEM -> systemDark
                ThemeMode.LIGHT -> false
                ThemeMode.DARK -> true
            }
            MuseVaultTheme(mode = themeMode) {
                val activeAccount = accounts.firstOrNull { it.id == activeAccountId }

                // Badge launcher selalu sinkron dengan unread akun
                // yang tidak dibisukan, apa pun jalur perubahannya.
                LaunchedEffect(accounts) {
                    // Akun ter-pin diprioritaskan tetap warm.
                    webViewManager.updatePinnedAccountIds(
                        accounts.filter { it.pinned }
                            .map { it.id }.toSet()
                    )
                    MuseNotificationHelper.syncLauncherBadge(
                        this@MainActivity,
                        AccountStatsLogic.totalUnreadUnmuted(
                            accounts.map { it.unreadCount to it.muted }
                        )
                    )
                }

                LaunchedEffect(activeAccountId, selectedHomeTab, effectiveDark) {
                    configureSystemBars(
                        isHome = activeAccountId == null,
                        dark = effectiveDark
                    )
                    if (activeAccountId == null) {
                        val isTelemetryTab = selectedHomeTab != HomeTab.ACCOUNTS
                        refreshTelemetry(probeNetwork = telemetry.museOnline == null, checkCookies = true)
                        if (isTelemetryTab) {
                            while (activeAccountId == null && selectedHomeTab != HomeTab.ACCOUNTS) {
                                delay(5000L)
                                refreshTelemetry(probeNetwork = false, checkCookies = false)
                            }
                        }
                    }
                }

                if (activeAccount == null) {
                    AccountSwitcherScreen(
                        accounts = accounts,
                        activeAccountId = activeAccountId,
                        selectedHomeTab = selectedHomeTab,
                        selectedFilter = selectedFilter,
                        telemetry = telemetry,
                        dailyActivity = dailyActivity,
                        warmAccountIds = warmAccountIds,
                        cookieAccountIds = cookieAccountIds,
                        onHomeTabSelected = { selectedHomeTab = it },
                        onFilterSelected = { selectedFilter = it },
                        onRefreshTelemetry = { refreshTelemetry(probeNetwork = true, checkCookies = true) },
                        onOpenAccount = { target -> openAccount(target) },
                        onAddAccountClick = { showAddSheet = true },
                        onRenameAccount = { target, newLabel -> renameAccount(target, newLabel) },
                        onResetSession = { target -> resetAccountSession(target) },
                        onDeleteAccount = { target -> deleteAccount(target) },
                        onSetManualEmail = { target, email -> setManualEmail(target, email) },
                        onToggleMute = { target -> toggleMute(target) },
                        onTogglePin = { target -> togglePin(target) },
                        onAccentSelected = { target, accentId -> changeAccent(target, accentId) },
                        updateStatusText = updateStatusText,
                        isCheckingUpdate = isCheckingUpdate,
                        isUpdateCheckConfigured = AppConfig.isUpdateCheckConfigured,
                        onCheckUpdate = { checkForUpdates() },
                        onBackupClick = { startBackup() },
                        onRestoreClick = { startRestore() },
                        onCloseWarmTab = { target -> closeWarmTab(target) },
                        onCloseAllWarmTabs = { closeAllWarmTabs() },
                        themeMode = themeMode,
                        onThemeModeSelected = { mode ->
                            themeMode = mode
                            accountRepository.saveThemeMode(mode)
                        }
                    )

                } else {
                    WebViewWorkspaceScreen(
                        activeAccount = activeAccount,
                        allAccounts = accounts,
                        renderEpoch = webViewRenderEpoch,
                        webViewFactory = { context, account, onProgressChanged ->
                            webViewManager.setAccountEventCallbacks(
                                accountId = account.id,
                                onIdentityDetected = { name ->
                                    updateAccountField(account.id) { it.copy(detectedName = name) }
                                },
                                onSessionStatus = { vmState, vmName, expired ->
                                    updateAccountField(account.id) {
                                        it.copy(
                                            // Unknown eksplisit menimpa state
                                            // lama agar UI tidak mengklaim
                                            // status basi sebagai terkini.
                                            vmState = vmState,
                                            vmName = vmName,
                                            sessionExpired = expired,
                                            opsCheckedAtEpochMs = System.currentTimeMillis()
                                        )
                                    }
                                },
                                onIncomingMessage = { signal ->
                                    // Sinyal balasan terdeteksi (pesan asisten
                                    // baru / indikator unread / Notification
                                    // web, sudah di-dedupe di JS). Yang
                                    // diteruskan hanya delta angka, bukan isi
                                    // pesan. Balasan hari ini selalu dihitung;
                                    // unread + notifikasi hanya bila akun
                                    // tidak sedang dibuka, dan notifikasi
                                    // ditekan bila mute. Badge visual tetap
                                    // tampil untuk akun mute.
                                    val delta =
                                        AccountStatsLogic.replySignalDelta(signal)
                                    val isForegroundAccount = activeAccountId == account.id
                                    val current = accounts.firstOrNull { it.id == account.id }
                                    updateAccountField(account.id) { item ->
                                        val (replies, dateKey) =
                                            AccountStatsLogic.incrementedRepliesBy(
                                                item.repliesToday,
                                                item.repliesDate,
                                                accountRepository.todayKey(),
                                                delta
                                            )
                                        item.copy(
                                            repliesToday = replies,
                                            repliesDate = dateKey,
                                            unreadCount =
                                                AccountStatsLogic.unreadAfterReplySignal(
                                                    currentUnread = item.unreadCount,
                                                    delta = delta,
                                                    isForegroundAccount =
                                                        isForegroundAccount
                                                )
                                        )
                                    }
                                    if (!isForegroundAccount && current?.muted != true) {
                                        val label = current?.label ?: account.label
                                        MuseNotificationHelper.showIncomingMessage(
                                            this@MainActivity,
                                            account.id,
                                            label
                                        )
                                    }
                                },
                                onApprovalsUpdated = { count ->
                                    val current = accounts.firstOrNull { it.id == account.id }
                                    val previous = current?.pendingApprovalsCount ?: 0
                                    updateAccountField(account.id) {
                                        it.copy(
                                            pendingApprovalsCount = count,
                                            opsCheckedAtEpochMs = System.currentTimeMillis()
                                        )
                                    }
                                    // Notifikasi hanya saat jumlah naik, akun
                                    // tidak sedang dibuka, dan tidak dibisukan.
                                    if (count != null && count > previous &&
                                        activeAccountId != account.id &&
                                        current?.muted != true
                                    ) {
                                        MuseNotificationHelper.showApprovalAlert(
                                            this@MainActivity,
                                            account.id,
                                            current?.label ?: account.label,
                                            count
                                        )
                                    }
                                },
                                onScheduledTasksUpdated = { tasks ->
                                    updateAccountField(account.id) {
                                        it.copy(
                                            scheduledTasks = tasks,
                                            opsCheckedAtEpochMs = System.currentTimeMillis()
                                        )
                                    }
                                },
                                onOpsDiagnostics = { diagnostics ->
                                    updateAccountField(account.id) { item ->
                                        val previous = item.opsDiagnostics
                                        item.copy(
                                            // Error halaman native tidak
                                            // ditimpa diagnostik JS. Polling
                                            // balasan berkala juga tidak
                                            // menghapus data sesi terakhir,
                                            // dan waktu sinyal terakhir hanya
                                            // bergerak maju.
                                            opsDiagnostics = diagnostics.copy(
                                                sessionHttpStatus =
                                                    diagnostics.sessionHttpStatus
                                                        ?: previous?.sessionHttpStatus,
                                                sessionTopKeys =
                                                    diagnostics.sessionTopKeys
                                                        .ifEmpty {
                                                            previous?.sessionTopKeys
                                                                .orEmpty()
                                                        },
                                                candidateMarkers =
                                                    diagnostics.candidateMarkers
                                                        .ifEmpty {
                                                            previous?.candidateMarkers
                                                                .orEmpty()
                                                        },
                                                endpointPaths =
                                                    diagnostics.endpointPaths
                                                        .ifEmpty {
                                                            previous?.endpointPaths
                                                                .orEmpty()
                                                        },
                                                trpcProcedures =
                                                    diagnostics.trpcProcedures
                                                        .ifEmpty {
                                                            previous?.trpcProcedures
                                                                .orEmpty()
                                                        },
                                                lastErrorHost =
                                                    previous?.lastErrorHost.orEmpty(),
                                                lastErrorPath =
                                                    previous?.lastErrorPath.orEmpty(),
                                                lastErrorCode =
                                                    previous?.lastErrorCode.orEmpty(),
                                                lastErrorAtEpochMs =
                                                    previous?.lastErrorAtEpochMs ?: 0L,
                                                replyLastSignalAtEpochMs = maxOf(
                                                    diagnostics
                                                        .replyLastSignalAtEpochMs,
                                                    previous
                                                        ?.replyLastSignalAtEpochMs
                                                        ?: 0L
                                                ),
                                                replyBackgroundReloadAtEpochMs =
                                                    maxOf(
                                                        diagnostics
                                                            .replyBackgroundReloadAtEpochMs,
                                                        previous
                                                            ?.replyBackgroundReloadAtEpochMs
                                                            ?: 0L
                                                    ),
                                                replyWarm =
                                                    diagnostics.replyWarm
                                                        ?: previous?.replyWarm,
                                                replyReloadDeferReason =
                                                    diagnostics
                                                        .replyReloadDeferReason
                                                        .ifEmpty {
                                                            previous
                                                                ?.replyReloadDeferReason
                                                                .orEmpty()
                                                        }
                                            ),
                                            // Rekonsiliasi absolut: indikator
                                            // unread/judul yang terbaca saat
                                            // akun background menetapkan
                                            // unread native minimal sebesar
                                            // indikator itu, walau delta JS
                                            // tertelan baseline/dedupe.
                                            // Polling ulang idempoten (max,
                                            // bukan tambah); foreground reset.
                                            unreadCount =
                                                AccountStatsLogic
                                                    .unreadAfterUnreadIndicator(
                                                        currentUnread =
                                                            item.unreadCount,
                                                        indicatorCount =
                                                            listOfNotNull(
                                                                diagnostics
                                                                    .replyUnreadTotalCount,
                                                                diagnostics
                                                                    .replyUnreadIndicatorCount
                                                            ).maxOrNull(),
                                                        titleUnreadCount =
                                                            diagnostics
                                                                .replyTitleUnreadCount,
                                                        isForegroundAccount =
                                                            activeAccountId ==
                                                                account.id
                                                    ),
                                            opsCheckedAtEpochMs = maxOf(
                                                item.opsCheckedAtEpochMs,
                                                diagnostics.checkedAtEpochMs
                                            )
                                        )
                                    }
                                },
                                onPageError = { host, path, code, at ->
                                    updateAccountField(account.id) { item ->
                                        val previous = item.opsDiagnostics
                                        item.copy(
                                            opsDiagnostics = (
                                                previous ?: com.museai.container.ui
                                                    .OpsDiagnostics()
                                                ).copy(
                                                checkedAtEpochMs = maxOf(
                                                    previous?.checkedAtEpochMs ?: 0L,
                                                    at
                                                ),
                                                lastErrorHost = host,
                                                lastErrorPath = path,
                                                lastErrorCode = code,
                                                lastErrorAtEpochMs = at
                                            )
                                        )
                                    }
                                },
                                onWarmStateChanged = { warm, reason, checkedAt ->
                                    // Polling warm berkala hanya
                                    // memperbarui state (tanpa simpan
                                    // tiap 15 detik); eviction/ditutup
                                    // disimpan agar diagnostiknya
                                    // persisten. Waktu dicek akun
                                    // evicted tidak bergerak lagi.
                                    val transform: (MuseAccount) -> MuseAccount =
                                        { item ->
                                            val previous = item.opsDiagnostics
                                            item.copy(
                                                opsDiagnostics = (
                                                    previous
                                                        ?: com.museai.container.ui
                                                            .OpsDiagnostics()
                                                    ).copy(
                                                    replyWarm = warm,
                                                    replyReloadDeferReason =
                                                        reason.ifEmpty {
                                                            previous
                                                                ?.replyReloadDeferReason
                                                                .orEmpty()
                                                        },
                                                    replyCheckedAtEpochMs =
                                                        if (warm) {
                                                            maxOf(
                                                                previous
                                                                    ?.replyCheckedAtEpochMs
                                                                    ?: 0L,
                                                                checkedAt
                                                            )
                                                        } else {
                                                            previous
                                                                ?.replyCheckedAtEpochMs
                                                                ?: 0L
                                                        }
                                                )
                                            )
                                        }
                                    if (warm) {
                                        updateAccountFieldTransient(
                                            account.id, transform
                                        )
                                    } else {
                                        updateAccountField(
                                            account.id, transform
                                        )
                                        warmAccountIds =
                                            webViewManager.warmAccountIds
                                    }
                                },
                                onEmailDetected = { detected ->
                                    // Email manual tidak pernah ditimpa auto.
                                    updateAccountField(account.id) { item ->
                                        val resolved = EmailLogic.resolveAutoEmail(
                                            currentEmail = item.email,
                                            currentSource = item.emailSource,
                                            detectedRaw = detected
                                        )
                                        if (resolved == null) {
                                            item
                                        } else {
                                            item.copy(
                                                email = resolved,
                                                emailSource = EmailLogic.SOURCE_AUTO
                                            )
                                        }
                                    }
                                }
                            )
                            webViewManager.getOrCreateWebView(
                                context = context,
                                account = account,
                                onProgressChanged = onProgressChanged,
                                onUsageCaptured = { captured, isManual ->
                                    handleUsageCaptured(account.id, captured, showToast = isManual)
                                },
                                onUsageSyncFailed = {
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Pastikan akun sudah login di muse.ai untuk sync kuota.",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                onRendererGone = {
                                    warmAccountIds = webViewManager.warmAccountIds
                                    if (activeAccountId == account.id) {
                                        webViewRenderEpoch++
                                    }
                                },
                                onShowFileChooser = ::launchFileChooser
                            ).also {
                                warmAccountIds = webViewManager.warmAccountIds
                            }
                        },
                        onBackToAccounts = { returnToHome() },
                        onSwitchAccount = { nextAccount -> openAccount(nextAccount) },
                        onAddAccount = { showAddSheet = true },
                        onSyncUsage = { webView ->
                            webViewManager.scanUsageNow(webView)
                        },
                        onWebAction = { testId ->
                            webViewManager.triggerWebAction(activeAccount.id, testId)
                        }
                    )
                }

                // Sheet tambah akun tersedia dari dashboard maupun
                // tab bar workspace (v2.4.0).
                if (showAddSheet) {
                    AddAccountSheet(
                        suggestedLabel = accountRepository.nextSuggestedLabel(accounts),
                        onDismiss = { showAddSheet = false },
                        onCreateAndOpen = { label, accentId ->
                            showAddSheet = false
                            createAndOpenAccount(label, accentId)
                        }
                    )
                }

                pendingRestore?.let { imported ->
                    RestoreConfirmDialog(
                        imported = imported,
                        onDismiss = { pendingRestore = null },
                        onConfirm = {
                            pendingRestore = null
                            applyRestore(imported)
                        }
                    )
                }
            }
        }
    }

    /** Dialog konfirmasi restore (merge, sesi login tidak ikut). */
    @androidx.compose.runtime.Composable
    private fun RestoreConfirmDialog(
        imported: List<BackupLogic.BackupAccount>,
        onDismiss: () -> Unit,
        onConfirm: () -> Unit
    ) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("Restore backup akun?") },
            text = {
                Text(
                    "File backup berisi ${imported.size} akun. Restore bersifat " +
                        "menggabungkan (merge): akun yang label dan emailnya sama " +
                        "dengan yang sudah ada akan dilewati, sisanya ditambahkan " +
                        "sebagai profil baru.\n\nSesi login tidak ikut di-backup, " +
                        "jadi akun hasil restore perlu login ulang."
                )
            },
            confirmButton = {
                TextButton(onClick = onConfirm) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text("Batal") }
            }
        )
    }

    override fun onResume() {
        super.onResume()
        val currentId = activeAccountId
        // Semua WebView warm (kapasitas adaptif 3-5) dilanjutkan
        // selama aplikasi
        // foreground, termasuk akun non-aktif dan saat dashboard
        // tampil. Tanpa ini observer balasan akun lain berhenti
        // dan badge tab tidak pernah naik. onPause activity tetap
        // mempause semuanya untuk hemat baterai di background.
        webViewManager.resumeWarmWebViews()
        if (currentId != null) {
            if (sessionStartElapsedMs == 0L) {
                sessionStartElapsedMs = SystemClock.elapsedRealtime()
            }
        } else {
            refreshTelemetry(probeNetwork = false, checkCookies = true)
        }
    }

    override fun onPause() {
        flushActiveSessionDuration()
        webViewManager.flushAllCookies()
        webViewManager.pauseAllWebViews()
        super.onPause()
    }

    private fun refreshTelemetry(probeNetwork: Boolean, checkCookies: Boolean = true) {
        lifecycleScope.launch {
            warmAccountIds = webViewManager.warmAccountIds
            val detectedCookies = if (checkCookies) {
                webViewManager.accountsWithCookies(accounts.map { it.id }).also {
                    cookieAccountIds = it
                }
            } else {
                cookieAccountIds
            }
            if (checkCookies) {
                dailyActivity = accountRepository.loadRecentDailyActivity()
            }

            val snapshot = withContext(Dispatchers.IO) {
                telemetryCollector.collectLocalSnapshot(
                    multiProfileSupported = webViewManager.isMultiProfileSupported,
                    warmWebViewCount = webViewManager.warmCount,
                    warmWebViewCapacity = webViewManager.warmCapacity,
                    cookieProfileCount = detectedCookies.size,
                    previous = telemetry
                )
            }
            telemetry = if (probeNetwork) snapshot.copy(isProbing = true) else snapshot

            if (probeNetwork) {
                telemetry = telemetryCollector.probeMuseEndpoint(telemetry)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun enableHighRefreshRate() {
        runCatching {
            val currentDisplay: Display = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display ?: windowManager.defaultDisplay
            } else {
                windowManager.defaultDisplay
            } ?: return

            val currentMode = currentDisplay.mode ?: return
            val bestMode = currentDisplay.supportedModes
                .filter {
                    it.physicalWidth == currentMode.physicalWidth &&
                        it.physicalHeight == currentMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: return

            if (bestMode.modeId != currentMode.modeId) {
                window.attributes = window.attributes.apply {
                    preferredDisplayModeId = bestMode.modeId
                }
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun configureSystemBars(isHome: Boolean, dark: Boolean = false) {
        if (isHome && !dark) {
            window.statusBarColor = 0xFFE9F5F9.toInt()
            window.navigationBarColor = 0xFFE9F5F9.toInt()
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = true
                isAppearanceLightNavigationBars = true
            }
        } else {
            val obsidian = 0xFF0C2029.toInt()
            window.statusBarColor = obsidian
            window.navigationBarColor = obsidian
            WindowCompat.getInsetsController(window, window.decorView).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
    }

    private fun returnToHome() {
        flushActiveSessionDuration()
        webViewManager.flushAllCookies()
        // Jangan pause WebView warm di dashboard: balasan yang
        // masuk saat pengguna melihat daftar akun harus tetap
        // menaikkan badge kartu/tab. Pause hanya saat activity
        // benar-benar ke background (onPause).
        activeAccountId?.let { webViewManager.markAccountBackground(it) }
        activeAccountId = null
        webViewManager.setForegroundAccount(null)
        refreshTelemetry(probeNetwork = true, checkCookies = true)
    }

    private fun flushActiveSessionDuration() {
        val currentId = activeAccountId ?: return
        if (sessionStartElapsedMs <= 0L) return

        val elapsedSeconds = ((SystemClock.elapsedRealtime() - sessionStartElapsedMs) / 1000L)
            .coerceAtLeast(0L)
        sessionStartElapsedMs = 0L
        if (elapsedSeconds == 0L) return

        val updated = accounts.map { item ->
            if (item.id == currentId) {
                item.copy(totalSessionSeconds = item.totalSessionSeconds + elapsedSeconds)
            } else {
                item
            }
        }
        accounts = updated
        accountRepository.saveAccounts(updated)
    }

    private fun openAccount(account: MuseAccount) {
        if (activeAccountId != null && activeAccountId != account.id) {
            // Baseline balasan akun lama diambil tepat sebelum
            // pindah, tanpa masa suppress: balasan pertama setelah
            // pindah tab tidak tertelan baseline.
            activeAccountId?.let { webViewManager.markAccountBackground(it) }
            flushActiveSessionDuration()
        }

        val nowMs = System.currentTimeMillis()
        val updated = accounts.map { item ->
            if (item.id == account.id) {
                item.copy(
                    status = AccountStatus.ACTIVE,
                    lastOpenedText = accountRepository.formatOpenedTimestamp(),
                    openCount = item.openCount + 1,
                    lastOpenedEpochMs = nowMs,
                    unreadCount = 0
                )
            } else {
                item
            }
        }
        accounts = updated
        accountRepository.saveAccounts(updated)
        MuseNotificationHelper.cancelAccountNotifications(this, account.id)
        accountRepository.recordDailyOpen()
        dailyActivity = accountRepository.loadRecentDailyActivity()
        sessionStartElapsedMs = SystemClock.elapsedRealtime()
        activeAccountId = account.id
        webViewManager.setForegroundAccount(account.id)
    }

    private fun createAndOpenAccount(label: String, accentId: String) {
        // Tambah akun bisa dari tab bar workspace: tutup durasi sesi
        // akun sebelumnya sebelum berpindah ke akun baru.
        if (activeAccountId != null) {
            activeAccountId?.let { webViewManager.markAccountBackground(it) }
            flushActiveSessionDuration()
        }
        val nowMs = System.currentTimeMillis()
        val newAccount = MuseAccount(
            id = accountRepository.newProfileId(),
            label = label,
            status = AccountStatus.ACTIVE,
            accentId = accentId,
            lastOpenedText = accountRepository.formatOpenedTimestamp(),
            openCount = 1,
            lastOpenedEpochMs = nowMs
        )
        val updated = accounts + newAccount
        accounts = updated
        accountRepository.saveAccounts(updated)
        accountRepository.recordDailyOpen()
        dailyActivity = accountRepository.loadRecentDailyActivity()
        sessionStartElapsedMs = SystemClock.elapsedRealtime()
        activeAccountId = newAccount.id
        webViewManager.setForegroundAccount(newAccount.id)
    }

    /**
     * Simpan email manual (tidak ditimpa deteksi otomatis).
     * Email kosong = hapus email manual, deteksi otomatis aktif lagi.
     * Format sudah divalidasi UI; divalidasi ulang di sini.
     */
    private fun setManualEmail(account: MuseAccount, rawEmail: String) {
        val email = EmailLogic.validOrEmpty(rawEmail)
        if (rawEmail.isNotBlank() && email.isEmpty()) {
            Toast.makeText(this, "Format email tidak valid", Toast.LENGTH_SHORT).show()
            return
        }
        updateAccountField(account.id) { item ->
            if (email.isEmpty()) {
                item.copy(email = "", emailSource = "")
            } else {
                item.copy(email = email, emailSource = EmailLogic.SOURCE_MANUAL)
            }
        }
    }

    private fun toggleMute(account: MuseAccount) {
        val nowMuted = accounts.firstOrNull { it.id == account.id }?.muted != true
        updateAccountField(account.id) { it.copy(muted = nowMuted) }
        if (nowMuted) {
            MuseNotificationHelper.cancelAccountNotifications(this, account.id)
        }
        Toast.makeText(
            this,
            if (nowMuted) {
                "Notifikasi ${account.label} dibisukan"
            } else {
                "Notifikasi ${account.label} diaktifkan"
            },
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun togglePin(account: MuseAccount) {
        val nowPinned = accounts.firstOrNull { it.id == account.id }?.pinned != true
        updateAccountField(account.id) { it.copy(pinned = nowPinned) }
        Toast.makeText(
            this,
            if (nowPinned) {
                "${account.label} di-pin ke atas"
            } else {
                "Pin ${account.label} dilepas"
            },
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun changeAccent(account: MuseAccount, accentId: String) {
        updateAccountField(account.id) { it.copy(accentId = accentId) }
    }

    @Suppress("DEPRECATION")
    private fun checkForUpdates() {
        if (!AppConfig.isUpdateCheckConfigured) {
            updateStatusText =
                "Update checker belum dikonfigurasi."
            return
        }
        if (isCheckingUpdate) return
        isCheckingUpdate = true
        updateStatusText = "Memeriksa update…"
        lifecycleScope.launch {
            val currentVersion = runCatching {
                packageManager.getPackageInfo(packageName, 0).versionName.orEmpty()
            }.getOrDefault("")
            val result = withContext(Dispatchers.IO) {
                UpdateChecker.checkNow(currentVersion)
            }
            isCheckingUpdate = false
            updateStatusText = when (result) {
                is UpdateChecker.CheckResult.NotConfigured ->
                    "Update checker belum dikonfigurasi."
                is UpdateChecker.CheckResult.UpdateAvailable ->
                    "Update tersedia: ${result.info.tag} (terpasang v$currentVersion)."
                is UpdateChecker.CheckResult.UpToDate ->
                    "Sudah versi terbaru (v$currentVersion)."
                is UpdateChecker.CheckResult.Failed ->
                    "Gagal memeriksa update. Periksa koneksi lalu coba lagi."
            }
        }
    }

    /** Ekspor backup akun (tanpa cookie/sesi/token) via SAF. */
    private fun startBackup() {
        val exportedAt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }.format(Date())
        pendingBackupJson = BackupLogic.serialize(
            accounts = accounts.map { account ->
                BackupLogic.BackupAccount(
                    label = account.label,
                    email = account.email,
                    emailSource = account.emailSource,
                    muted = account.muted,
                    pinned = account.pinned,
                    accentId = account.accentId
                )
            },
            exportedAtIso8601 = exportedAt
        )
        val fileName = "muse-multi-backup-" +
            SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".json"
        runCatching { backupLauncher.launch(fileName) }.onFailure {
            pendingBackupJson = null
            Toast.makeText(this, "Gagal membuka penyimpanan backup", Toast.LENGTH_SHORT).show()
        }
    }

    /** Pilih file backup untuk restore via SAF. */
    private fun startRestore() {
        runCatching {
            restoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }.onFailure {
            Toast.makeText(this, "Gagal membuka pemilih file", Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Terapkan restore merge: duplikat label+email dilewati, sisanya
     * jadi profil baru (id baru, status NEW, perlu login ulang).
     */
    private fun applyRestore(imported: List<BackupLogic.BackupAccount>) {
        val result = BackupLogic.merge(
            existing = accounts.map { account ->
                BackupLogic.BackupAccount(
                    label = account.label,
                    email = account.email,
                    emailSource = account.emailSource,
                    muted = account.muted,
                    pinned = account.pinned,
                    accentId = account.accentId
                )
            },
            imported = imported
        )
        if (result.toAdd.isNotEmpty()) {
            val usedIds = accounts.mapTo(mutableSetOf()) { it.id }
            val newAccounts = result.toAdd.map { backup ->
                var id = accountRepository.newProfileId()
                while (!usedIds.add(id)) {
                    id = accountRepository.newProfileId()
                }
                MuseAccount(
                    id = id,
                    label = backup.label,
                    status = AccountStatus.NEW,
                    accentId = AccentPreset.fromId(backup.accentId).id,
                    email = backup.email,
                    emailSource = backup.emailSource,
                    muted = backup.muted,
                    pinned = backup.pinned
                )
            }
            val updated = accounts + newAccounts
            accounts = updated
            accountRepository.saveAccounts(updated)
        }
        Toast.makeText(
            this,
            "Restore selesai: ${result.toAdd.size} akun ditambahkan, " +
                "${result.skipped} dilewati",
            Toast.LENGTH_LONG
        ).show()
    }

    /** Baca teks UTF-8 dengan batas ukuran agar file besar ditolak. */
    private fun readTextWithLimit(input: java.io.InputStream, maxBytes: Int): String {
        val buffer = ByteArray(8192)
        val out = java.io.ByteArrayOutputStream()
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            require(out.size() + read <= maxBytes) { "backup too large" }
            out.write(buffer, 0, read)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    private fun renameAccount(account: MuseAccount, newLabel: String) {
        val updated = accounts.map { item ->
            if (item.id == account.id) item.copy(label = newLabel) else item
        }
        accounts = updated
        accountRepository.saveAccounts(updated)
    }

    private fun resetAccountSession(account: MuseAccount) {
        if (activeAccountId == account.id) {
            flushActiveSessionDuration()
            activeAccountId = null
        }
        webViewManager.resetOrDeleteProfile(account.id)
        warmAccountIds = webViewManager.warmAccountIds
        val updated = accounts.map { item ->
            if (item.id == account.id) {
                item.copy(
                    status = AccountStatus.NEW,
                    lastOpenedText = "Sesi direset",
                    usageQuota = null,
                    // Email hasil deteksi sesi lama dibersihkan;
                    // email manual user dipertahankan.
                    email = if (item.emailSource == EmailLogic.SOURCE_MANUAL) {
                        item.email
                    } else {
                        ""
                    },
                    emailSource = if (item.emailSource == EmailLogic.SOURCE_MANUAL) {
                        item.emailSource
                    } else {
                        ""
                    }
                )
            } else {
                item
            }
        }
        accounts = updated
        accountRepository.saveAccounts(updated)
        refreshTelemetry(probeNetwork = false, checkCookies = true)
    }

    private fun handleUsageCaptured(
        accountId: String,
        captured: MuseUsageQuota,
        showToast: Boolean
    ) {
        val target = accounts.firstOrNull { it.id == accountId } ?: return
        val normalized = captured.copy(syncedAtText = accountRepository.formatSyncTimestamp())
        val previous = target.usageQuota
        val valuesChanged = previous == null ||
            previous.planName != normalized.planName ||
            previous.weeklyUsedPercent != normalized.weeklyUsedPercent ||
            previous.weeklyResetText != normalized.weeklyResetText ||
            previous.additionalUsedPercent != normalized.additionalUsedPercent ||
            previous.additionalLeftText != normalized.additionalLeftText ||
            previous.additionalPermanent != normalized.additionalPermanent

        val updated = accounts.map { item ->
            if (item.id == accountId) item.copy(usageQuota = normalized) else item
        }
        accounts = updated
        accountRepository.saveAccounts(updated)

        if (showToast) {
            val parts = buildList {
                normalized.weeklyUsedPercent?.let { add("Weekly $it%") }
                normalized.additionalUsedPercent?.let { add("Extra $it%") }
            }.joinToString(" • ")
            val suffix = if (parts.isNotEmpty()) ": $parts" else ""
            Toast.makeText(
                this,
                "Kuota ${target.label} tersimpan$suffix",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    private fun deleteAccount(account: MuseAccount) {
        if (activeAccountId == account.id) {
            sessionStartElapsedMs = 0L
            activeAccountId = null
        }
        webViewManager.resetOrDeleteProfile(account.id)
        MuseNotificationHelper.cancelAccountNotifications(this, account.id)
        warmAccountIds = webViewManager.warmAccountIds
        val updated = accounts.filterNot { it.id == account.id }
        accounts = updated
        accountRepository.saveAccounts(updated)
        refreshTelemetry(probeNetwork = false, checkCookies = true)
    }

    private fun closeWarmTab(account: MuseAccount) {
        webViewManager.destroyWebView(account.id, clearCache = false)
        warmAccountIds = webViewManager.warmAccountIds
        refreshTelemetry(probeNetwork = false, checkCookies = false)
    }

    private fun closeAllWarmTabs() {
        webViewManager.destroyAll()
        warmAccountIds = webViewManager.warmAccountIds
        refreshTelemetry(probeNetwork = false, checkCookies = false)
    }

    private fun launchFileChooser(
        filePathCallback: ValueCallback<Array<Uri>>,
        fileChooserParams: WebChromeClient.FileChooserParams
    ): Boolean {
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = filePathCallback

        val intent = runCatching {
            fileChooserParams.createIntent().apply {
                if (fileChooserParams.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                    putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                }
            }
        }.getOrElse {
            pendingFileCallback = null
            filePathCallback.onReceiveValue(null)
            return false
        }

        return runCatching {
            fileChooserLauncher.launch(intent)
            true
        }.getOrElse {
            pendingFileCallback = null
            filePathCallback.onReceiveValue(null)
            false
        }
    }

    private fun parseFileChooserResult(resultCode: Int, data: Intent?): Array<Uri>? {
        if (resultCode != Activity.RESULT_OK || data == null) return null

        val clipData = data.clipData
        if (clipData != null && clipData.itemCount > 0) {
            return Array(clipData.itemCount) { index ->
                clipData.getItemAt(index).uri
            }
        }
        return WebChromeClient.FileChooserParams.parseResult(resultCode, data)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val targetAccountId = intent?.getStringExtra(MuseNotificationHelper.EXTRA_ACCOUNT_ID) ?: return
        val target = accounts.firstOrNull { it.id == targetAccountId } ?: return
        openAccount(target)
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun updateAccountField(accountId: String, transform: (MuseAccount) -> MuseAccount) {
        val updated = accounts.map { if (it.id == accountId) transform(it) else it }
        accounts = updated
        accountRepository.saveAccounts(updated)
    }

    /**
     * Perbarui state tanpa menyimpan: untuk status warm/dicek yang
     * berubah tiap polling. Nilai ikut tersimpan pada penyimpanan
     * berikutnya karena daftar akun yang sama yang disimpan.
     */
    private fun updateAccountFieldTransient(
        accountId: String,
        transform: (MuseAccount) -> MuseAccount
    ) {
        accounts = accounts.map {
            if (it.id == accountId) transform(it) else it
        }
    }

    override fun onDestroy() {
        flushActiveSessionDuration()
        pendingFileCallback?.onReceiveValue(null)
        pendingFileCallback = null
        webViewManager.destroyAll()
        super.onDestroy()
    }

    companion object {
        /** Batas ukuran file backup yang diterima saat restore. */
        private const val MAX_BACKUP_BYTES = 5 * 1024 * 1024
    }
}
