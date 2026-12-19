package com.museai.container

import com.museai.container.ui.MuseAccount
import java.util.Locale

/**
 * Urutan manual + kategori akun (v2.5.0 vc30) — logika murni.
 *
 * Keputusan urutan: akun ter-pin selalu kelompok teratas; urutan
 * manual (sortOrder) berlaku di dalam kelompok pin dan non-pin
 * masing-masing, drag tidak menyeberang kelompok. Sort stabil:
 * sortOrder sama mempertahankan urutan masukan (data lama tanpa
 * field sortOrder dimuat dengan indeks lamanya, jadi urutan lama
 * tidak berubah).
 */
object AccountOrderLogic {
    const val MAX_CATEGORY_LENGTH = 40
    const val NO_CATEGORY_LABEL = "Tanpa kategori"

    /** Trim, rapatkan spasi, batasi panjang. Kosong = tanpa kategori. */
    fun normalizeCategory(raw: String?): String =
        (raw ?: "")
            .trim()
            .replace(Regex("\\s+"), " ")
            .take(MAX_CATEGORY_LENGTH)
            .trim()

    /** Kunci perbandingan kategori (case-insensitive). */
    fun categoryKey(raw: String?): String =
        normalizeCategory(raw).lowercase(Locale.ROOT)

    /**
     * Daftar kategori yang sudah dipakai: unik case-insensitive
     * (ejaan pertama dipertahankan), terurut alfabet.
     */
    fun categories(accounts: List<MuseAccount>): List<String> {
        val byKey = LinkedHashMap<String, String>()
        for (account in accounts) {
            val category = normalizeCategory(account.category)
            if (category.isNotEmpty()) {
                byKey.putIfAbsent(categoryKey(category), category)
            }
        }
        return byKey.values.sortedBy { it.lowercase(Locale.ROOT) }
    }

    /**
     * Cocok filter kategori: null = Semua, "" = Tanpa kategori,
     * selain itu nama kategori (case-insensitive).
     */
    fun matchesCategory(account: MuseAccount, filter: String?): Boolean =
        when {
            filter == null -> true
            filter.isEmpty() -> normalizeCategory(account.category).isEmpty()
            else -> categoryKey(account.category) == categoryKey(filter)
        }

    /** Urutan tampil: pin di atas, lalu sortOrder, stabil. */
    fun ordered(accounts: List<MuseAccount>): List<MuseAccount> =
        accounts.sortedWith(
            compareByDescending<MuseAccount> { it.pinned }
                .thenBy { it.sortOrder }
        )

    /**
     * Beri sortOrder berurutan 0..n di dalam tiap kelompok pin
     * mengikuti urutan daftar masukan (yang sudah urutan tampil).
     */
    fun renumber(displayOrdered: List<MuseAccount>): List<MuseAccount> {
        var pinnedNext = 0
        var regularNext = 0
        return displayOrdered.map { account ->
            if (account.pinned) {
                account.copy(sortOrder = pinnedNext++)
            } else {
                account.copy(sortOrder = regularNext++)
            }
        }
    }

    /**
     * Tukar akun dengan tetangga sekelompok (direction -1 naik,
     * +1 turun). Tidak menyeberang kelompok pin; di ujung kelompok
     * daftar dikembalikan apa adanya. Hasil sudah direnumber.
     */
    fun swapWithNeighbor(
        accounts: List<MuseAccount>,
        accountId: String,
        direction: Int
    ): List<MuseAccount> {
        if (direction == 0) return renumber(ordered(accounts))
        val list = ordered(accounts).toMutableList()
        val index = list.indexOfFirst { it.id == accountId }
        if (index < 0) return renumber(list)
        val target = index + if (direction > 0) 1 else -1
        if (target !in list.indices) return renumber(list)
        if (list[target].pinned != list[index].pinned) return renumber(list)
        val tmp = list[index]
        list[index] = list[target]
        list[target] = tmp
        return renumber(list)
    }

    /** sortOrder berikutnya untuk akun baru di kelompoknya. */
    fun nextSortOrder(accounts: List<MuseAccount>, pinned: Boolean): Int =
        (accounts.filter { it.pinned == pinned }.maxOfOrNull { it.sortOrder } ?: -1) + 1

    /**
     * Terapkan urutan hasil mode Atur urutan (daftar id urutan
     * tampil). Id tak dikenal diabaikan; akun yang tidak disebut
     * tetap di belakang kelompoknya dengan urutan lama.
     */
    fun applyOrder(
        accounts: List<MuseAccount>,
        orderedIds: List<String>
    ): List<MuseAccount> {
        val byId = accounts.associateBy { it.id }
        val seen = mutableSetOf<String>()
        val head = orderedIds.mapNotNull { id ->
            if (seen.add(id)) byId[id] else null
        }
        val tail = ordered(accounts).filter { it.id !in seen }
        val combined = head + tail
        // Kelompok pin tetap di atas; di dalam kelompok urutan
        // masukan (hasil drag) yang berlaku, bukan sortOrder lama.
        return renumber(combined.filter { it.pinned } + combined.filter { !it.pinned })
    }
}
