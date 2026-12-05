package com.museai.container

/**
 * Kebijakan WebView warm murni (tanpa dependensi Android) agar bisa
 * diuji di JVM: kapasitas adaptif menurut RAM perangkat dan pilihan
 * korban eviction yang memprioritaskan akun ter-pin tetap warm.
 */
object WarmWebViewLogic {

    /** Kandidat eviction: hanya id, status pin, dan waktu terakhir dipakai. */
    data class Candidate(
        val accountId: String,
        val pinned: Boolean,
        val lastUsedAtEpochMs: Long
    )

    /**
     * Kapasitas warm adaptif: perangkat low-RAM / RAM kecil tetap 3
     * (perilaku lama), RAM menengah 4, RAM besar 5. Ambang memakai
     * totalMem yang dilaporkan Android (sedikit di bawah angka
     * pemasaran: perangkat "8 GB" melaporkan ~7,4 GiB, "6 GB"
     * ~5,6 GiB), jadi 8 GB -> 5 dan 6 GB -> 4. Lima WebView muse.ai
     * sekaligus adalah batas atas yang hati-hati: halaman chat berat,
     * dan akun di luar kapasitas tetap tersimpan, hanya dimuat lagi
     * saat dibuka.
     */
    fun capacityForTotalRam(totalRamBytes: Long, isLowRamDevice: Boolean): Int {
        if (isLowRamDevice || totalRamBytes <= 0L) return 3
        val gib = totalRamBytes.toDouble() / (1024.0 * 1024.0 * 1024.0)
        return when {
            gib >= 7.0 -> 5
            gib >= 5.5 -> 4
            else -> 3
        }
    }

    /**
     * Korban eviction: akun non-pin yang paling lama tidak dipakai
     * lebih dulu; akun ter-pin hanya jadi korban bila semua kandidat
     * ter-pin (kapasitas tetap batas keras). Akun yang sedang dibuka
     * ([exceptId]) dan akun foreground tidak pernah dipilih.
     */
    fun chooseEvictionVictim(
        candidates: List<Candidate>,
        exceptId: String,
        foregroundId: String?
    ): String? {
        val eligible = candidates.filter {
            it.accountId != exceptId && it.accountId != foregroundId
        }
        if (eligible.isEmpty()) return null
        val nonPinned = eligible.filter { !it.pinned }
        val pool = nonPinned.ifEmpty { eligible }
        return pool.minWithOrNull(
            compareBy<Candidate> { it.lastUsedAtEpochMs }
                .thenBy { it.accountId }
        )?.accountId
    }
}
