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
 *     app/src/main/java/com/museai/container/BackupLogic.kt \
 *     app/src/main/java/com/museai/container/OpsDiagnosticsLogic.kt \
 *     app/src/main/java/com/museai/container/ui/Models.kt \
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

    // --- Ops Monitor: unknown bukan nol (v2.3.2) ---
    val vmNone = AccountStatsLogic.vmSummary(listOf(null, "unknown", ""))
    check(vmNone.knownCount == 0 && vmNone.liveCount == 0)
    check(AccountStatsLogic.formatVmValue(vmNone, 3) == "belum terbaca")
    val vmPartial = AccountStatsLogic.vmSummary(listOf("live", "sleeping", "unknown"))
    check(vmPartial.knownCount == 2 && vmPartial.liveCount == 1)
    check(AccountStatsLogic.formatVmValue(vmPartial, 3) == "1/2 terbaca")
    val vmFull = AccountStatsLogic.vmSummary(listOf("running", "idle"))
    check(AccountStatsLogic.formatVmValue(vmFull, 2) == "1/2")
    val apprNone = AccountStatsLogic.approvalSummary(listOf(null, null))
    check(apprNone.knownCount == 0)
    check(AccountStatsLogic.formatApprovalValue(apprNone, 2) == "belum terbaca")
    val apprPartial = AccountStatsLogic.approvalSummary(listOf(2, null, 0))
    check(apprPartial.knownCount == 2 && apprPartial.totalCount == 2)
    check(AccountStatsLogic.formatApprovalValue(apprPartial, 3) == "2 (2/3)")
    val apprFull = AccountStatsLogic.approvalSummary(listOf(0, 1))
    check(AccountStatsLogic.formatApprovalValue(apprFull, 2) == "1")

    // --- Diagnostik ops aman (v2.3.3) ---
    val diag = OpsDiagnosticsLogic.sanitize(
        checkedAtEpochMs = 123L,
        sessionHttpStatus = 200,
        sessionTopKeys = listOf("user", "vm", "seseorang@contoh.id", "token1234567"),
        candidateMarkers = listOf(
            "testid:hatch-status-panel",
            "aria:Approvals for seseorang@contoh.id",
            "aria:Chat dengan Budi",
            "title:VM status 081234567890"
        ),
        legacyPanelPresent = false
    )
    check(diag.sessionHttpStatus == 200)
    check(diag.sessionTopKeys == listOf("user", "vm"))
    check(diag.candidateMarkers == listOf("testid:hatch-status-panel"))
    check(OpsDiagnosticsLogic.sanitize(1L, 999, emptyList(), emptyList(), true)
        .sessionHttpStatus == null)
    val diagText = OpsDiagnosticsLogic.formatForCopy(diag, "05 Des 2026 13:55")
    check(diagText.contains("HTTP /api/session: 200"))
    check(!diagText.contains("@"))
    check(!diagText.contains("Budi"))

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

    // --- Backup & restore (format bersama lintas platform) ---
    val backupJson = BackupLogic.serialize(
        accounts = listOf(
            BackupLogic.BackupAccount(
                label = "Akun \"Satu\"",
                email = "Satu@Contoh.ID",
                emailSource = "manual",
                muted = true,
                pinned = true,
                accentId = "amber"
            ),
            BackupLogic.BackupAccount(label = "Dua", accentId = "tidak-dikenal")
        ),
        exportedAtIso8601 = "2026-12-04T02:17:12.000Z"
    )
    check(backupJson.contains("\"app\":\"muse-multi-unified\""))
    check(backupJson.contains("\"backupVersion\":1"))
    check(backupJson.contains("\"platform\":\"android\""))
    val parsedBackup = BackupLogic.parse(backupJson)
    check(parsedBackup != null && parsedBackup.size == 2)
    check(parsedBackup!![0].label == "Akun \"Satu\"")
    check(parsedBackup[0].muted && parsedBackup[0].pinned)
    check(BackupLogic.parse("{\"app\":\"lain\",\"backupVersion\":1,\"accounts\":[]}") == null)
    check(BackupLogic.parse("{\"app\":\"muse-multi-unified\",\"backupVersion\":2,\"accounts\":[]}") == null)
    check(BackupLogic.parse("bukan json") == null)
    check(BackupLogic.parse("{\"app\":\"muse-multi-unified\",\"backupVersion\":1}") == null)
    val mergeResult = BackupLogic.merge(
        existing = listOf(
            BackupLogic.BackupAccount(label = "Akun \"Satu\"", email = "satu@contoh.id")
        ),
        imported = parsedBackup + listOf(
            // Duplikat di dalam file yang sama juga dilewati.
            BackupLogic.BackupAccount(label = "dua"),
            BackupLogic.BackupAccount(label = "  "),
            BackupLogic.BackupAccount(label = "Tiga", email = "tiga@contoh.id")
        )
    )
    check(mergeResult.toAdd.map { it.label } == listOf("Dua", "Tiga"))
    check(mergeResult.skipped == 3)
    // accentId tak dikenal -> default; email tanpa source -> manual.
    check(mergeResult.toAdd[0].accentId == BackupLogic.DEFAULT_ACCENT_ID)
    check(mergeResult.toAdd[1].emailSource == EmailLogic.SOURCE_MANUAL)

    println("PureLogicChecks: semua pemeriksaan lolos")
}
