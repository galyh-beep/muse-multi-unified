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
 *     app/src/main/java/com/museai/container/AccountOrderLogic.kt \
 *     app/src/main/java/com/museai/container/OpsDiagnosticsLogic.kt \
 *     app/src/main/java/com/museai/container/WarmWebViewLogic.kt \
 *     app/src/main/java/com/museai/container/BroadcastLogic.kt \
     app/src/main/java/com/museai/container/QuotaLogic.kt \
 *     app/src/main/java/com/museai/container/MicPermissionLogic.kt \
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

    // --- Pemilih akun tab bar (pinned, urutan manual, cari) ---
    val pickerAccounts = listOf(
        MuseAccount(
            id = "a", label = "Alpha", email = "alpha@contoh.id",
            lastOpenedEpochMs = 100L, sortOrder = 1, category = "Cadangan"
        ),
        MuseAccount(
            id = "b", label = "Beta", detectedName = "Boo",
            lastOpenedEpochMs = 300L, sortOrder = 0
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
    check(
        AccountStatsLogic.filterAccountsForPicker(pickerAccounts, "cadangan")
            .map { it.id } == listOf("a")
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

    // --- Broadcast (v2.5.0) ---
    check(!BroadcastLogic.isMessageValid(""))
    check(!BroadcastLogic.isMessageValid("   "))
    check(BroadcastLogic.isMessageValid("halo"))
    check(!BroadcastLogic.canBroadcast("halo", emptyList()))
    check(!BroadcastLogic.canBroadcast("", listOf("a")))
    check(BroadcastLogic.canBroadcast("halo", listOf("a", "b")))
    val broadcastResults = listOf(
        BroadcastLogic.resultFromCode("a", "sent"),
        BroadcastLogic.resultFromCode("b", "skipped_draft"),
        BroadcastLogic.resultFromCode("c", "skipped_not_warm"),
        BroadcastLogic.resultFromCode("d", "failed_no_send_button"),
        BroadcastLogic.resultFromCode("e", "kode-aneh"),
        BroadcastLogic.resultFromCode("f", null)
    )
    val broadcastSummary = BroadcastLogic.summarize(broadcastResults)
    check(broadcastSummary.sent == 1)
    check(broadcastSummary.skipped == 2)
    check(broadcastSummary.failed == 3)
    check(broadcastSummary.total == 6)
    check(
        BroadcastLogic.progressText(broadcastResults, 6) ==
            "terkirim 1 dari 6"
    )
    check(
        BroadcastLogic.statusLabel(broadcastResults[0]) == "Terkirim"
    )
    check(
        BroadcastLogic.statusLabel(broadcastResults[1])
            .startsWith("Dilewati")
    )
    check(
        BroadcastLogic.statusLabel(broadcastResults[3])
            .startsWith("Gagal")
    )

    // Timeout keras + label proses Broadcast (perbaikan freeze).
    check(BroadcastLogic.PER_ACCOUNT_TIMEOUT_MS > 0L)
    check(
        BroadcastLogic.JS_RESULT_TIMEOUT_MS <
            BroadcastLogic.PER_ACCOUNT_TIMEOUT_MS
    )
    check(
        BroadcastLogic.COLD_ACCOUNT_TIMEOUT_MS <
            BroadcastLogic.PER_ACCOUNT_TIMEOUT_MS
    )
    check(
        BroadcastLogic.stageLabel(
            BroadcastLogic.Stage.OPENING, "Boo"
        ) == "Membuka Boo…"
    )
    check(
        BroadcastLogic.stageLabel(
            BroadcastLogic.Stage.LOADING, "Boo"
        ) == "Memuat Boo…"
    )
    check(
        BroadcastLogic.stageLabel(
            BroadcastLogic.Stage.SENDING, ""
        ) == "Mengirim ke akun…"
    )
    check(
        BroadcastLogic.resultFromCode("a", "failed_load").reason ==
            "halaman gagal dimuat"
    )
    check(
        BroadcastLogic.resultFromCode("a", "failed_timeout_load").reason ==
            "waktu habis saat memuat"
    )
    check(
        BroadcastLogic.resultFromCode("a", "failed_timeout_send").reason ==
            "waktu habis saat mengirim"
    )
    check(
        BroadcastLogic.timeoutResult("a").status ==
            BroadcastLogic.Status.FAILED
    )
    check(
        BroadcastLogic.timeoutResult("a").reason == "waktu habis"
    )
    check(
        BroadcastLogic.cancelledResult("a").status ==
            BroadcastLogic.Status.SKIPPED
    )
    check(
        BroadcastLogic.processingLabel("Boo") == "Mengirim ke Boo…"
    )
    check(
        BroadcastLogic.processingLabel("") == "Mengirim ke akun…"
    )
    check(
        BroadcastLogic.processedText(broadcastResults, 6) ==
            "selesai 6 dari 6 • terkirim 1"
    )
    check(
        BroadcastLogic.resultFromCode("a", "cancelled").reason ==
            "dibatalkan"
    )

    // Urutan warm-dulu (vc31): stabil, urutan manual/pin di
    // dalam tiap kelompok dipertahankan.
    check(
        BroadcastLogic.orderTargets(
            listOf("cold1", "warm1", "cold2", "warm2"),
            setOf("warm1", "warm2")
        ) == listOf("warm1", "warm2", "cold1", "cold2")
    )
    check(
        BroadcastLogic.orderTargets(
            listOf("a", "b"), emptySet()
        ) == listOf("a", "b")
    )
    check(
        BroadcastLogic.orderTargets(
            listOf("a", "b"), setOf("a", "b")
        ) == listOf("a", "b")
    )
    check(BroadcastLogic.phaseLabel(true) == "Tahap warm")
    check(
        BroadcastLogic.phaseLabel(false)
            .startsWith("Tahap cold")
    )

    // Kirim ulang (vc31): hanya gagal/dilewati (termasuk draft),
    // akun terkirim tidak pernah masuk daftar.
    check(!BroadcastLogic.canRetry(broadcastResults[0]))
    check(BroadcastLogic.canRetry(broadcastResults[1]))
    check(BroadcastLogic.canRetry(broadcastResults[3]))
    check(
        BroadcastLogic.retryableIds(broadcastResults) ==
            listOf("b", "c", "d", "e", "f")
    )
    check(
        BroadcastLogic.retryableIds(
            listOf(BroadcastLogic.resultFromCode("x", "sent"))
        ).isEmpty()
    )
    // Hasil kirim ulang memperbarui baris di tempat.
    val mergedRetry = BroadcastLogic.mergeRetryResult(
        broadcastResults,
        BroadcastLogic.resultFromCode("d", "sent")
    )
    check(mergedRetry.size == broadcastResults.size)
    check(mergedRetry[3].accountId == "d")
    check(mergedRetry[3].status == BroadcastLogic.Status.SENT)
    check(
        BroadcastLogic.retryableIds(mergedRetry) ==
            listOf("b", "c", "e", "f")
    )
    check(
        BroadcastLogic.mergeRetryResult(
            broadcastResults,
            BroadcastLogic.resultFromCode("z", "sent")
        ).size == broadcastResults.size + 1
    )
    check(
        BroadcastLogic.runProgressText(1, 2, mergedRetry) ==
            "selesai 1 dari 2 • terkirim 2"
    )

    // Verifikasi bukti positif: tanpa bukti = gagal spesifik,
    // bukan terkirim. Jendela verifikasi ~8 dtk.
    check(
        BroadcastLogic.resultFromCode("a", "failed_not_verified")
            .status == BroadcastLogic.Status.FAILED
    )
    check(
        BroadcastLogic.resultFromCode("a", "failed_not_verified")
            .reason == "tidak terverifikasi terkirim"
    )
    check(BroadcastLogic.VERIFY_WINDOW_MS == 8_000L)
    check(
        BroadcastLogic.stageLabel(
            BroadcastLogic.Stage.VERIFYING, "Boo"
        ) == "Memverifikasi ke Boo…"
    )

    // --- Kesegaran kuota / reset mingguan (v2.5.0) ---
    val quotaNow = 1_800_000_000_000L
    val quotaReset = quotaNow + 3L * 24 * 60 * 60 * 1000
    check(QuotaLogic.sanitizeResetEpochMs(quotaReset) == quotaReset)
    check(QuotaLogic.sanitizeResetEpochMs(0L) == 0L)
    check(QuotaLogic.sanitizeResetEpochMs(-5L) == 0L)
    check(QuotaLogic.sanitizeResetEpochMs(123L) == 0L)
    // Baru sync, reset belum lewat: segar, tidak perlu sync.
    check(!QuotaLogic.isStale(quotaReset, quotaNow - 60_000L, quotaNow))
    check(!QuotaLogic.needsSync(quotaReset, quotaNow - 60_000L, quotaNow))
    // Data >15 menit: perlu sync berkala, belum basi.
    check(QuotaLogic.needsSync(quotaReset, quotaNow - QuotaLogic.REFRESH_INTERVAL_MS, quotaNow))
    check(!QuotaLogic.isStale(quotaReset, quotaNow - QuotaLogic.REFRESH_INTERVAL_MS, quotaNow))
    // Reset terlewati tanpa sync sesudahnya: basi + perlu sync,
    // walau sync terakhir baru 1 menit sebelum reset.
    check(QuotaLogic.isStale(quotaNow - 60_000L, quotaNow - 120_000L, quotaNow))
    check(QuotaLogic.needsSync(quotaNow - 60_000L, quotaNow - 120_000L, quotaNow))
    // Sync sesudah reset: segar lagi.
    check(!QuotaLogic.isStale(quotaNow - 60_000L, quotaNow - 30_000L, quotaNow))
    // Sync sangat lama / tidak diketahui: basi.
    check(QuotaLogic.isStale(0L, quotaNow - QuotaLogic.STALE_SYNC_AGE_MS - 1L, quotaNow))
    check(QuotaLogic.isStale(quotaReset, 0L, quotaNow))
    check(QuotaLogic.needsSync(quotaReset, 0L, quotaNow))
    // Tanpa epoch reset (data lama): basi hanya dari umur sync.
    check(!QuotaLogic.isStale(0L, quotaNow - 60_000L, quotaNow))

    // --- Diagnostik sync kuota gagal (tersanitasi) ---
    val quotaDiag = OpsDiagnosticsLogic.sanitize(
        checkedAtEpochMs = quotaNow,
        sessionHttpStatus = null,
        sessionTopKeys = emptyList(),
        candidateMarkers = emptyList(),
        legacyPanelPresent = false,
        quotaCheckedAtEpochMs = quotaNow,
        quotaActionHttpStatus = 200,
        quotaGetHttpStatus = 404,
        quotaPayloadMarkers = listOf(
            "subscription", "percentUsed", "rahasia", "seseorang@contoh.id"
        ),
        quotaTopKeys = listOf("result", "data", "seseorang@contoh.id"),
        quotaDomMarkers = listOf(
            "usage-panel", "quota-token", "nama orang bebas",
            "token-1234567890"
        )
    )
    check(quotaDiag.quotaActionHttpStatus == 200)
    check(quotaDiag.quotaGetHttpStatus == 404)
    check(
        quotaDiag.quotaPayloadMarkers ==
            listOf("subscription", "percentUsed")
    )
    check(quotaDiag.quotaTopKeys == listOf("result", "data"))
    check(
        quotaDiag.quotaDomMarkers ==
            listOf("usage-panel", "quota-token")
    )
    val quotaDiagText =
        OpsDiagnosticsLogic.formatForCopy(quotaDiag, "14 Des 2026 19:36")
    check(quotaDiagText.contains("HTTP Server Action kuota: 200"))
    check(quotaDiagText.contains("Field kuota ada di payload: subscription"))
    check(!quotaDiagText.contains("@contoh"))
    check(
        OpsDiagnosticsLogic.sanitize(
            checkedAtEpochMs = quotaNow,
            sessionHttpStatus = null,
            sessionTopKeys = emptyList(),
            candidateMarkers = emptyList(),
            legacyPanelPresent = false,
            quotaActionHttpStatus = 999
        ).quotaActionHttpStatus == null
    )

    // --- Sync manual tombol kartu akun ---
    check(QuotaLogic.MANUAL_WARM_TIMEOUT_MS == 45_000L)
    check(QuotaLogic.MANUAL_COLD_TIMEOUT_MS == 75_000L)
    check(
        QuotaLogic.manualSyncFailureReason("already_syncing")
            .contains("sedang berjalan")
    )
    check(
        QuotaLogic.manualSyncFailureReason("failed_timeout_load")
            .contains("memuat")
    )
    check(
        QuotaLogic.manualSyncFailureReason("failed_timeout_sync")
            .contains("menyync")
    )
    check(
        QuotaLogic.manualSyncFailureReason("failed_sync")
            .contains("tidak terbaca")
    )
    check(
        QuotaLogic.manualSyncFailureReason("failed_panel_settings")
            .contains("Pengaturan")
    )
    check(
        QuotaLogic.manualSyncFailureReason("failed_panel_usage")
            .contains("Penggunaan")
    )
    check(
        QuotaLogic.manualSyncFailureReason("failed_panel_text")
            .contains("teks kuota")
    )
    check(
        QuotaLogic.manualSyncFailureReason("failed_panel_draft")
            .contains("draft")
    )
    // Allowlist label panel Pengaturan -> Penggunaan (ID + EN);
    // label berbahaya tidak pernah lolos.
    check(QuotaLogic.isSettingsPanelLabel("Pengaturan"))
    check(QuotaLogic.isSettingsPanelLabel("Settings"))
    check(QuotaLogic.isSettingsPanelLabel("Pengaturan akun"))
    check(QuotaLogic.isSettingsPanelLabel("Pengaturan & privasi"))
    check(QuotaLogic.isSettingsPanelLabel("Settings & privacy"))
    check(QuotaLogic.isSettingsPanelLabel("Akun & pengaturan"))
    check(QuotaLogic.isSettingsPanelLabel("Account & settings"))
    check(!QuotaLogic.isProfilePanelLabel("Akun & pengaturan"))
    check(!QuotaLogic.isSettingsPanelLabel("Hapus akun & pengaturan"))
    check(!QuotaLogic.isSettingsPanelLabel("Penggunaan"))
    check(QuotaLogic.isUsagePanelLabel("Penggunaan"))
    check(QuotaLogic.isUsagePanelLabel("Usage"))
    check(QuotaLogic.isUsagePanelLabel("Langganan"))
    check(QuotaLogic.isUsagePanelLabel("Subscription"))
    check(!QuotaLogic.isUsagePanelLabel("Pengaturan"))
    check(QuotaLogic.isProfilePanelLabel("Profil"))
    check(QuotaLogic.isProfilePanelLabel("Account menu"))
    check(!QuotaLogic.isProfilePanelLabel("Pengaturan"))
    check(!QuotaLogic.isSettingsPanelLabel("Keluar dari Pengaturan"))
    check(!QuotaLogic.isUsagePanelLabel("Hapus langganan"))
    check(!QuotaLogic.isProfilePanelLabel("Logout"))
    check(QuotaLogic.isDangerousPanelLabel("Reset kata sandi"))
    check(!QuotaLogic.isUsagePanelLabel(""))
    check(!QuotaLogic.isSettingsPanelLabel(null))
    // Panel Pengaturan vc25 tanpa item Penggunaan: Umum/General
    // allowlist, Logout tetap berbahaya/tidak pernah diklik.
    check(QuotaLogic.isGeneralPanelLabel("Umum"))
    check(QuotaLogic.isGeneralPanelLabel("General"))
    check(!QuotaLogic.isGeneralPanelLabel("Logout"))
    check(!QuotaLogic.isProfilePanelLabel("Umum"))
    check(
        OpsDiagnosticsLogic.sanitizeQuotaPanelStage(
            "general_opened"
        ) == "general_opened"
    )
    // Simulasi vc26 dock -> settings -> parse: sesudah
    // Pengaturan terbuka hanya usage yang boleh diklik, dock/
    // profil tidak pernah lagi (bukti vc25 dock kedua menutup
    // panel dan menimpa keberhasilan).
    check(
        QuotaLogic.panelTriggerKinds(settingsOpened = false) ==
            listOf("usage", "settings", "profile")
    )
    check(
        QuotaLogic.panelTriggerKinds(settingsOpened = true) ==
            listOf("usage", "general")
    )
    check(
        "profile" !in QuotaLogic.panelTriggerKinds(
            settingsOpened = true
        )
    )
    // Rekonsiliasi sukses: callback selama attempt / waktu
    // sync maju dari baseline = sukses walau panel gagal.
    check(
        QuotaLogic.manualSyncSucceeded(
            baselineSyncedAtEpochMs = 1000L,
            latestCapturedAtEpochMs = 2000L,
            capturedDuringAttempt = false
        )
    )
    check(
        QuotaLogic.manualSyncSucceeded(
            baselineSyncedAtEpochMs = 1000L,
            latestCapturedAtEpochMs = 1000L,
            capturedDuringAttempt = true
        )
    )
    check(
        !QuotaLogic.manualSyncSucceeded(
            baselineSyncedAtEpochMs = 1000L,
            latestCapturedAtEpochMs = 1000L,
            capturedDuringAttempt = false
        )
    )
    check(
        !QuotaLogic.manualSyncSucceeded(
            baselineSyncedAtEpochMs = 0L,
            latestCapturedAtEpochMs = 0L,
            capturedDuringAttempt = false
        )
    )
    // Tahap panel diagnostik: allowlist saja.
    check(
        OpsDiagnosticsLogic.sanitizeQuotaPanelStage("usage_opened") ==
            "usage_opened"
    )
    check(
        OpsDiagnosticsLogic.sanitizeQuotaPanelStage("dock_opened") ==
            "dock_opened"
    )
    check(
        OpsDiagnosticsLogic.sanitizeQuotaPanelStage("tahap_asing") == ""
    )
    // Alur dua klik dock -> Pengaturan -> Penggunaan: urutan
    // tahap dipertahankan, asing dibuang, duplikat berurutan
    // diringkas.
    check(
        OpsDiagnosticsLogic.sanitizeQuotaPanelStages(
            listOf(
                "dock_opened", "dock_opened", "settings_opened",
                "tahap_asing", "usage_opened", "parsed"
            )
        ) == listOf(
            "dock_opened", "settings_opened", "usage_opened", "parsed"
        )
    )
    check(OpsDiagnosticsLogic.sanitizeQuotaPanelStage(null) == "")
    // vc28 penutupan panel terverifikasi: tahap panel_closed /
    // panel_close_failed lolos allowlist dan urutan lengkap
    // dock -> settings -> general -> parsed -> panel_closed utuh.
    check(
        OpsDiagnosticsLogic.sanitizeQuotaPanelStages(
            listOf(
                "dock_opened", "settings_opened", "general_opened",
                "parsed", "panel_closed"
            )
        ) == listOf(
            "dock_opened", "settings_opened", "general_opened",
            "parsed", "panel_closed"
        )
    )
    check(
        OpsDiagnosticsLogic.sanitizeQuotaPanelStage(
            "panel_close_failed"
        ) == "panel_close_failed"
    )
    // vc29 simulasi tutup dari subhalaman Umum: panah kembali
    // Umum -> daftar Pengaturan -> tertutup, tahap akhir
    // panel_closed sesudah general_opened/parsed.
    check(
        OpsDiagnosticsLogic.sanitizeQuotaPanelStages(
            listOf(
                "dock_opened", "settings_opened", "general_opened",
                "parsed", "panel_closed"
            )
        ).last() == "panel_closed"
    )
    val panelDiag = OpsDiagnosticsLogic.sanitize(
        checkedAtEpochMs = quotaNow,
        sessionHttpStatus = null,
        sessionTopKeys = emptyList(),
        candidateMarkers = emptyList(),
        legacyPanelPresent = false,
        quotaCheckedAtEpochMs = quotaNow,
        quotaActionHttpStatus = 409,
        quotaActionIdFound = false,
        quotaPanelStage = "usage_item_not_found",
        quotaPanelStages = listOf(
            "dock_opened", "settings_opened", "usage_item_not_found"
        ),
        quotaPanelMarkers = listOf(
            "hatch-dock-more", "settings-panel", "nama bebas",
            "seseorang@contoh.id", "dock-nav-menu", "account-menu",
            "Menu akun", "teks bebas tanpa kata kunci"
        ),
        quotaPanelTrpcProcedures = listOf(
            "subscription.getUsage", "links.getLinkShimInfo",
            "bukan prosedur!"
        )
    )
    check(panelDiag.quotaActionIdFound == false)
    check(panelDiag.quotaPanelStage == "usage_item_not_found")
    check(
        panelDiag.quotaPanelMarkers == listOf(
            "hatch-dock-more", "settings-panel", "dock-nav-menu",
            "account-menu", "Menu akun"
        )
    )
    check(
        panelDiag.quotaPanelTrpcProcedures ==
            listOf("subscription.getUsage", "links.getLinkShimInfo")
    )
    val panelDiagText =
        OpsDiagnosticsLogic.formatForCopy(panelDiag, "15 Des 2026 04:28")
    check(panelDiagText.contains("Action-id subscription ketemu: tidak"))
    check(
        panelDiagText.contains(
            "Tahap panel Penggunaan kuota: dock_opened -> " +
                "settings_opened -> usage_item_not_found"
        )
    )
    check(!panelDiagText.contains("@contoh"))
    // Izin mic: hanya muse.ai + runtime; kamera tidak pernah.
    check(MicPermissionLogic.isMuseOrigin("muse.ai"))
    check(MicPermissionLogic.isMuseOrigin("app.muse.ai"))
    check(!MicPermissionLogic.isMuseOrigin("muse.ai.evil.example"))
    check(!MicPermissionLogic.isMuseOrigin("example.com"))
    check(!MicPermissionLogic.isMuseOrigin(null))
    check(
        MicPermissionLogic.decide(
            "muse.ai",
            listOf(MicPermissionLogic.RESOURCE_AUDIO_CAPTURE),
            runtimeAudioGranted = false
        ) == MicPermissionLogic.Decision.REQUEST_RUNTIME
    )
    check(
        MicPermissionLogic.decide(
            "muse.ai",
            listOf(MicPermissionLogic.RESOURCE_AUDIO_CAPTURE),
            runtimeAudioGranted = true
        ) == MicPermissionLogic.Decision.GRANT
    )
    check(
        MicPermissionLogic.decide(
            "example.com",
            listOf(MicPermissionLogic.RESOURCE_AUDIO_CAPTURE),
            runtimeAudioGranted = true
        ) == MicPermissionLogic.Decision.DENY
    )
    check(
        MicPermissionLogic.decide(
            "muse.ai",
            listOf(MicPermissionLogic.RESOURCE_VIDEO_CAPTURE),
            runtimeAudioGranted = true
        ) == MicPermissionLogic.Decision.DENY
    )
    check(
        MicPermissionLogic.grantableResources(
            "muse.ai",
            listOf(
                MicPermissionLogic.RESOURCE_AUDIO_CAPTURE,
                MicPermissionLogic.RESOURCE_VIDEO_CAPTURE,
                MicPermissionLogic.RESOURCE_PROTECTED_MEDIA_ID
            ),
            runtimeAudioGranted = true
        ) == listOf(
            MicPermissionLogic.RESOURCE_AUDIO_CAPTURE,
            MicPermissionLogic.RESOURCE_PROTECTED_MEDIA_ID
        )
    )
    check(
        MicPermissionLogic.grantableResources(
            "muse.ai",
            listOf(MicPermissionLogic.RESOURCE_AUDIO_CAPTURE),
            runtimeAudioGranted = false
        ).isEmpty()
    )
    check(
        QuotaLogic.manualSyncFailureReason("kode_asing") ==
            "sync kuota gagal"
    )
    check(
        QuotaLogic.manualSyncFailureReason(null) ==
            "sync kuota gagal"
    )

    // --- Urutan manual + kategori (vc30) ---
    fun orderAccount(
        id: String,
        pinned: Boolean = false,
        sortOrder: Int = 0,
        category: String = ""
    ) = MuseAccount(
        id = id, label = id, pinned = pinned,
        sortOrder = sortOrder, category = category
    )
    // Pin kelompok teratas, sortOrder di dalam kelompok, stabil
    // untuk sortOrder sama (urutan masukan dipertahankan).
    val orderInput = listOf(
        orderAccount("a", sortOrder = 1, category = "Inti"),
        orderAccount("b", pinned = true, sortOrder = 5),
        orderAccount("c", sortOrder = 0, category = "cadangan"),
        orderAccount("d", pinned = true, sortOrder = 5, category = "Inti"),
        orderAccount("e", sortOrder = 1)
    )
    check(
        AccountOrderLogic.ordered(orderInput).map { it.id } ==
            listOf("b", "d", "c", "a", "e")
    )
    // Drag tukar tetangga dalam kelompok; tidak menyeberang pin.
    val swapped = AccountOrderLogic.swapWithNeighbor(orderInput, "c", 1)
    check(swapped.map { it.id } == listOf("b", "d", "a", "c", "e"))
    check(swapped.filter { !it.pinned }.map { it.sortOrder } == listOf(0, 1, 2))
    check(
        AccountOrderLogic.swapWithNeighbor(orderInput, "c", -1)
            .map { it.id } == listOf("b", "d", "c", "a", "e")
    )
    check(
        AccountOrderLogic.swapWithNeighbor(orderInput, "b", -1)
            .map { it.id } == listOf("b", "d", "c", "a", "e")
    )
    // Terapkan urutan drag (id) + akun tak disebut tetap di belakang.
    val applied = AccountOrderLogic.applyOrder(
        orderInput, listOf("e", "b", "a", "id-asing")
    )
    check(applied.map { it.id } == listOf("b", "d", "e", "a", "c"))
    check(AccountOrderLogic.nextSortOrder(orderInput, pinned = false) == 2)
    check(AccountOrderLogic.nextSortOrder(emptyList(), pinned = true) == 0)
    // Kategori: normalisasi, daftar unik case-insensitive, filter.
    check(AccountOrderLogic.normalizeCategory("  Inti   Tim ") == "Inti Tim")
    check(AccountOrderLogic.normalizeCategory(null) == "")
    check(
        AccountOrderLogic.categories(orderInput) ==
            listOf("cadangan", "Inti")
    )
    check(AccountOrderLogic.matchesCategory(orderInput[0], null))
    check(AccountOrderLogic.matchesCategory(orderInput[0], "inti"))
    check(!AccountOrderLogic.matchesCategory(orderInput[0], ""))
    check(AccountOrderLogic.matchesCategory(orderInput[1], ""))
    check(!AccountOrderLogic.matchesCategory(orderInput[1], "Inti"))

    // --- Backup sortOrder+category round-trip + file lama ---
    val orderBackupJson = BackupLogic.serialize(
        accounts = listOf(
            BackupLogic.BackupAccount(
                label = "Satu", pinned = true,
                sortOrder = 3, category = " Inti "
            ),
            BackupLogic.BackupAccount(label = "Dua", sortOrder = 0)
        ),
        exportedAtIso8601 = "2026-12-19T14:17:00.000Z"
    )
    val parsedOrderBackup = BackupLogic.parse(orderBackupJson)
    check(parsedOrderBackup != null && parsedOrderBackup.size == 2)
    check(parsedOrderBackup!![0].sortOrder == 3)
    check(parsedOrderBackup[0].category == "Inti")
    check(parsedOrderBackup[1].sortOrder == 0)
    check(parsedOrderBackup[1].category == "")
    val legacyBackup = BackupLogic.parse(
        "{\"app\":\"muse-multi-unified\",\"backupVersion\":1," +
            "\"accounts\":[{\"label\":\"Lama\",\"pinned\":true}]}"
    )
    check(legacyBackup != null && legacyBackup.size == 1)
    check(legacyBackup!![0].sortOrder == null)
    check(legacyBackup[0].category == "")
    check(
        BackupLogic.merge(emptyList(), legacyBackup).toAdd[0].label == "Lama"
    )

    println("PureLogicChecks: semua pemeriksaan lolos")
}
