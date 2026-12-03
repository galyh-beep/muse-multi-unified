package com.museai.container

/**
 * Logika update checker murni (tanpa dependensi Android) — v2.0.0.
 * URL rilis terpusat di [AppConfig.RELEASES_API_URL]; bila kosong,
 * checker nonaktif dan tidak menghubungi repo mana pun.
 */
object UpdateLogic {

    /** URL API rilis valid hanya bila HTTPS dan berbentuk URL http(s) wajar. */
    fun isValidReleasesApiUrl(url: String?): Boolean {
        val value = url?.trim().orEmpty()
        if (!value.startsWith("https://", ignoreCase = true)) return false
        val host = value.substringAfter("://").substringBefore('/').substringBefore('?')
        return host.isNotEmpty() && host.contains('.') && !host.contains(' ')
    }

    /** "v2.1.0" -> "2.1.0"; buang suffix "-debug" dan sejenisnya. */
    fun normalizeVersion(version: String?): String =
        version?.trim().orEmpty().removePrefix("v").removePrefix("V").substringBefore('-')

    /** Bandingkan versi per segmen angka ("2.9" < "2.10"). */
    fun compareVersions(a: String?, b: String?): Int {
        val pa = normalizeVersion(a).split(".")
        val pb = normalizeVersion(b).split(".")
        val count = maxOf(pa.size, pb.size)
        for (i in 0 until count) {
            val x = pa.getOrNull(i)?.toIntOrNull() ?: 0
            val y = pb.getOrNull(i)?.toIntOrNull() ?: 0
            if (x != y) return x.compareTo(y)
        }
        return 0
    }

    fun isNewer(latestTag: String?, currentVersion: String?): Boolean =
        compareVersions(latestTag, currentVersion) > 0
}
