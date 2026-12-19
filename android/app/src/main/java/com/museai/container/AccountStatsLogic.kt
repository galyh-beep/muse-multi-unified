package com.museai.container

import com.museai.container.ui.MuseAccount
import java.util.Locale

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
    ): Pair<Int, String> = incrementedRepliesBy(
        repliesToday = repliesToday,
        repliesDateKey = repliesDateKey,
        todayKey = todayKey,
        delta = 1
    )

    /**
     * Increment beberapa balasan sekaligus. Delta dari JS dibatasi
     * agar sinyal rusak/duplikat tidak membuat counter melonjak.
     */
    fun incrementedRepliesBy(
        repliesToday: Int,
        repliesDateKey: String,
        todayKey: String,
        delta: Int
    ): Pair<Int, String> =
        (effectiveRepliesToday(repliesToday, repliesDateKey, todayKey) +
            delta.coerceIn(1, 20)) to todayKey

    /** Parse delta sinyal JS; format lama/kosong berarti satu balasan. */
    fun replySignalDelta(rawSignal: String): Int =
        rawSignal.trim().toIntOrNull()?.coerceIn(1, 20) ?: 1

    /**
     * Unread hanya naik bila akun tidak sedang foreground. Akun
     * foreground sudah terlihat pengguna, jadi tidak perlu badge.
     */
    fun unreadAfterReplySignal(
        currentUnread: Int,
        delta: Int,
        isForegroundAccount: Boolean
    ): Int = if (isForegroundAccount) {
        currentUnread.coerceAtLeast(0)
    } else {
        currentUnread.coerceAtLeast(0) + delta.coerceIn(1, 20)
    }

    /**
     * Rekonsiliasi absolut dari indikator unread halaman/judul.
     *
     * Jalur delta JS bisa tertelan baseline awal, reset route, atau
     * dedupe: indikator sudah terbaca 1, tetapi tidak pernah ada
     * kenaikan terhadap baseline sehingga sinyal delta tidak lahir.
     * Karena itu, saat akun background, unread native minimal
     * sebesar indikator terbesar yang sedang ditampilkan halaman.
     * Memakai max (bukan tambah) membuat polling berulang dengan
     * indikator yang sama idempoten/tidak dobel hitung, dan unread
     * yang lebih besar dari jalur delta tidak diturunkan. Akun
     * foreground/dibuka berarti sudah terlihat: reset ke 0.
     */
    fun unreadAfterUnreadIndicator(
        currentUnread: Int,
        indicatorCount: Int?,
        titleUnreadCount: Int?,
        isForegroundAccount: Boolean
    ): Int {
        if (isForegroundAccount) return 0
        val observed = maxOf(
            indicatorCount?.coerceIn(0, 999) ?: 0,
            titleUnreadCount?.coerceIn(0, 999) ?: 0
        )
        return maxOf(currentUnread.coerceAtLeast(0), observed)
    }

    /**
     * Badge visual di tab/pemilih/dashboard tetap tampil walau mute.
     * Mute hanya menekan notifikasi dan badge launcher, bukan tanda
     * pasif yang memang dicari pengguna saat melihat daftar akun.
     */
    fun shouldShowUnreadBadge(unreadCount: Int): Boolean = unreadCount > 0

    /**
     * Potongan diagnostik native per akun: status foreground
     * menurut activeAccountId dan unreadCount yang benar-benar
     * dipakai badge saat diagnostik disalin.
     */
    fun replyDiagnosticNativeState(
        isForegroundAccount: Boolean,
        unreadCount: Int
    ): String =
        "foreground " + (if (isForegroundAccount) "ya" else "tidak") +
            "; unread native " + unreadCount.coerceAtLeast(0)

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

    /** Nilai pill VM ringkas; unknown dijelaskan di caption Monitor. */
    fun formatVmValue(summary: VmSummary, totalAccounts: Int): String = when {
        summary.knownCount == 0 -> "—"
        summary.knownCount < totalAccounts -> "${summary.liveCount}/${summary.knownCount}"
        else -> "${summary.liveCount}/$totalAccounts"
    }

    /** Nilai pill approval ringkas; unknown dijelaskan di caption. */
    fun formatApprovalValue(summary: ApprovalSummary, totalAccounts: Int): String = when {
        summary.knownCount == 0 -> "—"
        summary.knownCount < totalAccounts ->
            "${summary.totalCount} (${summary.knownCount}/$totalAccounts)"
        else -> "${summary.totalCount}"
    }

    /**
     * Pemilih akun tab bar (skala besar): saring label/nama
     * terdeteksi/email, urutan pinned dulu lalu terakhir dibuka.
     * Murni agar bisa diuji; UI memakai LazyColumn.
     */
    fun filterAccountsForPicker(
        accounts: List<MuseAccount>,
        query: String
    ): List<MuseAccount> {
        val q = query.trim().lowercase(Locale.ROOT)
        return accounts
            .filter { account ->
                q.isEmpty() ||
                    account.label.lowercase(Locale.ROOT).contains(q) ||
                    account.detectedName.orEmpty()
                        .lowercase(Locale.ROOT).contains(q) ||
                    account.email.lowercase(Locale.ROOT).contains(q) ||
                    account.category.lowercase(Locale.ROOT).contains(q)
            }
            // vc30: urutan manual yang sama dengan dashboard
            // (pin di atas, lalu sortOrder, stabil).
            .let { AccountOrderLogic.ordered(it) }
    }

}
