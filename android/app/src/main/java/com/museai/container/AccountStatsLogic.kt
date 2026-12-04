package com.museai.container

/**
 * Logika statistik akun murni (tanpa dependensi Android) — v2.0.0:
 * balasan hari ini dengan reset harian, dan total badge launcher
 * yang mengecualikan akun yang dibisukan (mute).
 */
object AccountStatsLogic {

    /** Balasan efektif hari ini: 0 bila tanggal hitungan bukan hari ini. */
    fun effectiveRepliesToday(repliesToday: Int, repliesDateKey: String, todayKey: String): Int =
        if (repliesDateKey == todayKey) repliesToday.coerceAtLeast(0) else 0

    /** Hasil increment satu balasan: (jumlah baru, tanggal hitungan). */
    fun incrementedReplies(
        repliesToday: Int,
        repliesDateKey: String,
        todayKey: String
    ): Pair<Int, String> =
        (effectiveRepliesToday(repliesToday, repliesDateKey, todayKey) + 1) to todayKey

    /**
     * Total unread untuk badge launcher/kartu gabungan.
     * Akun yang dibisukan tidak menyumbang (mute = jangan beri tahu),
     * walau unreadCount-nya tetap tercatat.
     *
     * @param unreadAndMuted daftar pasangan (unreadCount, muted) per akun.
     */
    fun totalUnreadUnmuted(unreadAndMuted: List<Pair<Int, Boolean>>): Int =
        unreadAndMuted.sumOf { (unread, muted) -> if (muted) 0 else unread.coerceAtLeast(0) }

    // --- Ringkasan ops Monitor (v2.3.2): unknown bukan nol ---

    data class VmSummary(val liveCount: Int, val knownCount: Int)
    data class ApprovalSummary(val totalCount: Int, val knownCount: Int)

    /** State VM bermakna bila terisi dan bukan penanda unknown. */
    fun isMeaningfulVmState(state: String?): Boolean {
        val clean = state?.trim()?.lowercase().orEmpty()
        return clean.isNotEmpty() && clean != "unknown"
    }

    fun isLiveVmState(state: String?): Boolean =
        state?.trim()?.lowercase() in listOf("live", "running", "active")

    fun vmSummary(states: List<String?>): VmSummary = VmSummary(
        liveCount = states.count { isLiveVmState(it) },
        knownCount = states.count { isMeaningfulVmState(it) }
    )

    fun approvalSummary(counts: List<Int?>): ApprovalSummary = ApprovalSummary(
        totalCount = counts.sumOf { it?.coerceAtLeast(0) ?: 0 },
        knownCount = counts.count { it != null }
    )

    /** Nilai pill VM: unknown semua -> belum terbaca, parsial -> coverage. */
    fun formatVmValue(summary: VmSummary, totalAccounts: Int): String = when {
        summary.knownCount == 0 -> "belum terbaca"
        summary.knownCount < totalAccounts -> "${summary.liveCount}/${summary.knownCount} terbaca"
        else -> "${summary.liveCount}/$totalAccounts"
    }

    /** Nilai pill approval: null semua -> belum terbaca, parsial -> coverage. */
    fun formatApprovalValue(summary: ApprovalSummary, totalAccounts: Int): String = when {
        summary.knownCount == 0 -> "belum terbaca"
        summary.knownCount < totalAccounts ->
            "${summary.totalCount} (${summary.knownCount}/$totalAccounts)"
        else -> "${summary.totalCount}"
    }
}
