package com.museai.container

import com.museai.container.ui.MuseAccount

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
 *     app/src/main/java/com/museai/container/WarmWebViewLogic.kt \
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

    // --- Sinyal balasan baru: delta, foreground, badge visual ---
    check(AccountStatsLogic.replySignalDelta("") == 1)
    check(AccountStatsLogic.replySignalDelta("bukan angka") == 1)
    check(AccountStatsLogic.replySignalDelta("3") == 3)
    check(AccountStatsLogic.replySignalDelta("999") == 20)
    check(AccountStatsLogic.replySignalDelta("-2") == 1)
    check(
        AccountStatsLogic.incrementedRepliesBy(
            5, "2026-12-05", "2026-12-05", 3
        ) == (8 to "2026-12-05")
    )
    check(
        AccountStatsLogic.unreadAfterReplySignal(
            currentUnread = 2, delta = 3, isForegroundAccount = false
        ) == 5
    )
    check(
        AccountStatsLogic.unreadAfterReplySignal(
            currentUnread = 2, delta = 3, isForegroundAccount = true
        ) == 2
    )
    check(
        AccountStatsLogic.unreadAfterReplySignal(
            currentUnread = -1, delta = 999, isForegroundAccount = false
        ) == 20
    )
    // Rekonsiliasi absolut indikator unread: indikator 1 saat
    // background menjadi unread native 1 walau delta JS tertelan
    // baseline, polling ulang tidak dobel, foreground reset 0.
    val unreadFromIndicator = AccountStatsLogic.unreadAfterUnreadIndicator(
        currentUnread = 0,
        indicatorCount = 1,
        titleUnreadCount = 0,
        isForegroundAccount = false
    )
    check(unreadFromIndicator == 1)
    check(
        AccountStatsLogic.unreadAfterUnreadIndicator(
            currentUnread = unreadFromIndicator,
            indicatorCount = 1,
            titleUnreadCount = 0,
            isForegroundAccount = false
        ) == 1
    )
    check(
        AccountStatsLogic.unreadAfterUnreadIndicator(
            currentUnread = unreadFromIndicator,
            indicatorCount = 1,
            titleUnreadCount = 0,
            isForegroundAccount = true
        ) == 0
    )
    // Angka judul juga direkonsiliasi; nilai terbesar menang dan
    // unread native yang lebih besar tidak diturunkan polling.
    check(
        AccountStatsLogic.unreadAfterUnreadIndicator(
            currentUnread = 0,
            indicatorCount = 0,
            titleUnreadCount = 3,
            isForegroundAccount = false
        ) == 3
    )
    check(
        AccountStatsLogic.unreadAfterUnreadIndicator(
            currentUnread = 5,
            indicatorCount = 1,
            titleUnreadCount = 2,
            isForegroundAccount = false
        ) == 5
    )
    check(
        AccountStatsLogic.unreadAfterUnreadIndicator(
            currentUnread = 2,
            indicatorCount = null,
            titleUnreadCount = null,
            isForegroundAccount = false
        ) == 2
    )
    // Badge visual tidak bergantung mute (mute hanya notifikasi).
    check(AccountStatsLogic.shouldShowUnreadBadge(1))
    check(!AccountStatsLogic.shouldShowUnreadBadge(0))
    // Diagnostik native: foreground + unreadCount badge saat ini.
    check(
        AccountStatsLogic.replyDiagnosticNativeState(
            isForegroundAccount = false, unreadCount = 2
        ) == "foreground tidak; unread native 2"
    )
    check(
        AccountStatsLogic.replyDiagnosticNativeState(
            isForegroundAccount = true, unreadCount = -1
        ) == "foreground ya; unread native 0"
    )

    // --- Ops Monitor: unknown bukan nol (v2.3.2) ---
    val vmNone = AccountStatsLogic.vmSummary(listOf(null, "unknown", ""))
    check(vmNone.knownCount == 0 && vmNone.liveCount == 0)
    check(AccountStatsLogic.formatVmValue(vmNone, 3) == "—")
    val vmPartial = AccountStatsLogic.vmSummary(listOf("live", "sleeping", "unknown"))
    check(vmPartial.knownCount == 2 && vmPartial.liveCount == 1)
    check(AccountStatsLogic.formatVmValue(vmPartial, 3) == "1/2")
    val vmFull = AccountStatsLogic.vmSummary(listOf("running", "idle"))
    check(AccountStatsLogic.formatVmValue(vmFull, 2) == "1/2")
    val apprNone = AccountStatsLogic.approvalSummary(listOf(null, null))
    check(apprNone.knownCount == 0)
    check(AccountStatsLogic.formatApprovalValue(apprNone, 2) == "—")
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
        legacyPanelPresent = false,
        endpointPaths = listOf(
            "/api/session",
            "/api/chats/12345678-1234-1234-1234-123456789abc/messages?token=rahasia",
            "https://muse.ai/api/approvals/98765/pending?x=1",
            "/api/users/seseorang@contoh.id/profile",
            "/api/notifications/inbox",
            "bukan-path",
            "/api/session"
        )
    )
    check(diag.sessionHttpStatus == 200)
    check(diag.sessionTopKeys == listOf("user", "vm"))
    check(diag.candidateMarkers == listOf("testid:hatch-status-panel"))
    check(
        diag.endpointPaths == listOf(
            "/api/chats/:id/messages",
            "/api/approvals/:id/pending",
            "/api/notifications/inbox",
            "/api/session",
            "/api/users/:id/profile"
        )
    )
    check(OpsDiagnosticsLogic.sanitize(1L, 999, emptyList(), emptyList(), true)
        .sessionHttpStatus == null)
    val diagText = OpsDiagnosticsLogic.formatForCopy(diag, "05 Des 2026 13:55")
    check(diagText.contains("HTTP /api/session: 200"))
    check(diagText.contains("/api/approvals/:id/pending"))
    check(!diagText.contains("rahasia"))
    check(!diagText.contains("98765"))
    check(!diagText.contains("@"))
    check(!diagText.contains("Budi"))

    // --- Error halaman terakhir (host/path/kode saja) ---
    val errDiag = OpsDiagnosticsLogic.sanitize(
        checkedAtEpochMs = 456L,
        sessionHttpStatus = 200,
        sessionTopKeys = emptyList(),
        candidateMarkers = emptyList(),
        legacyPanelPresent = false,
        lastErrorHost = "Muse.AI",
        lastErrorPath = "/spaces/12345678-1234-1234-1234-123456789abc?token=<redacted>",
        lastErrorCode = "http_404",
        lastErrorAtEpochMs = 456L
    )
    check(errDiag.lastErrorHost == "muse.ai")
    check(errDiag.lastErrorPath == "/spaces/:id")
    check(errDiag.lastErrorCode == "HTTP_404")
    check(
        OpsDiagnosticsLogic.formatForCopy(errDiag, "x")
            .contains("Error halaman terakhir: HTTP_404 muse.ai/spaces/:id")
    )
    // Diagnostik deteksi balasan: hitungan/status generik saja.
    val replyDiag = OpsDiagnosticsLogic.sanitize(
        checkedAtEpochMs = 789L,
        sessionHttpStatus = 200,
        sessionTopKeys = emptyList(),
        candidateMarkers = emptyList(),
        legacyPanelPresent = false,
        replyObserverInstalled = true,
        replyAssistantNodeCount = 12345,
        replyUnreadIndicatorCount = 2,
        replyUnreadTotalCount = 12345,
        replyTitleUnreadCount = -1,
        replyRouteType = "CHAT",
        replyCheckedAtEpochMs = 789L,
        replyLastSignalAtEpochMs = 700L,
        replyNetworkEventCount = 99999,
        replyLastNetworkEventAtEpochMs = 750L,
        trpcProcedures = listOf(
            "links.getLinkShimInfo",
            "chats.list?input=rahasia",
            "threads.getUnreadCount",
            "seseorang@contoh.id",
            "chat.1234567",
            "links.getLinkShimInfo"
        ),
        replyBackgroundReloadAtEpochMs = 760L,
        replyWarm = false,
        replyReloadDeferReason = "EVICTED"
    )
    check(replyDiag.replyObserverInstalled)
    check(replyDiag.replyAssistantNodeCount == 999)
    check(replyDiag.replyUnreadIndicatorCount == 2)
    check(replyDiag.replyUnreadTotalCount == 999)
    check(replyDiag.replyTitleUnreadCount == null)
    check(replyDiag.replyRouteType == "chat")
    check(replyDiag.replyNetworkEventCount == 9999)
    check(
        replyDiag.trpcProcedures == listOf(
            "threads.getUnreadCount", "links.getLinkShimInfo"
        )
    )
    check(replyDiag.replyBackgroundReloadAtEpochMs == 760L)
    check(replyDiag.replyWarm == false)
    check(replyDiag.replyReloadDeferReason == "evicted")
    check(
        OpsDiagnosticsLogic.sanitizeReloadDeferReason("draft") == "draft"
    )
    check(
        OpsDiagnosticsLogic.sanitizeReloadDeferReason("rahasia") == ""
    )
    check(
        OpsDiagnosticsLogic.reloadDeferReasonLabel("not_due") ==
            "belum waktunya"
    )
    check(
        OpsDiagnosticsLogic.reloadDeferReasonLabel("reloaded") ==
            "sudah reload"
    )
    check(
        OpsDiagnosticsLogic.sanitizeReplyRouteType("chat/123") == ""
    )
    val replyDiagText = OpsDiagnosticsLogic.formatForCopy(replyDiag, "x")
    check(replyDiagText.contains("Deteksi balasan: observer terpasang"))
    check(replyDiagText.contains("Node pesan asisten cocok: 999"))
    check(replyDiagText.contains("Total unread indikator: 999"))
    check(replyDiagText.contains("Tipe route: chat"))
    check(
        replyDiagText.contains(
            "Reload background terakhir (epoch ms): 760"
        )
    )
    check(replyDiagText.contains("- threads.getUnreadCount"))
    check(replyDiagText.contains("Warm: tidak"))
    check(replyDiagText.contains("Alasan reload tertunda: evicted"))
    check(!replyDiagText.contains("input=rahasia"))
    check(!replyDiagText.contains("@"))
    check(OpsDiagnosticsLogic.sanitizeErrorHost("seseorang@contoh.id") == "")
    check(OpsDiagnosticsLogic.sanitizeErrorHost("192.168.1.10") == "")
    check(OpsDiagnosticsLogic.sanitizeErrorPath("/") == "/")

    // --- Pemilih akun tab bar (pinned, terakhir dibuka, cari) ---
    val pickerAccounts = listOf(
        MuseAccount(
            id = "a", label = "Alpha", email = "alpha@contoh.id",
            lastOpenedEpochMs = 100L
        ),
        MuseAccount(
            id = "b", label = "Beta", detectedName = "Boo",
            lastOpenedEpochMs = 300L
        ),
        MuseAccount(
            id = "c", label = "Gamma", pinned = true,
            lastOpenedEpochMs = 50L
        )
    )
    check(
        AccountStatsLogic.filterAccountsForPicker(pickerAccounts, "")
            .map { it.id } == listOf("c", "b", "a")
    )
    check(
        AccountStatsLogic.filterAccountsForPicker(pickerAccounts, "boo")
            .map { it.id } == listOf("b")
    )
    check(
        AccountStatsLogic.filterAccountsForPicker(pickerAccounts, "ALPHA@")
            .map { it.id } == listOf("a")
    )
    check(
        AccountStatsLogic.filterAccountsForPicker(pickerAccounts, "zzz")
            .isEmpty()
    )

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

    // --- Kapasitas warm adaptif + eviction prioritas pin ---
    val gib = 1024L * 1024L * 1024L
    check(WarmWebViewLogic.capacityForTotalRam(0L, false) == 3)
    check(WarmWebViewLogic.capacityForTotalRam(4L * gib, false) == 3)
    check(WarmWebViewLogic.capacityForTotalRam(12L * gib, true) == 3)
    // Perangkat "6 GB" melaporkan ~5,6 GiB; "8 GB" ~7,4 GiB.
    check(
        WarmWebViewLogic.capacityForTotalRam(
            (5.6 * gib).toLong(), false
        ) == 4
    )
    check(
        WarmWebViewLogic.capacityForTotalRam(
            (7.4 * gib).toLong(), false
        ) == 5
    )
    val warmCandidates = listOf(
        WarmWebViewLogic.Candidate("pin-lama", pinned = true, 100L),
        WarmWebViewLogic.Candidate("biasa-lama", pinned = false, 200L),
        WarmWebViewLogic.Candidate("biasa-baru", pinned = false, 300L),
        WarmWebViewLogic.Candidate("dibuka", pinned = false, 50L)
    )
    // Non-pin tertua keluar dulu walau pin lebih lama tidak dipakai;
    // akun yang sedang dibuka tidak pernah jadi korban.
    check(
        WarmWebViewLogic.chooseEvictionVictim(
            warmCandidates, exceptId = "dibuka", foregroundId = "dibuka"
        ) == "biasa-lama"
    )
    // Semua kandidat ter-pin: ter-pin tertua tetap keluar.
    check(
        WarmWebViewLogic.chooseEvictionVictim(
            listOf(
                WarmWebViewLogic.Candidate("pin-a", true, 100L),
                WarmWebViewLogic.Candidate("pin-b", true, 200L)
            ),
            exceptId = "baru", foregroundId = "baru"
        ) == "pin-a"
    )
    check(
        WarmWebViewLogic.chooseEvictionVictim(
            warmCandidates, exceptId = "biasa-lama",
            foregroundId = "biasa-baru"
        ) == "dibuka"
    )
    check(
        WarmWebViewLogic.chooseEvictionVictim(
            emptyList(), exceptId = "x", foregroundId = null
        ) == null
    )

    println("PureLogicChecks: semua pemeriksaan lolos")
}
