package com.museai.container

/**
 * Validasi unduhan blob:/data: murni (tanpa dependensi Android) — v2.0.0.
 *
 * Isi file blob/data melewati bridge sebagai base64 sehingga harus
 * dibatasi ukurannya dan tipe MIME-nya divalidasi sebelum disimpan
 * ke Downloads. Unduhan http(s) biasa tetap lewat DownloadManager.
 */
object DownloadLogic {
    /** Batas isi blob/data yang diterima lewat bridge: 25 MB. */
    const val MAX_BRIDGE_BYTES: Long = 25L * 1024L * 1024L

    // Tipe yang diizinkan untuk disimpan dari blob:/data:.
    // text/html dan image/svg+xml sengaja tidak diizinkan (konten aktif).
    private val ALLOWED_MIME_TYPES = setOf(
        "application/octet-stream",
        "application/pdf",
        "application/zip",
        "application/json",
        "application/vnd.android.package-archive",
        "application/msword",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "application/vnd.ms-excel",
        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "application/vnd.ms-powerpoint",
        "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        "text/plain",
        "text/csv",
        "text/markdown",
        "image/png",
        "image/jpeg",
        "image/gif",
        "image/webp",
        "audio/mpeg",
        "audio/wav",
        "audio/ogg",
        "audio/mp4",
        "video/mp4",
        "video/webm",
        "video/quicktime"
    )

    private val EXTENSION_BY_MIME = mapOf(
        "application/pdf" to ".pdf",
        "application/zip" to ".zip",
        "application/json" to ".json",
        "application/vnd.android.package-archive" to ".apk",
        "text/plain" to ".txt",
        "text/csv" to ".csv",
        "text/markdown" to ".md",
        "image/png" to ".png",
        "image/jpeg" to ".jpg",
        "image/gif" to ".gif",
        "image/webp" to ".webp",
        "audio/mpeg" to ".mp3",
        "audio/wav" to ".wav",
        "audio/ogg" to ".ogg",
        "audio/mp4" to ".m4a",
        "video/mp4" to ".mp4",
        "video/webm" to ".webm",
        "video/quicktime" to ".mov"
    )

    /** Normalisasi MIME: buang parameter (; charset=...), lowercase. */
    fun normalizeMimeType(raw: String?): String =
        raw?.substringBefore(';')?.trim()?.lowercase().orEmpty()

    fun isAllowedMimeType(raw: String?): Boolean =
        normalizeMimeType(raw) in ALLOWED_MIME_TYPES

    /** Perkiraan byte hasil decode base64 (tanpa benar-benar men-decode). */
    fun estimatedDecodedBytes(base64Length: Int): Long =
        if (base64Length <= 0) 0L else (base64Length.toLong() * 3L) / 4L

    fun isBase64WithinLimit(base64Length: Int): Boolean =
        estimatedDecodedBytes(base64Length) <= MAX_BRIDGE_BYTES

    fun isByteCountWithinLimit(byteCount: Long): Boolean =
        byteCount in 1..MAX_BRIDGE_BYTES

    /**
     * Nama file aman: buang komponen path, karakter kontrol/terlarang,
     * batasi panjang, dan tambahkan ekstensi dari MIME bila belum ada.
     */
    fun sanitizeFilename(rawName: String?, rawMimeType: String?): String {
        var name = rawName.orEmpty()
            .substringAfterLast('/')
            .substringAfterLast('\\')
            .trim()
        name = name.filter { ch ->
            ch.code >= 32 && ch !in "<>:\"|?*"
        }.trim().trim('.')
        if (name.isEmpty()) name = "download"
        if (!name.contains('.')) {
            name += EXTENSION_BY_MIME[normalizeMimeType(rawMimeType)].orEmpty()
        }
        if (name.length > 120) {
            val dot = name.lastIndexOf('.')
            val extensionLength = if (dot > 0) name.length - dot else 0
            name = if (dot > 0 && extensionLength in 2..20) {
                name.substring(0, 120 - extensionLength) + name.substring(dot)
            } else {
                name.substring(0, 120)
            }
        }
        return name
    }
}
