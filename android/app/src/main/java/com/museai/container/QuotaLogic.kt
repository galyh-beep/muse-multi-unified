package com.museai.container

/**
 * Logika murni kesegaran kuota token (v2.5.0): kapan kuota perlu
 * disync ulang dan kapan data tersimpan sudah basi sehingga tidak
 * boleh ditampilkan sebagai data kini.
 *
 * Basi bila waktu reset mingguan sudah lewat tetapi belum ada sync
 * sesudah reset itu (persen lama sudah tidak berlaku), atau sync
 * terakhir sangat lama. Akun cold tidak pernah dibuka paksa hanya
 * untuk sync; UI menandai datanya "perlu sync ulang".
 */
object QuotaLogic {

    /** Interval refresh berkala akun warm / jendela terbuka. */
    const val REFRESH_INTERVAL_MS = 15L * 60L * 1000L

    /** Sync lebih lama dari ini dianggap basi walau reset belum lewat. */
    const val STALE_SYNC_AGE_MS = 24L * 60L * 60L * 1000L

    /** Batas keras sync manual tombol kartu akun warm. */
    const val MANUAL_WARM_TIMEOUT_MS = 45_000L

    /** Batas keras sync manual akun cold (muat halaman + sync). */
    const val MANUAL_COLD_TIMEOUT_MS = 75_000L

    /**
     * Alasan gagal sync manual yang jujur untuk ditampilkan ke
     * pengguna. Kode berasal dari MuseWebViewManager; kode tak
     * dikenal tidak ditebak penyebabnya.
     */
    fun manualSyncFailureReason(code: String?): String = when (code) {
        "already_syncing" -> "sync kuota akun ini sedang berjalan"
        "busy" -> "sync akun lain sedang berjalan, coba lagi sebentar"
        "failed_load" -> "halaman akun gagal dibuka untuk sync"
        "failed_route" ->
            "akun belum di halaman muse.ai, buka akun lalu coba lagi"
        "failed_sync" ->
            "kuota tidak terbaca dari halaman akun; diagnostik aman " +
                "tersimpan di Monitor"
        "failed_panel_settings" ->
            "panel Pengaturan tidak ketemu di halaman akun; " +
                "diagnostik aman tersimpan di Monitor"
        "failed_panel_usage" ->
            "menu Penggunaan tidak ketemu di panel Pengaturan; " +
                "diagnostik aman tersimpan di Monitor"
        "failed_panel_text" ->
            "panel Penggunaan terbuka tapi teks kuota tidak terbaca; " +
                "diagnostik aman tersimpan di Monitor"
        "failed_panel_draft" ->
            "ada draft pesan belum terkirim, panel kuota tidak dibuka " +
                "agar draft tidak terganggu"
        "failed_timeout_load" -> "waktu habis saat memuat halaman akun"
        "failed_timeout_sync" -> "waktu habis saat menyync kuota"
        "cancelled" -> "sync dibatalkan"
        else -> "sync kuota gagal"
    }

    // --- Allowlist label panel Pengaturan -> Penggunaan ---
    // Hanya label ini yang boleh diklik programatis saat sync
    // manual; label berbahaya (logout/hapus/reset/dsb.) selalu
    // ditolak walau mengandung kata allowlist. Regex ini dicerminkan
    // di JS observer (MuseWebViewManager) dan Windows injected ops.
    private val DANGEROUS_LABEL = Regex(
        "(logout|log out|sign out|keluar|hapus|delete|remove|reset|" +
            "nonaktifkan|deactivate|tutup akun|close account|bayar|pay|" +
            "upgrade|tingkatkan|berlangganan sekarang|subscribe)",
        RegexOption.IGNORE_CASE
    )
    private val SETTINGS_LABEL = Regex(
        "^(pengaturan|settings|setelan|" +
            "akun\\s*(?:&|dan|and)\\s*(?:pengaturan|settings)|" +
            "account\\s*(?:&|and)\\s*settings)(\\s|[:\\-&]|\$)",
        RegexOption.IGNORE_CASE
    )
    private val USAGE_LABEL = Regex(
        "^(penggunaan|usage|kuota|quota|langganan|subscription|" +
            "batas penggunaan|usage limits?)(\\s|[:\\-]|\$)",
        RegexOption.IGNORE_CASE
    )
    private val GENERAL_LABEL = Regex(
        "^(umum|general)(\\s|[:\\-]|\$)",
        RegexOption.IGNORE_CASE
    )
    private val PROFILE_LABEL = Regex(
        "(profil|profile|akun|account|menu|lainnya|more)",
        RegexOption.IGNORE_CASE
    )

    private fun cleanLabel(label: String?): String =
        label?.trim()?.replace(Regex("\\s+"), " ").orEmpty()

    fun isDangerousPanelLabel(label: String?): Boolean =
        DANGEROUS_LABEL.containsMatchIn(cleanLabel(label))

    fun isSettingsPanelLabel(label: String?): Boolean {
        val clean = cleanLabel(label)
        return clean.length in 2..60 && !isDangerousPanelLabel(clean) &&
            SETTINGS_LABEL.containsMatchIn(clean)
    }

    fun isUsagePanelLabel(label: String?): Boolean {
        val clean = cleanLabel(label)
        return clean.length in 2..60 && !isDangerousPanelLabel(clean) &&
            USAGE_LABEL.containsMatchIn(clean)
    }

    /**
     * Jenis pemicu panel yang boleh diklik berikutnya (vc26).
     * Sesudah Pengaturan terbuka hanya item Penggunaan: klik
     * dock/profil lagi menutup panel dan menimpa kuota yang
     * sudah terbaca (bukti perangkat vc25).
     */
    fun panelTriggerKinds(settingsOpened: Boolean): List<String> =
        // Bukti video vc25: panel Pengaturan muse.ai tidak
        // memuat item Penggunaan; isinya Umum, Browser,
        // Konektor, ..., Logout. Sesudah settings_opened cari
        // Penggunaan dulu, kalau tidak ada klik Umum/General.
        if (settingsOpened) listOf("usage", "general")
        else listOf("usage", "settings", "profile")

    /**
     * Rekonsiliasi sukses sync manual (vc26): callback kuota
     * yang diterima selama attempt (waktu sync maju dari
     * baseline sebelum attempt) adalah SUKSES, walau alur
     * panel melaporkan failCode sesudahnya.
     */
    fun manualSyncSucceeded(
        baselineSyncedAtEpochMs: Long,
        latestCapturedAtEpochMs: Long,
        capturedDuringAttempt: Boolean
    ): Boolean = capturedDuringAttempt ||
        (latestCapturedAtEpochMs > 0L &&
            latestCapturedAtEpochMs != baselineSyncedAtEpochMs)

    fun isGeneralPanelLabel(label: String?): Boolean {
        val clean = cleanLabel(label)
        return clean.length in 2..60 && !isDangerousPanelLabel(clean) &&
            GENERAL_LABEL.containsMatchIn(clean)
    }

    fun isProfilePanelLabel(label: String?): Boolean {
        val clean = cleanLabel(label)
        return clean.length in 2..60 && !isDangerousPanelLabel(clean) &&
            !isSettingsPanelLabel(clean) && !isUsagePanelLabel(clean) &&
            !isGeneralPanelLabel(clean) &&
            PROFILE_LABEL.containsMatchIn(clean)
    }

    // Rentang epoch reset yang masuk akal (2020..2100). Nilai di luar
    // ini dari halaman dianggap tidak terbaca (0), bukan tebakan.
    private const val MIN_RESET_EPOCH_MS = 1_577_836_800_000L
    private const val MAX_RESET_EPOCH_MS = 4_102_444_800_000L

    /** Epoch reset valid atau 0 (belum terbaca). */
    fun sanitizeResetEpochMs(raw: Long): Long =
        if (raw in MIN_RESET_EPOCH_MS..MAX_RESET_EPOCH_MS) raw else 0L

    /**
     * Data kuota tersimpan sudah basi: reset mingguan terlewati
     * tanpa sync sesudahnya, waktu sync tidak diketahui, atau sync
     * terakhir lebih lama dari [STALE_SYNC_AGE_MS].
     */
    fun isStale(weeklyResetAtEpochMs: Long, syncedAtEpochMs: Long, nowMs: Long): Boolean {
        if (syncedAtEpochMs <= 0L) return true
        val resetAt = sanitizeResetEpochMs(weeklyResetAtEpochMs)
        if (resetAt > 0L && nowMs >= resetAt && syncedAtEpochMs < resetAt) return true
        return nowMs - syncedAtEpochMs > STALE_SYNC_AGE_MS
    }

    /**
     * Kuota perlu sync ulang sekarang: belum pernah sync, data
     * lebih lama dari interval refresh, atau reset mingguan sudah
     * lewat tanpa sync sesudahnya.
     */
    fun needsSync(weeklyResetAtEpochMs: Long, syncedAtEpochMs: Long, nowMs: Long): Boolean {
        if (syncedAtEpochMs <= 0L) return true
        val resetAt = sanitizeResetEpochMs(weeklyResetAtEpochMs)
        if (resetAt > 0L && nowMs >= resetAt && syncedAtEpochMs < resetAt) return true
        return nowMs - syncedAtEpochMs >= REFRESH_INTERVAL_MS
    }
}
