package com.museai.container

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.DownloadManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.view.View
import android.view.ViewGroup
import android.net.http.SslError
import android.os.Handler
import android.os.Looper
import android.os.Message
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.GeolocationPermissions
import android.webkit.PermissionRequest
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceResponse
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebStorage
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.museai.container.ui.MuseAccount
import com.museai.container.ui.MuseUsageQuota
import com.museai.container.ui.OpsDiagnostics
import org.json.JSONObject
import java.io.File
import java.util.Collections
import java.util.WeakHashMap

class MuseWebViewManager {
    private val cachedWebViews = LinkedHashMap<String, WebView>(4, 0.75f, true)
    private val progressCallbacks = mutableMapOf<String, (Int) -> Unit>()
    private val usageCallbacks = mutableMapOf<String, (MuseUsageQuota, Boolean) -> Unit>()
    private val syncFailedCallbacks = mutableMapOf<String, () -> Unit>()
    private val rendererGoneCallbacks = mutableMapOf<String, () -> Unit>()
    private val identityCallbacks = mutableMapOf<String, (String) -> Unit>()
    private val sessionStatusCallbacks = mutableMapOf<String, (String?, String?, Boolean) -> Unit>()
    private val incomingMessageCallbacks = mutableMapOf<String, (String) -> Unit>()
    private val approvalsCallbacks = mutableMapOf<String, (Int?) -> Unit>()
    private val scheduledTasksCallbacks = mutableMapOf<String, (List<String>) -> Unit>()
    private val emailCallbacks = mutableMapOf<String, (String) -> Unit>()
    private val opsDiagnosticsCallbacks =
        mutableMapOf<String, (OpsDiagnostics) -> Unit>()
    /** Status warm + alasan reload tertunda per akun (generik saja). */
    private val warmStateCallbacks =
        mutableMapOf<String, (warm: Boolean, reason: String, checkedAt: Long) -> Unit>()
    private val pageErrorCallbacks =
        mutableMapOf<String, (host: String, path: String, code: String, at: Long) -> Unit>()
    private val lastPageErrorAt = mutableMapOf<String, Pair<String, Long>>()
    private val lastOpsDiagnostics = mutableMapOf<String, OpsDiagnostics>()
    // Keadaan penyegaran akun warm background. Signature hanya hash
    // generik dari JS (route/jumlah/identitas node ter-hash), bukan
    // isi chat atau ID route.
    private val lastBackgroundDomSignature = mutableMapOf<String, String>()
    private val lastBackgroundDomChangedAt = mutableMapOf<String, Long>()
    private val lastBackgroundReloadAt = mutableMapOf<String, Long>()
    private val pendingBackgroundReloadSignature =
        mutableMapOf<String, String>()
    private val pendingBackgroundReloadAt = mutableMapOf<String, Long>()
    private val lastPageFinishedAt = mutableMapOf<String, Long>()
    // Prioritas warm: akun ter-pin dipertahankan; eviction memilih
    // non-pin yang paling lama tidak dibuka/dipakai lebih dulu.
    private var pinnedAccountIds: Set<String> = emptySet()
    private val lastWarmUsedAt = mutableMapOf<String, Long>()
    private val lastReloadDeferReason = mutableMapOf<String, String>()
    /** Kapasitas warm adaptif (3-5) menurut RAM; di-resolve dari Context. */
    private var resolvedWarmCapacity = 3

    val warmCapacity: Int
        get() = resolvedWarmCapacity

    /** Sinkronkan daftar akun ter-pin dari UI (pin berubah sewaktu-waktu). */
    fun updatePinnedAccountIds(ids: Set<String>) {
        pinnedAccountIds = ids
    }

    /** Tentukan kapasitas warm dari RAM perangkat; aman dipanggil ulang. */
    fun resolveWarmCapacity(context: Context): Int {
        val activityManager = context.getSystemService(
            Context.ACTIVITY_SERVICE
        ) as? ActivityManager
        val totalRam = runCatching {
            val info = ActivityManager.MemoryInfo()
            activityManager?.getMemoryInfo(info)
            info.totalMem
        }.getOrDefault(0L)
        resolvedWarmCapacity = WarmWebViewLogic.capacityForTotalRam(
            totalRamBytes = totalRam,
            isLowRamDevice = activityManager?.isLowRamDevice == true
        )
        return resolvedWarmCapacity
    }

    /**
     * Catat status warm + alasan reload tertunda dan kabari UI.
     * checkedAt hanya maju untuk akun warm yang benar-benar dipolling;
     * akun evicted mempertahankan waktu dicek terakhirnya sebagai bukti
     * polling berhenti untuknya.
     */
    private fun notifyWarmState(
        accountId: String,
        warm: Boolean,
        reason: String,
        checkedAt: Long = System.currentTimeMillis()
    ) {
        val cleanReason = OpsDiagnosticsLogic
            .sanitizeReloadDeferReason(reason)
        if (cleanReason.isNotEmpty()) {
            lastReloadDeferReason[accountId] = cleanReason
        }
        lastOpsDiagnostics[accountId]?.let { previous ->
            lastOpsDiagnostics[accountId] = previous.copy(
                replyWarm = warm,
                replyReloadDeferReason = cleanReason.ifEmpty {
                    previous.replyReloadDeferReason
                },
                replyCheckedAtEpochMs = if (warm) {
                    maxOf(previous.replyCheckedAtEpochMs, checkedAt)
                } else {
                    previous.replyCheckedAtEpochMs
                }
            )
        }
        warmStateCallbacks[accountId]?.invoke(warm, cleanReason, checkedAt)
    }

    /**
     * WebView yang dokumen aktifnya sudah dipasangi script observer
     * + helper. Direset di onPageStarted (dokumen baru), sehingga
     * pindah tab tidak mengevaluasi ulang script besar yang sama.
     */
    private val scriptInjectedWebViews: MutableSet<WebView> =
        Collections.newSetFromMap(WeakHashMap())
    private var appContext: Context? = null

    /**
     * Akun yang sedang foreground menurut native. Ini sumber
     * kebenaran status akun aktif: visibilityState WebView
     * detached tidak selalu berubah saat pindah tab, jadi JS
     * tidak boleh mengandalkannya sendirian untuk badge.
     */
    private var foregroundAccountId: String? = null

    /**
     * Polling native berkala untuk akun warm detached: timer JS
     * halaman hidden/detached bisa ditahan WebView walau tidak
     * di-onPause, jadi native memanggil fungsi deteksi balasan
     * secara ringan selama aplikasi foreground.
     */
    private val replyPollHandler = Handler(Looper.getMainLooper())
    private var replyPollingForeground = false
    private var replyPollScheduled = false
    private val replyPollRunnable = object : Runnable {
        override fun run() {
            replyPollScheduled = false
            if (!replyPollingForeground) return
            pollWarmReplyDetection()
            scheduleReplyPoll()
        }
    }

    private fun scheduleReplyPoll() {
        if (!replyPollingForeground || replyPollScheduled) return
        replyPollScheduled = true
        replyPollHandler.postDelayed(replyPollRunnable, REPLY_POLL_INTERVAL_MS)
    }

    private fun pollWarmReplyDetection() {
        // Semua WebView warm yang masih hidup dipolling (kapasitas
        // adaptif 3-5 menurut RAM). Snapshot daftar dulu agar eviction
        // di tengah polling tidak mengganggu iterasi; kegagalan satu
        // akun tidak menghentikan akun lain.
        cachedWebViews.entries.toList().forEach { (accountId, webView) ->
            runCatching {
                if (cachedWebViews[accountId] !== webView) {
                    return@runCatching
                }
                webView.resumeTimers()
                webView.onResume()
                val url = webView.url.orEmpty()
                if (!url.contains("muse.ai", ignoreCase = true)) {
                    notifyWarmState(accountId, warm = true, reason = "loading")
                    return@runCatching
                }
                if (webView !in scriptInjectedWebViews) {
                    notifyWarmState(accountId, warm = true, reason = "loading")
                    webView.evaluateJavascript(USAGE_OBSERVER_JS) {
                        scriptInjectedWebViews.add(webView)
                        applyReplyForegroundState(webView, accountId)
                    }
                    injectHelperScripts(webView)
                    return@runCatching
                }
                // Panel status (approval/jadwal) dibaca juga untuk
                // akun background: observer panel JS berhenti saat
                // halaman hidden, padahal panel bisa muncul di
                // route list saat akun ditinggalkan.
                webView.evaluateJavascript(
                    "window.__museDetectPanelState && " +
                        "window.__museDetectPanelState()",
                    null
                )
                if (foregroundAccountId == accountId) {
                    notifyWarmState(
                        accountId, warm = true, reason = "foreground"
                    )
                    webView.evaluateJavascript(
                        "window.__musePollReplyDetection && " +
                            "window.__musePollReplyDetection()",
                        null
                    )
                    return@runCatching
                }
                // Halaman detached sering tidak menerima update
                // live. Bangunkan listener halaman, periksa observer
                // sekarang dan sesaat lagi, lalu probe signature DOM
                // + keamanan reload. Event ini tidak mengubah
                // visibilityState asli; status background tetap dari
                // native. Hasil probe mencatat waktu dicek terbaru
                // + alasan reload tertunda untuk akun ini.
                webView.evaluateJavascript(BACKGROUND_WAKE_JS, null)
                webView.evaluateJavascript(
                    "window.__museBackgroundRefreshProbe ? " +
                        "window.__museBackgroundRefreshProbe() : null"
                ) { raw ->
                    handleBackgroundRefreshProbe(accountId, webView, raw)
                }
            }
        }
    }

    /**
     * Reload ringan akun warm background bila signature DOM tidak
     * berubah >=90 detik. Hanya route chat/list dan hanya bila JS
     * menyatakan aman (tanpa draft/upload/progress/generating).
     * Akun foreground tidak pernah masuk jalur ini.
     */
    private fun handleBackgroundRefreshProbe(
        accountId: String,
        webView: WebView,
        raw: String?
    ) {
        if (!replyPollingForeground ||
            foregroundAccountId == accountId ||
            cachedWebViews[accountId] !== webView
        ) return
        val probe = runCatching {
            val jsonText = org.json.JSONArray("[" + (raw ?: "null") + "]")
                .optString(0, "")
            if (jsonText.isEmpty() || jsonText == "null") null
            else JSONObject(jsonText)
        }.getOrNull()
        if (probe == null) {
            // Probe gagal/kosong tetap dicatat sebagai dicek agar
            // diagnostik membedakan "warm tapi probe gagal" dari
            // "tidak dipolling sama sekali" (evicted).
            notifyWarmState(accountId, warm = true, reason = "loading")
            return
        }
        val signature = probe.optString("signature", "")
            .takeIf { it.matches(Regex("[A-Za-z0-9_\\-]{1,64}")) }
        if (signature == null) {
            notifyWarmState(accountId, warm = true, reason = "loading")
            return
        }
        val routeType = OpsDiagnosticsLogic.sanitizeReplyRouteType(
            probe.optString("routeType", "")
        )
        val safeToReload = probe.optBoolean("safeToReload", false)
        val reloadBlockReason = OpsDiagnosticsLogic
            .sanitizeReloadDeferReason(
                probe.optString("reloadBlockReason", "")
            )
        val observerInstalled = probe.optBoolean("observerInstalled", false)
        val assistantCount = probe.optInt("assistantCount", 0)
        val unreadTotal = maxOf(
            probe.optInt("unreadTotal", 0),
            probe.optInt("titleUnread", 0)
        )
        val now = System.currentTimeMillis()

        val pendingSignature = pendingBackgroundReloadSignature[accountId]
        val pendingAt = pendingBackgroundReloadAt[accountId] ?: 0L
        if (pendingSignature != null) {
            val finishedAt = lastPageFinishedAt[accountId] ?: 0L
            val settled = finishedAt > pendingAt &&
                now - finishedAt >= BACKGROUND_RELOAD_SETTLE_MS &&
                observerInstalled &&
                (routeType == "chat" || routeType == "list") &&
                (assistantCount > 0 || unreadTotal > 0)
            if (!settled) {
                notifyWarmState(
                    accountId, warm = true, reason = "reloaded",
                    checkedAt = now
                )
                return
            }
            pendingBackgroundReloadSignature.remove(accountId)
            pendingBackgroundReloadAt.remove(accountId)
            lastBackgroundDomSignature[accountId] = signature
            lastBackgroundDomChangedAt[accountId] = now
            // DOM sesudah reload berbeda dari DOM basi sebelum
            // reload: ada balasan yang baru termuat. Bila indikator
            // unread terbaca, rekonsiliasi diagnostik yang menetapkan
            // badge; delta di sini hanya untuk indikator 0 agar
            // tidak dobel hitung.
            if (signature != pendingSignature && unreadTotal == 0) {
                incomingMessageCallbacks[accountId]?.invoke("1")
            }
            notifyWarmState(
                accountId, warm = true, reason = "reloaded",
                checkedAt = now
            )
            return
        }

        val previousSignature = lastBackgroundDomSignature[accountId]
        if (previousSignature != signature) {
            lastBackgroundDomSignature[accountId] = signature
            lastBackgroundDomChangedAt[accountId] = now
            notifyWarmState(
                accountId, warm = true, reason = "not_due",
                checkedAt = now
            )
            return
        }
        val unchangedSince = lastBackgroundDomChangedAt[accountId]
            ?: now.also { lastBackgroundDomChangedAt[accountId] = it }
        val lastReloadAt = lastBackgroundReloadAt[accountId] ?: 0L
        if (now - unchangedSince < BACKGROUND_RELOAD_INTERVAL_MS ||
            now - lastReloadAt < BACKGROUND_RELOAD_INTERVAL_MS ||
            !safeToReload ||
            (routeType != "chat" && routeType != "list")
        ) {
            // Alasan generik kenapa reload tertunda: route lain,
            // draft/upload/generating dari JS, atau belum waktunya.
            val reason = when {
                routeType != "chat" && routeType != "list" -> "route"
                !safeToReload -> reloadBlockReason.ifEmpty { "draft" }
                else -> "not_due"
            }
            notifyWarmState(
                accountId, warm = true, reason = reason,
                checkedAt = now
            )
            return
        }

        pendingBackgroundReloadSignature[accountId] = signature
        pendingBackgroundReloadAt[accountId] = now
        lastBackgroundReloadAt[accountId] = now
        lastBackgroundDomChangedAt[accountId] = now
        scriptInjectedWebViews.remove(webView)
        // Catat waktu reload ke diagnostik yang sudah ada; sesudah
        // reload observer memasang lagi dan bridge ikut menyertakan
        // timestamp ini pada diagnostik berikutnya.
        lastOpsDiagnostics[accountId]?.let { previous ->
            val updated = previous.copy(
                replyBackgroundReloadAtEpochMs = now,
                replyWarm = true,
                replyReloadDeferReason = "reloaded",
                replyCheckedAtEpochMs = maxOf(
                    previous.replyCheckedAtEpochMs, now
                )
            )
            lastOpsDiagnostics[accountId] = updated
            opsDiagnosticsCallbacks[accountId]?.invoke(updated)
        }
        notifyWarmState(
            accountId, warm = true, reason = "reloaded",
            checkedAt = now
        )
        webView.reload()
    }

    /** Terapkan status foreground native ke observer JS satu akun. */
    private fun applyReplyForegroundState(webView: WebView, accountId: String) {
        val functionName = if (foregroundAccountId == accountId) {
            "__museMarkReplyForeground"
        } else {
            "__museMarkReplyBackground"
        }
        runCatching {
            webView.evaluateJavascript(
                "window.$functionName && window.$functionName()",
                null
            )
        }
    }

    /**
     * Tetapkan akun foreground (null = dashboard). Semua WebView
     * warm diberi tahu eksplisit; akun lain dianggap background
     * walau visibilityState halamannya masih "visible".
     */
    fun setForegroundAccount(accountId: String?) {
        foregroundAccountId = accountId
        if (accountId != null) {
            lastWarmUsedAt[accountId] = System.currentTimeMillis()
            pendingBackgroundReloadSignature.remove(accountId)
            pendingBackgroundReloadAt.remove(accountId)
        } else {
            val now = System.currentTimeMillis()
            cachedWebViews.keys.forEach {
                lastBackgroundDomChangedAt.putIfAbsent(it, now)
            }
        }
        cachedWebViews.entries.toList().forEach { (id, webView) ->
            webView.post {
                runCatching {
                    webView.resumeTimers()
                    webView.onResume()
                    applyReplyForegroundState(webView, id)
                }
            }
        }
    }

    /**
     * Akun ditinggalkan (pindah tab/dashboard): ambil baseline
     * balasan tepat saat itu tanpa masa suppress, agar balasan
     * pertama sesudahnya tidak tertelan baseline.
     */
    fun markAccountBackground(accountId: String) {
        if (foregroundAccountId == accountId) {
            foregroundAccountId = null
        }
        lastBackgroundDomChangedAt.putIfAbsent(
            accountId, System.currentTimeMillis()
        )
        val webView = cachedWebViews[accountId] ?: return
        webView.post {
            runCatching {
                webView.resumeTimers()
                webView.onResume()
                applyReplyForegroundState(webView, accountId)
            }
        }
    }

    fun setAccountEventCallbacks(
        accountId: String,
        onIdentityDetected: (String) -> Unit,
        onSessionStatus: (vmState: String?, vmName: String?, expired: Boolean) -> Unit,
        onIncomingMessage: (String) -> Unit,
        onApprovalsUpdated: (Int?) -> Unit,
        onScheduledTasksUpdated: (List<String>) -> Unit,
        onEmailDetected: (String) -> Unit = {},
        onOpsDiagnostics: (OpsDiagnostics) -> Unit = {},
        onPageError: (host: String, path: String, code: String, at: Long) -> Unit = { _, _, _, _ -> },
        onWarmStateChanged: (warm: Boolean, reason: String, checkedAt: Long) -> Unit =
            { _, _, _ -> }
    ) {
        identityCallbacks[accountId] = onIdentityDetected
        sessionStatusCallbacks[accountId] = onSessionStatus
        incomingMessageCallbacks[accountId] = onIncomingMessage
        approvalsCallbacks[accountId] = onApprovalsUpdated
        scheduledTasksCallbacks[accountId] = onScheduledTasksUpdated
        emailCallbacks[accountId] = onEmailDetected
        opsDiagnosticsCallbacks[accountId] = onOpsDiagnostics
        pageErrorCallbacks[accountId] = onPageError
        warmStateCallbacks[accountId] = onWarmStateChanged
    }

    /**
     * Catat error halaman untuk diagnostik: hanya host + pathname
     * tersanitasi + kode generik. Query/token/isi tidak disimpan.
     * Error konsol tidak menimpa error jaringan yang masih segar.
     */
    private fun recordPageError(accountId: String, url: String?, code: String) {
        val uri = runCatching { Uri.parse(url.orEmpty()) }.getOrNull() ?: return
        val host = OpsDiagnosticsLogic.sanitizeErrorHost(uri.host)
        val path = OpsDiagnosticsLogic.sanitizeErrorPath(uri.path ?: "/")
        val cleanCode = OpsDiagnosticsLogic.sanitizeErrorCode(code)
        if (cleanCode.isEmpty()) return
        val now = System.currentTimeMillis()
        val key = "$cleanCode|$host|$path"
        val previous = lastPageErrorAt[accountId]
        if (previous != null && previous.first == key &&
            now - previous.second < 10_000L
        ) return
        if (cleanCode == "CONSOLE_ERROR" && previous != null &&
            now - previous.second < 30_000L
        ) return
        lastPageErrorAt[accountId] = key to now
        pageErrorCallbacks[accountId]?.invoke(host, path, cleanCode, now)
    }

    fun triggerWebAction(accountId: String, testId: String): Boolean {
        val webView = cachedWebViews[accountId] ?: return false
        val safeId = JSONObject.quote(testId)
        webView.post {
            webView.evaluateJavascript(
                "(function(){var el=document.querySelector('[data-testid='+$safeId+']');if(el){el.click();return true;}return false;})()",
                null
            )
        }
        return true
    }

    val isMultiProfileSupported: Boolean
        get() = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    val warmAccountIds: Set<String>
        get() = cachedWebViews.keys.toSet()

    val warmCount: Int
        get() = cachedWebViews.size

    fun accountsWithCookies(accountIds: List<String>): Set<String> {
        if (!isMultiProfileSupported) return emptySet()
        val store = ProfileStore.getInstance()
        return buildSet {
            accountIds.forEach { id ->
                val hasCookie = runCatching {
                    store.getProfile(id)?.cookieManager?.hasCookies() == true
                }.getOrDefault(false)
                if (hasCookie) add(id)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    fun getOrCreateWebView(
        context: Context,
        account: MuseAccount,
        onProgressChanged: (Int) -> Unit,
        onUsageCaptured: (MuseUsageQuota, isManual: Boolean) -> Unit,
        onUsageSyncFailed: () -> Unit,
        onRendererGone: () -> Unit,
        onShowFileChooser: (
            filePathCallback: ValueCallback<Array<Uri>>,
            fileChooserParams: WebChromeClient.FileChooserParams
        ) -> Boolean
    ): WebView {
        appContext = context.applicationContext
        resolveWarmCapacity(context)
        // Status pin akun yang dibuka selalu segar; daftar pin akun
        // lain disinkronkan UI lewat updatePinnedAccountIds.
        pinnedAccountIds = if (account.pinned) {
            pinnedAccountIds + account.id
        } else {
            pinnedAccountIds - account.id
        }
        lastWarmUsedAt[account.id] = System.currentTimeMillis()
        // Factory workspace hanya dipanggil untuk akun aktif.
        foregroundAccountId = account.id
        pendingBackgroundReloadSignature.remove(account.id)
        pendingBackgroundReloadAt.remove(account.id)
        progressCallbacks[account.id] = onProgressChanged
        usageCallbacks[account.id] = onUsageCaptured
        syncFailedCallbacks[account.id] = onUsageSyncFailed
        rendererGoneCallbacks[account.id] = onRendererGone
        // WebView warm akun lain SENGAJA tidak di-onPause saat
        // pindah tab. onPause menghentikan timer/observer JS
        // halaman itu, sehingga balasan baru tidak pernah sampai
        // ke bridge dan badge tab tidak naik. Kapasitas warm
        // adaptif 3-5 menurut RAM, akun ter-pin diprioritaskan;
        // semuanya dipause hanya saat activity background.

        cachedWebViews[account.id]?.let { existing ->
            (existing.parent as? ViewGroup)?.removeView(existing)
            existing.post {
                existing.resumeTimers()
                existing.onResume()
                applyReplyForegroundState(existing, account.id)
                existing.requestLayout()
                existing.invalidate()
                if (existing.url.isNullOrBlank() || existing.url == "about:blank") {
                    existing.loadUrl(account.targetUrl)
                } else {
                    injectHelperScripts(existing)
                    existing.evaluateJavascript("window.__museSyncUsageNow && window.__museSyncUsageNow(false)", null)
                }
            }
            return existing
        }

        evictOldestWarmIfNeeded(exceptId = account.id)

        if (isMultiProfileSupported) {
            ProfileStore.getInstance().getOrCreateProfile(account.id)
        }

        val webView = WebView(context).apply {
            // Assign isolated profile immediately before touching WebSettings or navigation
            configureIsolatedProfile(this, account.id)

            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            setBackgroundColor(0xFF060A07.toInt())
            isVerticalScrollBarEnabled = true
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS

            addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                override fun onViewAttachedToWindow(v: View) {
                    val wv = v as? WebView ?: return
                    nudgeWebViewPaint(wv)
                }

                override fun onViewDetachedFromWindow(v: View) {
                    // Detach terjadi setiap pindah tab/dashboard.
                    // Jangan onPause di sini: akun warm non-aktif
                    // harus tetap bisa menerima sinyal balasan baru
                    // selama aplikasi foreground.
                }
            })

            configureWebSettings(this)

            addJavascriptInterface(MuseUsageBridge(account.id), "MuseContainerBridge")

            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView?,
                    request: WebResourceRequest?
                ): Boolean {
                    val uri = request?.url ?: return false
                    val scheme = uri.scheme?.lowercase() ?: return false
                    if (scheme == "https" || scheme == "http") {
                        return false
                    }
                    // blob:/data: boleh dimuat WebView sendiri:
                    // Ruang/Galeri (Space) dapat dirender dari dokumen
                    // blob/data. Unduhan blob tetap ditangkap
                    // DownloadListener + bridge klik anchor.
                    if (scheme == "blob" || scheme == "data" ||
                        scheme == "about"
                    ) {
                        return false
                    }
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                    }
                    return true
                }

                override fun onPageStarted(
                    view: WebView?,
                    url: String?,
                    favicon: android.graphics.Bitmap?
                ) {
                    super.onPageStarted(view, url, favicon)
                    if (view != null) scriptInjectedWebViews.remove(view)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    lastPageFinishedAt[account.id] =
                        System.currentTimeMillis()
                    if (view != null && url?.contains("muse.ai", ignoreCase = true) == true &&
                        view !in scriptInjectedWebViews
                    ) {
                        view.evaluateJavascript(USAGE_OBSERVER_JS) {
                            scriptInjectedWebViews.add(view)
                            // Script baru default foreground; koreksi
                            // segera bila dokumen ini milik akun warm
                            // yang sedang ditinggalkan.
                            applyReplyForegroundState(view, account.id)
                        }
                        injectHelperScripts(view)
                    }
                }

                override fun onReceivedError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    error: WebResourceError?
                ) {
                    super.onReceivedError(view, request, error)
                    if (request?.isForMainFrame == true) {
                        recordPageError(
                            account.id,
                            request.url?.toString(),
                            "ERR_${error?.errorCode ?: 0}"
                        )
                    }
                }

                override fun onReceivedHttpError(
                    view: WebView?,
                    request: WebResourceRequest?,
                    errorResponse: WebResourceResponse?
                ) {
                    super.onReceivedHttpError(view, request, errorResponse)
                    val status = errorResponse?.statusCode ?: 0
                    if (status >= 400) {
                        recordPageError(
                            account.id,
                            request?.url?.toString(),
                            "HTTP_$status"
                        )
                    }
                }

                override fun onReceivedSslError(
                    view: WebView?,
                    handler: SslErrorHandler?,
                    error: SslError?
                ) {
                    // Jangan longgarkan TLS: batalkan, catat kodenya.
                    handler?.cancel()
                    recordPageError(
                        account.id,
                        error?.url,
                        "SSL_${error?.primaryError ?: 0}"
                    )
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    // Callback diambil sebelum destroy membersihkannya.
                    val rendererGone = rendererGoneCallbacks[account.id]
                    destroyWebView(
                        account.id, clearCache = false,
                        notWarmReason = "evicted"
                    )
                    rendererGone?.invoke()
                    return true
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progressCallbacks[account.id]?.invoke(newProgress)
                }

                override fun onCreateWindow(
                    view: WebView?,
                    isDialog: Boolean,
                    isUserGesture: Boolean,
                    resultMsg: Message?
                ): Boolean {
                    // Popup/target=_blank (termasuk dari Ruang) dibuka
                    // di WebView akun yang sama, profil yang sama.
                    val parent = view ?: return false
                    val popup = WebView(context).apply {
                        configureIsolatedProfile(this, account.id)
                        configureWebSettings(this)
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(
                                popupView: WebView?,
                                request: WebResourceRequest?
                            ): Boolean {
                                val target = request?.url?.toString()
                                if (!target.isNullOrBlank() &&
                                    target != "about:blank"
                                ) {
                                    parent.loadUrl(target)
                                    popupView?.destroy()
                                }
                                return true
                            }

                            override fun onPageStarted(
                                popupView: WebView?,
                                url: String?,
                                favicon: android.graphics.Bitmap?
                            ) {
                                if (!url.isNullOrBlank() &&
                                    url != "about:blank"
                                ) {
                                    parent.loadUrl(url)
                                    popupView?.stopLoading()
                                    popupView?.destroy()
                                }
                            }
                        }
                    }
                    val transport = resultMsg?.obj as?
                        WebView.WebViewTransport ?: return false
                    transport.webView = popup
                    resultMsg.sendToTarget()
                    return true
                }

                override fun onPermissionRequest(request: PermissionRequest?) {
                    // Hanya protected-media untuk origin muse.ai;
                    // kamera/mikrofon/lokasi tetap ditolak.
                    val originHost = runCatching {
                        Uri.parse(request?.origin?.toString().orEmpty()).host
                    }.getOrNull().orEmpty()
                    val allowed = request?.resources?.filter {
                        it == PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID
                    }?.toTypedArray().orEmpty()
                    if ((originHost == "muse.ai" ||
                            originHost.endsWith(".muse.ai")) &&
                        allowed.isNotEmpty()
                    ) {
                        request?.grant(allowed)
                    } else {
                        request?.deny()
                    }
                }

                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: GeolocationPermissions.Callback?
                ) {
                    callback?.invoke(origin, false, false)
                }

                override fun onConsoleMessage(
                    consoleMessage: ConsoleMessage?
                ): Boolean {
                    if (consoleMessage?.messageLevel() ==
                        ConsoleMessage.MessageLevel.ERROR
                    ) {
                        // Pesan konsol tidak disimpan (bisa berisi
                        // data); hanya host/path sumber + kode.
                        recordPageError(
                            account.id,
                            consoleMessage.sourceId(),
                            "CONSOLE_ERROR"
                        )
                    }
                    return true
                }

                override fun onShowFileChooser(
                    webView: WebView?,
                    filePathCallback: ValueCallback<Array<Uri>>?,
                    fileChooserParams: FileChooserParams?
                ): Boolean {
                    if (filePathCallback == null || fileChooserParams == null) {
                        return false
                    }
                    return onShowFileChooser(filePathCallback, fileChooserParams)
                }
            }

            setDownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                enqueueDownload(
                    context = context,
                    profileId = account.id,
                    url = url,
                    userAgent = userAgent,
                    contentDisposition = contentDisposition,
                    mimeType = mimetype
                )
            }
        }

        cachedWebViews[account.id] = webView
        lastWarmUsedAt[account.id] = System.currentTimeMillis()
        notifyWarmState(account.id, warm = true, reason = "loading")
        return webView
    }

    /**
     * Pengaturan WebView standar aplikasi web modern, tanpa
     * melonggarkan keamanan: JS/DOM storage/database aktif,
     * cookie pihak ketiga per profil (di configureIsolatedProfile),
     * service worker bawaan WebView, mixed content ditolak,
     * akses file lokal ditolak (upload lewat content:// tetap bisa),
     * popup/multiple-window didukung, geolocation mati,
     * safe browsing aktif. Token "; wv" dibuang dari UA agar situs
     * tidak memperlakukan sesi sebagai WebView terbatas (versi
     * Chrome dan perangkat tetap apa adanya).
     */
    @SuppressLint("SetJavaScriptEnabled")
    private fun configureWebSettings(webView: WebView) {
        webView.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            cacheMode = WebSettings.LOAD_DEFAULT
            allowFileAccess = false
            allowContentAccess = true
            @Suppress("DEPRECATION")
            allowFileAccessFromFileURLs = false
            @Suppress("DEPRECATION")
            allowUniversalAccessFromFileURLs = false
            mediaPlaybackRequiresUserGesture = false
            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            useWideViewPort = true
            loadWithOverviewMode = true
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            setGeolocationEnabled(false)
            safeBrowsingEnabled = true
            textZoom = 100
            userAgentString = userAgentString
                .replace("; wv", "")
                .replace(" wv)", ")")
        }
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.setNetworkAvailable(true)
    }

    /**
     * Injeksi script bantu v2.0.0 (masing-masing ber-guard sendiri
     * sehingga aman dievaluasi berulang): pembaca email konteks akun,
     * Enter = baris baru, dan penangkap unduhan blob:.
     */
    private fun injectHelperScripts(webView: WebView) {
        // Sudah terpasang di dokumen ini (mis. kembali dari tab
        // lain): jangan parse ulang script yang sama.
        if (webView in scriptInjectedWebViews) return
        webView.evaluateJavascript(EMAIL_JS, null)
        webView.evaluateJavascript(ENTER_NEWLINE_JS, null)
        webView.evaluateJavascript(DOWNLOAD_BRIDGE_JS, null)
    }

    private fun configureIsolatedProfile(webView: WebView, profileId: String) {
        if (isMultiProfileSupported) {
            val profile = ProfileStore.getInstance().getOrCreateProfile(profileId)
            WebViewCompat.setProfile(webView, profileId)
            profile.cookieManager.setAcceptCookie(true)
            profile.cookieManager.setAcceptThirdPartyCookies(webView, true)
        } else {
            val cookieManager = CookieManager.getInstance()
            cookieManager.setAcceptCookie(true)
            cookieManager.setAcceptThirdPartyCookies(webView, true)
        }
    }

    private fun enqueueDownload(
        context: Context,
        profileId: String,
        url: String,
        userAgent: String,
        contentDisposition: String,
        mimeType: String
    ) {
        // blob: — DownloadManager tidak bisa mengambilnya; isi file
        // masih hidup di halaman, ambil lewat JS lalu kirim ke bridge
        // (pola v0.29). Nama file dari anchor terakhir yang diklik.
        if (url.startsWith("blob:", ignoreCase = true)) {
            val webView = cachedWebViews[profileId]
            if (webView == null) {
                Toast.makeText(context, "Gagal memulai unduhan", Toast.LENGTH_SHORT).show()
                return
            }
            val safeUrl = JSONObject.quote(url)
            webView.post {
                webView.evaluateJavascript(
                    "(function(){var a=window.__lastAnchor;" +
                        "var n=(a&&a.href===$safeUrl&&a.download)?a.download:'download';" +
                        "if(window.__museFetchAndSend){window.__museFetchAndSend($safeUrl,n);}})();",
                    null
                )
            }
            return
        }

        // data: — isi (base64) sudah ada di URL; validasi lalu simpan.
        if (url.startsWith("data:", ignoreCase = true)) {
            handleDataUrlDownload(context, url)
            return
        }

        val uri = Uri.parse(url)
        val scheme = uri.scheme?.lowercase()
        // HTTPS saja (usesCleartextTraffic=false tetap dipertahankan).
        if (scheme != "https") {
            Toast.makeText(
                context,
                "Unduhan skema $scheme belum didukung langsung.",
                Toast.LENGTH_SHORT
            ).show()
            return
        }

        runCatching {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val cookie = if (isMultiProfileSupported) {
                runCatching { ProfileStore.getInstance().getProfile(profileId) }
                    .getOrNull()
                    ?.cookieManager
                    ?.getCookie(url)
            } else {
                CookieManager.getInstance().getCookie(url)
            }

            val request = DownloadManager.Request(uri).apply {
                setMimeType(mimeType)
                if (!cookie.isNullOrBlank()) {
                    addRequestHeader("Cookie", cookie)
                }
                if (userAgent.isNotBlank()) {
                    addRequestHeader("User-Agent", userAgent)
                }
                setTitle(fileName)
                setDescription("Mengunduh dari Muse AI")
                setNotificationVisibility(
                    DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED
                )
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)
            }

            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            manager.enqueue(request)
            Toast.makeText(context, "Mengunduh $fileName", Toast.LENGTH_SHORT).show()
        }.onFailure {
            Toast.makeText(context, "Gagal memulai unduhan", Toast.LENGTH_SHORT).show()
        }
    }

    /** Simpan unduhan data: (base64) setelah validasi tipe & ukuran. */
    private fun handleDataUrlDownload(context: Context, url: String) {
        val comma = url.indexOf(',')
        if (comma <= 0) {
            Toast.makeText(context, "Download gagal", Toast.LENGTH_SHORT).show()
            return
        }
        val meta = url.substring(5, comma)
        val mimeType = DownloadLogic.normalizeMimeType(meta)
            .ifEmpty { "application/octet-stream" }
        val payload = url.substring(comma + 1)
        val isBase64 = meta.contains(";base64", ignoreCase = true)
        if (!isBase64 ||
            !DownloadLogic.isAllowedMimeType(mimeType) ||
            !DownloadLogic.isBase64WithinLimit(payload.length)
        ) {
            Toast.makeText(
                context,
                "Download ditolak: tipe atau ukuran tidak didukung",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        val bytes = runCatching { Base64.decode(payload, Base64.DEFAULT) }.getOrNull()
        if (bytes == null || !DownloadLogic.isByteCountWithinLimit(bytes.size.toLong())) {
            Toast.makeText(context, "Download gagal", Toast.LENGTH_SHORT).show()
            return
        }
        val fileName = DownloadLogic.sanitizeFilename("download", mimeType)
        val saved = saveBytesToDownloads(context, bytes, fileName, mimeType)
        Toast.makeText(
            context,
            if (saved) "Download selesai: $fileName" else "Download gagal",
            Toast.LENGTH_SHORT
        ).show()
    }

    /**
     * Simpan byte ke Downloads. Android 10+ (API 29+) lewat MediaStore
     * tanpa izin; API 26–28 ke folder Downloads khusus aplikasi
     * (tanpa izin tulis storage publik).
     */
    private fun saveBytesToDownloads(
        context: Context,
        bytes: ByteArray,
        fileName: String,
        mimeType: String
    ): Boolean {
        return runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, mimeType)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val uri = context.contentResolver.insert(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    values
                ) ?: return false
                val written = context.contentResolver.openOutputStream(uri)?.use { output ->
                    output.write(bytes)
                    true
                } ?: false
                if (!written) {
                    runCatching { context.contentResolver.delete(uri, null, null) }
                    return false
                }
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                context.contentResolver.update(uri, values, null, null)
                true
            } else {
                val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS)
                    ?: return false
                if (!dir.exists()) dir.mkdirs()
                File(dir, fileName).outputStream().use { it.write(bytes) }
                true
            }
        }.getOrDefault(false)
    }

    /**
     * Pause semua WebView warm. Hanya dipanggil saat activity
     * masuk background; pindah tab/dashboard tidak mempause akun
     * lain agar badge balasan baru tetap bisa naik.
     */
    fun pauseAllWebViews() {
        replyPollingForeground = false
        replyPollHandler.removeCallbacks(replyPollRunnable)
        replyPollScheduled = false
        cachedWebViews.values.forEach { webView ->
            runCatching { webView.onPause() }
        }
    }

    /**
     * Lanjutkan semua WebView warm saat aplikasi foreground.
     * Akun non-aktif ikut dilanjutkan supaya observer balasannya
     * hidup; akun evicted/tidak warm tetap tidak terdeteksi
     * sampai dibuka lagi (tidak ada push server).
     */
    fun resumeWarmWebViews() {
        replyPollingForeground = true
        cachedWebViews.values.forEach { webView ->
            runCatching {
                webView.resumeTimers()
                webView.onResume()
            }
        }
        // Polling segera saat kembali foreground agar waktu dicek
        // diagnostik tidak menunggu interval berikutnya, lalu
        // lanjutkan jadwal berkala untuk semua akun warm.
        pollWarmReplyDetection()
        scheduleReplyPoll()
    }

    private fun nudgeWebViewPaint(webView: WebView) {
        webView.resumeTimers()
        webView.onResume()
        webView.post {
            webView.requestLayout()
            webView.invalidate()
            webView.evaluateJavascript(
                "(function(){try{requestAnimationFrame(function(){if(document.documentElement){document.documentElement.style.opacity='0.999';requestAnimationFrame(function(){document.documentElement.style.opacity='';});}});}catch(e){}})()",
                null
            )
        }
    }

    /**
     * Eviction kapasitas warm: akun non-pin yang paling lama tidak
     * dipakai keluar lebih dulu, sehingga akun ter-pin tetap warm
     * dan badge-nya tetap terdeteksi. Bila semua kandidat ter-pin,
     * ter-pin tertua tetap keluar (kapasitas batas keras).
     */
    private fun evictOldestWarmIfNeeded(exceptId: String) {
        while (cachedWebViews.size >= resolvedWarmCapacity) {
            val victim = WarmWebViewLogic.chooseEvictionVictim(
                candidates = cachedWebViews.keys.map { id ->
                    WarmWebViewLogic.Candidate(
                        accountId = id,
                        pinned = id in pinnedAccountIds,
                        lastUsedAtEpochMs = lastWarmUsedAt[id] ?: 0L
                    )
                },
                exceptId = exceptId,
                foregroundId = foregroundAccountId
            ) ?: break
            destroyWebView(
                victim, clearCache = false, notWarmReason = "evicted"
            )
        }
    }

    fun flushAllCookies() {
        if (isMultiProfileSupported) {
            val store = ProfileStore.getInstance()
            cachedWebViews.keys.forEach { id ->
                runCatching { store.getProfile(id)?.cookieManager?.flush() }
            }
        } else {
            runCatching { CookieManager.getInstance().flush() }
        }
    }

    /**
     * Hancurkan WebView warm. clearCache=false (evict tab, tutup
     * aplikasi, renderer gone) mempertahankan cache HTTP profil di
     * disk; cache hanya dibersihkan saat reset/hapus akun.
     */
    fun destroyWebView(
        profileId: String,
        clearCache: Boolean = true,
        notWarmReason: String = "closed"
    ) {
        if (foregroundAccountId == profileId) {
            foregroundAccountId = null
        }
        // Kabari UI sebelum callback dibersihkan: diagnostik akun
        // ini harus menunjukkan warm tidak + alasan evicted/ditutup,
        // dengan waktu dicek terakhir yang tidak bergerak lagi.
        // Di-post agar tidak mengubah state UI di tengah factory
        // workspace yang sedang memicu eviction.
        val warmCallback = warmStateCallbacks[profileId]
        val cleanReason = OpsDiagnosticsLogic
            .sanitizeReloadDeferReason(notWarmReason)
            .ifEmpty { "closed" }
        lastReloadDeferReason[profileId] = cleanReason
        if (warmCallback != null) {
            val checkedAt = System.currentTimeMillis()
            replyPollHandler.post {
                warmCallback.invoke(false, cleanReason, checkedAt)
            }
        }
        progressCallbacks.remove(profileId)
        usageCallbacks.remove(profileId)
        syncFailedCallbacks.remove(profileId)
        rendererGoneCallbacks.remove(profileId)
        identityCallbacks.remove(profileId)
        sessionStatusCallbacks.remove(profileId)
        incomingMessageCallbacks.remove(profileId)
        approvalsCallbacks.remove(profileId)
        scheduledTasksCallbacks.remove(profileId)
        emailCallbacks.remove(profileId)
        opsDiagnosticsCallbacks.remove(profileId)
        pageErrorCallbacks.remove(profileId)
        warmStateCallbacks.remove(profileId)
        lastWarmUsedAt.remove(profileId)
        lastPageErrorAt.remove(profileId)
        lastOpsDiagnostics.remove(profileId)
        lastBackgroundDomSignature.remove(profileId)
        lastBackgroundDomChangedAt.remove(profileId)
        lastBackgroundReloadAt.remove(profileId)
        pendingBackgroundReloadSignature.remove(profileId)
        pendingBackgroundReloadAt.remove(profileId)
        lastPageFinishedAt.remove(profileId)
        val webView = cachedWebViews.remove(profileId) ?: return
        scriptInjectedWebViews.remove(webView)
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.loadUrl("about:blank")
        webView.clearHistory()
        if (clearCache) {
            webView.clearCache(true)
        }
        webView.removeAllViews()
        webView.destroy()
    }

    fun resetOrDeleteProfile(profileId: String) {
        destroyWebView(profileId, clearCache = true)

        if (isMultiProfileSupported) {
            val profileStore = ProfileStore.getInstance()
            val profile = runCatching { profileStore.getProfile(profileId) }.getOrNull()
            if (profile != null) {
                profile.cookieManager.removeAllCookies(null)
                profile.cookieManager.flush()
                profile.webStorage.deleteAllData()
                runCatching { profileStore.deleteProfile(profileId) }
            }
        } else {
            val cookieManager = CookieManager.getInstance()
            cookieManager.removeAllCookies(null)
            cookieManager.flush()
            WebStorage.getInstance().deleteAllData()
        }
    }

    fun destroyAll() {
        foregroundAccountId = null
        replyPollingForeground = false
        replyPollHandler.removeCallbacks(replyPollRunnable)
        replyPollScheduled = false
        val keys = cachedWebViews.keys.toList()
        keys.forEach { destroyWebView(it, clearCache = false) }
    }

    fun scanUsageNow(webView: WebView) {
        if (webView in scriptInjectedWebViews) {
            webView.evaluateJavascript(
                "window.__museSyncUsageNow && window.__museSyncUsageNow(true)",
                null
            )
            return
        }
        webView.evaluateJavascript(USAGE_OBSERVER_JS) {
            scriptInjectedWebViews.add(webView)
            cachedWebViews.entries.firstOrNull { it.value == webView }
                ?.let { applyReplyForegroundState(webView, it.key) }
            webView.evaluateJavascript("window.__museSyncUsageNow && window.__museSyncUsageNow(true)", null)
        }
    }

    private inner class MuseUsageBridge(
        private val accountId: String
    ) {
        @JavascriptInterface
        fun onUsageParsed(jsonPayload: String, isManual: Boolean) {
            val parsed = runCatching {
                val obj = JSONObject(jsonPayload)
                MuseUsageQuota(
                    planName = obj.optString("planName", "").trim(),
                    weeklyUsedPercent = if (obj.has("weeklyUsedPercent") && !obj.isNull("weeklyUsedPercent")) {
                        obj.optInt("weeklyUsedPercent").coerceIn(0, 100)
                    } else {
                        null
                    },
                    weeklyResetText = obj.optString("weeklyResetText", "").trim(),
                    additionalUsedPercent = if (obj.has("additionalUsedPercent") && !obj.isNull("additionalUsedPercent")) {
                        obj.optInt("additionalUsedPercent").coerceIn(0, 100)
                    } else {
                        null
                    },
                    additionalLeftText = obj.optString("additionalLeftText", "").trim(),
                    additionalPermanent = obj.optBoolean("additionalPermanent", false),
                    syncedAtEpochMs = System.currentTimeMillis()
                )
            }.getOrNull() ?: return

            if (parsed.weeklyUsedPercent == null && parsed.additionalUsedPercent == null) return

            val webView = cachedWebViews[accountId]
            if (webView != null) {
                webView.post {
                    usageCallbacks[accountId]?.invoke(parsed, isManual)
                }
            } else {
                usageCallbacks[accountId]?.invoke(parsed, isManual)
            }
        }

        @JavascriptInterface
        fun onSyncFailed() {
            val webView = cachedWebViews[accountId]
            if (webView != null) {
                webView.post {
                    syncFailedCallbacks[accountId]?.invoke()
                }
            } else {
                syncFailedCallbacks[accountId]?.invoke()
            }
        }

        @JavascriptInterface
        fun onIdentityDetected(name: String) {
            val clean = name.trim()
            if (clean.isEmpty()) return
            postToWebView { identityCallbacks[accountId]?.invoke(clean) }
        }

        @JavascriptInterface
        fun onSessionStatus(vmState: String?, vmName: String?, expired: Boolean) {
            // State hanya nilai generik allowlist; nama VM hanya token
            // identifier-ish. Nilai bebas dari halaman tidak diteruskan.
            val rawState = vmState?.trim()?.lowercase().orEmpty()
            val cleanState = rawState.takeIf { it in GENERIC_VM_STATES }
                ?: "unknown"
            val cleanName = OpsDiagnosticsLogic
                .sanitizeToken(vmName, 48)
                .takeIf { it.isNotEmpty() && !it.contains(' ') }
            postToWebView { sessionStatusCallbacks[accountId]?.invoke(cleanState, cleanName, expired) }
        }

        /**
         * Diagnostik ops tersanitasi dari JS (v2.3.3): status HTTP
         * /api/session, nama key tingkat atas (tanpa nilai), penanda
         * DOM kandidat ops, keberadaan panel lama, pathname endpoint
         * same-origin tanpa query/id. Disanitasi ulang
         * ketat di native sebelum diteruskan/disimpan.
         */
        @JavascriptInterface
        fun onOpsDiagnostics(jsonPayload: String) {
            val parsed = runCatching {
                val obj = JSONObject(jsonPayload)
                fun stringList(key: String): List<String> =
                    obj.optJSONArray(key)?.let { arr ->
                        buildList(arr.length()) {
                            for (i in 0 until arr.length()) {
                                add(arr.optString(i, ""))
                            }
                        }
                    } ?: emptyList()
                OpsDiagnosticsLogic.sanitize(
                    checkedAtEpochMs = System.currentTimeMillis(),
                    sessionHttpStatus = if (
                        obj.has("sessionHttpStatus") &&
                        !obj.isNull("sessionHttpStatus")
                    ) {
                        obj.optInt("sessionHttpStatus")
                    } else {
                        null
                    },
                    sessionTopKeys = stringList("sessionTopKeys"),
                    candidateMarkers = stringList("candidateMarkers"),
                    legacyPanelPresent =
                        obj.optBoolean("legacyPanelPresent", false),
                    endpointPaths = stringList("endpointPaths"),
                    trpcProcedures = stringList("trpcProcedures"),
                    replyObserverInstalled =
                        obj.optBoolean("replyObserverInstalled", false),
                    replyAssistantNodeCount = if (
                        obj.has("replyAssistantNodeCount") &&
                        !obj.isNull("replyAssistantNodeCount")
                    ) obj.optInt("replyAssistantNodeCount") else null,
                    replyUnreadIndicatorCount = if (
                        obj.has("replyUnreadIndicatorCount") &&
                        !obj.isNull("replyUnreadIndicatorCount")
                    ) obj.optInt("replyUnreadIndicatorCount") else null,
                    replyUnreadTotalCount = if (
                        obj.has("replyUnreadTotalCount") &&
                        !obj.isNull("replyUnreadTotalCount")
                    ) obj.optInt("replyUnreadTotalCount") else null,
                    replyTitleUnreadCount = if (
                        obj.has("replyTitleUnreadCount") &&
                        !obj.isNull("replyTitleUnreadCount")
                    ) obj.optInt("replyTitleUnreadCount") else null,
                    replyRouteType = obj.optString("replyRouteType", ""),
                    replyCheckedAtEpochMs =
                        obj.optLong("replyCheckedAtEpochMs", 0L),
                    replyLastSignalAtEpochMs =
                        obj.optLong("replyLastSignalAtEpochMs", 0L),
                    replyNetworkEventCount =
                        obj.optInt("replyNetworkEventCount", 0),
                    replyLastNetworkEventAtEpochMs =
                        obj.optLong("replyLastNetworkEventAtEpochMs", 0L),
                    replyBackgroundReloadAtEpochMs = maxOf(
                        obj.optLong("replyBackgroundReloadAtEpochMs", 0L),
                        lastBackgroundReloadAt[accountId] ?: 0L
                    ),
                    replyWarm = accountId in cachedWebViews,
                    replyReloadDeferReason =
                        lastReloadDeferReason[accountId].orEmpty()
                )
            }.getOrNull() ?: return
            lastOpsDiagnostics[accountId] = parsed
            postToWebView { opsDiagnosticsCallbacks[accountId]?.invoke(parsed) }
        }

        @JavascriptInterface
        fun onIncomingMessage(preview: String) {
            // Kontrak baru: JS hanya mengirim delta angka sebagai
            // string. Nilai non-angka apa pun dinormalkan menjadi
            // "1" di sini agar isi chat tidak pernah diteruskan
            // atau disimpan, walau script halaman berubah.
            val delta = AccountStatsLogic.replySignalDelta(preview)
            postToWebView {
                incomingMessageCallbacks[accountId]?.invoke(delta.toString())
            }
        }

        @JavascriptInterface
        fun onApprovalsUpdated(count: Int) {
            // JS mengirim -1 sebagai unknown eksplisit (panel/angka
            // tidak terbaca); native meneruskannya sebagai null.
            val parsed = if (count < 0) null else count
            postToWebView { approvalsCallbacks[accountId]?.invoke(parsed) }
        }

        @JavascriptInterface
        fun onScheduledTasksUpdated(tasksJson: String) {
            val list = runCatching {
                val arr = org.json.JSONArray(tasksJson)
                buildList(arr.length()) {
                    for (i in 0 until arr.length()) {
                        val item = arr.optString(i, "").trim()
                        if (item.isNotEmpty()) add(item)
                    }
                }
            }.getOrDefault(emptyList())
            postToWebView { scheduledTasksCallbacks[accountId]?.invoke(list) }
        }

        /**
         * Email akun dari pemindaian konteks akun (EMAIL_JS).
         * Divalidasi ulang di sisi native; tidak pernah di-log.
         * Keputusan manual-vs-auto ada di pemanggil (MainActivity).
         */
        @JavascriptInterface
        fun onEmailDetected(email: String) {
            val clean = EmailLogic.normalize(email)
            if (!EmailLogic.isPlausibleAutoEmail(clean)) return
            postToWebView { emailCallbacks[accountId]?.invoke(clean) }
        }

        /**
         * Isi file blob: sebagai base64 dari DOWNLOAD_BRIDGE_JS.
         * Berjalan di thread bridge (bukan UI): validasi tipe/ukuran
         * dulu, simpan, lalu Toast lewat thread WebView/UI.
         */
        @JavascriptInterface
        fun onFileData(base64: String, filename: String, mimeType: String) {
            val context = appContext ?: return
            val cleanMime = DownloadLogic.normalizeMimeType(mimeType)
                .ifEmpty { "application/octet-stream" }
            if (!DownloadLogic.isAllowedMimeType(cleanMime) ||
                !DownloadLogic.isBase64WithinLimit(base64.length)
            ) {
                postToWebView {
                    Toast.makeText(
                        context,
                        "Download ditolak: tipe atau ukuran tidak didukung",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                return
            }
            val bytes = runCatching { Base64.decode(base64, Base64.DEFAULT) }.getOrNull()
            if (bytes == null || !DownloadLogic.isByteCountWithinLimit(bytes.size.toLong())) {
                postToWebView {
                    Toast.makeText(context, "Download gagal", Toast.LENGTH_SHORT).show()
                }
                return
            }
            val safeName = DownloadLogic.sanitizeFilename(filename, cleanMime)
            val saved = saveBytesToDownloads(context, bytes, safeName, cleanMime)
            postToWebView {
                Toast.makeText(
                    context,
                    if (saved) "Download selesai: $safeName" else "Download gagal",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

        @JavascriptInterface
        fun onFileError(message: String) {
            val context = appContext ?: return
            // Pesan error dari halaman tidak diteruskan mentah ke UI.
            postToWebView {
                Toast.makeText(context, "Download gagal", Toast.LENGTH_SHORT).show()
            }
        }

        private fun postToWebView(block: () -> Unit) {
            val webView = cachedWebViews[accountId]
            if (webView != null) {
                webView.post(block)
            } else {
                block()
            }
        }
    }

    companion object {
        private const val REPLY_POLL_INTERVAL_MS = 15_000L
        private const val BACKGROUND_RELOAD_INTERVAL_MS = 90_000L
        private const val BACKGROUND_RELOAD_SETTLE_MS = 3_000L

        /**
         * Bangunkan halaman warm background tanpa mengubah status
         * foreground native: event visibility/focus/pageshow/online
         * + pemeriksaan observer sekarang dan 1,5 detik lagi.
         */
        private val BACKGROUND_WAKE_JS = """
            (function() {
              try {
                document.dispatchEvent(new Event('visibilitychange'));
                window.dispatchEvent(new Event('focus'));
                window.dispatchEvent(new Event('pageshow'));
                window.dispatchEvent(new Event('online'));
              } catch (e) {}
              try {
                if (window.__musePollReplyDetection) {
                  window.__musePollReplyDetection();
                  setTimeout(function() {
                    if (window.__musePollReplyDetection) {
                      window.__musePollReplyDetection();
                    }
                  }, 1500);
                }
              } catch (e) {}
            })();
        """.trimIndent()

        /** State VM generik yang boleh diteruskan dari halaman. */
        private val GENERIC_VM_STATES = setOf(
            "live", "running", "active", "online", "ready", "healthy",
            "idle", "busy", "starting", "pending", "sleeping", "stopped",
            "inactive", "offline", "degraded", "error", "failed",
            "expired", "unknown"
        )

        /**
         * Pembaca email akun (v2.0.0, pola email.js Windows v1.2.0 /
         * EMAIL_JS Android v0.29) — best-effort. TIDAK ADA API publik
         * untuk email akun yang login; email biasanya hanya tampil di
         * UI akun muse.ai (menu profil/dialog Settings), jadi script
         * ini memindai HANYA konteks akun tersebut — bukan isi chat —
         * supaya email yang disebut dalam percakapan tidak salah
         * dianggap email akun. Sumber: dialog/menu Settings & profil
         * yang terbuka, atribut title/aria-label elemen akun, dan
         * localStorage/sessionStorage berkunci identitas akun.
         * Tidak ketemu = tidak ada yang dikirim (kartu menampilkan
         * "belum terbaca"). Hasil: MuseContainerBridge.onEmailDetected.
         */
        private val EMAIL_JS = """
            (function() {
              if (window.__museEmailReader) return;
              window.__museEmailReader = true;
              var EMAIL_RE = /[A-Z0-9._%+-]+@[A-Z0-9.-]+\.[A-Z]{2,}/gi;
              var BLOCKED_DOMAINS = [
                'example.com', 'example.org', 'example.net',
                'muse.ai', 'meta.com', 'facebook.com',
                'instagram.com', 'fb.com', 'sentry.io'
              ];
              var BLOCKED_LOCAL = /^(noreply|no-reply|donotreply|support|help|info|admin|postmaster|mailer-daemon)$/i;
              var lastSent = '';
              function isPlausibleEmail(email) {
                var e = String(email || '').trim().toLowerCase();
                if (!e || e.length > 254) return false;
                var parts = e.split('@');
                if (parts.length !== 2) return false;
                if (BLOCKED_LOCAL.test(parts[0])) return false;
                for (var i = 0; i < BLOCKED_DOMAINS.length; i++) {
                  if (parts[1] === BLOCKED_DOMAINS[i] ||
                      parts[1].endsWith('.' + BLOCKED_DOMAINS[i])) return false;
                }
                return true;
              }
              function extractFromText(text) {
                var matches = String(text || '').match(EMAIL_RE) || [];
                for (var i = 0; i < matches.length; i++) {
                  var email = matches[i].replace(/[.,;:)\]]+$/, '');
                  if (isPlausibleEmail(email)) return email;
                }
                return '';
              }
              function extractFromStorageValue(key, value) {
                if (!/(user|account|profile|email|auth|identity|session)/i.test(String(key || ''))) return '';
                return extractFromText(value);
              }
              function scanStorage(storage) {
                try {
                  if (!storage) return '';
                  var limit = Math.min(storage.length, 100);
                  for (var i = 0; i < limit; i++) {
                    var key = storage.key(i);
                    if (!key) continue;
                    if (!/(user|account|profile|email|auth|identity|session)/i.test(key)) continue;
                    var value = storage.getItem(key);
                    if (!value || value.indexOf('@') === -1) continue;
                    var email = extractFromStorageValue(key, value.slice(0, 8192));
                    if (email) return email;
                  }
                } catch (e) {}
                return '';
              }
              function scanStructured() {
                try {
                  var nodes = document.querySelectorAll(
                    'script#__NEXT_DATA__, script[type="application/json"], ' +
                    'script[type="application/ld+json"], meta[content*="@"]'
                  );
                  var nodeLimit = Math.min(nodes.length, 20);
                  for (var i = 0; i < nodeLimit; i++) {
                    var raw = nodes[i].textContent ||
                      (nodes[i].getAttribute ? nodes[i].getAttribute('content') || '' : '');
                    if (!raw || raw.indexOf('@') === -1) continue;
                    if (raw.length > 524288) raw = raw.slice(0, 524288);
                    var re = /\\?"(emailAddress|userEmail|accountEmail|email)\\?"\s*:\s*\\?"([^"\\]+@[^\s"\\]+)\\?"/gi;
                    var m;
                    while ((m = re.exec(raw)) !== null) {
                      var key = String(m[1] || '').toLowerCase();
                      var before = raw.slice(Math.max(0, m.index - 400), m.index);
                      var accountContext =
                        key === 'useremail' || key === 'accountemail' ||
                        /(user|account|profile|identity|session|auth|viewer|currentUser)/i.test(before);
                      if (!accountContext) continue;
                      var email = extractFromText(m[2]);
                      if (email) return email;
                    }
                  }
                  // Data RSC Next.js sering berada di script inline biasa
                  // sebagai string ter-escape. Batasi pada potongan yang
                  // jelas menyebut konteks akun/sesi, bukan isi chat.
                  var scripts = document.querySelectorAll('script:not([src])');
                  var scannedChars = 0;
                  for (var s = 0; s < scripts.length && s < 40; s++) {
                    var text = scripts[s].textContent || '';
                    if (!text || text.indexOf('@') === -1) continue;
                    // Anggaran total pemindaian script inline agar
                    // halaman berat (Ruang/Space) tidak terbebani.
                    if (text.length > 262144) text = text.slice(0, 262144);
                    scannedChars += text.length;
                    if (scannedChars > 1048576) break;
                    if (!/(currentUser|viewer|account|profile|identity|session)/i.test(text)) continue;
                    var sre = /\\?"(emailAddress|userEmail|accountEmail|email)\\?"\s*:\s*\\?"([^"\\]+@[^\s"\\]+)\\?"/gi;
                    var sm;
                    while ((sm = sre.exec(text)) !== null) {
                      var sBefore = text.slice(Math.max(0, sm.index - 400), sm.index);
                      if (!/(user|account|profile|identity|session|auth|viewer|currentUser)/i.test(sBefore) &&
                          !/(useremail|accountemail)/i.test(sm[1])) continue;
                      var sEmail = extractFromText(sm[2]);
                      if (sEmail) return sEmail;
                    }
                  }
                } catch (e) {}
                return '';
              }
              function scanDom() {
                try {
                  var selectors = [
                    '[role="dialog"]',
                    '[role="menu"]',
                    'aside',
                    'nav',
                    'header',
                    '[data-testid*="identity"]',
                    '[data-testid*="profile"]',
                    '[data-testid*="account"]',
                    '[data-testid*="settings"]',
                    '[class*="settings" i]',
                    '[class*="profile" i]',
                    '[class*="account" i]',
                    '[aria-label*="profile" i]',
                    '[aria-label*="account" i]',
                    '[aria-label*="akun" i]',
                    '[title*="@"]',
                    '[data-email*="@"]',
                    '[data-user-email*="@"]'
                  ];
                  var seen = [];
                  for (var s = 0; s < selectors.length; s++) {
                    var els;
                    try { els = document.querySelectorAll(selectors[s]); }
                    catch (e) { continue; }
                    var elLimit = Math.min(els.length, 20);
                    for (var i = 0; i < elLimit; i++) {
                      var el = els[i];
                      if (seen.indexOf(el) !== -1) continue;
                      seen.push(el);
                      // textContent (bukan innerText) agar tidak
                      // memaksa layout; dibatasi ukurannya.
                      var text = [
                        (el.textContent || '').slice(0, 4096),
                        el.getAttribute ? el.getAttribute('title') || '' : '',
                        el.getAttribute ? el.getAttribute('aria-label') || '' : '',
                        el.getAttribute ? el.getAttribute('data-email') || '' : '',
                        el.getAttribute ? el.getAttribute('data-user-email') || '' : ''
                      ].join('\n');
                      if (s < 2 &&
                          !/(e-?mail|account|akun|profile|profil|settings|pengaturan|usage|subscription|langganan)/i.test(text)) {
                        continue;
                      }
                      var email = extractFromText(text);
                      if (email) return email;
                    }
                  }
                } catch (e) {}
                return '';
              }
              var scanTimer = null;
              var scanInterval = null;
              var emailObserver = null;
              var lastScanAt = 0;
              function stopScanning() {
                if (scanInterval) { clearInterval(scanInterval); scanInterval = null; }
                if (scanTimer) { clearTimeout(scanTimer); scanTimer = null; }
                if (emailObserver) { emailObserver.disconnect(); emailObserver = null; }
              }
              function scan() {
                lastScanAt = Date.now();
                var email = scanStructured() || scanDom() ||
                  scanStorage(typeof localStorage !== 'undefined' ? localStorage : null) ||
                  scanStorage(typeof sessionStorage !== 'undefined' ? sessionStorage : null);
                if (!email || email.toLowerCase() === lastSent.toLowerCase()) return false;
                lastSent = email;
                try {
                  if (window.MuseContainerBridge && window.MuseContainerBridge.onEmailDetected) {
                    window.MuseContainerBridge.onEmailDetected(email);
                  }
                } catch (e) {}
                // Email akun profil ini sudah ketemu: berhenti
                // memindai agar tidak membebani halaman berat.
                stopScanning();
                return true;
              }
              function scheduleScan() {
                if (scanTimer) return;
                var wait = Math.max(3000, 15000 - (Date.now() - lastScanAt));
                scanTimer = setTimeout(function() {
                  scanTimer = null;
                  scan();
                }, wait);
              }
              scanInterval = setInterval(function() {
                if (document.visibilityState === 'hidden') return;
                if (Date.now() - lastScanAt < 15000) return;
                scan();
              }, 20000);
              setTimeout(scan, 2500);
              try {
                emailObserver = new MutationObserver(scheduleScan);
                emailObserver.observe(document.body, { childList: true, subtree: true });
              } catch (e) {}
            })();
        """.trimIndent()

        /**
         * Enter di keyboard = baris baru (bukan kirim), pola v0.29.
         * muse.ai web mengirim pesan dengan Enter; script menangkap
         * Enter polos di kolom ketik (capture phase) lalu menyisipkan
         * newline. Dibatasi textarea + contenteditable (kolom chat)
         * supaya Enter di kolom lain tidak diubah. Shift+Enter tetap
         * newline bawaan. Best-effort terhadap struktur halaman.
         */
        private val ENTER_NEWLINE_JS = """
            (function() {
              if (window.__museEnterNewline) return;
              window.__museEnterNewline = true;
              function isComposer(el) {
                if (!el) return false;
                var tag = (el.tagName || '').toLowerCase();
                if (tag === 'textarea') return true;
                if (el.isContentEditable) return true;
                return false;
              }
              function insertNewline(el) {
                try {
                  if (document.execCommand('insertText', false, '\n')) return;
                } catch (e) {}
                if (typeof el.selectionStart === 'number') {
                  var s = el.selectionStart, e2 = el.selectionEnd;
                  el.setRangeText('\n', s, e2, 'end');
                  el.dispatchEvent(new Event('input', {bubbles:true}));
                }
              }
              document.addEventListener('keydown', function(e) {
                if (e.key !== 'Enter' || e.shiftKey || e.ctrlKey || e.metaKey || e.altKey) return;
                if (!isComposer(e.target)) return;
                e.preventDefault();
                e.stopPropagation();
                insertNewline(e.target);
              }, true);
            })();
        """.trimIndent()

        /**
         * Penangkap unduhan blob: (pola v0.29): klik link blob:
         * dicegat, isinya diambil via fetch lalu dikirim base64 ke
         * MuseContainerBridge.onFileData. Ukuran dibatasi di JS dan
         * divalidasi ulang di native (DownloadLogic, maks 25 MB).
         * Link https biasa tidak disentuh (tetap DownloadManager).
         */
        private val DOWNLOAD_BRIDGE_JS = """
            (function() {
              if (window.__museDownloadBridge) return;
              window.__museDownloadBridge = true;
              var MAX_BYTES = 25 * 1024 * 1024;
              document.addEventListener('click', function(e) {
                var a = e.target && e.target.closest ? e.target.closest('a') : null;
                if (a) {
                  window.__lastAnchor = {
                    href: a.getAttribute('href') || '',
                    download: a.getAttribute('download') || ''
                  };
                }
              }, true);
              document.addEventListener('click', function(e) {
                var a = e.target && e.target.closest ? e.target.closest('a') : null;
                if (!a) return;
                var href = a.getAttribute('href') || '';
                if (href.indexOf('blob:') !== 0) return;
                e.preventDefault();
                e.stopPropagation();
                var filename = a.getAttribute('download') || 'download';
                window.__museFetchAndSend(href, filename);
              }, true);
              window.__museFetchAndSend = function(url, filename) {
                fetch(url, { credentials: 'include' }).then(function(r) {
                  if (!r.ok) throw new Error('HTTP ' + r.status);
                  return r.blob();
                }).then(function(blob) {
                  if (blob.size > MAX_BYTES) {
                    window.MuseContainerBridge.onFileError('file terlalu besar');
                    return;
                  }
                  var reader = new FileReader();
                  reader.onloadend = function() {
                    var base64 = String(reader.result || '').split(',')[1] || '';
                    window.MuseContainerBridge.onFileData(
                      base64, filename, blob.type || 'application/octet-stream');
                  };
                  reader.onerror = function() {
                    window.MuseContainerBridge.onFileError('gagal membaca file');
                  };
                  reader.readAsDataURL(blob);
                }).catch(function(err) {
                  window.MuseContainerBridge.onFileError(
                    String(err && err.message || err));
                });
              };
            })();
        """.trimIndent()

        private val USAGE_OBSERVER_JS = """
            (function() {
              if (!location.hostname || location.hostname.indexOf('muse.ai') === -1) return;
              // Sekali per dokumen: evaluasi ulang (pindah tab /
              // scan manual) tidak mem-parse & memasang ulang semua.
              if (window.__museUsageObserverMain) return;
              window.__museUsageObserverMain = true;

              var FALLBACK_SUB_ACTION_ID = '406cd44441421b58cea8309747129141947de9f499';

              // Baca body respons clone maksimal maxBytes lalu
              // batalkan sisanya: respons besar/tidak relevan tidak
              // pernah dimaterialisasi utuh oleh observer.
              function readBoundedText(res, maxBytes) {
                try {
                  if (!res || !res.body || !res.body.getReader) {
                    var len = 0;
                    try {
                      len = parseInt(res.headers.get('content-length') || '0', 10) || 0;
                    } catch (e) {}
                    if (len > maxBytes) return Promise.resolve(null);
                    return res.text().then(function(txt) {
                      return txt && txt.length > maxBytes
                        ? txt.slice(0, maxBytes) : txt;
                    }).catch(function() { return null; });
                  }
                  var reader = res.body.getReader();
                  var decoder = new TextDecoder();
                  var out = '';
                  var total = 0;
                  function step() {
                    return reader.read().then(function(part) {
                      if (part.done) {
                        out += decoder.decode();
                        return out;
                      }
                      total += part.value ? part.value.byteLength : 0;
                      out += decoder.decode(part.value, { stream: true });
                      if (total >= maxBytes) {
                        try { reader.cancel(); } catch (e) {}
                        return out.slice(0, maxBytes);
                      }
                      return step();
                    });
                  }
                  return step().catch(function() { return null; });
                } catch (e) {
                  return Promise.resolve(null);
                }
              }

              function whenIdle(fn, timeoutMs) {
                if (window.requestIdleCallback) {
                  window.requestIdleCallback(fn, { timeout: timeoutMs });
                } else {
                  setTimeout(fn, timeoutMs);
                }
              }

              function parseSubscriptionObject(sub) {
                if (!sub || typeof sub !== 'object') return null;
                var usage = sub.usage || {};
                var weeklyPct = typeof usage.percentUsed === 'number' ? Math.round(usage.percentUsed) : null;
                if (weeklyPct === null && typeof sub.usageRowValueLabel === 'string') {
                  var wm = sub.usageRowValueLabel.match(/(\d{1,3})\s*%/);
                  if (wm) weeklyPct = parseInt(wm[1], 10);
                }

                var resetText = '';
                if (typeof sub.statusSubtitle === 'string' && sub.statusSubtitle.trim()) {
                  resetText = sub.statusSubtitle
                    .replace(/^weekly\s+limit\s+resets?(?:\s+on)?\s+/i, '')
                    .replace(/^resets?(?:\s+on)?\s+/i, '')
                    .trim();
                } else if (typeof usage.resetsAt === 'number' && usage.resetsAt > 0) {
                  try {
                    var d = new Date(usage.resetsAt * 1000);
                    resetText = d.toLocaleDateString('en-US', { month: 'short', day: 'numeric' });
                  } catch (e) {}
                }

                var planName = '';
                if (typeof sub.usageRowLabel === 'string' && sub.usageRowLabel.trim()) {
                  planName = sub.usageRowLabel.trim();
                } else if (sub.tier && typeof sub.tier.name === 'string') {
                  planName = sub.tier.name.trim();
                }

                var addPct = null;
                var addLeft = '';
                if (typeof sub.topupRowValueLabel === 'string' && sub.topupRowValueLabel.trim()) {
                  var am = sub.topupRowValueLabel.match(/(\d{1,3})\s*%\s*used(?:\s*\(([^)]+)\))?/i);
                  if (am) {
                    addPct = parseInt(am[1], 10);
                    if (am[2]) addLeft = am[2].trim();
                  } else {
                    addLeft = sub.topupRowValueLabel.trim();
                  }
                }
                if (addPct === null && typeof sub.topupTotal === 'number' && sub.topupTotal > 0 && typeof sub.topupBalance === 'number') {
                  addPct = Math.max(0, Math.min(100, Math.round((1 - (sub.topupBalance / sub.topupTotal)) * 100)));
                }
                var addPermanent = !!(
                  (typeof sub.topupTotal === 'number' && sub.topupTotal > 0) ||
                  (typeof sub.topupBalance === 'number' && sub.topupBalance > 0) ||
                  (typeof sub.topupRowLabel === 'string' && sub.topupRowLabel.trim())
                );

                if (weeklyPct === null && addPct === null) return null;
                return {
                  planName: planName,
                  weeklyUsedPercent: weeklyPct,
                  weeklyResetText: resetText,
                  additionalUsedPercent: addPct,
                  additionalLeftText: addLeft,
                  additionalPermanent: addPermanent
                };
              }

              function parseRscText(text) {
                if (!text || text.indexOf('"subscription"') === -1) return null;
                if (text.length > 1048576) text = text.slice(0, 1048576);
                var lines = text.split(/\r?\n/);
                var lineLimit = Math.min(lines.length, 400);
                for (var i = 0; i < lineLimit; i++) {
                  var line = lines[i].trim();
                  if (!line || line.length > 262144) continue;
                  if (line.indexOf('"subscription"') === -1 &&
                      line.indexOf('email') === -1) continue;
                  var colonIdx = line.indexOf(':');
                  var jsonPart = colonIdx > 0 && colonIdx <= 4 ? line.slice(colonIdx + 1) : line;
                  if (jsonPart.charAt(0) !== '{') continue;
                  try {
                    var parsed = JSON.parse(jsonPart);
                    if (parsed) emitEmailFromObject(parsed, 0, false);
                    if (parsed && parsed.subscription) {
                      return parseSubscriptionObject(parsed.subscription);
                    }
                  } catch (e) {}
                }
                return null;
              }

              function extractDomUsage() {
                var body = document.body;
                if (!body) return null;
                // textContent tidak memaksa layout seperti innerText.
                var rawText = (body.textContent || '').slice(0, 131072);
                if (!rawText || (rawText.indexOf('% used') === -1 && rawText.indexOf('Weekly limit') === -1)) {
                  return null;
                }

                var lines = rawText.split(/\r?\n/).map(function(s) { return s.trim(); }).filter(Boolean);
                var usageIdx = -1;
                for (var i = 0; i < lines.length; i++) {
                  if (/^usage$/i.test(lines[i])) {
                    usageIdx = i;
                    break;
                  }
                }

                var slice = usageIdx >= 0 ? lines.slice(usageIdx + 1, usageIdx + 24) : lines;
                var endIdx = slice.length;
                for (var j = 0; j < slice.length; j++) {
                  if (/^(language|appearance|meta account|redeem invite code)$/i.test(slice[j])) {
                    endIdx = j;
                    break;
                  }
                }
                var block = slice.slice(0, endIdx);
                var addIdx = -1;
                for (var k = 0; k < block.length; k++) {
                  if (/additional\s+tokens/i.test(block[k])) {
                    addIdx = k;
                    break;
                  }
                }

                var weeklyLines = addIdx >= 0 ? block.slice(0, addIdx) : block;
                var addLines = addIdx >= 0 ? block.slice(addIdx) : [];

                var weeklyText = weeklyLines.join('\n');
                var addText = addLines.join('\n');

                var weeklyPctMatch = weeklyText.match(/(\d{1,3})\s*%\s*used/i);
                var weeklyResetMatch = weeklyText.match(/weekly\s+limit\s+resets?(?:\s+on)?\s+([^\n]+)/i);
                var planName = '';
                for (var p = 0; p < weeklyLines.length; p++) {
                  var line = weeklyLines[p];
                  if (/%|\bweekly\b|\bupgrade\b|\bnever expires\b/i.test(line)) continue;
                  if (line.length >= 2 && line.length <= 36) {
                    planName = line;
                    break;
                  }
                }

                var addPctMatch = addText.match(/(\d{1,3})\s*%\s*used(?:\s*\(([^)]+)\))?/i);
                var addLeftMatch = addText.match(/\(([^)]*(?:left|tokens)[^)]*)\)/i);
                var addPermanent = /never\s+expires/i.test(addText);

                var weeklyPct = weeklyPctMatch ? parseInt(weeklyPctMatch[1], 10) : null;
                var addPct = addPctMatch ? parseInt(addPctMatch[1], 10) : null;
                if (weeklyPct === null && addPct === null) return null;

                return {
                  planName: planName,
                  weeklyUsedPercent: weeklyPct,
                  weeklyResetText: weeklyResetMatch ? weeklyResetMatch[1].trim() : '',
                  additionalUsedPercent: addPct,
                  additionalLeftText: addPctMatch && addPctMatch[2]
                    ? addPctMatch[2].trim()
                    : (addLeftMatch ? addLeftMatch[1].trim() : ''),
                  additionalPermanent: addPermanent
                };
              }

              function emitQuota(parsed, isManual) {
                if (!parsed) return false;
                window.__museQuotaSyncedAt = Date.now();
                var key = JSON.stringify(parsed);
                if (isManual || window.__museLastUsagePayload !== key) {
                  window.__museLastUsagePayload = key;
                  if (window.MuseContainerBridge && window.MuseContainerBridge.onUsageParsed) {
                    window.MuseContainerBridge.onUsageParsed(key, !!isManual);
                  }
                }
                return true;
              }

              function emitEmailFromObject(obj, depth, accountContext, budget) {
                if (!obj || typeof obj !== 'object' || depth > 6) return false;
                if (!budget) budget = { nodes: 1000 };
                if (--budget.nodes < 0) return false;
                var keys = Object.keys(obj);
                if (keys.length > 100) keys = keys.slice(0, 100);
                for (var i = 0; i < keys.length; i++) {
                  var key = keys[i];
                  var value = obj[key];
                  var keyLower = String(key).toLowerCase();
                  var childContext = accountContext ||
                    /(user|account|profile|identity|session|auth|viewer)/i.test(key);
                  if (typeof value === 'string' &&
                      (keyLower === 'email' || keyLower === 'emailaddress' ||
                       keyLower === 'useremail' || keyLower === 'accountemail') &&
                      (childContext || keyLower !== 'email')) {
                    var email = value.trim().toLowerCase();
                    if (/^[a-z0-9._%+-]+@[a-z0-9.-]+\.[a-z]{2,}$/.test(email) &&
                        window.MuseContainerBridge &&
                        window.MuseContainerBridge.onEmailDetected) {
                      window.MuseContainerBridge.onEmailDetected(email);
                      return true;
                    }
                  }
                  if (value && typeof value === 'object' &&
                      emitEmailFromObject(value, depth + 1, childContext, budget)) {
                    return true;
                  }
                }
                return false;
              }

              async function resolveSubscriptionActionId() {
                if (window.__museSubActionId) return window.__museSubActionId;
                // Cache negatif: kegagalan tidak memicu unduh ulang
                // semua chunk JS pada setiap sync berikutnya.
                if (window.__museSubActionMissAt &&
                    Date.now() - window.__museSubActionMissAt < 600000) {
                  return FALLBACK_SUB_ACTION_ID;
                }
                try {
                  var scripts = document.querySelectorAll('script[src*="/_next/static/"]');
                  var scriptLimit = Math.min(scripts.length, 16);
                  for (var i = 0; i < scriptLimit; i++) {
                    var src = scripts[i].src;
                    if (!src) continue;
                    try {
                      var res = await window.__museRawFetch(src, { cache: 'force-cache' });
                      // Cari pola sambil streaming, berhenti begitu
                      // ketemu; chunk besar tidak dimuat utuh.
                      var found = await searchStreamForActionId(res);
                      if (found) {
                        window.__museSubActionId = found;
                        return found;
                      }
                    } catch (e) {}
                  }
                } catch (e) {}
                window.__museSubActionMissAt = Date.now();
                return FALLBACK_SUB_ACTION_ID;
              }

              function searchStreamForActionId(res) {
                var re = /["']([0-9a-f]{40,42})["'][^;\n]{0,120}"fetchSubscriptionAction"/;
                if (!res || !res.body || !res.body.getReader) {
                  return readBoundedText(res, 2097152).then(function(txt) {
                    var m = txt && txt.match(re);
                    return m && m[1] ? m[1] : '';
                  });
                }
                var reader = res.body.getReader();
                var decoder = new TextDecoder();
                var tail = '';
                var total = 0;
                function step() {
                  return reader.read().then(function(part) {
                    if (part.done) return '';
                    total += part.value ? part.value.byteLength : 0;
                    var chunk = tail + decoder.decode(part.value, { stream: true });
                    var m = chunk.match(re);
                    if (m && m[1]) {
                      try { reader.cancel(); } catch (e) {}
                      return m[1];
                    }
                    if (total > 4194304) {
                      try { reader.cancel(); } catch (e) {}
                      return '';
                    }
                    tail = chunk.slice(-512);
                    return step();
                  });
                }
                return step().catch(function() { return ''; });
              }

              async function fetchQuotaDirect(isManual) {
                if (window.__museQuotaFetching) return false;
                window.__museQuotaFetching = true;
                try {
                  var actionId = await resolveSubscriptionActionId();
                  var res = await window.__museRawFetch('/', {
                    method: 'POST',
                    credentials: 'include',
                    headers: {
                      'Accept': 'text/x-component',
                      'Content-Type': 'text/plain;charset=UTF-8',
                      'Next-Action': actionId
                    },
                    body: JSON.stringify([{ includeAgreement: false }])
                  });
                  if (res && res.ok) {
                    var txt = await readBoundedText(res, 524288);
                    var parsed = txt ? parseRscText(txt) : null;
                    if (parsed) {
                      return emitQuota(parsed, isManual);
                    }
                  }
                } catch (e) {
                } finally {
                  window.__museQuotaFetching = false;
                }
                return false;
              }

              window.__museSyncUsageNow = async function(isManual) {
                // Sync otomatis (pindah tab, awal halaman, pasca-chat)
                // dibatasi: kuota tidak berubah tiap detik.
                if (!isManual && window.__museQuotaSyncedAt &&
                    Date.now() - window.__museQuotaSyncedAt < 60000) {
                  return true;
                }
                if (!isManual && window.__museQuotaSyncAttemptAt &&
                    Date.now() - window.__museQuotaSyncAttemptAt < 30000) {
                  return false;
                }
                window.__museQuotaSyncAttemptAt = Date.now();
                var ok = await fetchQuotaDirect(isManual);
                if (!ok) {
                  var domParsed = extractDomUsage();
                  ok = emitQuota(domParsed, isManual);
                }
                if (!ok && isManual && window.MuseContainerBridge && window.MuseContainerBridge.onSyncFailed) {
                  window.MuseContainerBridge.onSyncFailed();
                }
                return ok;
              };


              // --- Pemindaian ops luas + diagnostik aman (v2.3.3) ---
              // Hanya nilai generik yang diteruskan ke native: state VM
              // dari allowlist dan jumlah approval. Diagnostik hanya
              // metadata struktural (status HTTP, nama key tanpa nilai,
              // penanda DOM kandidat ops). Email/token/cookie/isi chat/
              // nama akun tidak pernah disimpan atau ditampilkan.
              var GENERIC_VM_STATES = {
                live: 1, running: 1, active: 1, online: 1, ready: 1,
                healthy: 1, idle: 1, busy: 1, starting: 1, pending: 1,
                sleeping: 1, stopped: 1, inactive: 1, offline: 1,
                degraded: 1, error: 1, failed: 1, expired: 1
              };
              var OPS_KEYWORD_RE = /(approval|pending|scheduled|cron|container|machine|runtime|status|vm)/i;

              function sanitizeDiagToken(raw, maxLen) {
                var value = String(raw == null ? '' : raw).trim();
                if (!value) return '';
                if (/[A-Za-z0-9._%+\-]+@[A-Za-z0-9.\-]+/.test(value)) return '';
                if (/\d{7,}/.test(value)) return '';
                var cleaned = value
                  .replace(/[^A-Za-z0-9 _.:/\-]/g, ' ')
                  .replace(/\s+/g, ' ')
                  .trim()
                  .slice(0, maxLen)
                  .trim();
                if (!cleaned) return '';
                if (/@/.test(cleaned) || /\d{7,}/.test(cleaned)) return '';
                return cleaned;
              }

              function collectOpsMarkers() {
                var markers = [];
                var seen = {};
                try {
                  var els = document.querySelectorAll(
                    '[data-testid], [aria-label], [title]'
                  );
                  var limit = Math.min(els.length, 500);
                  for (var i = 0; i < limit && markers.length < 20; i++) {
                    var el = els[i];
                    var attrs = [
                      ['testid', el.getAttribute('data-testid')],
                      ['aria', el.getAttribute('aria-label')],
                      ['title', el.getAttribute('title')]
                    ];
                    for (var a = 0; a < attrs.length; a++) {
                      var attrValue = attrs[a][1];
                      if (!attrValue || !OPS_KEYWORD_RE.test(attrValue)) continue;
                      var marker = sanitizeDiagToken(
                        attrs[a][0] + ':' + attrValue, 72
                      );
                      if (marker && OPS_KEYWORD_RE.test(marker) && !seen[marker]) {
                        seen[marker] = 1;
                        markers.push(marker);
                        if (markers.length >= 20) break;
                      }
                    }
                  }
                } catch (e) {}
                return markers;
              }


              // Pathname endpoint same-origin untuk diagnostik: tanpa
              // host/query/fragment; segmen angka/UUID/panjang/
              // token-like diganti :id. Nilai/data pribadi tidak ikut.
              var ENDPOINT_PRIORITY_RE =
                /(approval|pending|scheduled|cron|task|notification|inbox|chat|thread|message|conversation)/i;
              function sanitizeEndpointPath(rawUrl) {
                try {
                  var parsed = new URL(String(rawUrl || ''), location.href);
                  if (parsed.hostname !== location.hostname) return '';
                  var segments = parsed.pathname.split('/').filter(function(s) {
                    return !!s;
                  });
                  if (!segments.length || segments.length > 10) return '';
                  var clean = segments.map(function(segment) {
                    if (/^[0-9]+$/.test(segment)) return ':id';
                    if (/^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$/.test(segment)) return ':id';
                    if (segment.length > 24) return ':id';
                    if (segment.length >= 16 &&
                        /[0-9]/.test(segment) && /[A-Za-z]/.test(segment)) {
                      return ':id';
                    }
                    if (!/^[A-Za-z0-9._~-]+$/.test(segment)) return ':id';
                    return segment;
                  });
                  var path = '/' + clean.join('/');
                  return path.length <= 96 ? path : '';
                } catch (e) {
                  return '';
                }
              }
              function prioritizedEndpointPaths() {
                var all = (window.__museOpsDiag &&
                  window.__museOpsDiag.endpointPaths) || [];
                var priority = all.filter(function(path) {
                  return ENDPOINT_PRIORITY_RE.test(path);
                });
                var rest = all.filter(function(path) {
                  return !ENDPOINT_PRIORITY_RE.test(path);
                });
                return priority.concat(rest).slice(0, 20);
              }
              // Nama prosedur tRPC saja untuk diagnostik: tanpa
              // query/body/ID. Batch tRPC dipisah koma di pathname.
              function sanitizeTrpcProcedure(raw) {
                var value = String(raw || '').trim();
                if (!value || value.length > 80) return '';
                if (/\d{7,}/.test(value)) return '';
                if (!/^[A-Za-z_$][A-Za-z0-9_$]*(\.[A-Za-z_$][A-Za-z0-9_$]*){0,5}$/.test(value)) {
                  return '';
                }
                return value;
              }
              function prioritizedTrpcProcedures() {
                var all = (window.__museOpsDiag &&
                  window.__museOpsDiag.trpcProcedures) || [];
                var priority = all.filter(function(name) {
                  return /(chat|thread|message|conversation|notification|inbox|list)/i.test(name);
                });
                var rest = all.filter(function(name) {
                  return !/(chat|thread|message|conversation|notification|inbox|list)/i.test(name);
                });
                return priority.concat(rest).slice(0, 20);
              }
              function recordTrpcProcedures(rawUrl) {
                try {
                  var parsed = new URL(String(rawUrl || ''), location.href);
                  if (parsed.hostname !== location.hostname) return;
                  var segments = parsed.pathname.split('/').filter(function(x) {
                    return !!x;
                  });
                  var trpcIndex = segments.indexOf('trpc');
                  if (trpcIndex < 0 || trpcIndex + 1 >= segments.length) return;
                  var rawNames = segments.slice(trpcIndex + 1).join('/');
                  try { rawNames = decodeURIComponent(rawNames); } catch (e) {}
                  var names = rawNames.split(',').map(sanitizeTrpcProcedure)
                    .filter(function(name) { return !!name; });
                  if (!names.length) return;
                  if (!window.__museOpsDiag) {
                    window.__museOpsDiag = {
                      sessionHttpStatus: null,
                      sessionTopKeys: [],
                      endpointPaths: [],
                      trpcProcedures: []
                    };
                  }
                  if (!window.__museOpsDiag.trpcProcedures) {
                    window.__museOpsDiag.trpcProcedures = [];
                  }
                  var list = window.__museOpsDiag.trpcProcedures;
                  var added = false;
                  names.forEach(function(name) {
                    if (list.indexOf(name) !== -1) return;
                    if (list.length >= 60 &&
                        !/(chat|thread|message|conversation|notification|inbox|list)/i.test(name)) {
                      return;
                    }
                    list.push(name);
                    added = true;
                  });
                  if (!added) return;
                  if (window.__museEndpointDiagTimer) {
                    clearTimeout(window.__museEndpointDiagTimer);
                  }
                  window.__museEndpointDiagTimer = setTimeout(function() {
                    if (window.__museEmitOpsDiagnostics) {
                      window.__museEmitOpsDiagnostics();
                    }
                  }, 4000);
                } catch (e) {}
              }
              function recordEndpointPath(rawUrl) {
                try {
                  var raw = String(rawUrl || '');
                  if (!raw) return;
                  recordTrpcProcedures(raw);
                  // Aset statis bukan kandidat endpoint ops; jangan
                  // penuhi diagnostik (dan jangan parse berulang).
                  if (raw.indexOf('/_next/static/') !== -1) return;
                  if (/\.(js|css|png|jpe?g|gif|webp|svg|ico|woff2?|ttf|mp4|webm)(\?|$)/i.test(raw)) return;
                  if (!window.__museEndpointRawCache) {
                    window.__museEndpointRawCache = {};
                    window.__museEndpointRawCacheSize = 0;
                  }
                  var path;
                  if (Object.prototype.hasOwnProperty.call(
                      window.__museEndpointRawCache, raw)) {
                    path = window.__museEndpointRawCache[raw];
                  } else {
                    path = sanitizeEndpointPath(raw);
                    // Hanya /api/ atau path berkata kunci ops yang
                    // dicatat sebagai kandidat diagnostik.
                    if (path && path.indexOf('/api/') !== 0 &&
                        !ENDPOINT_PRIORITY_RE.test(path) &&
                        !/(session|status|account|profile|subscription|usage)/i.test(path)) {
                      path = '';
                    }
                    if (window.__museEndpointRawCacheSize < 200) {
                      window.__museEndpointRawCache[raw] = path;
                      window.__museEndpointRawCacheSize++;
                    }
                  }
                  if (!path) return;
                  if (!window.__museOpsDiag) {
                    window.__museOpsDiag = {
                      sessionHttpStatus: null,
                      sessionTopKeys: [],
                      endpointPaths: []
                    };
                  }
                  if (!window.__museOpsDiag.endpointPaths) {
                    window.__museOpsDiag.endpointPaths = [];
                  }
                  var list = window.__museOpsDiag.endpointPaths;
                  if (list.indexOf(path) !== -1) return;
                  // Simpan lebih banyak kandidat internal agar path
                  // prioritas yang datang belakangan tetap bisa masuk
                  // 20 teratas saat diagnostik dikirim.
                  if (list.length >= 60 &&
                      !ENDPOINT_PRIORITY_RE.test(path)) return;
                  list.push(path);
                  if (window.__museEndpointDiagTimer) {
                    clearTimeout(window.__museEndpointDiagTimer);
                  }
                  window.__museEndpointDiagTimer = setTimeout(function() {
                    if (window.__museEmitOpsDiagnostics) {
                      window.__museEmitOpsDiagnostics();
                    }
                  }, 4000);
                } catch (e) {}
              }
              window.__museRecordEndpointPath = recordEndpointPath;

              // Diagnostik deteksi balasan: hanya hitungan dan
              // status generik. Isi/judul chat, nama, email, dan
              // ID route tidak pernah masuk payload.
              function replyDiagPayload() {
                var d = window.__museReplyDiag || {};
                return {
                  replyObserverInstalled: !!d.observerInstalled,
                  replyAssistantNodeCount:
                    typeof d.assistantNodeCount === 'number'
                      ? d.assistantNodeCount : null,
                  replyUnreadIndicatorCount:
                    typeof d.unreadIndicatorCount === 'number'
                      ? d.unreadIndicatorCount : null,
                  replyUnreadTotalCount:
                    typeof d.unreadTotalCount === 'number'
                      ? d.unreadTotalCount : null,
                  replyTitleUnreadCount:
                    typeof d.titleUnreadCount === 'number'
                      ? d.titleUnreadCount : null,
                  replyRouteType: d.routeType || '',
                  replyCheckedAtEpochMs: d.checkedAt || 0,
                  replyLastSignalAtEpochMs: d.lastSignalAt || 0,
                  replyNetworkEventCount: d.networkEventCount || 0,
                  replyLastNetworkEventAtEpochMs:
                    d.lastNetworkEventAt || 0
                };
              }

              // Sinyal jaringan chat/notifikasi: hanya menghitung
              // event same-origin dari pathname. Body respons
              // tidak dibaca untuk sinyal ini. Event memicu
              // pemeriksaan DOM segera; badge tetap butuh
              // perubahan snapshot agar polling rutin tidak
              // menjadi badge palsu.
              window.__museNoteReplyNetworkEvent = function(rawUrl) {
                try {
                  var parsed = new URL(String(rawUrl || ''), location.href);
                  if (parsed.hostname !== location.hostname) return;
                  if (!/(chat|thread|message|conversation|notification|inbox)/i
                      .test(parsed.pathname)) return;
                  if (!window.__museReplyDiag) window.__museReplyDiag = {};
                  var d = window.__museReplyDiag;
                  d.networkEventCount = Math.min(
                    9999, (d.networkEventCount || 0) + 1);
                  d.lastNetworkEventAt = Date.now();
                  if (window.__museReplyAccountBackground ||
                      document.visibilityState === 'hidden') {
                    window.__museReplyNetworkPendingAt = Date.now();
                  }
                  if (window.__musePollReplyDetection) {
                    setTimeout(function() {
                      if (window.__musePollReplyDetection) {
                        window.__musePollReplyDetection();
                      }
                    }, 900);
                    setTimeout(function() {
                      if (window.__musePollReplyDetection) {
                        window.__musePollReplyDetection();
                      }
                    }, 3500);
                  }
                  if (Date.now() - (window.__museReplyNetDiagAt || 0) > 10000 &&
                      window.__museEmitOpsDiagnostics) {
                    window.__museReplyNetDiagAt = Date.now();
                    window.__museEmitOpsDiagnostics();
                  }
                } catch (e) {}
              };

              function emitOpsDiagnostics() {
                try {
                  if (!window.__museOpsDiag) {
                    window.__museOpsDiag = {
                      sessionHttpStatus: null,
                      sessionTopKeys: [],
                      endpointPaths: []
                    };
                  }
                  // Penanda DOM dikumpulkan paling sering semenit
                  // sekali; emit lain memakai cache.
                  var now = Date.now();
                  if (!window.__museOpsMarkersCache ||
                      now - (window.__museOpsMarkersAt || 0) > 60000) {
                    window.__museOpsMarkersCache = collectOpsMarkers();
                    window.__museOpsMarkersAt = now;
                  }
                  var payload = {
                    sessionHttpStatus: window.__museOpsDiag.sessionHttpStatus,
                    sessionTopKeys: window.__museOpsDiag.sessionTopKeys,
                    candidateMarkers: window.__museOpsMarkersCache,
                    endpointPaths: prioritizedEndpointPaths(),
                    trpcProcedures: prioritizedTrpcProcedures(),
                    legacyPanelPresent: !!document.querySelector(
                      '[data-testid="hatch-status-panel-sliding-surface"]'
                    )
                  };
                  var replyDiag = replyDiagPayload();
                  for (var rk in replyDiag) payload[rk] = replyDiag[rk];
                  var key = JSON.stringify(payload);
                  if (key === window.__museLastOpsDiag) return;
                  window.__museLastOpsDiag = key;
                  if (window.MuseContainerBridge &&
                      window.MuseContainerBridge.onOpsDiagnostics) {
                    window.MuseContainerBridge.onOpsDiagnostics(key);
                  }
                } catch (e) {}
              }
              window.__museEmitOpsDiagnostics = emitOpsDiagnostics;

              function genericVmState(raw) {
                var value = String(raw == null ? '' : raw).trim().toLowerCase();
                return GENERIC_VM_STATES[value] ? value : '';
              }

              // Cari state VM + jumlah approval secara rekursif dari
              // key yang mengandung vm/container/machine/runtime/
              // approval/pending/scheduled/cron. Nilai selain state
              // generik dan angka approval tidak diteruskan.
              function scanOpsObject(obj, depth, vmContext, found, budget) {
                if (!obj || typeof obj !== 'object' || depth > 6) return found;
                if (!budget) budget = { nodes: 2000 };
                if (--budget.nodes < 0) return found;
                if (found.state && found.name && found.approvals !== null) {
                  return found;
                }
                if (Array.isArray(obj)) {
                  for (var a = 0; a < obj.length && a < 50; a++) {
                    scanOpsObject(obj[a], depth + 1, vmContext, found, budget);
                    if (budget.nodes < 0) break;
                  }
                  return found;
                }
                var keys = Object.keys(obj);
                if (keys.length > 100) keys = keys.slice(0, 100);
                for (var i = 0; i < keys.length; i++) {
                  var key = keys[i];
                  var value = obj[key];
                  var keyLower = String(key).toLowerCase();
                  var isVmKey = /(vm|container|machine|runtime)/.test(keyLower);
                  if (typeof value === 'string') {
                    if (!found.state &&
                        (isVmKey || vmContext) &&
                        /(state|status|health|phase)/.test(keyLower)) {
                      found.state = genericVmState(value);
                    } else if (!found.state && vmContext &&
                        (keyLower === 'state' || keyLower === 'status')) {
                      found.state = genericVmState(value);
                    }
                    if (!found.name &&
                        (keyLower === 'vm_name' || keyLower === 'vmname' ||
                         keyLower === 'container_name' ||
                         keyLower === 'machine_name')) {
                      var nm = sanitizeDiagToken(value, 48);
                      if (nm && nm.indexOf(' ') === -1) found.name = nm;
                    }
                  }
                  if (found.approvals === null) {
                    if (typeof value === 'number' && isFinite(value) &&
                        /approval/.test(keyLower) &&
                        /(pending|count|total|unread|waiting)/.test(keyLower)) {
                      found.approvals = Math.max(0, Math.floor(value));
                    } else if (Array.isArray(value) &&
                        /(pending_?approvals|approvals_?pending)/.test(keyLower)) {
                      found.approvals = value.length;
                    }
                  }
                  if (value && typeof value === 'object') {
                    scanOpsObject(
                      value, depth + 1, vmContext || isVmKey, found, budget
                    );
                    if (budget.nodes < 0) break;
                  }
                }
                return found;
              }

              function emitOpsFound(found, httpStatus, isSession) {
                if (found.state &&
                    window.MuseContainerBridge &&
                    window.MuseContainerBridge.onSessionStatus) {
                  window.MuseContainerBridge.onSessionStatus(
                    found.state, found.name || '', httpStatus === 401
                  );
                } else if (isSession &&
                    window.MuseContainerBridge &&
                    window.MuseContainerBridge.onSessionStatus) {
                  window.MuseContainerBridge.onSessionStatus(
                    'unknown', '', httpStatus === 401
                  );
                }
                if (found.approvals !== null) {
                  window.__museApprovalsFromNetworkAt = Date.now();
                }
                if (found.approvals !== null &&
                    window.__museLastApprovals !== found.approvals &&
                    window.MuseContainerBridge &&
                    window.MuseContainerBridge.onApprovalsUpdated) {
                  window.__museLastApprovals = found.approvals;
                  window.MuseContainerBridge.onApprovalsUpdated(found.approvals);
                }
              }

              function scanOpsText(text) {
                var found = { state: '', name: '', approvals: null };
                if (!text) return found;
                var slice = text.slice(0, 262144);
                var stateMatch = slice.match(
                  /"(?:vm_state|vmState|container_?status|container_?state|machine_?status|runtime_?status|runtime_?state)"\s*:\s*"([A-Za-z_\-]{2,24})"/
                );
                if (stateMatch) found.state = genericVmState(stateMatch[1]);
                var apprMatch = slice.match(
                  /"(?:pending_?approvals?_?count|pendingApprovalsCount|approvals?_?pending_?count|approval_?count)"\s*:\s*(\d{1,4})/
                );
                if (apprMatch) {
                  found.approvals = parseInt(apprMatch[1], 10);
                }
                return found;
              }

              function scanOpsObjectPayload(parsed, httpStatus, isSession) {
                if (!parsed || typeof parsed !== 'object') {
                  if (isSession) {
                    emitOpsFound(
                      { state: '', name: '', approvals: null },
                      httpStatus, true
                    );
                    emitOpsDiagnostics();
                  }
                  return;
                }
                if (isSession) {
                  try { emitEmailFromObject(parsed, 0, true); } catch (e) {}
                  if (!window.__museOpsDiag) {
                    window.__museOpsDiag = {
                      sessionHttpStatus: null, sessionTopKeys: [],
                      endpointPaths: []
                    };
                  }
                  window.__museOpsDiag.sessionHttpStatus = httpStatus;
                  window.__museOpsDiag.sessionTopKeys = Array.isArray(parsed)
                    ? []
                    : Object.keys(parsed).slice(0, 100).map(function(k) {
                        return sanitizeDiagToken(k, 48);
                      }).filter(function(k) {
                        return k && k.indexOf(' ') === -1;
                      }).slice(0, 30);
                }
                var found = scanOpsObject(
                  parsed, 0, false,
                  { state: '', name: '', approvals: null }
                );
                emitOpsFound(found, httpStatus, isSession);
                if (isSession) emitOpsDiagnostics();
              }

              function scanOpsPayload(text, httpStatus, isSession) {
                if (!text) {
                  if (isSession) {
                    if (!window.__museOpsDiag) {
                      window.__museOpsDiag = {
                        sessionHttpStatus: null, sessionTopKeys: [],
                        endpointPaths: []
                      };
                    }
                    window.__museOpsDiag.sessionHttpStatus = httpStatus;
                    emitOpsFound(
                      { state: '', name: '', approvals: null },
                      httpStatus, true
                    );
                    emitOpsDiagnostics();
                  }
                  return;
                }
                var slice = text.slice(0, 262144);
                var parsed = null;
                try { parsed = JSON.parse(slice); } catch (e) {}
                if (parsed && typeof parsed === 'object') {
                  scanOpsObjectPayload(parsed, httpStatus, isSession);
                  return;
                } else {
                  if (isSession) {
                    if (!window.__museOpsDiag) {
                      window.__museOpsDiag = {
                        sessionHttpStatus: null, sessionTopKeys: [],
                        endpointPaths: []
                      };
                    }
                    window.__museOpsDiag.sessionHttpStatus = httpStatus;
                    window.__museOpsDiag.sessionTopKeys = [];
                  }
                  emitOpsFound(scanOpsText(slice), httpStatus, isSession);
                }
                if (isSession) emitOpsDiagnostics();
              }

              // Probe aktif sekali per pemuatan halaman (guard in-flight
              // + jeda minimum) memakai raw fetch agar tidak memicu
              // hook pasif dan tidak berputar/duplikat.
              function probeSessionExplicit() {
                var now = Date.now();
                if (window.__museSessionProbeInFlight) return;
                if (window.__museSessionProbeAt && now - window.__museSessionProbeAt < 30000) return;
                window.__museSessionProbeInFlight = true;
                window.__museSessionProbeAt = now;
                var rawFetch = window.__museRawFetch || window.fetch.bind(window);
                recordEndpointPath('/api/session');
                rawFetch('/api/session', { credentials: 'same-origin' })
                  .then(function(res) {
                    return readBoundedText(res, 262144).then(function(txt) {
                      scanOpsPayload(txt || '', res.status, true);
                    });
                  })
                  .catch(function() {
                    scanOpsPayload('', 0, true);
                  })
                  .then(function() {
                    window.__museSessionProbeInFlight = false;
                  });
              }

              function isSameOriginUrl(url) {
                if (!url) return false;
                if (url.charAt(0) === '/') return true;
                try {
                  return new URL(url, location.href).hostname === location.hostname;
                } catch (e) {
                  return url.indexOf('muse.ai') !== -1;
                }
              }

              function shouldScanOpsUrl(url) {
                if (!isSameOriginUrl(url)) return false;
                var path = url;
                try { path = new URL(url, location.href).pathname; } catch (e) {}
                if (path.indexOf('/api/session') !== -1) return true;
                // Hanya endpoint API yang masuk akal memuat status
                // VM/approval/jadwal; aset, halaman, dan data Ruang
                // tidak di-clone/dipindai.
                if (path.indexOf('/api/') !== 0) return false;
                if (/^\/api\/(falco|chat|message|stream|run|agent|media|upload|download|file|image|audio|video|space|gallery|artifact)/i.test(path)) {
                  return false;
                }
                if (/(chat|message|stream|upload|download)/i.test(path)) {
                  return false;
                }
                return true;
              }

              function opsPathOf(url) {
                try { return new URL(url, location.href).pathname; }
                catch (e) { return String(url || ''); }
              }

              if (!window.__museRawFetch) {
                window.__museRawFetch = window.fetch.bind(window);
                window.fetch = async function() {
                  var args = arguments;
                  var url = typeof args[0] === 'string' ? args[0] : (args[0] && args[0].url) || '';
                  try {
                    if (window.__museRecordEndpointPath) {
                      window.__museRecordEndpointPath(url);
                    }
                    if (window.__museNoteReplyNetworkEvent) {
                      window.__museNoteReplyNetworkEvent(url);
                    }
                  } catch (e) {}
                  var res = await window.__museRawFetch.apply(window, args);
                  try {
                    var path = opsPathOf(url);
                    var isSession = path.indexOf('/api/session') !== -1;
                    var contentType = '';
                    try {
                      contentType = res.headers.get('content-type') || '';
                    } catch (e) {}
                    var contentLength = 0;
                    try {
                      contentLength = parseInt(
                        res.headers.get('content-length') || '0', 10
                      ) || 0;
                    } catch (e) {}
                    var isJsonType = /(^|\/)json\b|\+json\b/i.test(contentType);
                    var isRscType = /text\/x-component/i.test(contentType);
                    // Satu clone terbatas untuk ops + kuota, bukan
                    // dua clone utuh. Bodi error (selain sesi) dan
                    // respons besar/tidak relevan tidak dipindai.
                    var wantOps = shouldScanOpsUrl(url) &&
                      (isSession || (res.ok && isJsonType)) &&
                      contentLength <= 262144;
                    var wantQuota = res.ok && isRscType &&
                      (path === '/' || path.indexOf('/api/') === 0) &&
                      path.indexOf('/api/falco') === -1 &&
                      contentLength <= 1048576;
                    if (wantOps || wantQuota) {
                      var limit = wantQuota ? 1048576 : 262144;
                      readBoundedText(res.clone(), limit).then(function(txt) {
                        if (txt === null) {
                          if (isSession) scanOpsPayload('', res.status, true);
                          return;
                        }
                        if (wantOps) scanOpsPayload(txt, res.status, isSession);
                        if (wantQuota) {
                          var subParsed = parseRscText(txt);
                          if (subParsed) emitQuota(subParsed, false);
                        }
                      }).catch(function() {
                        if (isSession) scanOpsPayload('', res.status, true);
                      });
                    } else if (res.status === 401 && isSameOriginUrl(url)) {
                      emitOpsFound(
                        { state: '', name: '', approvals: null }, 401, true
                      );
                    }
                    if (/\/api\/hatch\/.*(chat|message|run|agent|stream)/i.test(path)) {
                      if (window.__musePostChatTimer) clearTimeout(window.__musePostChatTimer);
                      window.__musePostChatTimer = setTimeout(function() {
                        window.__museSyncUsageNow(false);
                      }, 5000);
                    }
                  } catch (e) {}
                  return res;
                };
              }

              if (window.XMLHttpRequest && !window.__museXhrHooked) {
                window.__museXhrHooked = true;
                var origOpen = XMLHttpRequest.prototype.open;
                XMLHttpRequest.prototype.open = function(method, url) {
                  try {
                    this.__museOpsUrl = String(url || '');
                    if (window.__museRecordEndpointPath) {
                      window.__museRecordEndpointPath(this.__museOpsUrl);
                    }
                    if (window.__museNoteReplyNetworkEvent) {
                      window.__museNoteReplyNetworkEvent(this.__museOpsUrl);
                    }
                  } catch (e) {}
                  return origOpen.apply(this, arguments);
                };
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.send = function() {
                  try {
                    var xhr = this;
                    var sendUrl = xhr.__museOpsUrl || '';
                    // Listener hanya untuk endpoint yang akan dipindai.
                    if (shouldScanOpsUrl(sendUrl)) {
                      xhr.addEventListener('load', function() {
                        try {
                          var url = xhr.__museOpsUrl || '';
                          var isSession = url.indexOf('/api/session') !== -1;
                          if (!isSession && (xhr.status < 200 || xhr.status >= 300)) return;
                          var ct = '';
                          try {
                            ct = xhr.getResponseHeader('content-type') || '';
                          } catch (e) {}
                          if (!isSession && ct &&
                              !/(^|\/)json\b|\+json\b/i.test(ct)) return;
                          if (xhr.responseType === 'json') {
                            // Pindai objek langsung, tanpa stringify
                            // respons yang bisa sangat besar.
                            if (xhr.response) {
                              scanOpsObjectPayload(xhr.response, xhr.status, isSession);
                            } else if (isSession) {
                              scanOpsPayload('', xhr.status, true);
                            }
                            return;
                          }
                          if (xhr.responseType && xhr.responseType !== 'text') return;
                          var txt = xhr.responseText || '';
                          if (txt.length > 262144) txt = txt.slice(0, 262144);
                          scanOpsPayload(txt, xhr.status, isSession);
                        } catch (e) {}
                      });
                    }
                  } catch (e) {}
                  return origSend.apply(this, arguments);
                };
              }

              if (!window.__museSessionProbeScheduled) {
                window.__museSessionProbeScheduled = true;
                whenIdle(probeSessionExplicit, 2500);
              }

              if (!window.__museUsageObserverInstalled) {
                window.__museUsageObserverInstalled = true;
                var timer = null;
                var lastDomUsageAt = 0;
                var observer = new MutationObserver(function() {
                  if (timer) return;
                  // Debounce + jeda minimum: mutasi terus-menerus
                  // di halaman berat tidak memicu pindai DOM berulang.
                  var wait = Math.max(1500, 10000 - (Date.now() - lastDomUsageAt));
                  timer = setTimeout(function() {
                    timer = null;
                    if (document.visibilityState === 'hidden') return;
                    if (window.__museQuotaSyncedAt &&
                        Date.now() - window.__museQuotaSyncedAt < 60000) return;
                    lastDomUsageAt = Date.now();
                    var domParsed = extractDomUsage();
                    if (domParsed) emitQuota(domParsed, false);
                  }, wait);
                });
                if (document.body) {
                  observer.observe(document.body, { childList: true, subtree: true });
                }
              }

              if (!window.__museExtendedObserversInstalled) {
                window.__museExtendedObserversInstalled = true;
                window.__musePageSettled = false;
                window.__museLastIdentity = '';
                window.__museLastApprovals = -2;
                window.__museLastTasksJson = '';

                function detectIdentity() {
                  try {
                    var t = document.title || '';
                    var m = t.match(/Chat\s*[—\-]\s*(.+)$/i);
                    var name = m && m[1] ? m[1].trim() : '';
                    if (!name) {
                      var idEl = document.querySelector('[data-testid="hatch-status-panel-sliding-surface"] [data-testid*="identity"], header [data-testid*="user"]');
                      if (idEl && idEl.textContent) name = idEl.textContent.trim().split('\n')[0].trim();
                    }
                    if (name && name !== window.__museLastIdentity && window.MuseContainerBridge && window.MuseContainerBridge.onIdentityDetected) {
                      window.__museLastIdentity = name;
                      window.MuseContainerBridge.onIdentityDetected(name);
                    }
                  } catch (e) {}
                }

                function approvalCountFromText(text) {
                  if (!text) return null;
                  var clean = String(text).replace(/\s+/g, ' ');
                  // "Approvals 3" / "Approvals (3)" / "Approval: 3",
                  // juga "pending approvals 3".
                  var m = clean.match(
                    /approvals?\s*(?:\((\d{1,3})\)|[:\-]?\s*(\d{1,3})\b)/i
                  );
                  if (m) return parseInt(m[1] || m[2], 10);
                  // Bentuk terbalik: "3 pending approvals" /
                  // "3 approvals pending".
                  var rev = clean.match(
                    /(\d{1,3})\s+(?:pending\s+)?approvals?(?:\s+pending)?\b/i
                  );
                  if (rev) return parseInt(rev[1], 10);
                  return null;
                }

                // Panel status bisa menampilkan label "Approvals"
                // dan angka badge sebagai elemen terpisah. Cari
                // elemen berlabel approval di dalam panel, lalu
                // angka mandiri di wadah terdekatnya (maks 3 tingkat
                // ke atas) agar angka jadwal tugas lain tidak ikut.
                function approvalCountFromPanel(panel) {
                  if (!panel) return null;
                  try {
                    var fromText = approvalCountFromText(
                      (panel.textContent || '').slice(0, 8192));
                    if (fromText !== null) return fromText;
                    var labelled = panel.querySelectorAll(
                      '[data-testid*="approval" i], ' +
                      '[aria-label*="approval" i], ' +
                      '[title*="approval" i], h2, h3, h4'
                    );
                    var limit = Math.min(labelled.length, 60);
                    for (var i = 0; i < limit; i++) {
                      var el = labelled[i];
                      var labelText = (
                        (el.getAttribute('aria-label') || '') + ' ' +
                        (el.getAttribute('title') || '') + ' ' +
                        (el.getAttribute('data-testid') || '') + ' ' +
                        (el.textContent || '').slice(0, 200)
                      );
                      if (!/approval/i.test(labelText)) continue;
                      var direct = approvalCountFromText(labelText);
                      if (direct !== null) return direct;
                      var node = el;
                      for (var up = 0; up < 3 && node; up++) {
                        node = node.parentElement;
                        if (!node || node === panel) break;
                        var badges = node.querySelectorAll(
                          '[data-testid*="badge" i], ' +
                          '[data-testid*="count" i], ' +
                          '[aria-label*="approval" i], span, div'
                        );
                        var badgeLimit = Math.min(badges.length, 40);
                        for (var b = 0; b < badgeLimit; b++) {
                          var badgeText = (
                            badges[b].textContent || ''
                          ).trim();
                          if (/^\d{1,3}$/.test(badgeText)) {
                            return parseInt(badgeText, 10);
                          }
                          var badgeLabel =
                            badges[b].getAttribute('aria-label') || '';
                          var fromBadge =
                            approvalCountFromText(badgeLabel);
                          if (fromBadge !== null) return fromBadge;
                        }
                      }
                    }
                  } catch (e) {}
                  return null;
                }

                function detectApprovalCountBroad(panel) {
                  // Panel status lama (hatch-status-panel) adalah
                  // sumber utama bila ada, termasuk di route list.
                  var fromPanel = approvalCountFromPanel(panel);
                  if (fromPanel !== null) return fromPanel;
                  try {
                    var candidates = document.querySelectorAll(
                      '[data-testid*="approval" i], [aria-label*="approval" i], ' +
                      '[title*="approval" i]'
                    );
                    var limit = Math.min(candidates.length, 80);
                    for (var i = 0; i < limit; i++) {
                      var el = candidates[i];
                      var sources = [
                        el.getAttribute('aria-label') || '',
                        el.getAttribute('title') || '',
                        el.getAttribute('data-testid') || '',
                        (el.textContent || '').slice(0, 2048)
                      ];
                      for (var s = 0; s < sources.length; s++) {
                        var count = approvalCountFromText(sources[s]);
                        if (count !== null) return count;
                      }
                      var ownText = (el.textContent || '').trim();
                      if (/^\d{1,3}$/.test(ownText)) {
                        return parseInt(ownText, 10);
                      }
                    }
                    var regions = document.querySelectorAll(
                      'header, nav, aside, [role="navigation"], [role="banner"]'
                    );
                    for (var r = 0; r < regions.length && r < 12; r++) {
                      var regionCount = approvalCountFromText(
                        (regions[r].textContent || '').slice(0, 8192)
                      );
                      if (regionCount !== null) return regionCount;
                    }
                  } catch (e) {}
                  return null;
                }

                function detectPanelState() {
                  try {
                    var panel = document.querySelector('[data-testid="hatch-status-panel-sliding-surface"]');
                    var broadCount = detectApprovalCountBroad(panel);
                    var apprCount = broadCount === null ? -1 : broadCount;
                    // Unknown DOM tidak menimpa angka yang baru terbaca
                    // dari respons jaringan (maks 10 menit).
                    var networkFresh = window.__museApprovalsFromNetworkAt &&
                      Date.now() - window.__museApprovalsFromNetworkAt < 600000;
                    if (apprCount !== -1 || !networkFresh) {
                      if (apprCount !== window.__museLastApprovals &&
                          window.MuseContainerBridge &&
                          window.MuseContainerBridge.onApprovalsUpdated) {
                        window.__museLastApprovals = apprCount;
                        window.MuseContainerBridge.onApprovalsUpdated(apprCount);
                      }
                    }
                    var panelPresent = !!panel;
                    if (window.__museEmitOpsDiagnostics &&
                        (panelPresent !==
                           window.__museLastPanelPresent ||
                         Date.now() -
                           (window.__musePanelDiagAt || 0) > 60000)) {
                      window.__museLastPanelPresent = panelPresent;
                      window.__musePanelDiagAt = Date.now();
                      window.__museEmitOpsDiagnostics();
                    }
                    if (!panel) return;
                    var tasks = [];
                    var headings = panel.querySelectorAll('h3');
                    for (var i = 0; i < headings.length; i++) {
                      var ht = (headings[i].textContent || '').trim();
                      if (/scheduled tasks?/i.test(ht)) {
                        tasks.push(ht);
                        var nextEl = headings[i].nextElementSibling;
                        if (nextEl) {
                          var items = nextEl.querySelectorAll('li, [role="listitem"], p');
                          for (var j = 0; j < items.length && tasks.length < 6; j++) {
                            var it = (items[j].textContent || '').trim();
                            if (it) tasks.push(it);
                          }
                        }
                      }
                    }
                    var tJson = JSON.stringify(tasks);
                    if (tJson !== window.__museLastTasksJson && window.MuseContainerBridge && window.MuseContainerBridge.onScheduledTasksUpdated) {
                      window.__museLastTasksJson = tJson;
                      window.MuseContainerBridge.onScheduledTasksUpdated(tJson);
                    }
                  } catch (e) {}
                }

                // Dipanggil native saat polling akun warm agar
                // panel approval tetap terbaca walau halaman
                // background/hidden (observer panel berhenti di
                // visibility hidden).
                window.__museDetectPanelState = detectPanelState;

                // Sinyal balasan baru: hanya delta angka yang
                // dikirim ke native. Isi chat, judul chat, dan
                // identitas pesan tidak dibaca/disimpan; kunci
                // elemen terakhir hanya di-hash di memori halaman
                // untuk mengenali penggantian node virtual list.
                var pendingReplyDelta = 0;
                var pendingReplyTimer = null;
                function emitReplySignalNow(totalDelta) {
                  var now = Date.now();
                  window.__museLastReplySignalAt = now;
                  if (!window.__museReplyDiag) window.__museReplyDiag = {};
                  window.__museReplyDiag.lastSignalAt = now;
                  var cleanDelta = Math.max(
                    1, Math.min(20, totalDelta || 1));
                  if (window.MuseContainerBridge && window.MuseContainerBridge.onIncomingMessage) {
                    window.MuseContainerBridge.onIncomingMessage(String(cleanDelta));
                  }
                  if (window.__museEmitOpsDiagnostics) {
                    window.__museEmitOpsDiagnostics();
                  }
                }
                function flushPendingReplySignal() {
                  if (pendingReplyTimer) {
                    clearTimeout(pendingReplyTimer);
                    pendingReplyTimer = null;
                  }
                  if (pendingReplyDelta <= 0) return;
                  var total = pendingReplyDelta;
                  pendingReplyDelta = 0;
                  emitReplySignalNow(total);
                }
                function clearPendingReplySignal() {
                  pendingReplyDelta = 0;
                  if (pendingReplyTimer) {
                    clearTimeout(pendingReplyTimer);
                    pendingReplyTimer = null;
                  }
                }
                function emitIncomingSignal(delta) {
                  var cleanDelta = Math.max(1, Math.min(20, delta || 1));
                  var now = Date.now();
                  var elapsed = now - (window.__museLastReplySignalAt || 0);
                  if (window.__museLastReplySignalAt && elapsed < 2000) {
                    // Dedupe tidak boleh menelan delta: baseline
                    // sudah diperbarui pemanggil, jadi delta kedua
                    // diantrekan dan dikirim setelah jendela dedupe.
                    pendingReplyDelta = Math.min(
                      20, pendingReplyDelta + cleanDelta);
                    if (!pendingReplyTimer) {
                      pendingReplyTimer = setTimeout(
                        flushPendingReplySignal, 2025 - elapsed);
                    }
                    return;
                  }
                  var total = cleanDelta + pendingReplyDelta;
                  clearPendingReplySignal();
                  emitReplySignalNow(total);
                }

                var ASSISTANT_SELECTOR =
                  '[data-message-author-role="assistant"], ' +
                  '[data-message-role="assistant"], ' +
                  '[data-author-role="assistant"], ' +
                  '[data-role="assistant"], [data-author="assistant"], ' +
                  '[data-sender="assistant"], [data-from="assistant"], ' +
                  '[aria-label*="Assistant message" i], ' +
                  '[data-testid*="assistant-message" i], ' +
                  '[data-testid*="message-assistant" i], ' +
                  '[data-testid*="assistant" i][data-testid*="message" i], ' +
                  '[class*="assistant-message" i]';
                // Indikator unread daftar chat: atribut yang
                // menyebut unread/pesan baru, badge/dot khusus
                // pesan/notifikasi. "new" sendirian sengaja tidak
                // dipakai agar tombol chat baru tidak terhitung.
                var UNREAD_SELECTOR =
                  '[aria-label*="unread" i], [title*="unread" i], ' +
                  '[data-testid*="unread" i], [class*="unread" i], ' +
                  '[aria-label*="new message" i], ' +
                  '[title*="new message" i], ' +
                  '[aria-label*="pesan baru" i], ' +
                  '[title*="pesan baru" i], ' +
                  '[data-testid*="new-message" i], ' +
                  '[data-testid*="new_message" i], ' +
                  '[class*="new-message" i], ' +
                  '[data-testid*="message-badge" i], ' +
                  '[data-testid*="notification-badge" i], ' +
                  '[class*="message-badge" i], ' +
                  '[class*="notification-badge" i], ' +
                  '[class*="unread-dot" i], [class*="badge-dot" i], ' +
                  'nav [class*="badge" i], aside [class*="badge" i], ' +
                  '[role="navigation"] [class*="badge" i]';

                function topLevelMatches(selector) {
                  var all = Array.prototype.slice.call(
                    document.querySelectorAll(selector), 0, 300);
                  return all.filter(function(el) {
                    var parent = el.parentElement;
                    while (parent) {
                      if (all.indexOf(parent) !== -1) return false;
                      parent = parent.parentElement;
                    }
                    return true;
                  });
                }

                function lightweightHash(raw) {
                  var hash = 0;
                  for (var i = 0; i < raw.length; i++) {
                    hash = ((hash << 5) - hash + raw.charCodeAt(i)) | 0;
                  }
                  return String(hash);
                }

                // Identitas node terakhir hanya hidup di memori JS:
                // serial objek DOM (WeakMap), hash atribut, dan hash
                // 96 karakter pertama teks. Isi chat tidak disimpan
                // sebagai teks dan tidak dikirim ke native. Serial
                // membedakan node baru walau atributnya generik/
                // kosong dan jumlah node virtual list tetap (mis. 25).
                var assistantNodeSerials = new WeakMap();
                var nextAssistantNodeSerial = 1;
                function assistantNodeIdentity(el) {
                  if (!el) {
                    return {
                      serial: 0, attrHash: '', headHash: '',
                      tailHash: '', textLength: 0, key: ''
                    };
                  }
                  var serial = assistantNodeSerials.get(el);
                  if (!serial) {
                    serial = nextAssistantNodeSerial++;
                    assistantNodeSerials.set(el, serial);
                  }
                  var attrRaw = [
                    el.id || '',
                    el.getAttribute('data-message-id') || '',
                    el.getAttribute('data-testid') || '',
                    el.getAttribute('aria-label') || ''
                  ].join('|');
                  var text = (el.textContent || '')
                    .replace(/\s+/g, ' ').trim();
                  var headHash = text
                    ? lightweightHash(text.slice(0, 96)) : '';
                  var tailHash = text
                    ? lightweightHash(text.slice(-96)) : '';
                  var attrHash = attrRaw.replace(/\|/g, '')
                    ? lightweightHash(attrRaw) : '';
                  return {
                    serial: serial,
                    attrHash: attrHash,
                    headHash: headHash,
                    tailHash: tailHash,
                    textLength: text.length,
                    key: serial + '|' + attrHash + '|' + headHash
                  };
                }

                function unreadIndicatorStats() {
                  var nodes = topLevelMatches(UNREAD_SELECTOR);
                  var visibleNodes = 0;
                  var total = 0;
                  for (var i = 0; i < nodes.length; i++) {
                    var el = nodes[i];
                    if (el.hidden ||
                        el.getAttribute('aria-hidden') === 'true') continue;
                    visibleNodes++;
                    var label = (
                      (el.getAttribute('aria-label') || '') + ' ' +
                      (el.getAttribute('title') || '')
                    ).slice(0, 160);
                    var m = label.match(
                      /(\d{1,3})\s*(?:unread|new|baru)/i);
                    if (m) {
                      total += parseInt(m[1], 10);
                    } else {
                      var own = (el.textContent || '').trim();
                      total += /^\d{1,3}$/.test(own)
                        ? parseInt(own, 10) : 1;
                    }
                  }
                  return { nodes: visibleNodes, total: total };
                }

                function titleUnreadCount() {
                  var title = document.title || '';
                  var m = title.match(/^\s*\((\d{1,3})\)/) ||
                    title.match(/^\s*\[(\d{1,3})\]/) ||
                    title.match(
                      /(\d{1,3})\s+(?:unread|new messages?|pesan baru)/i);
                  if (m) return parseInt(m[1], 10);
                  // Titik penanda di awal judul tanpa angka.
                  return /^\s*[\u2022\u25CF]/.test(title) ? 1 : 0;
                }

                function replyRouteType() {
                  var path = (window.location.pathname || '').toLowerCase();
                  if (/(chat|conversation|thread)/.test(path) &&
                      !/(chats|conversations|threads)\/?$/.test(path)) {
                    return 'chat';
                  }
                  if (path === '/' || path === '' ||
                      /(chats|conversations|threads|inbox|list)\/?$/
                        .test(path)) {
                    return 'list';
                  }
                  return 'other';
                }

                function updateReplyDiag(snapshot) {
                  if (!window.__museReplyDiag) window.__museReplyDiag = {};
                  var d = window.__museReplyDiag;
                  d.assistantNodeCount = snapshot.assistantCount;
                  d.unreadIndicatorCount = snapshot.unreadIndicatorCount;
                  d.unreadTotalCount = snapshot.unreadCount;
                  d.titleUnreadCount = snapshot.titleUnread;
                  d.routeType = snapshot.routeType;
                  d.checkedAt = Date.now();
                  return d;
                }

                function maybeEmitReplyDiag(force) {
                  var now = Date.now();
                  var d = window.__museReplyDiag || {};
                  var key = [
                    d.observerInstalled ? 1 : 0,
                    d.assistantNodeCount, d.unreadIndicatorCount,
                    d.unreadTotalCount, d.titleUnreadCount, d.routeType,
                    d.networkEventCount || 0
                  ].join('|');
                  if (!force && key === window.__museReplyDiagKey &&
                      now - (window.__museReplyDiagEmitAt || 0) < 60000) {
                    return;
                  }
                  window.__museReplyDiagKey = key;
                  window.__museReplyDiagEmitAt = now;
                  if (window.__museEmitOpsDiagnostics) {
                    window.__museEmitOpsDiagnostics();
                  }
                }

                function replySnapshot() {
                  var assistants = topLevelMatches(ASSISTANT_SELECTOR);
                  var unread = unreadIndicatorStats();
                  var identity = assistants.length
                    ? assistantNodeIdentity(
                        assistants[assistants.length - 1])
                    : assistantNodeIdentity(null);
                  return {
                    route: window.location.pathname || '',
                    routeType: replyRouteType(),
                    assistantCount: assistants.length,
                    lastAssistantKey: identity.key,
                    lastAssistantSerial: identity.serial,
                    lastAssistantHeadHash: identity.headHash,
                    lastAssistantTailHash: identity.tailHash,
                    lastAssistantTextLength: identity.textLength,
                    unreadCount: unread.total,
                    unreadIndicatorCount: unread.nodes,
                    titleUnread: titleUnreadCount()
                  };
                }

                function resetReplyBaseline(snapshot, suppressMs) {
                  window.__museReplyState = {
                    route: snapshot.route,
                    routeType: snapshot.routeType,
                    assistantCount: snapshot.assistantCount,
                    lastAssistantKey: snapshot.lastAssistantKey,
                    lastAssistantSerial: snapshot.lastAssistantSerial,
                    lastAssistantHeadHash: snapshot.lastAssistantHeadHash,
                    lastAssistantTextLength:
                      snapshot.lastAssistantTextLength,
                    unreadCount: snapshot.unreadCount,
                    titleUnread: snapshot.titleUnread,
                    suppressUntil: Date.now() + (suppressMs || 0)
                  };
                  updateReplyDiag(snapshot);
                }

                // Baseline awal: pesan lama yang sedang dirender
                // tidak boleh menjadi badge. Setelah settle,
                // kenaikan jumlah pesan asisten / indikator unread
                // / angka unread di judul adalah sinyal baru.
                resetReplyBaseline(replySnapshot(), 2500);

                function detectIncomingAssistant() {
                  try {
                    var snap = replySnapshot();
                    updateReplyDiag(snap);
                    var state = window.__museReplyState;
                    // Native adalah sumber kebenaran foreground:
                    // WebView detached bisa tetap melaporkan
                    // visibilityState "visible" setelah pindah tab.
                    var hidden = !!window.__museReplyAccountBackground ||
                      document.visibilityState === 'hidden';
                    var networkPending = !!window.__museReplyNetworkPendingAt &&
                      Date.now() - window.__museReplyNetworkPendingAt < 60000;
                    if (!state) {
                      resetReplyBaseline(snap, 1500);
                      maybeEmitReplyDiag(false);
                      return;
                    }
                    if (snap.route !== state.route) {
                      // Pindah chat: render ulang pesan lama bukan
                      // balasan baru, jadi node asisten disuppress
                      // singkat. Angka judul global dan (bila tipe
                      // route sama) indikator unread tetap dihitung
                      // agar balasan pertama tidak tertelan.
                      var routeDelta = 0;
                      if (snap.titleUnread > state.titleUnread) {
                        routeDelta = Math.max(
                          routeDelta, snap.titleUnread - state.titleUnread);
                      }
                      if (snap.routeType === state.routeType &&
                          snap.unreadCount > state.unreadCount) {
                        routeDelta = Math.max(
                          routeDelta, snap.unreadCount - state.unreadCount);
                      }
                      resetReplyBaseline(snap, 1200);
                      maybeEmitReplyDiag(false);
                      if (routeDelta > 0) emitIncomingSignal(routeDelta);
                      return;
                    }
                    var suppressing = Date.now() < state.suppressUntil;
                    var delta = 0;
                    // Indikator unread/judul tidak pernah disuppress:
                    // keduanya bukan render ulang riwayat chat.
                    if (snap.unreadCount > state.unreadCount) {
                      delta = Math.max(
                        delta, snap.unreadCount - state.unreadCount);
                    }
                    if (snap.titleUnread > state.titleUnread) {
                      delta = Math.max(
                        delta, snap.titleUnread - state.titleUnread);
                    }
                    if (snap.assistantCount > state.assistantCount) {
                      // Masa suppress hanya untuk render awal saat
                      // halaman terlihat. Saat akun ditinggalkan
                      // (hidden/detached), kenaikan node adalah
                      // balasan pertama setelah pindah tab dan
                      // tidak boleh tertelan. Pengecualian: baseline
                      // masih 0 pada render awal tanpa event
                      // jaringan, itu kemungkinan riwayat dimuat.
                      var initialHistoryLoad = suppressing && hidden &&
                        state.assistantCount === 0 && !networkPending;
                      if ((!suppressing || hidden) && !initialHistoryLoad) {
                        delta = Math.max(
                          delta, snap.assistantCount - state.assistantCount);
                      }
                    } else if (
                      snap.assistantCount > 0 &&
                      state.assistantCount > 0 &&
                      hidden &&
                      (
                        // Node DOM terakhir benar-benar diganti:
                        // serial WeakMap berbeda walau atribut
                        // generik/kosong dan count tetap, mis. 25.
                        (snap.lastAssistantSerial &&
                         state.lastAssistantSerial &&
                         snap.lastAssistantSerial !==
                           state.lastAssistantSerial) ||
                        // Node yang sama dipakai ulang untuk pesan
                        // lain: kepala teks yang sudah cukup panjang
                        // berubah total. Streaming balasan yang sama
                        // mempertahankan kepala teksnya.
                        (snap.lastAssistantSerial ===
                           state.lastAssistantSerial &&
                         state.lastAssistantTextLength >= 64 &&
                         snap.lastAssistantHeadHash &&
                         state.lastAssistantHeadHash &&
                         snap.lastAssistantHeadHash !==
                           state.lastAssistantHeadHash)
                      )
                    ) {
                      delta = Math.max(delta, 1);
                    }
                    if (delta === 0 && networkPending && hidden &&
                        (snap.assistantCount !== state.assistantCount ||
                         snap.lastAssistantKey !== state.lastAssistantKey)) {
                      // Event jaringan chat/notifikasi + perubahan
                      // snapshot apa pun (termasuk virtualisasi)
                      // adalah sinyal; event jaringan sendirian
                      // tidak, agar polling rutin tidak palsu.
                      delta = 1;
                    }
                    // Baseline selalu mengikuti keadaan terbaru,
                    // termasuk penurunan karena virtualisasi /
                    // pesan sudah dibaca.
                    resetReplyBaseline(
                      snap,
                      suppressing && !hidden
                        ? state.suppressUntil - Date.now() : 0);
                    if (delta > 0) {
                      window.__museReplyNetworkPendingAt = 0;
                      emitIncomingSignal(delta);
                    }
                    maybeEmitReplyDiag(false);
                  } catch (e) {}
                }

                // Dipanggil native berkala untuk akun warm detached
                // bila timer JS ditahan, dan oleh event jaringan.
                window.__musePollReplyDetection = function() {
                  detectIncomingAssistant();
                  // Timer JS bisa ditahan saat detached; polling
                  // native juga mengantar delta antrean dedupe.
                  if (pendingReplyDelta > 0 &&
                      Date.now() -
                        (window.__museLastReplySignalAt || 0) >= 2000) {
                    flushPendingReplySignal();
                  }
                };
                // Probe penyegaran background untuk native:
                // signature hanya hash generik (tanpa ID route/isi
                // chat) yang stabil melewati reload, plus status
                // aman reload. Draft/upload/progress/generating
                // memblokir reload agar tidak menghilangkan kerja.
                // Alasan generik reload tertunda: '' = aman,
                // selain itu route/draft/upload/generating.
                function backgroundReloadBlockReason(routeType) {
                  if (routeType !== 'chat' && routeType !== 'list') {
                    return 'route';
                  }
                  try {
                    var fields = document.querySelectorAll(
                      'textarea, input, [contenteditable="true"], ' +
                      '[contenteditable=""]'
                    );
                    var fieldLimit = Math.min(fields.length, 100);
                    for (var i = 0; i < fieldLimit; i++) {
                      var field = fields[i];
                      var type = String(field.type || '').toLowerCase();
                      if (type === 'file') {
                        if (field.files && field.files.length) return 'upload';
                        continue;
                      }
                      if (type === 'hidden' || type === 'checkbox' ||
                          type === 'radio' || type === 'button' ||
                          type === 'submit' || type === 'password') {
                        continue;
                      }
                      var value = typeof field.value === 'string'
                        ? field.value
                        : (field.textContent || '');
                      if (String(value).trim()) return 'draft';
                    }
                    if (document.querySelector(
                        '[role="progressbar"], [aria-busy="true"], ' +
                        '[data-testid*="uploading" i], ' +
                        '[class*="uploading" i], ' +
                        '[data-testid*="upload-progress" i], ' +
                        '[class*="upload-progress" i]')) {
                      return 'upload';
                    }
                    var buttons = document.querySelectorAll(
                      'button[aria-label], button[title]');
                    var buttonLimit = Math.min(buttons.length, 100);
                    for (var b = 0; b < buttonLimit; b++) {
                      var label = (
                        (buttons[b].getAttribute('aria-label') || '') +
                        ' ' + (buttons[b].getAttribute('title') || '')
                      );
                      if (/^(stop|berhenti|hentikan)(\s|$)/i.test(label.trim())) {
                        return 'generating';
                      }
                    }
                  } catch (e) {
                    return 'draft';
                  }
                  return '';
                }
                window.__museBackgroundRefreshProbe = function() {
                  try {
                    var snap = replySnapshot();
                    updateReplyDiag(snap);
                    var signatureRaw = [
                      lightweightHash(snap.route),
                      snap.routeType,
                      snap.assistantCount,
                      snap.lastAssistantHeadHash,
                      snap.lastAssistantTailHash,
                      snap.lastAssistantTextLength,
                      snap.unreadCount,
                      snap.titleUnread
                    ].join('|');
                    return JSON.stringify({
                      signature: 'sig-' + lightweightHash(signatureRaw),
                      routeType: snap.routeType,
                      safeToReload:
                        backgroundReloadBlockReason(snap.routeType) === '',
                      reloadBlockReason:
                        backgroundReloadBlockReason(snap.routeType),
                      observerInstalled: true,
                      assistantCount: snap.assistantCount,
                      unreadTotal: snap.unreadCount,
                      titleUnread: snap.titleUnread
                    });
                  } catch (e) {
                    return null;
                  }
                };
                // Dipanggil native tepat sebelum akun ditinggalkan:
                // tandai background eksplisit dan ambil baseline
                // saat itu juga, tanpa suppress.
                window.__museMarkReplyBackground = function() {
                  try {
                    window.__museReplyAccountBackground = true;
                    // Sinyal yang masih antre dari masa foreground
                    // sudah terlihat pengguna; jangan jadikan badge.
                    clearPendingReplySignal();
                    var snap = replySnapshot();
                    resetReplyBaseline(snap, 0);
                    maybeEmitReplyDiag(true);
                  } catch (e) {}
                };
                window.__museMarkReplyForeground = function() {
                  try {
                    window.__museReplyAccountBackground = false;
                    var snap = replySnapshot();
                    resetReplyBaseline(snap, 0);
                    maybeEmitReplyDiag(true);
                  } catch (e) {}
                };
                if (window.Notification && !window.__museNotifHooked) {
                  window.__museNotifHooked = true;
                  var OrigNotif = window.Notification;
                  window.Notification = function(title, opts) {
                    try {
                      emitIncomingSignal(1);
                    } catch (e) {}
                    return new OrigNotif(title, opts);
                  };
                  window.Notification.permission = OrigNotif.permission;
                  window.Notification.requestPermission = OrigNotif.requestPermission ? OrigNotif.requestPermission.bind(OrigNotif) : undefined;
                }

                // Observer balasan terpisah dan ringan: childList
                // saja (tanpa characterData), debounce 600 ms, dan
                // TIDAK berhenti saat visibilityState hidden.
                // Akun warm non-aktif memang hidden/detached;
                // menggate-nya di sini adalah penyebab badge tab
                // tidak muncul. Panel/identity tetap memakai
                // observer lambat terpisah di bawah.
                var replyTimer = null;
                var replyObserver = new MutationObserver(function() {
                  if (replyTimer) return;
                  replyTimer = setTimeout(function() {
                    replyTimer = null;
                    detectIncomingAssistant();
                  }, 600);
                });
                if (document.body) {
                  replyObserver.observe(document.body, {
                    childList: true, subtree: true
                  });
                }
                var titleEl = document.querySelector('title');
                if (titleEl) {
                  replyObserver.observe(titleEl, {
                    childList: true, subtree: true
                  });
                }
                if (!window.__museReplyDiag) window.__museReplyDiag = {};
                window.__museReplyDiag.observerInstalled = true;
                updateReplyDiag(replySnapshot());
                maybeEmitReplyDiag(true);
                // Cadangan ringan untuk perubahan atribut/indikator
                // yang tidak memicu childList. Query selector saja,
                // tanpa membaca isi chat.
                if (!window.__museReplyPollInstalled) {
                  window.__museReplyPollInstalled = true;
                  setInterval(detectIncomingAssistant, 20000);
                }

                setTimeout(function() {
                  window.__musePageSettled = true;
                  detectIdentity();
                  detectPanelState();
                  if (window.__museReplyAccountBackground ||
                      document.visibilityState === 'hidden') {
                    // Sudah pindah tab sebelum settle: jangan reset
                    // baseline, balasan pertama harus terdeteksi.
                    detectIncomingAssistant();
                  } else {
                    resetReplyBaseline(replySnapshot(), 0);
                    maybeEmitReplyDiag(false);
                  }
                }, 2500);

                var extTimer = null;
                var lastExtRunAt = 0;
                var extObserver = new MutationObserver(function() {
                  if (extTimer) return;
                  var wait = Math.max(1200, 5000 - (Date.now() - lastExtRunAt));
                  extTimer = setTimeout(function() {
                    extTimer = null;
                    if (document.visibilityState === 'hidden') return;
                    lastExtRunAt = Date.now();
                    detectIdentity();
                    detectPanelState();
                  }, wait);
                });
                if (document.body) {
                  extObserver.observe(document.body, { childList: true, subtree: true });
                }
              }

              // Auto-sync sekali setelah halaman tenang/idle agar
              // tidak bersaing dengan pemuatan Ruang/Galeri.
              if (!window.__museInitialSyncScheduled) {
                window.__museInitialSyncScheduled = true;
                whenIdle(function() {
                  window.__museSyncUsageNow(false);
                }, 5000);
              }
            })();
        """.trimIndent()
    }
}
