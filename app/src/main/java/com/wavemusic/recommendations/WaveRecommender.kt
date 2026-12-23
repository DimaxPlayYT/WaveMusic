package com.wavemusic.recommendations

import com.wavemusic.data.model.Track
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.random.Random

/** Всё, что известно о реакции пользователя на трек. */
data class TrackStats(
    val plays: Int = 0,
    val skips: Int = 0,
    val listenedMs: Long = 0,
    val lastPlayed: Long = 0,
    val playlists: Int = 0,
    val liked: Boolean = false,
    val disliked: Boolean = false,
)

/**
 * Рекомендации «Моей волны». Учитывает лайки, дизлайки, число прослушиваний, пропуски,
 * добавление в плейлисты и давность прослушивания. Строит вкус по исполнителям, жанрам и альбомам,
 * подмешивает новое (exploreRatio) и не ставит подряд больше двух треков одного исполнителя.
 * Не зависит от Android — можно тестировать отдельно.
 */
class WaveRecommender(private val random: Random = Random.Default) {

    fun recommend(
        candidates: List<Track>,
        allTracks: List<Track>,
        stats: Map<String, TrackStats>,
        count: Int,
        exclude: Set<String> = emptySet(),
        exploreRatio: Double = 0.25,
        now: Long = System.currentTimeMillis(),
    ): List<Track> {
        val pool = candidates.filter { it.id !in exclude && stats[it.id]?.disliked != true }
        if (pool.isEmpty() || count <= 0) return emptyList()

        val artistAff = affinity(allTracks, stats) { it.artistName }
        val genreAff = affinity(allTracks, stats) { it.genre }
        val albumAff = affinity(allTracks, stats) { it.albumTitle }
        val hasProfile = artistAff.isNotEmpty() || genreAff.isNotEmpty()

        val ranked = pool
            .map { it to score(it, stats[it.id] ?: TrackStats(), artistAff, genreAff, albumAff, now) }
            .sortedByDescending { it.second }
            .map { it.first }

        // «знакомое» — исполнитель или жанр с положительной симпатией; остальное — «новое»
        val exploit = mutableListOf<Track>()
        val explore = mutableListOf<Track>()
        for (t in ranked) {
            val known = (artistAff[key(t.artistName)] ?: 0.0) > 0.0 ||
                (genreAff[key(t.genre)] ?: 0.0) > 0.0 ||
                stats[t.id]?.liked == true
            if (!hasProfile || known) exploit += t else explore += t
        }

        val result = ArrayList<Track>(min(count, pool.size))
        val recentArtists = ArrayList<String?>()
        while (result.size < count && (exploit.isNotEmpty() || explore.isNotEmpty())) {
            val wantExplore = explore.isNotEmpty() && (exploit.isEmpty() || random.nextDouble() < exploreRatio)
            val src = if (wantExplore) explore else exploit
            val t = pickFrom(src, recentArtists) ?: break
            result += t
            recentArtists += key(t.artistName)
        }
        return result
    }

    /** Реакция на один трек: лайк, повторы и плейлисты повышают, пропуски и дизлайк понижают. */
    private fun signal(s: TrackStats): Double {
        var v = 0.0
        if (s.liked) v += 3.0
        if (s.disliked) v -= 2.0
        v += 0.8 * ln(1.0 + s.plays)
        v += 0.5 * min(s.playlists, 3)
        if (s.plays > 0) v -= 1.5 * (s.skips.toDouble() / s.plays)
        return v
    }

    private fun affinity(all: List<Track>, stats: Map<String, TrackStats>, attr: (Track) -> String?): Map<String, Double> {
        val sums = HashMap<String, Double>()
        for (t in all) {
            val st = stats[t.id] ?: continue
            val k = key(attr(t)) ?: continue
            val v = signal(st)
            if (v != 0.0) sums.merge(k, v) { a, b -> a + b }
        }
        val max = sums.values.maxOfOrNull { abs(it) } ?: return emptyMap()
        if (max == 0.0) return emptyMap()
        return sums.mapValues { it.value / max }
    }

    private fun score(
        t: Track,
        st: TrackStats,
        artistAff: Map<String, Double>,
        genreAff: Map<String, Double>,
        albumAff: Map<String, Double>,
        now: Long,
    ): Double {
        var sc = 0.0
        sc += 0.50 * (artistAff[key(t.artistName)] ?: 0.0)
        sc += 0.25 * (genreAff[key(t.genre)] ?: 0.0)
        sc += 0.15 * (albumAff[key(t.albumTitle)] ?: 0.0)
        if (st.liked) sc += 0.35
        if (st.plays == 0) sc += 0.15 // ещё не слушали — небольшой бонус новизны
        if (st.lastPlayed > 0) {
            val hours = (now - st.lastPlayed) / 3_600_000.0
            if (hours < 2) sc -= 0.7 else if (hours < 24) sc -= 0.25 // не крутим только что игравшее
        }
        if (st.plays >= 2 && st.skips.toDouble() / st.plays > 0.6) sc -= 0.5
        sc += random.nextDouble(-0.12, 0.12) // небольшая случайность для разнообразия
        return sc
    }

    /** Берёт трек из верхней части списка (с уклоном к лучшим), избегая 3 подряд одного исполнителя. */
    private fun pickFrom(list: MutableList<Track>, recentArtists: List<String?>): Track? {
        if (list.isEmpty()) return null
        val window = min(list.size, 40)
        val last2 = recentArtists.takeLast(2)
        repeat(6) {
            val r = random.nextDouble()
            val idx = (window * r * r).toInt().coerceAtMost(window - 1)
            val k = key(list[idx].artistName)
            val tooMany = k != null && last2.size == 2 && last2.all { it == k }
            if (!tooMany) return list.removeAt(idx)
        }
        return list.removeAt(0)
    }

    private fun key(s: String?): String? = s?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
}
