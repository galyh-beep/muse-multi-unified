package com.museai.container

import java.util.Locale

/**
 * Backup & restore akun (v2.2.0) — logika murni tanpa dependensi
 * Android/org.json supaya formatnya sama persis dengan Windows dan
 * bisa diperiksa di JVM biasa (PureLogicChecks).
 *
 * Format file JSON bersama lintas platform:
 * {"app":"muse-multi-unified","backupVersion":1,
 *  "exportedAt":"<ISO-8601>","platform":"android",
 *  "accounts":[{"label":"...","email":"...",
 *   "emailSource":"auto|manual|","muted":false,"pinned":false,
 *   "accentId":"mint","sortOrder":0,"category":""}]}
 *
 * sortOrder/category (vc30) opsional: file lama tanpa field ini
 * tetap bisa di-restore (sortOrder mengikuti urutan file,
 * category kosong).
 *
 * Cookie/sesi/token TIDAK pernah ikut diekspor.
 */
object BackupLogic {
    const val APP_ID = "muse-multi-unified"
    const val BACKUP_VERSION = 1
    const val PLATFORM_ANDROID = "android"
    const val DEFAULT_ACCENT_ID = "mint"

    /** accentId yang dikenal Android; selain ini jatuh ke default. */
    val KNOWN_ACCENT_IDS = setOf("mint", "amber", "coral", "lavender", "emerald", "cyan")

    data class BackupAccount(
        val label: String,
        val email: String = "",
        val emailSource: String = "",
        val muted: Boolean = false,
        val pinned: Boolean = false,
        val accentId: String = DEFAULT_ACCENT_ID,
        /** Urutan manual dalam kelompok pin/non-pin; null = file lama. */
        val sortOrder: Int? = null,
        /** Kategori bebas; kosong = Tanpa kategori. */
        val category: String = ""
    )

    data class MergeResult(
        /** Akun backup yang layak ditambahkan sebagai profil baru. */
        val toAdd: List<BackupAccount>,
        /** Jumlah entri dilewati (duplikat label+email / label kosong). */
        val skipped: Int
    )

    /**
     * Normalisasi satu entri backup: label di-trim, email hanya
     * disimpan bila valid (emailSource dari file; kosong -> "manual"
     * agar tidak tertimpa deteksi otomatis), accentId tak dikenal
     * -> default. Mengembalikan null bila label kosong.
     */
    fun normalize(raw: BackupAccount): BackupAccount? {
        val label = raw.label.trim()
        if (label.isEmpty()) return null
        val email = EmailLogic.validOrEmpty(raw.email)
        val source = when {
            email.isEmpty() -> ""
            raw.emailSource == EmailLogic.SOURCE_AUTO ||
                raw.emailSource == EmailLogic.SOURCE_MANUAL -> raw.emailSource
            else -> EmailLogic.SOURCE_MANUAL
        }
        return BackupAccount(
            label = label,
            email = email,
            emailSource = source,
            muted = raw.muted,
            pinned = raw.pinned,
            accentId = raw.accentId.takeIf { it in KNOWN_ACCENT_IDS } ?: DEFAULT_ACCENT_ID,
            sortOrder = raw.sortOrder?.coerceAtLeast(0),
            category = AccountOrderLogic.normalizeCategory(raw.category)
        )
    }

    private fun identityKey(label: String, email: String): String =
        label.trim().lowercase(Locale.ROOT) + "\u0000" + EmailLogic.validOrEmpty(email)

    /**
     * Semantik restore = gabung (merge), bukan menimpa: entri yang
     * label+email-nya sama persis (case-insensitive) dengan akun yang
     * sudah ada — atau dengan entri sebelumnya di file yang sama —
     * dilewati; sisanya ditambahkan sebagai profil baru.
     */
    fun merge(
        existing: List<BackupAccount>,
        imported: List<BackupAccount>
    ): MergeResult {
        val seen = existing.mapTo(mutableSetOf()) { identityKey(it.label, it.email) }
        val toAdd = mutableListOf<BackupAccount>()
        var skipped = 0
        for (raw in imported) {
            val account = normalize(raw)
            if (account == null || !seen.add(identityKey(account.label, account.email))) {
                skipped++
            } else {
                toAdd += account
            }
        }
        return MergeResult(toAdd = toAdd, skipped = skipped)
    }

    /** Serialisasi backup ke JSON format bersama lintas platform. */
    fun serialize(
        accounts: List<BackupAccount>,
        exportedAtIso8601: String,
        platform: String = PLATFORM_ANDROID
    ): String {
        val sb = StringBuilder()
        sb.append("{\"app\":").append(jsonString(APP_ID))
        sb.append(",\"backupVersion\":").append(BACKUP_VERSION)
        sb.append(",\"exportedAt\":").append(jsonString(exportedAtIso8601))
        sb.append(",\"platform\":").append(jsonString(platform))
        sb.append(",\"accounts\":[")
        accounts.forEachIndexed { index, account ->
            if (index > 0) sb.append(',')
            val normalized = normalize(account) ?: account
            sb.append("{\"label\":").append(jsonString(normalized.label))
            sb.append(",\"email\":").append(jsonString(EmailLogic.validOrEmpty(normalized.email)))
            sb.append(",\"emailSource\":").append(jsonString(normalized.emailSource))
            sb.append(",\"muted\":").append(normalized.muted)
            sb.append(",\"pinned\":").append(normalized.pinned)
            sb.append(",\"accentId\":").append(jsonString(normalized.accentId))
            sb.append(",\"sortOrder\":").append(normalized.sortOrder ?: index)
            sb.append(",\"category\":").append(jsonString(normalized.category))
            sb.append('}')
        }
        sb.append("]}")
        return sb.toString()
    }

    /**
     * Parse + validasi file backup. Mengembalikan daftar akun mentah
     * (belum dinormalisasi), atau null bila file tidak valid:
     * JSON rusak, app != muse-multi-unified, backupVersion != 1,
     * atau accounts bukan array. Entri bukan objek dilewati di sini;
     * label kosong/duplikat ditangani [merge].
     */
    fun parse(json: String): List<BackupAccount>? {
        val root = runCatching { JsonParser(json).parse() }.getOrNull() as? Map<*, *>
            ?: return null
        if (root["app"] != APP_ID) return null
        val version = root["backupVersion"] as? Number ?: return null
        if (version.toDouble() != BACKUP_VERSION.toDouble()) return null
        val accounts = root["accounts"] as? List<*> ?: return null
        return accounts.mapNotNull { entry ->
            val obj = entry as? Map<*, *> ?: return@mapNotNull null
            BackupAccount(
                label = obj["label"] as? String ?: "",
                email = obj["email"] as? String ?: "",
                emailSource = obj["emailSource"] as? String ?: "",
                muted = obj["muted"] as? Boolean ?: false,
                pinned = obj["pinned"] as? Boolean ?: false,
                accentId = obj["accentId"] as? String ?: DEFAULT_ACCENT_ID,
                sortOrder = (obj["sortOrder"] as? Number)?.toInt()?.coerceAtLeast(0),
                category = AccountOrderLogic.normalizeCategory(
                    obj["category"] as? String ?: ""
                )
            )
        }
    }

    private fun jsonString(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            when (ch) {
                '"' -> sb.append("\\\"")
                '\\' -> sb.append("\\\\")
                '\b' -> sb.append("\\b")
                '\u000C' -> sb.append("\\f")
                '\n' -> sb.append("\\n")
                '\r' -> sb.append("\\r")
                '\t' -> sb.append("\\t")
                else -> if (ch < ' ') {
                    sb.append(String.format(Locale.US, "\\u%04x", ch.code))
                } else {
                    sb.append(ch)
                }
            }
        }
        sb.append('"')
        return sb.toString()
    }

    /**
     * Parser JSON minimal (objek/array/string/angka/boolean/null)
     * untuk file backup; melempar IllegalArgumentException bila
     * struktur tidak valid. Kedalaman dibatasi agar file jahat
     * tidak membuat stack overflow.
     */
    private class JsonParser(private val text: String) {
        private var pos = 0

        fun parse(): Any? {
            val value = readValue(depth = 0)
            skipWhitespace()
            require(pos == text.length) { "trailing content" }
            return value
        }

        private fun readValue(depth: Int): Any? {
            require(depth <= MAX_DEPTH) { "too deep" }
            skipWhitespace()
            require(pos < text.length) { "unexpected end" }
            return when (text[pos]) {
                '{' -> readObject(depth)
                '[' -> readArray(depth)
                '"' -> readString()
                't' -> readLiteral("true", true)
                'f' -> readLiteral("false", false)
                'n' -> readLiteral("null", null)
                else -> readNumber()
            }
        }

        private fun readObject(depth: Int): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (consume('}')) return map
            while (true) {
                skipWhitespace()
                require(pos < text.length && text[pos] == '"') { "object key" }
                val key = readString()
                skipWhitespace()
                require(consume(':')) { "object colon" }
                map[key] = readValue(depth + 1)
                skipWhitespace()
                if (consume('}')) return map
                require(consume(',')) { "object comma" }
            }
        }

        private fun readArray(depth: Int): List<Any?> {
            pos++ // '['
            val list = mutableListOf<Any?>()
            skipWhitespace()
            if (consume(']')) return list
            while (true) {
                list += readValue(depth + 1)
                skipWhitespace()
                if (consume(']')) return list
                require(consume(',')) { "array comma" }
            }
        }

        private fun readString(): String {
            pos++ // opening quote
            val sb = StringBuilder()
            while (pos < text.length) {
                val ch = text[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        require(pos < text.length) { "escape" }
                        when (val esc = text[pos++]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                require(pos + 4 <= text.length) { "unicode escape" }
                                val hex = text.substring(pos, pos + 4)
                                pos += 4
                                sb.append(hex.toInt(16).toChar())
                            }
                            else -> throw IllegalArgumentException("bad escape: $esc")
                        }
                    }
                    else -> {
                        require(ch >= ' ') { "control char in string" }
                        sb.append(ch)
                    }
                }
            }
            throw IllegalArgumentException("unterminated string")
        }

        private fun readLiteral(literal: String, value: Any?): Any? {
            require(text.startsWith(literal, pos)) { "literal" }
            pos += literal.length
            return value
        }

        private fun readNumber(): Double {
            val start = pos
            if (pos < text.length && text[pos] == '-') pos++
            while (pos < text.length && text[pos].isDigit()) pos++
            if (pos < text.length && text[pos] == '.') {
                pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            if (pos < text.length && (text[pos] == 'e' || text[pos] == 'E')) {
                pos++
                if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
                while (pos < text.length && text[pos].isDigit()) pos++
            }
            require(pos > start) { "number" }
            return text.substring(start, pos).toDouble()
        }

        private fun consume(ch: Char): Boolean {
            if (pos < text.length && text[pos] == ch) {
                pos++
                return true
            }
            return false
        }

        private fun skipWhitespace() {
            while (pos < text.length && text[pos] in " \t\n\r") pos++
        }

        companion object {
            private const val MAX_DEPTH = 32
        }
    }
}
