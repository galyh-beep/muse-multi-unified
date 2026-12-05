package com.museai.container

import android.content.Context
import com.museai.container.ui.AccentPreset
import com.museai.container.ui.AccountStatus
import com.museai.container.ui.DailyActivityPoint
import com.museai.container.ui.MuseAccount
import com.museai.container.ui.MuseUsageQuota
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

class AccountRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadAccounts(): List<MuseAccount> {
        if (!prefs.contains(KEY_ACCOUNTS)) {
            val initial = listOf(
                MuseAccount(
                    id = "muse_profile_1",
                    label = "Muse 1",
                    status = AccountStatus.NEW,
                    accentId = AccentPreset.TEAL.id,
                    lastOpenedText = "Belum dibuka"
                )
            )
            saveAccounts(initial)
            return initial
        }

        val raw = prefs.getString(KEY_ACCOUNTS, null) ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList(array.length()) {
                for (i in 0 until array.length()) {
                    val obj = array.getJSONObject(i)
                    val statusName = obj.optString("status", AccountStatus.NEW.name)
                    val status = AccountStatus.entries.firstOrNull { it.name == statusName }
                        ?: AccountStatus.NEW
                    add(
                        MuseAccount(
                            id = obj.getString("id"),
                            label = obj.getString("label"),
                            status = status,
                            accentId = obj.optString("accentId", AccentPreset.TEAL.id),
                            lastOpenedText = obj.optString("lastOpenedText", "Belum dibuka"),
                            targetUrl = obj.optString("targetUrl", MuseAccount.MUSE_BASE_URL),
                            openCount = obj.optInt("openCount", 0),
                            totalSessionSeconds = obj.optLong("totalSessionSeconds", 0L),
                            lastOpenedEpochMs = obj.optLong("lastOpenedEpochMs", 0L),
                            detectedName = obj.optString("detectedName", "").takeIf { it.isNotBlank() },
                            vmState = obj.optString("vmState", "").takeIf { it.isNotBlank() },
                            vmName = obj.optString("vmName", "").takeIf { it.isNotBlank() },
                            sessionExpired = obj.optBoolean("sessionExpired", false),
                            unreadCount = obj.optInt("unreadCount", 0),
                            // Migrasi v2.3.2: angka approval lama tanpa
                            // timestamp probe tidak bisa dibedakan dari
                            // default 0, jadi diperlakukan belum terbaca.
                            pendingApprovalsCount = if (
                                obj.optLong("opsCheckedAtEpochMs", 0L) > 0L &&
                                obj.has("pendingApprovalsCount") &&
                                !obj.isNull("pendingApprovalsCount")
                            ) {
                                obj.optInt("pendingApprovalsCount").coerceAtLeast(0)
                            } else {
                                null
                            },
                            opsCheckedAtEpochMs = obj.optLong("opsCheckedAtEpochMs", 0L),
                            opsDiagnostics = obj.optJSONObject("opsDiagnostics")?.let { d ->
                                OpsDiagnosticsLogic.sanitize(
                                    checkedAtEpochMs = d.optLong("checkedAtEpochMs", 0L),
                                    sessionHttpStatus = if (
                                        d.has("sessionHttpStatus") &&
                                        !d.isNull("sessionHttpStatus")
                                    ) {
                                        d.optInt("sessionHttpStatus")
                                    } else {
                                        null
                                    },
                                    sessionTopKeys = d.optJSONArray("sessionTopKeys")
                                        ?.let { arr ->
                                            buildList(arr.length()) {
                                                for (j in 0 until arr.length()) {
                                                    add(arr.optString(j, ""))
                                                }
                                            }
                                        } ?: emptyList(),
                                    candidateMarkers = d.optJSONArray("candidateMarkers")
                                        ?.let { arr ->
                                            buildList(arr.length()) {
                                                for (j in 0 until arr.length()) {
                                                    add(arr.optString(j, ""))
                                                }
                                            }
                                        } ?: emptyList(),
                                    legacyPanelPresent =
                                        d.optBoolean("legacyPanelPresent", false)
                                ).takeIf { it.checkedAtEpochMs > 0L }
                            },
                            scheduledTasks = obj.optJSONArray("scheduledTasks")?.let { arr ->
                                buildList(arr.length()) {
                                    for (j in 0 until arr.length()) {
                                        val item = arr.optString(j, "").trim()
                                        if (item.isNotEmpty()) add(item)
                                    }
                                }
                            } ?: emptyList(),
                            // v2.0.0: field baru dengan default aman untuk
                            // data lama (email kosong = belum terbaca).
                            email = EmailLogic.validOrEmpty(obj.optString("email", "")),
                            emailSource = obj.optString("emailSource", "")
                                .takeIf {
                                    it == EmailLogic.SOURCE_AUTO ||
                                        it == EmailLogic.SOURCE_MANUAL
                                }
                                ?.takeIf { EmailLogic.validOrEmpty(obj.optString("email", "")).isNotEmpty() }
                                ?: "",
                            muted = obj.optBoolean("muted", false),
                            pinned = obj.optBoolean("pinned", false),
                            repliesToday = AccountStatsLogic.effectiveRepliesToday(
                                repliesToday = obj.optInt("repliesToday", 0),
                                repliesDateKey = obj.optString("repliesDate", ""),
                                todayKey = todayKey()
                            ),
                            repliesDate = obj.optString("repliesDate", "")
                                .takeIf { it == todayKey() } ?: todayKey(),
                            usageQuota = obj.optJSONObject("usageQuota")?.let { q ->
                                MuseUsageQuota(
                                    planName = q.optString("planName", ""),
                                    weeklyUsedPercent = if (q.has("weeklyUsedPercent") && !q.isNull("weeklyUsedPercent")) {
                                        q.optInt("weeklyUsedPercent")
                                    } else {
                                        null
                                    },
                                    weeklyResetText = q.optString("weeklyResetText", ""),
                                    additionalUsedPercent = if (q.has("additionalUsedPercent") && !q.isNull("additionalUsedPercent")) {
                                        q.optInt("additionalUsedPercent")
                                    } else {
                                        null
                                    },
                                    additionalLeftText = q.optString("additionalLeftText", ""),
                                    additionalPermanent = q.optBoolean("additionalPermanent", false),
                                    syncedAtEpochMs = q.optLong("syncedAtEpochMs", 0L),
                                    syncedAtText = q.optString("syncedAtText", "")
                                )
                            }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveAccounts(accounts: List<MuseAccount>) {
        val array = JSONArray()
        accounts.forEach { account ->
            array.put(
                JSONObject().apply {
                    put("id", account.id)
                    put("label", account.label)
                    put("status", account.status.name)
                    put("accentId", account.accentId)
                    put("lastOpenedText", account.lastOpenedText)
                    put("targetUrl", account.targetUrl)
                    put("openCount", account.openCount)
                    put("totalSessionSeconds", account.totalSessionSeconds)
                    put("lastOpenedEpochMs", account.lastOpenedEpochMs)
                    if (!account.detectedName.isNullOrBlank()) {
                        put("detectedName", account.detectedName)
                    }
                    if (!account.vmState.isNullOrBlank()) {
                        put("vmState", account.vmState)
                    }
                    if (!account.vmName.isNullOrBlank()) {
                        put("vmName", account.vmName)
                    }
                    put("sessionExpired", account.sessionExpired)
                    put("unreadCount", account.unreadCount)
                    account.pendingApprovalsCount?.let {
                        put("pendingApprovalsCount", it.coerceAtLeast(0))
                    }
                    if (account.opsCheckedAtEpochMs > 0L) {
                        put("opsCheckedAtEpochMs", account.opsCheckedAtEpochMs)
                    }
                    account.opsDiagnostics?.let { diag ->
                        // Sanitasi ulang sebelum simpan: hanya metadata
                        // struktural yang boleh persisten.
                        val clean = OpsDiagnosticsLogic.sanitize(
                            checkedAtEpochMs = diag.checkedAtEpochMs,
                            sessionHttpStatus = diag.sessionHttpStatus,
                            sessionTopKeys = diag.sessionTopKeys,
                            candidateMarkers = diag.candidateMarkers,
                            legacyPanelPresent = diag.legacyPanelPresent
                        )
                        if (clean.checkedAtEpochMs > 0L) {
                            put(
                                "opsDiagnostics",
                                JSONObject().apply {
                                    put("checkedAtEpochMs", clean.checkedAtEpochMs)
                                    clean.sessionHttpStatus?.let {
                                        put("sessionHttpStatus", it)
                                    }
                                    put(
                                        "sessionTopKeys",
                                        JSONArray(clean.sessionTopKeys)
                                    )
                                    put(
                                        "candidateMarkers",
                                        JSONArray(clean.candidateMarkers)
                                    )
                                    put(
                                        "legacyPanelPresent",
                                        clean.legacyPanelPresent
                                    )
                                }
                            )
                        }
                    }
                    if (account.scheduledTasks.isNotEmpty()) {
                        put("scheduledTasks", JSONArray(account.scheduledTasks))
                    }
                    // v2.0.0 — email tidak pernah di-log; hanya disimpan
                    // di SharedPreferences privat aplikasi.
                    put("email", EmailLogic.validOrEmpty(account.email))
                    put(
                        "emailSource",
                        if (EmailLogic.validOrEmpty(account.email).isEmpty()) {
                            ""
                        } else {
                            account.emailSource
                        }
                    )
                    put("muted", account.muted)
                    put("pinned", account.pinned)
                    put("repliesToday", account.repliesToday.coerceAtLeast(0))
                    put("repliesDate", account.repliesDate)
                    account.usageQuota?.let { quota ->
                        put(
                            "usageQuota",
                            JSONObject().apply {
                                put("planName", quota.planName)
                                if (quota.weeklyUsedPercent != null) {
                                    put("weeklyUsedPercent", quota.weeklyUsedPercent)
                                }
                                put("weeklyResetText", quota.weeklyResetText)
                                if (quota.additionalUsedPercent != null) {
                                    put("additionalUsedPercent", quota.additionalUsedPercent)
                                }
                                put("additionalLeftText", quota.additionalLeftText)
                                put("additionalPermanent", quota.additionalPermanent)
                                put("syncedAtEpochMs", quota.syncedAtEpochMs)
                                put("syncedAtText", quota.syncedAtText)
                            }
                        )
                    }
                }
            )
        }
        prefs.edit().putString(KEY_ACCOUNTS, array.toString()).apply()
    }

    fun recordDailyOpen() {
        val keyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val todayKey = keyFormat.format(Date())
        val map = loadDailyMap().toMutableMap()
        map[todayKey] = (map[todayKey] ?: 0) + 1

        // Retain last 14 days only
        val validKeys = recentDayKeys(14).toSet()
        val trimmed = JSONObject()
        map.filterKeys { it in validKeys }.forEach { (k, v) -> trimmed.put(k, v) }
        prefs.edit().putString(KEY_DAILY_OPENS, trimmed.toString()).apply()
    }

    fun loadRecentDailyActivity(days: Int = 7): List<DailyActivityPoint> {
        val map = loadDailyMap()
        val keyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val labelFormat = SimpleDateFormat("EE", Locale("id", "ID"))
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -(days - 1))

        return buildList(days) {
            repeat(days) {
                val date = cal.time
                val key = keyFormat.format(date)
                val label = labelFormat.format(date).replace(".", "").take(3)
                add(DailyActivityPoint(dayLabel = label, count = map[key] ?: 0))
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
    }

    private fun loadDailyMap(): Map<String, Int> {
        val raw = prefs.getString(KEY_DAILY_OPENS, null) ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, obj.optInt(key, 0))
                }
            }
        }.getOrDefault(emptyMap())
    }

    private fun recentDayKeys(days: Int): List<String> {
        val keyFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val cal = Calendar.getInstance()
        cal.add(Calendar.DAY_OF_YEAR, -(days - 1))
        return buildList(days) {
            repeat(days) {
                add(keyFormat.format(cal.time))
                cal.add(Calendar.DAY_OF_YEAR, 1)
            }
        }
    }

    fun nextSuggestedLabel(accounts: List<MuseAccount>): String {
        val existing = accounts.map { it.label.trim().lowercase(Locale.ROOT) }.toSet()
        var index = 1
        while (existing.contains("muse $index")) {
            index++
        }
        return "Muse $index"
    }

    fun newProfileId(): String =
        "muse_${UUID.randomUUID().toString().replace("-", "").take(12)}"

    fun formatOpenedTimestamp(): String {
        val formatter = SimpleDateFormat("dd MMM, HH:mm", Locale("id", "ID"))
        return "Dibuka ${formatter.format(Date())}"
    }

    /** Kunci tanggal hari ini (yyyy-MM-dd) untuk reset harian replies. */
    fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    fun formatSyncTimestamp(): String {
        val formatter = SimpleDateFormat("dd MMM, HH:mm", Locale("id", "ID"))
        return formatter.format(Date())
    }

    companion object {
        private const val PREFS_NAME = "muse_multi_accounts"
        private const val KEY_ACCOUNTS = "accounts_json"
        private const val KEY_DAILY_OPENS = "daily_opens_json"
    }
}
