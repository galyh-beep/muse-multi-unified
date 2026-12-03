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
}
