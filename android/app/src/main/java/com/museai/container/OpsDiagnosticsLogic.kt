package com.museai.container

import com.museai.container.ui.OpsDiagnostics

/**
 * Sanitasi diagnostik ops (v2.3.3) — murni, tanpa dependensi Android.
 *
 * Diagnostik hanya boleh berisi metadata struktural: status HTTP
 * /api/session, NAMA key tingkat atas respons (tanpa nilai), penanda
 * DOM kandidat ops (testid/aria-label/title yang mengandung kata kunci
 * ops), keberadaan panel status lama, dan pathname endpoint
 * same-origin (tanpa host/query; segmen id diganti :id). Email, token, cookie, isi
 * chat, dan nama akun tidak pernah boleh masuk: setiap token melewati
 * allowlist karakter ketat, batas panjang, dan penolakan pola email /
 * deretan digit panjang (nomor/telepon/id).
 */
object OpsDiagnosticsLogic {

    const val MAX_SESSION_KEYS = 30
    const val MAX_MARKERS = 20
    const val MAX_ENDPOINT_PATHS = 20
    const val MAX_ENDPOINT_PATH_LENGTH = 96
    const val MAX_TRPC_PROCEDURES = 20
    const val MAX_TRPC_PROCEDURE_LENGTH = 80
    const val MAX_KEY_LENGTH = 48
    const val MAX_MARKER_LENGTH = 72

    private val OPS_KEYWORD = Regex(
        "(approval|pending|scheduled|cron|container|machine|runtime|status|\\bvm\\b|vm[_\\-])",
        RegexOption.IGNORE_CASE
    )
    private val EMAIL_LIKE = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+")
    private val LONG_DIGITS = Regex("\\d{7,}")
    private val ALLOWED_CHARS = Regex("[^A-Za-z0-9 _.:/\\-]")
    private val WHITESPACE = Regex("\\s+")
    private val ENDPOINT_PRIORITY = Regex(
        "(approval|pending|scheduled|cron|task|notification|inbox|chat|thread|message|conversation)",
        RegexOption.IGNORE_CASE
    )
    private val UUID_SEGMENT = Regex(
        "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-" +
            "[0-9a-fA-F]{4}-[0-9a-fA-F]{12}"
    )
    private val SAFE_SEGMENT = Regex("[A-Za-z0-9._~\\-]+")
    private val SAFE_HOST = Regex("[a-z0-9]([a-z0-9\\-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9\\-]*[a-z0-9])?)+")
    private val SAFE_ERROR_CODE = Regex("[A-Z0-9_\\-]{1,32}")
    private val REPLY_ROUTE_TYPES = setOf("chat", "list", "other")
    private val RELOAD_DEFER_REASONS = setOf(
        "evicted", "draft", "upload", "generating", "not_due",
        "reloaded", "foreground", "route", "loading", "closed"
    )
    private val TRPC_PROCEDURE = Regex(
        "[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*){0,5}"
    )
    private val QUOTA_KEYWORD = Regex(
        "(usage|quota|subscription|token|batas|penggunaan|kuota|" +
            "settings|pengaturan|langganan|profile|profil|dock|nav|" +
            "menu|more|account|akun)",
        RegexOption.IGNORE_CASE
    )
    /** Penanda keberadaan field kuota: hanya nama field allowlist. */
    private val QUOTA_PAYLOAD_MARKERS = setOf(
        "subscription", "percentUsed", "usedPercent", "resetsAt",
        "resetAt", "usageRow", "topup", "batasMingguan", "digunakan"
    )
    private val TRPC_PRIORITY = Regex(
        "(chat|thread|message|conversation|notification|inbox|list)",
        RegexOption.IGNORE_CASE
    )

    /** Token tunggal tersanitasi; kosong bila tidak lolos. */
    fun sanitizeToken(raw: String?, maxLength: Int): String {
        val value = raw?.trim().orEmpty()
        if (value.isEmpty()) return ""
        if (EMAIL_LIKE.containsMatchIn(value)) return ""
        if (LONG_DIGITS.containsMatchIn(value)) return ""
        val cleaned = ALLOWED_CHARS.replace(value, " ")
            .replace(WHITESPACE, " ")
            .trim()
            .take(maxLength)
            .trim()
        if (cleaned.isEmpty()) return ""
        if (EMAIL_LIKE.containsMatchIn(cleaned)) return ""
        if (LONG_DIGITS.containsMatchIn(cleaned)) return ""
        return cleaned
    }

    /** Nama key respons: hanya identifier-ish, maks [MAX_SESSION_KEYS]. */
    fun sanitizeSessionKeys(keys: List<String>): List<String> =
        keys.asSequence()
            .map { sanitizeToken(it, MAX_KEY_LENGTH) }
            .filter { it.isNotEmpty() && !it.contains(' ') }
            .distinct()
            .take(MAX_SESSION_KEYS)
            .toList()

    /**
     * Penanda DOM kandidat: wajib mengandung kata kunci ops agar teks
     * bebas (mis. label berisi nama orang) tidak ikut tersimpan.
     */
    fun sanitizeMarkers(markers: List<String>): List<String> =
        markers.asSequence()
            .map { sanitizeToken(it, MAX_MARKER_LENGTH) }
            .filter { it.isNotEmpty() && OPS_KEYWORD.containsMatchIn(it) }
            .distinct()
            .take(MAX_MARKERS)
            .toList()

    /**
     * Pathname endpoint tersanitasi: host/query/fragment dibuang,
     * segmen angka/UUID/panjang/token-like diganti ":id". Kosong
     * bila bukan path absolut yang aman.
     */
    fun sanitizeEndpointPath(raw: String?): String {
        var value = raw?.trim().orEmpty()
        if (value.isEmpty()) return ""
        val schemeIdx = value.indexOf("://")
        if (schemeIdx >= 0) {
            val pathIdx = value.indexOf('/', schemeIdx + 3)
            if (pathIdx < 0) return ""
            value = value.substring(pathIdx)
        }
        value = value.substringBefore('?').substringBefore('#')
        if (!value.startsWith('/')) return ""
        val segments = value.split('/').filter { it.isNotEmpty() }
        if (segments.isEmpty() || segments.size > 10) return ""
        val cleanSegments = segments.map { segment ->
            when {
                segment == ":id" -> segment
                segment.all { it.isDigit() } -> ":id"
                UUID_SEGMENT.matches(segment) -> ":id"
                segment.length > 24 -> ":id"
                segment.length >= 16 &&
                    segment.any { it.isDigit() } &&
                    segment.any { it.isLetter() } -> ":id"
                !SAFE_SEGMENT.matches(segment) -> ":id"
                else -> segment
            }
        }
        val clean = "/" + cleanSegments.joinToString("/")
        return clean.takeIf { it.length <= MAX_ENDPOINT_PATH_LENGTH } ?: ""
    }

    /**
     * Daftar endpoint: unik, maks [MAX_ENDPOINT_PATHS], path yang
     * mengandung kata kunci approval/scheduled/dsb. diprioritaskan
     * (urutan asli dipertahankan di dalam tiap kelompok).
     */
    fun sanitizeEndpointPaths(paths: List<String>): List<String> {
        val clean = paths.asSequence()
            .map { sanitizeEndpointPath(it) }
            .filter { it.isNotEmpty() }
            .distinct()
            .toList()
        val prioritized = clean.filter { ENDPOINT_PRIORITY.containsMatchIn(it) }
        val rest = clean.filterNot { ENDPOINT_PRIORITY.containsMatchIn(it) }
        return (prioritized + rest).take(MAX_ENDPOINT_PATHS)
    }

    /**
     * Nama prosedur tRPC saja: identifier bertitik, tanpa query,
     * body, atau ID. Prosedur daftar chat/notifikasi diprioritaskan.
     */
    fun sanitizeTrpcProcedures(procedures: List<String>): List<String> {
        val clean = procedures.asSequence()
            .map { it.trim() }
            .filter {
                it.length <= MAX_TRPC_PROCEDURE_LENGTH &&
                    TRPC_PROCEDURE.matches(it) &&
                    !LONG_DIGITS.containsMatchIn(it)
            }
            .distinct()
            .toList()
        val prioritized = clean.filter { TRPC_PRIORITY.containsMatchIn(it) }
        val rest = clean.filterNot { TRPC_PRIORITY.containsMatchIn(it) }
        return (prioritized + rest).take(MAX_TRPC_PROCEDURES)
    }

    /** Host error: hostname huruf kecil saja; IP/email ditolak. */
    fun sanitizeErrorHost(raw: String?): String {
        val host = raw?.trim()?.lowercase().orEmpty()
        if (host.length > 80 || !SAFE_HOST.matches(host)) return ""
        if (host.all { it.isDigit() || it == '.' }) return ""
        if (LONG_DIGITS.containsMatchIn(host)) return ""
        return host
    }

    /** Path error: "/" dipertahankan, selain itu seperti endpoint. */
    fun sanitizeErrorPath(raw: String?): String {
        val value = raw?.trim().orEmpty()
        if (value == "/") return "/"
        return sanitizeEndpointPath(value)
    }

    fun sanitizeErrorCode(raw: String?): String {
        val code = raw?.trim()?.uppercase().orEmpty()
        return code.takeIf { SAFE_ERROR_CODE.matches(it) } ?: ""
    }

    private fun sanitizeReplyCount(raw: Int?): Int? =
        raw?.takeIf { it >= 0 }?.coerceAtMost(999)

    /** Penanda field kuota: hanya nilai allowlist persis. */
    fun sanitizeQuotaPayloadMarkers(markers: List<String>): List<String> =
        markers.asSequence()
            .map { it.trim() }
            .filter { it in QUOTA_PAYLOAD_MARKERS }
            .distinct()
            .take(QUOTA_PAYLOAD_MARKERS.size)
            .toList()

    /** Tahap jalur panel Penggunaan: hanya nilai allowlist. */
    private val QUOTA_PANEL_STAGES = setOf(
        "not_started", "settings_trigger_not_found", "dock_opened",
        "settings_opened",
        "usage_item_not_found", "usage_opened", "general_opened",
        "quota_text_not_found",
        "parsed", "closed", "panel_closed", "panel_close_failed",
        "draft_present", "route_changed"
    )

    fun sanitizeQuotaPanelStage(raw: String?): String =
        raw?.trim()?.lowercase().orEmpty()
            .takeIf { it in QUOTA_PANEL_STAGES } ?: ""

    /** Urutan tahap panel: allowlist, tanpa duplikat berurutan. */
    fun sanitizeQuotaPanelStages(stages: List<String>): List<String> =
        stages.asSequence()
            .map { sanitizeQuotaPanelStage(it) }
            .filter { it.isNotEmpty() }
            .fold(mutableListOf<String>()) { acc, stage ->
                if (acc.lastOrNull() != stage) acc.add(stage)
                acc
            }
            .take(10)

    /** Penanda DOM kuota: wajib berkait kata kunci kuota. */
    fun sanitizeQuotaDomMarkers(markers: List<String>): List<String> =
        markers.asSequence()
            .map { sanitizeToken(it, MAX_MARKER_LENGTH) }
            .filter { it.isNotEmpty() && QUOTA_KEYWORD.containsMatchIn(it) }
            .distinct()
            .take(MAX_MARKERS)
            .toList()

    fun sanitizeReplyRouteType(raw: String?): String =
        raw?.trim()?.lowercase().orEmpty()
            .takeIf { it in REPLY_ROUTE_TYPES } ?: ""

    /** Alasan reload tertunda: hanya nilai generik allowlist. */
    fun sanitizeReloadDeferReason(raw: String?): String =
        raw?.trim()?.lowercase().orEmpty()
            .takeIf { it in RELOAD_DEFER_REASONS } ?: ""

    /** Label Indonesia alasan reload untuk diagnostik salin. */
    fun reloadDeferReasonLabel(raw: String?): String =
        when (sanitizeReloadDeferReason(raw)) {
            "evicted" -> "evicted"
            "draft" -> "draft"
            "upload" -> "upload"
            "generating" -> "generating"
            "not_due" -> "belum waktunya"
            "reloaded" -> "sudah reload"
            "foreground" -> "foreground"
            "route" -> "route lain"
            "loading" -> "memuat"
            "closed" -> "ditutup"
            else -> "-"
        }

    fun sanitize(
        checkedAtEpochMs: Long,
        sessionHttpStatus: Int?,
        sessionTopKeys: List<String>,
        candidateMarkers: List<String>,
        legacyPanelPresent: Boolean,
        endpointPaths: List<String> = emptyList(),
        trpcProcedures: List<String> = emptyList(),
        lastErrorHost: String = "",
        lastErrorPath: String = "",
        lastErrorCode: String = "",
        lastErrorAtEpochMs: Long = 0L,
        replyObserverInstalled: Boolean = false,
        replyAssistantNodeCount: Int? = null,
        replyUnreadIndicatorCount: Int? = null,
        replyUnreadTotalCount: Int? = null,
        replyTitleUnreadCount: Int? = null,
        replyRouteType: String = "",
        replyCheckedAtEpochMs: Long = 0L,
        replyLastSignalAtEpochMs: Long = 0L,
        replyNetworkEventCount: Int = 0,
        replyLastNetworkEventAtEpochMs: Long = 0L,
        replyBackgroundReloadAtEpochMs: Long = 0L,
        replyWarm: Boolean? = null,
        replyReloadDeferReason: String = "",
        quotaCheckedAtEpochMs: Long = 0L,
        quotaActionHttpStatus: Int? = null,
        quotaGetHttpStatus: Int? = null,
        quotaPayloadMarkers: List<String> = emptyList(),
        quotaTopKeys: List<String> = emptyList(),
        quotaDomMarkers: List<String> = emptyList(),
        quotaActionIdFound: Boolean? = null,
        quotaPanelStage: String = "",
        quotaPanelStages: List<String> = emptyList(),
        quotaPanelMarkers: List<String> = emptyList(),
        quotaPanelTrpcProcedures: List<String> = emptyList()
    ): OpsDiagnostics {
        val cleanCode = sanitizeErrorCode(lastErrorCode)
        val cleanHost = sanitizeErrorHost(lastErrorHost)
        return OpsDiagnostics(
            checkedAtEpochMs = checkedAtEpochMs.coerceAtLeast(0L),
            sessionHttpStatus = sessionHttpStatus?.takeIf { it in 100..599 },
            sessionTopKeys = sanitizeSessionKeys(sessionTopKeys),
            candidateMarkers = sanitizeMarkers(candidateMarkers),
            legacyPanelPresent = legacyPanelPresent,
            endpointPaths = sanitizeEndpointPaths(endpointPaths),
            trpcProcedures = sanitizeTrpcProcedures(trpcProcedures),
            lastErrorHost = if (cleanCode.isEmpty()) "" else cleanHost,
            lastErrorPath = if (cleanCode.isEmpty()) "" else sanitizeErrorPath(lastErrorPath),
            lastErrorCode = cleanCode,
            lastErrorAtEpochMs = if (cleanCode.isEmpty()) 0L
                else lastErrorAtEpochMs.coerceAtLeast(0L),
            replyObserverInstalled = replyObserverInstalled,
            replyAssistantNodeCount = sanitizeReplyCount(replyAssistantNodeCount),
            replyUnreadIndicatorCount =
                sanitizeReplyCount(replyUnreadIndicatorCount),
            replyUnreadTotalCount = sanitizeReplyCount(replyUnreadTotalCount),
            replyTitleUnreadCount = sanitizeReplyCount(replyTitleUnreadCount),
            replyRouteType = sanitizeReplyRouteType(replyRouteType),
            replyCheckedAtEpochMs = replyCheckedAtEpochMs.coerceAtLeast(0L),
            replyLastSignalAtEpochMs =
                replyLastSignalAtEpochMs.coerceAtLeast(0L),
            replyNetworkEventCount =
                replyNetworkEventCount.coerceIn(0, 9999),
            replyLastNetworkEventAtEpochMs =
                replyLastNetworkEventAtEpochMs.coerceAtLeast(0L),
            replyBackgroundReloadAtEpochMs =
                replyBackgroundReloadAtEpochMs.coerceAtLeast(0L),
            replyWarm = replyWarm,
            replyReloadDeferReason =
                sanitizeReloadDeferReason(replyReloadDeferReason),
            quotaCheckedAtEpochMs = quotaCheckedAtEpochMs.coerceAtLeast(0L),
            quotaActionHttpStatus =
                quotaActionHttpStatus?.takeIf { it in 100..599 },
            quotaGetHttpStatus =
                quotaGetHttpStatus?.takeIf { it in 100..599 },
            quotaPayloadMarkers =
                sanitizeQuotaPayloadMarkers(quotaPayloadMarkers),
            quotaTopKeys = sanitizeSessionKeys(quotaTopKeys),
            quotaDomMarkers = sanitizeQuotaDomMarkers(quotaDomMarkers),
            quotaActionIdFound = quotaActionIdFound,
            quotaPanelStage = sanitizeQuotaPanelStage(quotaPanelStage),
            quotaPanelStages = sanitizeQuotaPanelStages(quotaPanelStages),
            quotaPanelMarkers = sanitizeQuotaDomMarkers(quotaPanelMarkers),
            quotaPanelTrpcProcedures =
                sanitizeTrpcProcedures(quotaPanelTrpcProcedures)
        )
    }

    /** Teks diagnostik siap salin; hanya field struktural di atas. */
    fun formatForCopy(diagnostics: OpsDiagnostics, checkedAtText: String): String =
        buildString {
            appendLine("Diagnostik ops Muse Multi")
            appendLine("Dicek: $checkedAtText")
            appendLine(
                "HTTP /api/session: " +
                    (diagnostics.sessionHttpStatus?.toString() ?: "belum terbaca")
            )
            appendLine(
                "Key tingkat atas /api/session: " +
                    diagnostics.sessionTopKeys.ifEmpty { listOf("-") }.joinToString(", ")
            )
            appendLine(
                "Panel status lama: " +
                    if (diagnostics.legacyPanelPresent) "ada" else "tidak ada"
            )
            appendLine("Penanda DOM kandidat ops:")
            if (diagnostics.candidateMarkers.isEmpty()) {
                appendLine("-")
            } else {
                diagnostics.candidateMarkers.forEach { appendLine("- $it") }
            }
            appendLine(
                "Error halaman terakhir: " +
                    if (diagnostics.lastErrorCode.isEmpty()) {
                        "-"
                    } else {
                        diagnostics.lastErrorCode + " " +
                            diagnostics.lastErrorHost +
                            diagnostics.lastErrorPath
                    }
            )
            appendLine(
                "Deteksi balasan: observer " +
                    if (diagnostics.replyObserverInstalled) "terpasang"
                    else "belum terpasang"
            )
            appendLine(
                "Node pesan asisten cocok: " +
                    (diagnostics.replyAssistantNodeCount?.toString()
                        ?: "belum dicek")
            )
            appendLine(
                "Indikator unread: " +
                    (diagnostics.replyUnreadIndicatorCount?.toString()
                        ?: "belum dicek")
            )
            appendLine(
                "Total unread indikator: " +
                    (diagnostics.replyUnreadTotalCount?.toString()
                        ?: "belum dicek")
            )
            appendLine(
                "Angka unread judul: " +
                    (diagnostics.replyTitleUnreadCount?.toString()
                        ?: "belum dicek")
            )
            appendLine(
                "Tipe route: " +
                    diagnostics.replyRouteType.ifEmpty { "belum dicek" }
            )
            appendLine(
                "Deteksi balasan terakhir dicek (epoch ms): " +
                    diagnostics.replyCheckedAtEpochMs
            )
            appendLine(
                "Sinyal balasan terakhir (epoch ms): " +
                    diagnostics.replyLastSignalAtEpochMs
            )
            appendLine(
                "Event jaringan chat/notifikasi terhitung: " +
                    diagnostics.replyNetworkEventCount
            )
            appendLine(
                "Event jaringan terakhir (epoch ms): " +
                    diagnostics.replyLastNetworkEventAtEpochMs
            )
            appendLine(
                "Reload background terakhir (epoch ms): " +
                    diagnostics.replyBackgroundReloadAtEpochMs
            )
            appendLine(
                "Warm: " + when (diagnostics.replyWarm) {
                    true -> "ya"
                    false -> "tidak"
                    null -> "belum diketahui"
                }
            )
            appendLine(
                "Alasan reload tertunda: " +
                    reloadDeferReasonLabel(
                        diagnostics.replyReloadDeferReason
                    )
            )
            appendLine("Prosedur tRPC same-origin (nama saja):")
            if (diagnostics.trpcProcedures.isEmpty()) {
                appendLine("-")
            } else {
                diagnostics.trpcProcedures.forEach { appendLine("- $it") }
            }
            appendLine(
                "Sync kuota terakhir gagal dicek (epoch ms): " +
                    diagnostics.quotaCheckedAtEpochMs
            )
            appendLine(
                "HTTP Server Action kuota: " +
                    (diagnostics.quotaActionHttpStatus?.toString()
                        ?: "belum dicek")
            )
            appendLine(
                "HTTP GET / fallback kuota: " +
                    (diagnostics.quotaGetHttpStatus?.toString()
                        ?: "belum dicek")
            )
            appendLine(
                "Field kuota ada di payload: " +
                    diagnostics.quotaPayloadMarkers
                        .ifEmpty { listOf("-") }.joinToString(", ")
            )
            appendLine(
                "Key tingkat atas payload kuota: " +
                    diagnostics.quotaTopKeys
                        .ifEmpty { listOf("-") }.joinToString(", ")
            )
            appendLine("Penanda DOM kandidat kuota:")
            if (diagnostics.quotaDomMarkers.isEmpty()) {
                appendLine("-")
            } else {
                diagnostics.quotaDomMarkers.forEach {
                    appendLine("- $it")
                }
            }
            appendLine(
                "Action-id subscription ketemu: " +
                    when (diagnostics.quotaActionIdFound) {
                        true -> "ya"
                        false -> "tidak"
                        null -> "belum dicek"
                    }
            )
            appendLine(
                "Tahap panel Penggunaan kuota: " +
                    diagnostics.quotaPanelStages
                        .ifEmpty {
                            listOf(diagnostics.quotaPanelStage)
                                .filter { it.isNotEmpty() }
                        }
                        .ifEmpty { listOf("belum dicek") }
                        .joinToString(" -> ")
            )
            appendLine("Penanda DOM panel Penggunaan:")
            if (diagnostics.quotaPanelMarkers.isEmpty()) {
                appendLine("-")
            } else {
                diagnostics.quotaPanelMarkers.forEach {
                    appendLine("- $it")
                }
            }
            appendLine(
                "Prosedur tRPC selama panel Penggunaan (nama saja):"
            )
            if (diagnostics.quotaPanelTrpcProcedures.isEmpty()) {
                appendLine("-")
            } else {
                diagnostics.quotaPanelTrpcProcedures.forEach {
                    appendLine("- $it")
                }
            }
            appendLine("Endpoint same-origin (pathname saja):")
            if (diagnostics.endpointPaths.isEmpty()) {
                appendLine("-")
            } else {
                diagnostics.endpointPaths.forEach { appendLine("- $it") }
            }
        }.trimEnd()
}
