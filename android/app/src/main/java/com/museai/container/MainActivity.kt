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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        enableHighRefreshRate()
        configureSystemBars(isHome = true)

        accountRepository = AccountRepository(this)
        telemetryCollector = TelemetryCollector(this)
        accounts = accountRepository.loadAccounts()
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
            MuseVaultTheme {
                val activeAccount = accounts.firstOrNull { it.id == activeAccountId }

                // Badge launcher selalu sinkron dengan unread akun
                // yang tidak dibisukan, apa pun jalur perubahannya.
                LaunchedEffect(accounts) {
                    MuseNotificationHelper.syncLauncherBadge(
                        this@MainActivity,
                        AccountStatsLogic.totalUnreadUnmuted(
                            accounts.map { it.unreadCount to it.muted }
                        )
                    )
                }

                LaunchedEffect(activeAccountId, selectedHomeTab) {
                    configureSystemBars(isHome = activeAccountId == null)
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
                        onCloseAllWarmTabs = { closeAllWarmTabs() }
                    )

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
                                onIncomingMessage = { _ ->
                                    // Sinyal balasan terdeteksi (pesan asisten
                                    // baru / Notification web, sudah di-dedupe
                                    // di JS). Isi pesan tidak diteruskan.
                                    // Balasan hari ini selalu dihitung; unread
                                    // + notifikasi hanya bila akun tidak sedang
                                    // dibuka, dan notifikasi ditekan bila mute.
                                    val isForegroundAccount = activeAccountId == account.id
                                    val current = accounts.firstOrNull { it.id == account.id }
                                    updateAccountField(account.id) { item ->
                                        val (replies, dateKey) =
                                            AccountStatsLogic.incrementedReplies(
                                                item.repliesToday,
                                                item.repliesDate,
                                                accountRepository.todayKey()
                                            )
                                        item.copy(
                                            repliesToday = replies,
                                            repliesDate = dateKey,
                                            unreadCount = if (isForegroundAccount) {
                                                item.unreadCount
                                            } else {
                                                item.unreadCount + 1
                                            }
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
                                    updateAccountField(account.id) {
                                        it.copy(
                                            opsDiagnostics = diagnostics,
                                            opsCheckedAtEpochMs =
                                                diagnostics.checkedAtEpochMs
                                        )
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
                        onSyncUsage = { webView ->
                            webViewManager.scanUsageNow(webView)
                        },
                        onWebAction = { testId ->
                            webViewManager.triggerWebAction(activeAccount.id, testId)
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
        if (currentId != null) {
            if (sessionStartElapsedMs == 0L) {
                sessionStartElapsedMs = SystemClock.elapsedRealtime()
            }
            webViewManager.resumeActiveWebView(currentId)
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
    private fun configureSystemBars(isHome: Boolean) {
        if (isHome) {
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
        webViewManager.pauseAllWebViews()
        activeAccountId = null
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
    }

    private fun createAndOpenAccount(label: String, accentId: String) {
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
