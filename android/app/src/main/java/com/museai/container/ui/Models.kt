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

/** Mode tema aplikasi (isi WebView muse.ai tidak diubah). */
enum class ThemeMode(val label: String) {
    SYSTEM("Sesuai perangkat"),
    LIGHT("Terang"),
    DARK("Gelap"),
    GLASS("Kaca")
}

/** Tampilan card akun di dashboard (v2.5.0 vc30). */
enum class CardDisplayMode(val label: String) {
    FULL("Lengkap"),
    MINIMAL("Minimalis")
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
    /** Epoch ms reset mingguan dari usage.resetsAt; 0 = belum terbaca. */
    val weeklyResetAtEpochMs: Long = 0L,
    val additionalUsedPercent: Int? = null,
    val additionalLeftText: String = "",
    val additionalPermanent: Boolean = false,
    val syncedAtEpochMs: Long = 0L,
    val syncedAtText: String = ""
)

/**
 * Diagnostik ops terakhir per akun (v2.3.3): HANYA metadata
 * struktural tersanitasi (status HTTP /api/session, nama key tingkat
 * atas tanpa nilai, penanda DOM kandidat ops, keberadaan panel lama,
 * pathname endpoint same-origin tanpa query/id).
 * Tidak pernah berisi email/token/cookie/isi chat/nama akun.
 */
@Immutable
data class OpsDiagnostics(
    val checkedAtEpochMs: Long = 0L,
    val sessionHttpStatus: Int? = null,
    val sessionTopKeys: List<String> = emptyList(),
    val candidateMarkers: List<String> = emptyList(),
    val legacyPanelPresent: Boolean = false,
    /** Pathname endpoint same-origin tersanitasi (tanpa query/id). */
    val endpointPaths: List<String> = emptyList(),
    /** Nama prosedur tRPC same-origin saja (tanpa query/body/ID). */
    val trpcProcedures: List<String> = emptyList(),
    /** Error halaman terakhir: host saja (tanpa query/token/isi). */
    val lastErrorHost: String = "",
    /** Pathname error terakhir tersanitasi (segmen id -> :id). */
    val lastErrorPath: String = "",
    /** Kode error generik, mis. HTTP_404 / ERR_-2 / SSL_3. */
    val lastErrorCode: String = "",
    val lastErrorAtEpochMs: Long = 0L,
    /** Diagnostik deteksi balasan: hanya hitungan/status generik. */
    val replyObserverInstalled: Boolean = false,
    val replyAssistantNodeCount: Int? = null,
    val replyUnreadIndicatorCount: Int? = null,
    /** Total angka unread dari indikator halaman (bukan jumlah node). */
    val replyUnreadTotalCount: Int? = null,
    val replyTitleUnreadCount: Int? = null,
    /** "chat" | "list" | "other" | "" (tanpa ID route). */
    val replyRouteType: String = "",
    val replyCheckedAtEpochMs: Long = 0L,
    val replyLastSignalAtEpochMs: Long = 0L,
    /** Event jaringan chat/notifikasi yang dihitung, isi tidak dibaca. */
    val replyNetworkEventCount: Int = 0,
    val replyLastNetworkEventAtEpochMs: Long = 0L,
    /** Reload ringan terakhir akun warm background; 0 = belum pernah. */
    val replyBackgroundReloadAtEpochMs: Long = 0L,
    /** WebView akun masih warm di RAM; null = belum diketahui. */
    val replyWarm: Boolean? = null,
    /**
     * Alasan generik reload background terakhir tertunda/selesai:
     * evicted/draft/upload/generating/not_due/reloaded/foreground/
     * route/loading/closed, atau kosong bila belum diketahui.
     */
    val replyReloadDeferReason: String = "",
    /** Diagnostik sync kuota gagal: hanya status/keberadaan field. */
    val quotaCheckedAtEpochMs: Long = 0L,
    val quotaActionHttpStatus: Int? = null,
    val quotaGetHttpStatus: Int? = null,
    /** Nama field kuota yang ada di payload (tanpa nilai). */
    val quotaPayloadMarkers: List<String> = emptyList(),
    /** Nama key tingkat atas payload kuota (tanpa nilai). */
    val quotaTopKeys: List<String> = emptyList(),
    /** Penanda DOM kandidat kuota tersanitasi. */
    val quotaDomMarkers: List<String> = emptyList(),
    /** Action-id subscription ketemu di chunk (tanpa nilainya). */
    val quotaActionIdFound: Boolean? = null,
    /** Tahap jalur panel Penggunaan yang tercapai (allowlist). */
    val quotaPanelStage: String = "",
    /** Urutan tahap panel yang tercapai (allowlist). */
    val quotaPanelStages: List<String> = emptyList(),
    /** Penanda DOM panel penggunaan/pengaturan tersanitasi. */
    val quotaPanelMarkers: List<String> = emptyList(),
    /** Nama prosedur tRPC yang muncul selama panel dibuka. */
    val quotaPanelTrpcProcedures: List<String> = emptyList()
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
    /** Bisukan notifikasi unread/approval + badge launcher.
     * Badge visual tab/kartu tetap tampil. */
    val muted: Boolean = false,
    /** Jumlah balasan terdeteksi hari ini (reset harian via repliesDate). */
    val repliesToday: Int = 0,
    /** Tanggal hitungan repliesToday, format yyyy-MM-dd. */
    val repliesDate: String = "",
    /** v2.1.0 — kartu ter-pin tampil paling atas di halaman Akun. */
    val pinned: Boolean = false,
    /**
     * v2.5.0 vc30 — urutan manual di dalam kelompok pin/non-pin.
     * Data lama tanpa field dimuat dengan indeks lamanya.
     */
    val sortOrder: Int = 0,
    /** v2.5.0 vc30 — kategori bebas; kosong = Tanpa kategori. */
    val category: String = ""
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
    /** Kapasitas WebView warm adaptif menurut RAM perangkat (3-5). */
    val warmWebViewCapacity: Int = 3,
    val cookieProfileCount: Int = 0,
    val museOnline: Boolean? = null,
    val museLatencyMs: Long? = null,
    val museHttpStatus: Int? = null,
    val isProbing: Boolean = false,
    val lastUpdatedText: String = "-"
)
