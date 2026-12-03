package com.museai.container

/**
 * Konfigurasi terpusat aplikasi (v2.0.0).
 *
 * [RELEASES_API_URL] adalah satu-satunya tempat URL API rilis untuk
 * update checker, menunjuk repo terpadu `galyh-beep/muse-multi-unified`.
 * URL wajib HTTPS; URL non-HTTPS ditolak oleh [UpdateLogic].
 * Respons yang diharapkan: JSON dengan `tag_name` (mis. `v2.1.0`),
 * `html_url`, dan opsional `assets[].browser_download_url` (.apk).
 */
object AppConfig {
    const val RELEASES_API_URL: String = "https://api.github.com/repos/galyh-beep/muse-multi-unified/releases/latest"

    /** true hanya bila URL rilis sudah diisi dan valid (HTTPS). */
    val isUpdateCheckConfigured: Boolean
        get() = UpdateLogic.isValidReleasesApiUrl(RELEASES_API_URL)
}
