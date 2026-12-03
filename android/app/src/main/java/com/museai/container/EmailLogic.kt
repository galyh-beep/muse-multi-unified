package com.museai.container

/**
 * Logika email murni (tanpa dependensi Android) — v2.0.0.
 *
 * Dipisah dari UI/repository supaya bisa diuji di JVM biasa
 * (lihat app/src/test/.../PureLogicChecks.kt). Pola pemindaian
 * konteks akun mengikuti email.js (Windows v1.2.0) dan EMAIL_JS
 * (Android v0.29): hanya konteks akun (menu profil/dialog
 * Settings/identity/storage berkunci identitas), bukan isi chat.
 *
 * Keamanan: fungsi di sini tidak pernah me-log email.
 */
object EmailLogic {
    const val SOURCE_AUTO = "auto"
    const val SOURCE_MANUAL = "manual"

    private val EMAIL_REGEX = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")

    // Domain/alamat yang jelas bukan email user yang login (hasil
    // deteksi otomatis saja; email manual user tidak diblokir).
    private val BLOCKED_DOMAINS = listOf(
        "example.com", "example.org", "example.net",
        "muse.ai", "meta.com", "facebook.com",
        "instagram.com", "fb.com", "sentry.io"
    )
    private val BLOCKED_LOCAL = setOf(
        "noreply", "no-reply", "donotreply", "support",
        "help", "info", "admin", "postmaster", "mailer-daemon"
    )
    private val STORAGE_IDENTITY_KEY =
        Regex("(user|account|profile|email|auth|identity|session)", RegexOption.IGNORE_CASE)

    /** Normalisasi: trim + lowercase. */
    fun normalize(raw: String?): String = raw?.trim()?.lowercase().orEmpty()

    /**
     * Validasi format email (manual maupun hasil deteksi):
     * satu '@', local part wajar, domain berlabel valid, TLD >= 2 huruf.
     */
    fun isValidEmail(raw: String?): Boolean {
        val email = normalize(raw)
        if (email.isEmpty() || email.length > 254) return false
        if (email.count { it == '@' } != 1) return false
        val local = email.substringBefore('@')
        val domain = email.substringAfter('@')
        if (local.isEmpty() || local.length > 64) return false
        if (local.startsWith(".") || local.endsWith(".") || local.contains("..")) return false
        if (!local.all { it.isLetterOrDigit() || it in "._%+-" }) return false
        if (domain.isEmpty() || domain.length > 253) return false
        if (domain.startsWith(".") || domain.endsWith(".") || domain.contains("..")) return false
        val labels = domain.split(".")
        if (labels.size < 2) return false
        for (label in labels) {
            if (label.isEmpty() || label.length > 63) return false
            if (label.startsWith("-") || label.endsWith("-")) return false
            if (!label.all { it.isLetterOrDigit() || it == '-' }) return false
        }
        val tld = labels.last()
        if (tld.length < 2 || !tld.all { it.isLetter() }) return false
        return true
    }

    /** Email ternormalisasi bila valid, selain itu string kosong. */
    fun validOrEmpty(raw: String?): String {
        val email = normalize(raw)
        return if (isValidEmail(email)) email else ""
    }

    /** Masuk akal sebagai email akun hasil deteksi otomatis. */
    fun isPlausibleAutoEmail(raw: String?): Boolean {
        val email = normalize(raw)
        if (!isValidEmail(email)) return false
        val local = email.substringBefore('@')
        val domain = email.substringAfter('@')
        if (local in BLOCKED_LOCAL) return false
        return BLOCKED_DOMAINS.none { domain == it || domain.endsWith(".$it") }
    }

    /**
     * Ambil email pertama yang masuk akal dari teks KONTEKS AKUN.
     * Pemanggil bertanggung jawab memastikan teks bukan isi chat.
     */
    fun extractFirstPlausible(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        for (match in EMAIL_REGEX.findAll(text)) {
            val candidate = match.value.trimEnd('.', ',', ';', ':', ')', ']')
            if (isPlausibleAutoEmail(candidate)) return normalize(candidate)
        }
        return ""
    }

    /** Ekstrak dari nilai storage hanya bila kuncinya berbau identitas akun. */
    fun extractFromStorageValue(key: String?, value: String?): String {
        if (key.isNullOrEmpty() || !STORAGE_IDENTITY_KEY.containsMatchIn(key)) return ""
        return extractFirstPlausible(value)
    }

    /**
     * Keputusan menerapkan email hasil deteksi otomatis.
     * Mengembalikan email baru yang harus disimpan, atau null bila
     * tidak ada perubahan. Email manual TIDAK pernah ditimpa auto.
     */
    fun resolveAutoEmail(
        currentEmail: String,
        currentSource: String,
        detectedRaw: String?
    ): String? {
        if (currentSource == SOURCE_MANUAL) return null
        val detected = normalize(detectedRaw)
        if (!isPlausibleAutoEmail(detected)) return null
        if (detected == normalize(currentEmail)) return null
        return detected
    }

    /** Teks tampilan kartu: email, atau "belum terbaca" bila kosong/tidak valid. */
    fun displayEmail(email: String?): String {
        val valid = validOrEmpty(email)
        return if (valid.isEmpty()) "belum terbaca" else valid
    }
}
