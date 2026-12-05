package com.museai.container

import com.museai.container.ui.OpsDiagnostics

/**
 * Sanitasi diagnostik ops (v2.3.3) — murni, tanpa dependensi Android.
 *
 * Diagnostik hanya boleh berisi metadata struktural: status HTTP
 * /api/session, NAMA key tingkat atas respons (tanpa nilai), penanda
 * DOM kandidat ops (testid/aria-label/title yang mengandung kata kunci
 * ops), dan keberadaan panel status lama. Email, token, cookie, isi
 * chat, dan nama akun tidak pernah boleh masuk: setiap token melewati
 * allowlist karakter ketat, batas panjang, dan penolakan pola email /
 * deretan digit panjang (nomor/telepon/id).
 */
object OpsDiagnosticsLogic {

    const val MAX_SESSION_KEYS = 30
    const val MAX_MARKERS = 20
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

    fun sanitize(
        checkedAtEpochMs: Long,
        sessionHttpStatus: Int?,
        sessionTopKeys: List<String>,
        candidateMarkers: List<String>,
        legacyPanelPresent: Boolean
    ): OpsDiagnostics = OpsDiagnostics(
        checkedAtEpochMs = checkedAtEpochMs.coerceAtLeast(0L),
        sessionHttpStatus = sessionHttpStatus?.takeIf { it in 100..599 },
        sessionTopKeys = sanitizeSessionKeys(sessionTopKeys),
        candidateMarkers = sanitizeMarkers(candidateMarkers),
        legacyPanelPresent = legacyPanelPresent
    )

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
        }.trimEnd()
}
