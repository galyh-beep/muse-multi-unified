package com.museai.container

/**
 * Pemeriksaan logika murni JVM (v2.0.0) tanpa dependensi baru.
 *
 * JUnit belum ada di dependensi/cache proyek ini, jadi pemeriksaan
 * ditulis sebagai `main()` dengan `check()` (Kotlin stdlib saja):
 * berkas ini ikut ter-compile di source set test tanpa menambah
 * dependensi, dan bisa dijalankan manual, mis. dengan kotlinc:
 *
 *   kotlinc app/src/main/java/com/museai/container/EmailLogic.kt \
 *     app/src/main/java/com/museai/container/AccountStatsLogic.kt \
 *     app/src/main/java/com/museai/container/DownloadLogic.kt \
 *     app/src/main/java/com/museai/container/UpdateLogic.kt \
 *     app/src/test/java/com/museai/container/PureLogicChecks.kt \
 *     -include-runtime -d /tmp/pure-logic-checks.jar
 *   java -jar /tmp/pure-logic-checks.jar
 *
 * Bila JUnit kelak ditambahkan, kasus-kasus ini mudah dipindah
 * menjadi @Test. Email contoh di sini fiktif.
 */
fun main() {
    // --- Validasi format email ---
    check(EmailLogic.isValidEmail("user@example.co.id"))
    check(EmailLogic.isValidEmail("  User.Name+tag@Mail.Example.COM "))
    check(!EmailLogic.isValidEmail(""))
    check(!EmailLogic.isValidEmail("bukan-email"))
    check(!EmailLogic.isValidEmail("a@@b.com"))
    check(!EmailLogic.isValidEmail("a@b"))
    check(!EmailLogic.isValidEmail("a@b.c"))
    check(!EmailLogic.isValidEmail(".a@b.com"))
    check(!EmailLogic.isValidEmail("a..b@c.com"))
    check(!EmailLogic.isValidEmail("a@-b.com"))
    check(!EmailLogic.isValidEmail("a@b-.com"))
    check(EmailLogic.normalize("  A@B.COM ") == "a@b.com")
    check(EmailLogic.validOrEmpty("rusak") == "")

    // --- Ekstraksi konteks akun (auto) ---
    check(
        EmailLogic.extractFirstPlausible("Akun: seseorang@contoh.id (aktif)") ==
            "seseorang@contoh.id"
    )
    // Domain/alamat bukan-email-user dilewati, kandidat berikutnya diambil.
    check(
        EmailLogic.extractFirstPlausible("noreply@muse.ai lalu user@contoh.id") ==
            "user@contoh.id"
    )
    check(EmailLogic.extractFirstPlausible("tidak ada email di sini") == "")
    check(EmailLogic.extractFirstPlausible(null) == "")
    // Storage: hanya kunci identitas akun yang dipindai.
    check(
        EmailLogic.extractFromStorageValue("user_profile", "{\"email\":\"u@contoh.id\"}") ==
            "u@contoh.id"
    )
    check(EmailLogic.extractFromStorageValue("draft_chat", "u@contoh.id") == "")

    // --- Manual tidak ditimpa auto ---
    check(
        EmailLogic.resolveAutoEmail(
            currentEmail = "manual@contoh.id",
            currentSource = EmailLogic.SOURCE_MANUAL,
            detectedRaw = "auto@contoh.id"
        ) == null
    )
    check(
        EmailLogic.resolveAutoEmail(
            currentEmail = "",
            currentSource = "",
            detectedRaw = "Auto@Contoh.ID"
        ) == "auto@contoh.id"
    )
    check(
        EmailLogic.resolveAutoEmail(
            currentEmail = "auto@contoh.id",
            currentSource = EmailLogic.SOURCE_AUTO,
            detectedRaw = "auto@contoh.id"
        ) == null
    )
    check(
        EmailLogic.resolveAutoEmail(
            currentEmail = "",
            currentSource = "",
            detectedRaw = "support@meta.com"
        ) == null
    )
    check(EmailLogic.displayEmail("") == "belum terbaca")
    check(EmailLogic.displayEmail("rusak") == "belum terbaca")
    check(EmailLogic.displayEmail("U@Contoh.id") == "u@contoh.id")

    // --- Replies hari ini + reset harian ---
    check(AccountStatsLogic.effectiveRepliesToday(5, "2026-12-04", "2026-12-04") == 5)
    check(AccountStatsLogic.effectiveRepliesToday(5, "2026-12-03", "2026-12-04") == 0)
    check(
        AccountStatsLogic.incrementedReplies(5, "2026-12-04", "2026-12-04") ==
            (6 to "2026-12-04")
    )
    check(
        AccountStatsLogic.incrementedReplies(5, "2026-12-03", "2026-12-04") ==
            (1 to "2026-12-04")
    )

    // --- Badge: akun dibisukan tidak menyumbang ---
    check(
        AccountStatsLogic.totalUnreadUnmuted(
            listOf(3 to false, 4 to true, 0 to false)
        ) == 3
    )
    check(AccountStatsLogic.totalUnreadUnmuted(emptyList()) == 0)

    // --- Unduhan blob/data ---
    check(DownloadLogic.isAllowedMimeType("application/pdf"))
    check(DownloadLogic.isAllowedMimeType("image/png; charset=binary"))
    check(!DownloadLogic.isAllowedMimeType("text/html"))
    check(!DownloadLogic.isAllowedMimeType("image/svg+xml"))
    check(DownloadLogic.isBase64WithinLimit(1024))
    check(!DownloadLogic.isBase64WithinLimit(40_000_000))
    check(DownloadLogic.sanitizeFilename("../../jahat.pdf", "application/pdf") == "jahat.pdf")
    check(DownloadLogic.sanitizeFilename("", "image/png") == "download.png")
    check(DownloadLogic.sanitizeFilename("laporan", "text/csv") == "laporan.csv")

    // --- Update checker ---
    check(!UpdateLogic.isValidReleasesApiUrl(""))
    check(!UpdateLogic.isValidReleasesApiUrl("http://api.github.com/repos/a/b/releases/latest"))
    check(UpdateLogic.isValidReleasesApiUrl("https://api.github.com/repos/a/b/releases/latest"))
    check(UpdateLogic.isNewer("v2.1.0", "2.0.0"))
    check(!UpdateLogic.isNewer("v2.0.0", "2.0.0"))
    check(!UpdateLogic.isNewer("v1.3.1", "2.0.0"))
    check(UpdateLogic.compareVersions("2.10", "2.9") > 0)

    println("PureLogicChecks: semua pemeriksaan lolos")
}
