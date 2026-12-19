package com.museai.container

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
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
import com.museai.container.ui.BroadcastScreen
import com.museai.container.ui.CardDisplayMode
import com.museai.container.ui.DailyActivityPoint
import com.museai.container.ui.HomeTab
import com.museai.container.ui.HomeTelemetry
import com.museai.container.ui.MuseAccount
import com.museai.container.ui.MuseUsageQuota
import com.museai.container.ui.MuseVaultTheme
import com.museai.container.ui.ThemeMode
import com.museai.container.ui.WebViewWorkspaceScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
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

    // Permintaan mic WebView muse.ai yang menunggu izin runtime
    // RECORD_AUDIO; digrant hanya bila user menyetujui.
    private val pendingMicRequests =
        mutableListOf<android.webkit.PermissionRequest>()

    private val micPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        val pending = pendingMicRequests.toList()
        pendingMicRequests.clear()
        pending.forEach { request ->
            val originHost = runCatching {
                Uri.parse(request.origin?.toString().orEmpty()).host
            }.getOrNull().orEmpty()
            val allowed = MicPermissionLogic.grantableResources(
                originHost,
                request.resources?.toList().orEmpty(),
                runtimeAudioGranted = granted
            )
            if (allowed.isNotEmpty()) {
                request.grant(allowed.toTypedArray())
            } else {
                request.deny()
            }
        }
        if (!granted && pending.isNotEmpty()) {
            Toast.makeText(
                this,
                "Izin mikrofon ditolak; tombol mic tidak bisa dipakai. " +
                    "Aktifkan lewat Pengaturan Android > Aplikasi > " +
                    "Muse Multi > Izin > Mikrofon bila berubah pikiran.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    private fun handleWebPermissionRequest(
        request: android.webkit.PermissionRequest
    ) {
        val originHost = runCatching {
            Uri.parse(request.origin?.toString().orEmpty()).host
        }.getOrNull().orEmpty()
        val runtimeGranted = ContextCompat.checkSelfPermission(
            this, Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
        when (
            MicPermissionLogic.decide(
                originHost,
                request.resources?.toList().orEmpty(),
                runtimeGranted
            )
        ) {
            MicPermissionLogic.Decision.GRANT -> {
                val allowed = MicPermissionLogic.grantableResources(
                    originHost,
                    request.resources?.toList().orEmpty(),
                    runtimeGranted
                )
                if (allowed.isNotEmpty()) {
                    request.grant(allowed.toTypedArray())
                } else {
                    request.deny()
                }
            }
            MicPermissionLogic.Decision.REQUEST_RUNTIME -> {
                val first = pendingMicRequests.isEmpty()
                pendingMicRequests.add(request)
                if (first) {
                    micPermissionLauncher.launch(
                        Manifest.permission.RECORD_AUDIO
                    )
                }
            }
            MicPermissionLogic.Decision.DENY -> request.deny()
        }
    }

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
    private var cardDisplayMode by mutableStateOf(CardDisplayMode.FULL)
    private var showBroadcast by mutableStateOf(false)
    private var broadcastSending by mutableStateOf(false)
    private var broadcastResults by mutableStateOf<List<BroadcastLogic.Result>>(emptyList())
    private var broadcastCurrentAccountId by mutableStateOf<String?>(null)
    private var broadcastStage by mutableStateOf(BroadcastLogic.Stage.SENDING)
    private var broadcastTotalTargets by mutableIntStateOf(0)
    // Progres putaran yang sedang berjalan (kirim awal atau
    // kirim ulang): selesai dari total putaran ini, agar bar
    // progres kirim ulang tidak tertutup laporan keseluruhan.
    private var broadcastRunDone by mutableIntStateOf(0)
    private var broadcastIsRetry by mutableStateOf(false)
    private var broadcastJob: Job? = null
    // Akun yang sedang sync manual kuota dari tombol kartu
    // (tombol nonaktif + label "Menyync…"); dibersihkan pada
    // sukses/gagal/timeout dari MuseWebViewManager.
    private var syncingQuotaIds by mutableStateOf<Set<String>>(emptySet())

    /**
     * Timer native kesegaran kuota: tiap menit cek akun warm yang
     * kuotanya perlu sync (data >15 menit atau reset mingguan
     * sudah lewat), lalu sync otomatis. Timer JS di WebView
     * detached terbukti macet, jadi pemicunya native. Hanya jalan
     * selama foreground (onResume..onPause); akun cold tidak
     * dibuka paksa.
     */
    private val quotaRefreshHandler = Handler(Looper.getMainLooper())
    private val quotaRefreshRunnable = object : Runnable {
        override fun run() {
            syncStaleWarmQuotas()
            quotaRefreshHandler.postDelayed(this, QUOTA_REFRESH_TICK_MS)
        }
    }

    private fun syncStaleWarmQuotas() {
        val now = System.currentTimeMillis()
        val warmIds = webViewManager.warmAccountIds
        if (warmIds.isEmpty()) return
        val dueIds = accounts
            .filter { it.id in warmIds }
            .filter { account ->
                val quota = account.usageQuota
                quota == null || QuotaLogic.needsSync(
                    quota.weeklyResetAtEpochMs,
                    quota.syncedAtEpochMs,
                    now
                )
            }
            .map { it.id }
        if (dueIds.isNotEmpty()) {
            webViewManager.syncUsageForWarmAccounts(dueIds)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableHighRefreshRate()
        configureSystemBars(isHome = true)

        accountRepository = AccountRepository(this)
        telemetryCollector = TelemetryCollector(this)
        // Urutan tampil terpusat: pin di atas, lalu sortOrder manual.
        // Daftar terurut ini yang dipakai dashboard, tab workspace,
        // pemilih akun, dan Broadcast.
        accounts = AccountOrderLogic.ordered(accountRepository.loadAccounts())
        webViewManager.onWebPermissionRequest = { request ->
            handleWebPermissionRequest(request)
        }
        webViewManager.onQuotaDiagnostics = { accountId, diag ->
            // Gabungkan hanya field kuota; diagnostik ops/balasan
            // yang sudah ada tidak ditimpa.
            updateAccountField(accountId) { item ->
                val previous = item.opsDiagnostics
                item.copy(
                    opsDiagnostics = (previous
                        ?: com.museai.container.ui.OpsDiagnostics()).copy(
                        checkedAtEpochMs = maxOf(
                            previous?.checkedAtEpochMs ?: 0L,
                            diag.quotaCheckedAtEpochMs
                        ),
                        quotaCheckedAtEpochMs = diag.quotaCheckedAtEpochMs,
                        quotaActionHttpStatus = diag.quotaActionHttpStatus,
                        quotaGetHttpStatus = diag.quotaGetHttpStatus,
                        quotaPayloadMarkers = diag.quotaPayloadMarkers,
                        quotaTopKeys = diag.quotaTopKeys,
                        quotaDomMarkers = diag.quotaDomMarkers,
                        quotaActionIdFound = diag.quotaActionIdFound,
                        quotaPanelStage = diag.quotaPanelStage,
                        quotaPanelStages = diag.quotaPanelStages,
                        quotaPanelMarkers = diag.quotaPanelMarkers,
                        quotaPanelTrpcProcedures =
                            diag.quotaPanelTrpcProcedures
                    )
                )
            }
        }
        webViewManager.resolveWarmCapacity(this)
        webViewManager.updatePinnedAccountIds(
            accounts.filter { it.pinned }.map { it.id }.toSet()
        )
        themeMode = accountRepository.loadThemeMode()
        cardDisplayMode = accountRepository.loadCardDisplayMode()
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
                ThemeMode.GLASS -> false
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

                if (activeAccount == null && showBroadcast) {
                    BroadcastScreen(
                        accounts = accounts,
                        warmAccountIds = warmAccountIds,
                        cookieAccountIds = cookieAccountIds,
                        isSending = broadcastSending,
                        results = broadcastResults,
                        currentAccountId = broadcastCurrentAccountId,
                        currentStage = broadcastStage,
                        totalTargets = broadcastTotalTargets,
                        runDone = broadcastRunDone,
                        isRetryRun = broadcastIsRetry,
                        // Kembali selalu berfungsi: membatalkan
                        // pengiriman yang berjalan lalu menutup.
                        onBack = {
                            webViewManager.cancelBroadcast()
                            broadcastJob?.cancel()
                            showBroadcast = false
                        },
                        onSend = { message, targetIds ->
                            startBroadcast(message, targetIds)
                        },
                        onRetry = { message, targetIds ->
                            startBroadcast(
                                message, targetIds, isRetry = true
                            )
                        },
                        onCancel = {
                            webViewManager.cancelBroadcast()
                            broadcastJob?.cancel()
                        }
                    )
                } else if (activeAccount == null) {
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
                        syncingQuotaIds = syncingQuotaIds,
                        onSyncQuota = { target -> syncQuotaFromCard(target) },
                        updateStatusText = updateStatusText,
                        isCheckingUpdate = isCheckingUpdate,
                        isUpdateCheckConfigured = AppConfig.isUpdateCheckConfigured,
                        onCheckUpdate = { checkForUpdates() },
                        onBackupClick = { startBackup() },
                        onRestoreClick = { startRestore() },
                        onBroadcastClick = {
                            broadcastResults = emptyList()
                            warmAccountIds = webViewManager.warmAccountIds
                            showBroadcast = true
                        },
                        onCloseWarmTab = { target -> closeWarmTab(target) },
                        onCloseAllWarmTabs = { closeAllWarmTabs() },
                        themeMode = themeMode,
                        onThemeModeSelected = { mode ->
                            themeMode = mode
                            accountRepository.saveThemeMode(mode)
                        },
                        cardDisplayMode = cardDisplayMode,
                        onCardDisplayModeSelected = { mode ->
                            cardDisplayMode = mode
                            accountRepository.saveCardDisplayMode(mode)
                        },
                        onSetCategory = { target, category ->
                            setCategory(target, category)
                        },
                        onReorderAccounts = { orderedIds ->
                            reorderAccounts(orderedIds)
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
                                                        },
                                                // Diagnostik kuota gagal
                                                // tidak ditimpa probe ops.
                                                quotaCheckedAtEpochMs =
                                                    previous
                                                        ?.quotaCheckedAtEpochMs
                                                        ?: 0L,
                                                quotaActionHttpStatus =
                                                    previous
                                                        ?.quotaActionHttpStatus,
                                                quotaGetHttpStatus =
                                                    previous
                                                        ?.quotaGetHttpStatus,
                                                quotaPayloadMarkers =
                                                    previous
                                                        ?.quotaPayloadMarkers
                                                        .orEmpty(),
                                                quotaTopKeys =
                                                    previous?.quotaTopKeys
                                                        .orEmpty(),
                                                quotaDomMarkers =
                                                    previous
                                                        ?.quotaDomMarkers
                                                        .orEmpty(),
                                                quotaActionIdFound =
                                                    previous
                                                        ?.quotaActionIdFound,
                                                quotaPanelStage =
                                                    previous
                                                        ?.quotaPanelStage
                                                        .orEmpty(),
                                                quotaPanelStages =
                                                    previous
                                                        ?.quotaPanelStages
                                                        .orEmpty(),
                                                quotaPanelMarkers =
                                                    previous
                                                        ?.quotaPanelMarkers
                                                        .orEmpty(),
                                                quotaPanelTrpcProcedures =
                                                    previous
                                                        ?.quotaPanelTrpcProcedures
                                                        .orEmpty()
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
                                        "Sync kuota gagal: kuota tidak terbaca dari halaman akun; diagnostik aman tersimpan di Monitor.",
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
                            syncQuotaFromWorkspace(
                                activeAccount, webView
                            )
                        },
                        isQuotaSyncing =
                            activeAccount.id in syncingQuotaIds,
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
        // Kembali foreground: sync akun warm yang kuotanya basi /
        // reset mingguan sudah lewat, lalu timer berkala native.
        quotaRefreshHandler.removeCallbacks(quotaRefreshRunnable)
        quotaRefreshHandler.post(quotaRefreshRunnable)
        if (currentId != null) {
            if (sessionStartElapsedMs == 0L) {
                sessionStartElapsedMs = SystemClock.elapsedRealtime()
            }
        } else {
            refreshTelemetry(probeNetwork = false, checkCookies = true)
        }
    }

    override fun onPause() {
        quotaRefreshHandler.removeCallbacks(quotaRefreshRunnable)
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

    /**
     * Broadcast berurutan ke akun pilihan (v2.5.0). Akun warm
     * diproses dulu (vc31), cold belakangan dibuka sementara
     * satu per satu di belakang layar lalu ditutup lagi; di
     * dalam tiap kelompok urutan manual/pin dipertahankan.
     * Kirim ulang (isRetry) hanya untuk akun gagal/dilewati di
     * laporan — akun terkirim disaring keluar agar tidak dobel
     * — dan hasilnya memperbarui baris akun itu. Bisa
     * dibatalkan di antara akun. Isi pesan hanya hidup di
     * memori layar Broadcast, tidak disimpan/dilog.
     */
    private fun startBroadcast(
        message: String,
        targetIds: List<String>,
        isRetry: Boolean = false
    ) {
        if (broadcastSending) return
        if (!BroadcastLogic.canBroadcast(message, targetIds)) return
        val eligibleIds = if (isRetry) {
            val retryable = BroadcastLogic
                .retryableIds(broadcastResults).toSet()
            targetIds.filter { it in retryable }
        } else {
            targetIds
        }
        if (eligibleIds.isEmpty()) return
        val orderedIds = BroadcastLogic.orderTargets(
            eligibleIds, webViewManager.warmAccountIds
        )
        broadcastSending = true
        broadcastIsRetry = isRetry
        if (!isRetry) broadcastResults = emptyList()
        broadcastTotalTargets = orderedIds.size
        broadcastRunDone = 0
        broadcastCurrentAccountId = null
        broadcastJob = lifecycleScope.launch {
            val completedIds = mutableSetOf<String>()
            var inFlightId: String? = null
            try {
                for (accountId in orderedIds) {
                    if (!isActive) break
                    inFlightId = accountId
                    val account = accounts.firstOrNull { it.id == accountId }
                    if (account == null) {
                        val missing = BroadcastLogic
                            .resultFromCode(accountId, "failed")
                        broadcastResults = if (isRetry) {
                            BroadcastLogic.mergeRetryResult(
                                broadcastResults, missing
                            )
                        } else {
                            broadcastResults + missing
                        }
                        completedIds += accountId
                        broadcastRunDone = completedIds.size
                        continue
                    }
                    broadcastCurrentAccountId = accountId
                    broadcastStage = if (accountId in
                        webViewManager.warmAccountIds
                    ) {
                        BroadcastLogic.Stage.SENDING
                    } else {
                        BroadcastLogic.Stage.OPENING
                    }
                    // Batas keras per akun: callback JS WebView
                    // detached bisa tidak pernah datang (poll lama
                    // bergantung pada callback itu, jadi timeout-nya
                    // sendiri tidak pernah jalan dan UI terkunci).
                    // withTimeoutOrNull menjamin akun ini selalu
                    // selesai dengan hasil dan UI tidak bisa macet.
                    val result = withTimeoutOrNull(
                        BroadcastLogic.PER_ACCOUNT_TIMEOUT_MS
                    ) {
                        suspendCancellableCoroutine { cont ->
                            cont.invokeOnCancellation {
                                webViewManager.cancelBroadcast()
                            }
                            webViewManager.broadcastToAccount(
                                account = account,
                                context = this@MainActivity,
                                message = message,
                                onStage = { stage ->
                                    broadcastStage = stage
                                }
                            ) { outcome ->
                                if (cont.isActive) cont.resume(outcome)
                            }
                        }
                    } ?: BroadcastLogic.timeoutResult(accountId)
                    broadcastResults = if (isRetry) {
                        BroadcastLogic.mergeRetryResult(
                            broadcastResults, result
                        )
                    } else {
                        broadcastResults + result
                    }
                    completedIds += accountId
                    broadcastRunDone = completedIds.size
                    warmAccountIds = webViewManager.warmAccountIds
                }
            } catch (cancelled: CancellationException) {
                if (isRetry) {
                    // Akun yang sedang dikirim ulang saat dibatalkan
                    // hasilnya tidak diketahui: tandai dibatalkan
                    // (tetap bisa dikirim ulang). Akun lain yang
                    // belum sempat dicoba mempertahankan hasil lama.
                    val inFlight = inFlightId
                    if (inFlight != null && inFlight !in completedIds) {
                        broadcastResults = BroadcastLogic
                            .mergeRetryResult(
                                broadcastResults,
                                BroadcastLogic.cancelledResult(inFlight)
                            )
                    }
                } else {
                    // Akun yang belum ada hasilnya dilaporkan
                    // dibatalkan agar laporan tetap lengkap,
                    // bukan menggantung.
                    val doneIds = broadcastResults
                        .map { it.accountId }.toSet()
                    broadcastResults = broadcastResults + orderedIds
                        .filter { it !in doneIds }
                        .map { BroadcastLogic.cancelledResult(it) }
                }
                throw cancelled
            } finally {
                broadcastCurrentAccountId = null
                broadcastSending = false
                broadcastIsRetry = false
                broadcastJob = null
            }
        }
    }

    private fun returnToHome() {
        // Sync workspace yang berjalan dibatalkan: overlay
        // hilang bersama workspace, state menyync dibersihkan
        // lewat onFailed("cancelled") tanpa toast.
        activeAccountId?.let { webViewManager.cancelQuotaSync(it) }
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
            activeAccountId?.let {
                webViewManager.cancelQuotaSync(it)
            }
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
            activeAccountId?.let {
                webViewManager.cancelQuotaSync(it)
            }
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
            lastOpenedEpochMs = nowMs,
            sortOrder = AccountOrderLogic.nextSortOrder(accounts, pinned = false)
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
        // Masuk kelompok baru di urutan paling belakang kelompok itu.
        val nextOrder = AccountOrderLogic.nextSortOrder(accounts, pinned = nowPinned)
        val updated = AccountOrderLogic.ordered(
            accounts.map { item ->
                if (item.id == account.id) {
                    item.copy(pinned = nowPinned, sortOrder = nextOrder)
                } else {
                    item
                }
            }
        )
        accounts = updated
        accountRepository.saveAccounts(updated)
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

    private fun setCategory(account: MuseAccount, rawCategory: String) {
        val category = AccountOrderLogic.normalizeCategory(rawCategory)
        updateAccountField(account.id) { it.copy(category = category) }
        Toast.makeText(
            this,
            if (category.isEmpty()) {
                "Kategori ${account.label} dikosongkan"
            } else {
                "${account.label} masuk kategori $category"
            },
            Toast.LENGTH_SHORT
        ).show()
    }

    /** Simpan urutan manual hasil mode Atur urutan (daftar id tampil). */
    private fun reorderAccounts(orderedIds: List<String>) {
        val updated = AccountOrderLogic.applyOrder(accounts, orderedIds)
        accounts = updated
        accountRepository.saveAccounts(updated)
        Toast.makeText(this, "Urutan akun disimpan", Toast.LENGTH_SHORT).show()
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
                    accentId = account.accentId,
                    sortOrder = account.sortOrder,
                    category = account.category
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
                    accentId = account.accentId,
                    sortOrder = account.sortOrder,
                    category = account.category
                )
            },
            imported = imported
        )
        if (result.toAdd.isNotEmpty()) {
            val usedIds = accounts.mapTo(mutableSetOf()) { it.id }
            // Urutan relatif backup dipertahankan, ditaruh sesudah
            // akun yang sudah ada di kelompok pin/non-pin masing-masing.
            var nextPinnedOrder =
                AccountOrderLogic.nextSortOrder(accounts, pinned = true)
            var nextRegularOrder =
                AccountOrderLogic.nextSortOrder(accounts, pinned = false)
            val sortedToAdd = result.toAdd.sortedWith(
                compareByDescending<BackupLogic.BackupAccount> { it.pinned }
                    .thenBy { it.sortOrder ?: Int.MAX_VALUE }
            )
            val newAccounts = sortedToAdd.map { backup ->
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
                    pinned = backup.pinned,
                    sortOrder = if (backup.pinned) {
                        nextPinnedOrder++
                    } else {
                        nextRegularOrder++
                    },
                    category = backup.category
                )
            }
            val updated = AccountOrderLogic.ordered(accounts + newAccounts)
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

    /**
     * Tombol "Sync ulang" kartu akun: sync manual segera (warm
     * maupun cold, tanpa masuk workspace). State menyync per
     * akun mencegah dobel-tap; sukses menampilkan toast kuota
     * tersimpan yang sudah ada, gagal menampilkan alasan jujur.
     */
    private fun syncQuotaFromCard(account: MuseAccount) {
        if (account.id in syncingQuotaIds) return
        syncingQuotaIds = syncingQuotaIds + account.id
        webViewManager.syncQuotaFromCard(
            account = account,
            context = this,
            onCaptured = { captured ->
                syncingQuotaIds = syncingQuotaIds - account.id
                handleUsageCaptured(account.id, captured, showToast = true)
            },
            onFailed = { code ->
                syncingQuotaIds = syncingQuotaIds - account.id
                if (code == "cancelled") return@syncQuotaFromCard
                Toast.makeText(
                    this,
                    "Sync kuota ${account.label} gagal: " +
                        QuotaLogic.manualSyncFailureReason(code) +
                        if (code == "failed_sync" ||
                            code.startsWith("failed_panel_")
                        ) {
                            ". Diagnostik aman tersimpan di Monitor, " +
                                "ketuk Salin diagnostik untuk membagikannya"
                        } else {
                            ""
                        },
                    Toast.LENGTH_LONG
                ).show()
            }
        )
    }

    /**
     * Ikon hijau QueryStats workspace (vc27): state menyync
     * yang sama dengan tombol kartu menggerakkan overlay
     * native di atas WebView, jadi panel Pengaturan -> Umum
     * berjalan tertutup di latar belakang. Dobel-tap ditolak;
     * state dibersihkan pada sukses/gagal/timeout/batal
     * (pindah akun/keluar workspace membatalkan sync).
     */
    private fun syncQuotaFromWorkspace(
        account: MuseAccount,
        webView: android.webkit.WebView
    ) {
        if (account.id in syncingQuotaIds) return
        syncingQuotaIds = syncingQuotaIds + account.id
        webViewManager.syncQuotaFromWorkspace(
            account = account,
            webView = webView,
            onCaptured = { captured ->
                syncingQuotaIds = syncingQuotaIds - account.id
                handleUsageCaptured(
                    account.id, captured, showToast = true
                )
            },
            onFailed = { code ->
                syncingQuotaIds = syncingQuotaIds - account.id
                if (code == "cancelled") {
                    return@syncQuotaFromWorkspace
                }
                Toast.makeText(
                    this,
                    "Sync kuota ${account.label} gagal: " +
                        QuotaLogic.manualSyncFailureReason(code),
                    Toast.LENGTH_LONG
                ).show()
            }
        )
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
            previous.weeklyResetAtEpochMs != normalized.weeklyResetAtEpochMs ||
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

        /** Tick cek kesegaran kuota; sync-nya sendiri maks. tiap 15 menit. */
        private const val QUOTA_REFRESH_TICK_MS = 60_000L
    }
}
