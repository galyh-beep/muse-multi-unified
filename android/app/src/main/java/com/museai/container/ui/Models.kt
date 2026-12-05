package com.museai.container.ui

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

enum class AccountStatus(val label: String) {
    ACTIVE("Sesi Aktif"),
    NEW("Baru")
}

enum class AccountFilter(val label: String) {
    ALL("Semua"),
    ACTIVE("Aktif"),
    NEW("Baru")
}

enum class HomeTab(val label: String) {
    ACCOUNTS("Akun"),
    MONITOR("Monitor"),
    SESSIONS("Sesi")
}

enum class AccentPreset(
    val id: String,
    val label: String,
    val color: Color
) {
    TEAL("mint", "Teal", Color(0xFF2BB3A3)),
    YELLOW("amber", "Kuning", Color(0xFFFFC531)),
    PINK("coral", "Oranye", Color(0xFFF2542D)),
    LAVENDER("lavender", "Sky", Color(0xFFA8D8EA)),
    ORANGE("emerald", "Mint", Color(0xFF5ED6C5)),
    CYAN("cyan", "Biru", Color(0xFF1D7FB8));

    companion object {
        fun fromId(id: String): AccentPreset =
            entries.firstOrNull { it.id == id } ?: TEAL
    }
}

@Immutable
data class MuseUsageQuota(
    val planName: String = "",
    val weeklyUsedPercent: Int? = null,
    val weeklyResetText: String = "",
    val additionalUsedPercent: Int? = null,
    val additionalLeftText: String = "",
    val additionalPermanent: Boolean = false,
    val syncedAtEpochMs: Long = 0L,
    val syncedAtText: String = ""
)

/**
 * Diagnostik ops terakhir per akun (v2.3.3): HANYA metadata
 * struktural tersanitasi (status HTTP /api/session, nama key tingkat
 * atas tanpa nilai, penanda DOM kandidat ops, keberadaan panel lama).
 * Tidak pernah berisi email/token/cookie/isi chat/nama akun.
 */
@Immutable
data class OpsDiagnostics(
    val checkedAtEpochMs: Long = 0L,
    val sessionHttpStatus: Int? = null,
    val sessionTopKeys: List<String> = emptyList(),
    val candidateMarkers: List<String> = emptyList(),
    val legacyPanelPresent: Boolean = false
)

@Immutable
data class MuseAccount(
    val id: String,
    val label: String,
    val status: AccountStatus = AccountStatus.NEW,
    val accentId: String = AccentPreset.TEAL.id,
    val lastOpenedText: String = "Belum dibuka",
    val targetUrl: String = MUSE_BASE_URL,
    val openCount: Int = 0,
    val totalSessionSeconds: Long = 0L,
    val lastOpenedEpochMs: Long = 0L,
    val usageQuota: MuseUsageQuota? = null,
    val detectedName: String? = null,
    val vmState: String? = null,
    val vmName: String? = null,
    val sessionExpired: Boolean = false,
    val unreadCount: Int = 0,
    /** Null = panel approval belum terbaca (bukan nol). */
    val pendingApprovalsCount: Int? = null,
    /** Epoch ms terakhir probe ops (VM/panel) dicoba; 0 = belum pernah. */
    val opsCheckedAtEpochMs: Long = 0L,
    /** Diagnostik ops tersanitasi terakhir; null = belum pernah. */
    val opsDiagnostics: OpsDiagnostics? = null,
    val scheduledTasks: List<String> = emptyList(),
    // v2.0.0 — field baru; data lama tanpa field ini dimuat dengan
    // default kosong/false/0 (migrasi aman di AccountRepository).
    /** Email akun (auto-detect konteks akun atau manual). Kosong = belum terbaca. */
    val email: String = "",
    /** "auto" | "manual" | "" — email manual tidak ditimpa deteksi otomatis. */
    val emailSource: String = "",
    /** Bisukan notifikasi unread/approval + badge kartu/launcher akun ini. */
    val muted: Boolean = false,
    /** Jumlah balasan terdeteksi hari ini (reset harian via repliesDate). */
    val repliesToday: Int = 0,
    /** Tanggal hitungan repliesToday, format yyyy-MM-dd. */
    val repliesDate: String = "",
    /** v2.1.0 — kartu ter-pin tampil paling atas di halaman Akun. */
    val pinned: Boolean = false
) {
    val accentColor: Color
        get() = AccentPreset.fromId(accentId).color

    val initials: String
        get() = label
            .trim()
            .split(" ")
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.first().uppercase() }
            .ifEmpty { "M" }

    companion object {
        const val MUSE_BASE_URL = "https://muse.ai"
    }
}

@Immutable
data class DailyActivityPoint(
    val dayLabel: String,
    val count: Int
)

@Immutable
data class HomeTelemetry(
    val appHeapUsedMb: Int = 0,
    val appHeapMaxMb: Int = 1,
    val deviceRamUsedGb: Float = 0f,
    val deviceRamTotalGb: Float = 0f,
    val deviceRamPercent: Int = 0,
    val profileStorageBytes: Long = 0L,
    val deviceFreeGb: Float = 0f,
    val webViewVersion: String = "-",
    val multiProfileSupported: Boolean = true,
    val warmWebViewCount: Int = 0,
    val cookieProfileCount: Int = 0,
    val museOnline: Boolean? = null,
    val museLatencyMs: Long? = null,
    val museHttpStatus: Int? = null,
    val isProbing: Boolean = false,
    val lastUpdatedText: String = "-"
)
