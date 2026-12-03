package com.museai.container

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * Update checker aman (v2.0.0), pola v0.29 tanpa dependensi baru
 * (HttpURLConnection + org.json bawaan Android).
 *
 * URL API rilis terpusat di [AppConfig.RELEASES_API_URL]. Bila
 * konstanta itu kosong, checker
 * mengembalikan [CheckResult.NotConfigured] dan TIDAK melakukan
 * permintaan jaringan ke repo lama mana pun.
 */
object UpdateChecker {
    private const val CONNECT_TIMEOUT_MS = 8000
    private const val READ_TIMEOUT_MS = 8000

    data class UpdateInfo(val tag: String, val downloadUrl: String)

    sealed interface CheckResult {
        /** URL rilis belum dikonfigurasi; tidak ada permintaan jaringan. */
        data object NotConfigured : CheckResult

        /** Ada versi lebih baru dari yang terpasang. */
        data class UpdateAvailable(val info: UpdateInfo) : CheckResult

        /** Sudah versi terbaru menurut API rilis. */
        data class UpToDate(val latestTag: String) : CheckResult

        /** Gagal (offline / error API / timeout / respons tidak valid). */
        data object Failed : CheckResult
    }

    /**
     * Cek update. BLOCKING — panggil dari thread background (IO).
     *
     * @param currentVersionName versionName terpasang (mis. "2.0.0"),
     * diambil pemanggil dari PackageManager.
     */
    fun checkNow(currentVersionName: String): CheckResult {
        val apiUrl = AppConfig.RELEASES_API_URL.trim()
        if (!UpdateLogic.isValidReleasesApiUrl(apiUrl)) {
            return CheckResult.NotConfigured
        }
        val info = runCatching { fetchLatest(apiUrl) }.getOrNull()
            ?: return CheckResult.Failed
        return if (UpdateLogic.isNewer(info.tag, currentVersionName)) {
            CheckResult.UpdateAvailable(info)
        } else {
            CheckResult.UpToDate(info.tag)
        }
    }

    /** Ambil release terbaru dari API. Melempar Exception bila gagal. */
    private fun fetchLatest(apiUrl: String): UpdateInfo {
        val connection = (URL(apiUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "MuseMultiUnified")
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            instanceFollowRedirects = false
        }
        try {
            if (connection.responseCode != HttpURLConnection.HTTP_OK) {
                throw java.io.IOException("Releases API HTTP ${connection.responseCode}")
            }
            val body = connection.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(body)
            val tag = json.optString("tag_name", "").trim()
            if (tag.isEmpty()) throw java.io.IOException("tag_name kosong")
            var downloadUrl = ""
            val assets = json.optJSONArray("assets")
            if (assets != null) {
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    if (asset.optString("name", "").endsWith(".apk", ignoreCase = true)) {
                        downloadUrl = asset.optString("browser_download_url", "")
                        break
                    }
                }
            }
            if (downloadUrl.isEmpty()) downloadUrl = json.optString("html_url", "")
            // Hanya URL HTTPS yang diteruskan ke UI.
            if (!downloadUrl.startsWith("https://", ignoreCase = true)) downloadUrl = ""
            return UpdateInfo(tag = tag, downloadUrl = downloadUrl)
        } finally {
            connection.disconnect()
        }
    }
}
