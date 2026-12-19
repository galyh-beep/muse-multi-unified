package com.museai.container

/**
 * Logika murni Broadcast (v2.5.0): validasi, status per akun,
 * dan ringkasan hasil. Isi pesan tidak pernah disimpan di sini;
 * hanya status + alasan generik yang dicatat untuk laporan.
 */
object BroadcastLogic {

    /**
     * Batas keras per akun di sisi coroutine. Callback JS WebView
     * detached bisa tidak pernah datang; tanpa batas ini UI
     * terkunci di keadaan mengirim selamanya.
     */
    const val PER_ACCOUNT_TIMEOUT_MS = 80_000L

    /**
     * Watchdog native jalur warm (lebih dulu dari coroutine):
     * tunggu composer + tombol kirim + jendela verifikasi bukti
     * positif sesudah klik kirim.
     */
    const val JS_RESULT_TIMEOUT_MS = 30_000L

    /**
     * Watchdog native jalur cold: membuka + memuat muse.ai +
     * hidrasi SPA + mengirim + verifikasi bukti positif dalam
     * satu batas keras per akun. Halaman cold butuh waktu
     * hidrasi; 40 dtk terbukti selalu habis di perangkat saat
     * WebView masih detached.
     */
    const val COLD_ACCOUNT_TIMEOUT_MS = 75_000L

    /**
     * Jendela verifikasi sesudah klik kirim: WebView (termasuk
     * cold sementara) ditahan hidup selama ini atau sampai ada
     * bukti positif pesan tampil, agar request kirim yang masih
     * berjalan tidak terpotong penghancuran WebView.
     */
    const val VERIFY_WINDOW_MS = 8_000L

    /** Tahap proses per akun untuk label UI. */
    enum class Stage { OPENING, LOADING, SENDING, VERIFYING }

    /** Label tahap, mis. "Membuka Boo…" / "Mengirim ke Boo…". */
    fun stageLabel(stage: Stage, accountName: String): String {
        val name = accountName.ifBlank { "akun" }
        return when (stage) {
            Stage.OPENING -> "Membuka $name…"
            Stage.LOADING -> "Memuat $name…"
            Stage.SENDING -> "Mengirim ke $name…"
            Stage.VERIFYING -> "Memverifikasi ke $name…"
        }
    }

    enum class Status { SENT, FAILED, SKIPPED }

    data class Result(
        val accountId: String,
        val status: Status,
        /** Alasan generik (tanpa isi pesan/chat). */
        val reason: String = ""
    )

    data class Summary(
        val sent: Int,
        val failed: Int,
        val skipped: Int,
        val total: Int
    )

    /** Pesan siap kirim: tidak kosong setelah trim. */
    fun isMessageValid(message: String): Boolean =
        message.isNotBlank()

    /** Broadcast boleh jalan hanya bila pesan valid + ada tujuan. */
    fun canBroadcast(message: String, selectedIds: Collection<String>): Boolean =
        isMessageValid(message) && selectedIds.isNotEmpty()

    fun summarize(results: List<Result>): Summary = Summary(
        sent = results.count { it.status == Status.SENT },
        failed = results.count { it.status == Status.FAILED },
        skipped = results.count { it.status == Status.SKIPPED },
        total = results.size
    )

    /** Teks progres selama pengiriman, mis. "terkirim 2 dari 5". */
    fun progressText(results: List<Result>, totalTargets: Int): String {
        val sent = results.count { it.status == Status.SENT }
        return "terkirim $sent dari $totalTargets"
    }

    /** Label akun yang sedang diproses, mis. "Mengirim ke Boo…". */
    fun processingLabel(accountName: String): String =
        "Mengirim ke ${accountName.ifBlank { "akun" }}…"

    /** Teks progres bergerak: selesai + terkirim dari total. */
    fun processedText(results: List<Result>, totalTargets: Int): String {
        val sent = results.count { it.status == Status.SENT }
        return "selesai ${results.size} dari $totalTargets" +
            " • terkirim $sent"
    }

    /**
     * Urutan kirim (vc31): akun warm diproses dulu, cold
     * belakangan, agar hasil cepat terlihat dan kegagalan cold
     * yang lambat tidak menahan akun yang mudah. Stabil: di
     * dalam tiap kelompok urutan masukan (manual/pin vc30)
     * dipertahankan apa adanya.
     */
    fun orderTargets(
        targetIds: List<String>,
        warmAccountIds: Set<String>
    ): List<String> {
        val warm = targetIds.filter { it in warmAccountIds }
        val cold = targetIds.filter { it !in warmAccountIds }
        return warm + cold
    }

    /** Label tahap kelompok yang sedang diproses. */
    fun phaseLabel(isWarm: Boolean): String =
        if (isWarm) "Tahap warm" else "Tahap cold (dibuka sementara)"

    /**
     * Akun boleh dikirim ulang dari laporan hanya bila belum
     * terkirim (gagal/dilewati, termasuk dilewati karena draft:
     * sesudah draft dibersihkan pengguna bisa mencoba lagi).
     * Akun terkirim tidak pernah bisa dikirim ulang dari
     * laporan, mencegah dobel kirim.
     */
    fun canRetry(result: Result): Boolean =
        result.status != Status.SENT

    /**
     * Daftar kirim ulang "yang gagal": hanya akun gagal/dilewati,
     * urutan laporan dipertahankan, tanpa duplikat.
     */
    fun retryableIds(results: List<Result>): List<String> =
        results.filter { canRetry(it) }
            .map { it.accountId }
            .distinct()

    /**
     * Gabungkan hasil kirim ulang ke laporan: baris akun itu
     * diperbarui di tempat (posisi laporan tidak berubah);
     * akun yang belum ada di laporan ditambahkan di akhir.
     */
    fun mergeRetryResult(
        results: List<Result>,
        newResult: Result
    ): List<Result> =
        if (results.any { it.accountId == newResult.accountId }) {
            results.map {
                if (it.accountId == newResult.accountId) newResult else it
            }
        } else {
            results + newResult
        }

    /**
     * Teks progres satu putaran kirim/kirim ulang: selesai dari
     * total putaran ini + total terkirim di laporan keseluruhan.
     */
    fun runProgressText(
        runDone: Int,
        runTotal: Int,
        results: List<Result>
    ): String {
        val sent = results.count { it.status == Status.SENT }
        return "selesai $runDone dari $runTotal • terkirim $sent"
    }

    /** Hasil bila batas keras per akun tercapai tanpa callback. */
    fun timeoutResult(accountId: String): Result =
        resultFromCode(accountId, "failed_timeout")

    /** Hasil akun yang belum sempat diproses saat dibatalkan. */
    fun cancelledResult(accountId: String): Result =
        resultFromCode(accountId, "cancelled")

    /** Label status untuk laporan per akun. */
    fun statusLabel(result: Result): String = when (result.status) {
        Status.SENT -> "Terkirim"
        Status.FAILED -> "Gagal" +
            if (result.reason.isNotBlank()) " — ${result.reason}" else ""
        Status.SKIPPED -> "Dilewati" +
            if (result.reason.isNotBlank()) " — ${result.reason}" else ""
    }

    /**
     * Petakan kode hasil JS broadcast ke Result. Kode tidak dikenal
     * diperlakukan gagal aman. Alasan selalu generik; isi pesan
     * tidak pernah ikut.
     */
    fun resultFromCode(accountId: String, code: String?): Result =
        when (code?.trim()?.lowercase()) {
            "sent" -> Result(accountId, Status.SENT)
            "skipped_draft" ->
                Result(accountId, Status.SKIPPED, "ada draft di composer")
            "skipped_not_warm" ->
                Result(accountId, Status.SKIPPED, "akun tidak warm")
            "skipped_route" ->
                Result(accountId, Status.SKIPPED, "halaman bukan chat")
            "failed_no_composer" ->
                Result(accountId, Status.FAILED, "composer tidak ditemukan")
            "failed_no_send_button" ->
                Result(accountId, Status.FAILED, "tombol kirim tidak ditemukan")
            "failed_not_sent", "failed_not_verified" ->
                Result(accountId, Status.FAILED, "tidak terverifikasi terkirim")
            "failed_timeout" ->
                Result(accountId, Status.FAILED, "waktu habis")
            "failed_timeout_load" ->
                Result(accountId, Status.FAILED, "waktu habis saat memuat")
            "failed_timeout_send" ->
                Result(accountId, Status.FAILED, "waktu habis saat mengirim")
            "failed_load" ->
                Result(accountId, Status.FAILED, "halaman gagal dimuat")
            "cancelled" ->
                Result(accountId, Status.SKIPPED, "dibatalkan")
            else ->
                Result(accountId, Status.FAILED, "gagal aman")
        }
}
