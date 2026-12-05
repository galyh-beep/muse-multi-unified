package com.museai.container

import android.annotation.SuppressLint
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
import android.webkit.CookieManager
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
    private var appContext: Context? = null

    fun setAccountEventCallbacks(
        accountId: String,
        onIdentityDetected: (String) -> Unit,
        onSessionStatus: (vmState: String?, vmName: String?, expired: Boolean) -> Unit,
        onIncomingMessage: (String) -> Unit,
        onApprovalsUpdated: (Int?) -> Unit,
        onScheduledTasksUpdated: (List<String>) -> Unit,
        onEmailDetected: (String) -> Unit = {},
        onOpsDiagnostics: (OpsDiagnostics) -> Unit = {}
    ) {
        identityCallbacks[accountId] = onIdentityDetected
        sessionStatusCallbacks[accountId] = onSessionStatus
        incomingMessageCallbacks[accountId] = onIncomingMessage
        approvalsCallbacks[accountId] = onApprovalsUpdated
        scheduledTasksCallbacks[accountId] = onScheduledTasksUpdated
        emailCallbacks[accountId] = onEmailDetected
        opsDiagnosticsCallbacks[accountId] = onOpsDiagnostics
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
        progressCallbacks[account.id] = onProgressChanged
        usageCallbacks[account.id] = onUsageCaptured
        syncFailedCallbacks[account.id] = onUsageSyncFailed
        rendererGoneCallbacks[account.id] = onRendererGone
        pauseOtherWebViews(exceptId = account.id)

        cachedWebViews[account.id]?.let { existing ->
            (existing.parent as? ViewGroup)?.removeView(existing)
            existing.post {
                existing.resumeTimers()
                existing.onResume()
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
                    (v as? WebView)?.onPause()
                }
            })

            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                cacheMode = WebSettings.LOAD_DEFAULT
                allowFileAccess = true
                allowContentAccess = true
                mediaPlaybackRequiresUserGesture = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                useWideViewPort = true
                loadWithOverviewMode = true
                setSupportZoom(true)
                builtInZoomControls = true
                displayZoomControls = false
            }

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
                    // blob:/data: ditangani DownloadListener + bridge,
                    // jangan dilempar ke aplikasi eksternal.
                    if (scheme == "blob" || scheme == "data") {
                        return true
                    }
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, uri))
                    }
                    return true
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (view != null && url?.contains("muse.ai", ignoreCase = true) == true) {
                        view.evaluateJavascript(USAGE_OBSERVER_JS, null)
                        injectHelperScripts(view)
                    }
                }

                override fun onRenderProcessGone(
                    view: WebView?,
                    detail: RenderProcessGoneDetail?
                ): Boolean {
                    destroyWebView(account.id, clearCache = false)
                    rendererGoneCallbacks[account.id]?.invoke()
                    return true
                }
            }

            webChromeClient = object : WebChromeClient() {
                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                    progressCallbacks[account.id]?.invoke(newProgress)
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
        return webView
    }

    /**
     * Injeksi script bantu v2.0.0 (masing-masing ber-guard sendiri
     * sehingga aman dievaluasi berulang): pembaca email konteks akun,
     * Enter = baris baru, dan penangkap unduhan blob:.
     */
    private fun injectHelperScripts(webView: WebView) {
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

    fun pauseOtherWebViews(exceptId: String? = null) {
        cachedWebViews.forEach { (id, webView) ->
            if (id != exceptId) {
                runCatching { webView.onPause() }
            }
        }
    }

    fun pauseAllWebViews() {
        pauseOtherWebViews(exceptId = null)
    }

    fun resumeActiveWebView(accountId: String) {
        val webView = cachedWebViews[accountId] ?: return
        runCatching {
            nudgeWebViewPaint(webView)
        }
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

    private fun evictOldestWarmIfNeeded(exceptId: String) {
        while (cachedWebViews.size >= MAX_WARM_WEBVIEWS) {
            val victim = cachedWebViews.keys.firstOrNull { it != exceptId } ?: break
            destroyWebView(victim, clearCache = false)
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

    fun destroyWebView(profileId: String, clearCache: Boolean = true) {
        progressCallbacks.remove(profileId)
        usageCallbacks.remove(profileId)
        syncFailedCallbacks.remove(profileId)
        rendererGoneCallbacks.remove(profileId)
        val webView = cachedWebViews.remove(profileId) ?: return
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
        val keys = cachedWebViews.keys.toList()
        keys.forEach { destroyWebView(it, clearCache = false) }
    }

    fun scanUsageNow(webView: WebView) {
        webView.evaluateJavascript(USAGE_OBSERVER_JS) {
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
         * DOM kandidat ops, keberadaan panel lama. Disanitasi ulang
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
                        obj.optBoolean("legacyPanelPresent", false)
                )
            }.getOrNull() ?: return
            postToWebView { opsDiagnosticsCallbacks[accountId]?.invoke(parsed) }
        }

        @JavascriptInterface
        fun onIncomingMessage(preview: String) {
            val clean = preview.trim()
            postToWebView { incomingMessageCallbacks[accountId]?.invoke(clean) }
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
        private const val MAX_WARM_WEBVIEWS = 3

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
                  for (var i = 0; i < storage.length; i++) {
                    var key = storage.key(i);
                    if (!key) continue;
                    var email = extractFromStorageValue(key, storage.getItem(key));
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
                  for (var i = 0; i < nodes.length; i++) {
                    var raw = nodes[i].textContent ||
                      (nodes[i].getAttribute ? nodes[i].getAttribute('content') || '' : '');
                    if (!raw || raw.indexOf('@') === -1) continue;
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
                  for (var s = 0; s < scripts.length; s++) {
                    var text = scripts[s].textContent || '';
                    if (!text || text.indexOf('@') === -1) continue;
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
                    for (var i = 0; i < els.length; i++) {
                      var el = els[i];
                      if (seen.indexOf(el) !== -1) continue;
                      seen.push(el);
                      var text = [
                        el.innerText || '',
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
              function scan() {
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
                return true;
              }
              setInterval(scan, 8000);
              setTimeout(scan, 1500);
              var lastObserverRun = 0;
              try {
                new MutationObserver(function() {
                  var now = Date.now();
                  if (now - lastObserverRun < 2000) return;
                  lastObserverRun = now;
                  scan();
                }).observe(document.body, { childList: true, subtree: true, characterData: true });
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

              var FALLBACK_SUB_ACTION_ID = '406cd44441421b58cea8309747129141947de9f499';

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
                var lines = text.split(/\r?\n/);
                for (var i = 0; i < lines.length; i++) {
                  var line = lines[i].trim();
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
                var rawText = body.innerText || '';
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
                var key = JSON.stringify(parsed);
                if (isManual || window.__museLastUsagePayload !== key) {
                  window.__museLastUsagePayload = key;
                  if (window.MuseContainerBridge && window.MuseContainerBridge.onUsageParsed) {
                    window.MuseContainerBridge.onUsageParsed(key, !!isManual);
                  }
                }
                return true;
              }

              function emitEmailFromObject(obj, depth, accountContext) {
                if (!obj || typeof obj !== 'object' || depth > 6) return false;
                var keys = Object.keys(obj);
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
                      emitEmailFromObject(value, depth + 1, childContext)) {
                    return true;
                  }
                }
                return false;
              }

              async function resolveSubscriptionActionId() {
                if (window.__museSubActionId) return window.__museSubActionId;
                try {
                  var scripts = document.querySelectorAll('script[src*="/_next/static/"]');
                  for (var i = 0; i < scripts.length; i++) {
                    var src = scripts[i].src;
                    if (!src) continue;
                    try {
                      var res = await window.__museRawFetch(src, { cache: 'force-cache' });
                      var txt = await res.text();
                      var m = txt.match(/["']([0-9a-f]{40,42})["'][^;\n]{0,120}"fetchSubscriptionAction"/);
                      if (m && m[1]) {
                        window.__museSubActionId = m[1];
                        return m[1];
                      }
                    } catch (e) {}
                  }
                } catch (e) {}
                return FALLBACK_SUB_ACTION_ID;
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
                    var txt = await res.text();
                    var parsed = parseRscText(txt);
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
                  var limit = Math.min(els.length, 1500);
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

              function emitOpsDiagnostics() {
                try {
                  if (!window.__museOpsDiag) {
                    window.__museOpsDiag = {
                      sessionHttpStatus: null,
                      sessionTopKeys: []
                    };
                  }
                  var payload = {
                    sessionHttpStatus: window.__museOpsDiag.sessionHttpStatus,
                    sessionTopKeys: window.__museOpsDiag.sessionTopKeys,
                    candidateMarkers: collectOpsMarkers(),
                    legacyPanelPresent: !!document.querySelector(
                      '[data-testid="hatch-status-panel-sliding-surface"]'
                    )
                  };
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
              function scanOpsObject(obj, depth, vmContext, found) {
                if (!obj || typeof obj !== 'object' || depth > 6) return found;
                if (Array.isArray(obj)) {
                  for (var a = 0; a < obj.length && a < 50; a++) {
                    scanOpsObject(obj[a], depth + 1, vmContext, found);
                  }
                  return found;
                }
                var keys = Object.keys(obj);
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
                      value, depth + 1, vmContext || isVmKey, found
                    );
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

              function scanOpsPayload(text, httpStatus, isSession) {
                if (!text) {
                  if (isSession) {
                    emitOpsFound(
                      { state: '', name: '', approvals: null },
                      httpStatus, true
                    );
                  }
                  return;
                }
                var slice = text.slice(0, 262144);
                var parsed = null;
                try { parsed = JSON.parse(slice); } catch (e) {}
                if (parsed && typeof parsed === 'object') {
                  if (isSession) {
                    try { emitEmailFromObject(parsed, 0, true); } catch (e) {}
                    if (!window.__museOpsDiag) {
                      window.__museOpsDiag = {
                        sessionHttpStatus: null, sessionTopKeys: []
                      };
                    }
                    window.__museOpsDiag.sessionHttpStatus = httpStatus;
                    window.__museOpsDiag.sessionTopKeys = Array.isArray(parsed)
                      ? []
                      : Object.keys(parsed).map(function(k) {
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
                } else {
                  if (isSession) {
                    if (!window.__museOpsDiag) {
                      window.__museOpsDiag = {
                        sessionHttpStatus: null, sessionTopKeys: []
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
                rawFetch('/api/session', { credentials: 'same-origin' })
                  .then(function(res) {
                    return res.text().then(function(txt) {
                      scanOpsPayload(txt, res.status, true);
                    }).catch(function() {
                      scanOpsPayload('', res.status, true);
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
                if (/\/api\/falco/.test(url)) return false;
                if (/(chat|message|stream|run|agent)/i.test(url) &&
                    url.indexOf('/api/session') === -1) return false;
                return true;
              }

              if (!window.__museRawFetch) {
                window.__museRawFetch = window.fetch.bind(window);
                window.fetch = async function() {
                  var args = arguments;
                  var url = typeof args[0] === 'string' ? args[0] : (args[0] && args[0].url) || '';
                  var res = await window.__museRawFetch.apply(window, args);
                  try {
                    var isSession = url.indexOf('/api/session') !== -1;
                    var contentType = '';
                    try {
                      contentType = res.headers.get('content-type') || '';
                    } catch (e) {}
                    var scannableType = !contentType ||
                      /(json|text\/plain|text\/x-component)/i.test(contentType);
                    var contentLength = 0;
                    try {
                      contentLength = parseInt(
                        res.headers.get('content-length') || '0', 10
                      ) || 0;
                    } catch (e) {}
                    if (!isSession && contentLength > 1048576) {
                      scannableType = false;
                    }
                    if (shouldScanOpsUrl(url) && scannableType) {
                      var opsClone = res.clone();
                      opsClone.text().then(function(txt) {
                        scanOpsPayload(txt, res.status, isSession);
                      }).catch(function() {
                        if (isSession) scanOpsPayload('', res.status, true);
                      });
                    } else if (res.status === 401 && isSameOriginUrl(url)) {
                      emitOpsFound(
                        { state: '', name: '', approvals: null }, 401, true
                      );
                    }
                    if (url && (url === '/' || url.indexOf('muse.ai/') !== -1) && url.indexOf('/api/falco') === -1) {
                      var clone = res.clone();
                      clone.text().then(function(txt) {
                        var subParsed = parseRscText(txt);
                        if (subParsed) {
                          emitQuota(subParsed, false);
                        } else if (/\/api\/hatch\/.*(chat|message|run|agent|stream)/i.test(url)) {
                          if (window.__musePostChatTimer) clearTimeout(window.__musePostChatTimer);
                          window.__musePostChatTimer = setTimeout(function() {
                            window.__museSyncUsageNow(false);
                          }, 2200);
                        }
                      }).catch(function() {});
                    }
                  } catch (e) {}
                  return res;
                };
              }

              if (window.XMLHttpRequest && !window.__museXhrHooked) {
                window.__museXhrHooked = true;
                var origOpen = XMLHttpRequest.prototype.open;
                XMLHttpRequest.prototype.open = function(method, url) {
                  try { this.__museOpsUrl = String(url || ''); } catch (e) {}
                  return origOpen.apply(this, arguments);
                };
                var origSend = XMLHttpRequest.prototype.send;
                XMLHttpRequest.prototype.send = function() {
                  try {
                    var xhr = this;
                    xhr.addEventListener('load', function() {
                      try {
                        var url = xhr.__museOpsUrl || '';
                        if (!shouldScanOpsUrl(url)) return;
                        if (xhr.responseType && xhr.responseType !== 'text' &&
                            xhr.responseType !== 'json') return;
                        var txt = '';
                        if (xhr.responseType === 'json' && xhr.response) {
                          txt = JSON.stringify(xhr.response);
                        } else {
                          txt = xhr.responseText || '';
                        }
                        scanOpsPayload(
                          txt, xhr.status,
                          url.indexOf('/api/session') !== -1
                        );
                      } catch (e) {}
                    });
                  } catch (e) {}
                  return origSend.apply(this, arguments);
                };
              }

              if (!window.__museSessionProbeScheduled) {
                window.__museSessionProbeScheduled = true;
                setTimeout(probeSessionExplicit, 900);
              }

              if (!window.__museUsageObserverInstalled) {
                window.__museUsageObserverInstalled = true;
                var timer = null;
                var observer = new MutationObserver(function() {
                  if (timer) clearTimeout(timer);
                  timer = setTimeout(function() {
                    var domParsed = extractDomUsage();
                    if (domParsed) emitQuota(domParsed, false);
                  }, 500);
                });
                if (document.body) {
                  observer.observe(document.body, { childList: true, subtree: true, characterData: true });
                }
              }

              if (!window.__museExtendedObserversInstalled) {
                window.__museExtendedObserversInstalled = true;
                window.__musePageSettled = false;
                window.__museLastAssistantCount = 0;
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
                  var m = String(text).match(
                    /approvals?\s*(?:\((\d{1,3})\)|[:\-]?\s*(\d{1,3})\b)/i
                  );
                  if (!m) return null;
                  return parseInt(m[1] || m[2], 10);
                }

                function detectApprovalCountBroad(panel) {
                  if (panel) {
                    var fromPanel = approvalCountFromText(panel.innerText || '');
                    if (fromPanel !== null) return fromPanel;
                  }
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
                        el.innerText || el.textContent || ''
                      ];
                      for (var s = 0; s < sources.length; s++) {
                        var count = approvalCountFromText(sources[s]);
                        if (count !== null) return count;
                      }
                      var ownText = (el.innerText || el.textContent || '').trim();
                      if (/^\d{1,3}$/.test(ownText)) {
                        return parseInt(ownText, 10);
                      }
                    }
                    var regions = document.querySelectorAll(
                      'header, nav, aside, [role="navigation"], [role="banner"]'
                    );
                    for (var r = 0; r < regions.length && r < 12; r++) {
                      var regionCount = approvalCountFromText(
                        regions[r].innerText || ''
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
                    if (window.__museEmitOpsDiagnostics) {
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

                // Satu sinyal balasan: dedupe antara deteksi pesan
                // asisten baru dan hook Notification supaya balasan
                // yang sama tidak terhitung dua kali. Isi pesan
                // TIDAK dikirim ke native (privasi notifikasi).
                function emitIncomingSignal() {
                  var now = Date.now();
                  if (window.__museLastReplySignalAt &&
                      now - window.__museLastReplySignalAt < 8000) return;
                  window.__museLastReplySignalAt = now;
                  if (window.MuseContainerBridge && window.MuseContainerBridge.onIncomingMessage) {
                    window.MuseContainerBridge.onIncomingMessage('');
                  }
                }

                function detectIncomingAssistant() {
                  try {
                    var msgs = document.querySelectorAll('[aria-label*="Assistant message" i], [data-testid*="assistant-message" i]');
                    var count = msgs.length;
                    if (!window.__musePageSettled) {
                      window.__museLastAssistantCount = count;
                      return;
                    }
                    if (count > window.__museLastAssistantCount) {
                      window.__museLastAssistantCount = count;
                      emitIncomingSignal();
                    }
                  } catch (e) {}
                }

                if (window.Notification && !window.__museNotifHooked) {
                  window.__museNotifHooked = true;
                  var OrigNotif = window.Notification;
                  window.Notification = function(title, opts) {
                    try {
                      emitIncomingSignal();
                    } catch (e) {}
                    return new OrigNotif(title, opts);
                  };
                  window.Notification.permission = OrigNotif.permission;
                  window.Notification.requestPermission = OrigNotif.requestPermission ? OrigNotif.requestPermission.bind(OrigNotif) : undefined;
                }

                setTimeout(function() {
                  window.__musePageSettled = true;
                  detectIdentity();
                  detectPanelState();
                  var msgs = document.querySelectorAll('[aria-label*="Assistant message" i], [data-testid*="assistant-message" i]');
                  window.__museLastAssistantCount = msgs.length;
                }, 2500);

                var extTimer = null;
                var extObserver = new MutationObserver(function() {
                  if (extTimer) clearTimeout(extTimer);
                  extTimer = setTimeout(function() {
                    detectIdentity();
                    detectPanelState();
                    detectIncomingAssistant();
                  }, 600);
                });
                if (document.body) {
                  extObserver.observe(document.body, { childList: true, subtree: true, characterData: true });
                }
              }

              // Auto-sync once shortly after page load without needing to open General
              if (!window.__museInitialSyncScheduled) {
                window.__museInitialSyncScheduled = true;
                setTimeout(function() {
                  window.__museSyncUsageNow(false);
                }, 1400);
              }
            })();
        """.trimIndent()
    }
}
