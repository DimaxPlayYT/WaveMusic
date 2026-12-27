package com.wavemusic.catalog

import com.wavemusic.data.model.Track

object TrackSearch {
    private val sep = Regex("[^\\p{L}\\p{N}]+")
    private fun clean(s: String) = s.lowercase().replace('ё', 'е').replace(sep, " ").trim()

    // Одно удаление, вставка, замена или перестановка соседних букв.
    private fun close(a: String, b: String): Boolean {
        if (a.length < 4 || kotlin.math.abs(a.length - b.length) > 1) return false
        val short = if (a.length <= b.length) a else b
        val long = if (a.length <= b.length) b else a
        val i = short.indices.firstOrNull { short[it] != long[it] } ?: return true
        if (short.length < long.length) return short.regionMatches(i, long, i + 1, short.length - i)
        if (a.regionMatches(i + 1, b, i + 1, a.length - i - 1)) return true
        return i + 1 < a.length && a[i] == b[i + 1] && a[i + 1] == b[i] &&
            a.regionMatches(i + 2, b, i + 2, a.length - i - 2)
    }

    fun find(all: List<Track>, raw: String): List<Track> {
        val q = clean(raw)
        if (q.isEmpty()) return emptyList()
        val terms = q.split(' ')
        return all.mapNotNull { t ->
            val haystack = clean(t.searchKey)
            val words = haystack.split(' ')
            val rank = when {
                clean(t.title) == q -> 0
                haystack.startsWith(q) -> 1
                haystack.contains(q) -> 2
                terms.all { haystack.contains(it) } -> 3
                terms.all { term -> haystack.contains(term) || words.any { close(term, it) } } -> 4
                else -> return@mapNotNull null
            }
            rank to t
        }.sortedWith(compareBy({ it.first }, { it.second.title })).take(100).map { it.second }
    }
}
