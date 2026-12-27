package com.wavemusic.recommendations

import com.wavemusic.data.model.Track
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.min
import kotlin.math.tanh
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
    /** Свежие прослушивания с затуханием (период полураспада ~45 дней): недавнее весит больше давнего. */
    val recent: Double = 0.0,
    /** Средняя доля трека, которую дослушивали (0..1), −1 — неизвестно. */
    val completion: Double = -1.0,
    /** Сколько раз трек слушали ночью / утром / днём / вечером. */
    val buckets: List<Int> = emptyList(),
)

/** «Похожее на»: радио исполнителя или трека. */
data class Seed(val artists: Set<String> = emptySet(), val trackIds: Set<String> = emptySet())

/**
 * Рекомендации «Моей волны» и подборок. Учитывает лайки, дизлайки, повторы, пропуски, дослушивание,
 * плейлисты, давность, время суток и «соседей» — треки, которые вы обычно слушаете подряд.
 * Строит вкус по исполнителям, жанрам и альбомам, подмешивает новое и не ставит подряд больше
 * двух треков одного исполнителя. Не зависит от Android — можно тестировать отдельно.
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
        neighbors: Map<String, Map<String, Int>> = emptyMap(),
        hourBucket: Int = -1,
        seed: Seed? = null,
    ): List<Track> {
        val pool = candidates.filter { it.id !in exclude && stats[it.id]?.disliked != true }
        if (pool.isEmpty() || count <= 0) return emptyList()

        val artistAff = affinity(allTracks, stats) { it.artistName }
        val genreAff = affinity(allTracks, stats) { it.genre }
        val albumAff = affinity(allTracks, stats) { it.albumTitle }
        val hasProfile = artistAff.isNotEmpty() || genreAff.isNotEmpty()

        val co = normalized(pool.associate { t ->
            t.id to (neighbors[t.id]?.entries?.sumOf { (n, w) -> w * maxOf(signal(stats[n] ?: TrackStats()), 0.0) } ?: 0.0)
        })
        val seedGenres = seed?.trackIds?.mapNotNull { id -> allTracks.firstOrNull { it.id == id }?.genre?.let(::key) }?.toSet() ?: emptySet()
        val seedCo = if (seed == null || seed.trackIds.isEmpty()) emptyMap() else normalized(pool.associate { t ->
            t.id to (neighbors[t.id]?.entries?.sumOf { (n, w) -> if (n in seed.trackIds) w.toDouble() else 0.0 } ?: 0.0)
        })

        val ranked = pool
            .map { it to score(it, stats[it.id] ?: TrackStats(), artistAff, genreAff, albumAff, now, co[it.id] ?: 0.0, hourBucket, seed, seedGenres, seedCo[it.id] ?: 0.0) }
            .sortedByDescending { it.second }
            .map { it.first }

        // «знакомое» — исполнитель или жанр с положительной симпатией; остальное — «новое»
        val exploit = mutableListOf<Track>()
        val explore = mutableListOf<Track>()
        for (t in ranked) {
            val seedMatch = seed != null && key(t.artistName) in seed.artists
            val known = seedMatch ||
                (artistAff[key(t.artistName)] ?: 0.0) > 0.0 ||
                (genreAff[key(t.genre)] ?: 0.0) > 0.0 ||
                stats[t.id]?.liked == true
            if (!hasProfile || known) exploit += t else explore += t
        }

        val result = ArrayList<Track>(min(count, pool.size))
        val recentArtists = ArrayList<String?>()
        while (result.size < count && (exploit.isNotEmpty() || explore.isNotEmpty())) {
            val wantExplore = explore.isNotEmpty() && (exploit.isEmpty() || random.nextDouble() < exploreRatio)
            val first = if (wantExplore) explore else exploit
            val second = if (wantExplore) exploit else explore
            // сначала ищем трек, не нарушающий «не больше 2 подряд одного исполнителя», в обоих списках
            val t = pickFrom(first, recentArtists, strict = true)
                ?: pickFrom(second, recentArtists, strict = true)
                ?: pickFrom(if (first.isNotEmpty()) first else second, recentArtists, strict = false)
                ?: break
            result += t
            recentArtists += key(t.artistName)
        }
        return result
    }

    /** Реакция на один трек: лайк, повторы, дослушивание и плейлисты повышают; пропуски и дизлайк понижают. */
    fun signal(s: TrackStats): Double {
        var v = 0.0
        if (s.liked) v += 3.0
        if (s.disliked) v -= 2.0
        v += 0.8 * ln(1.0 + s.plays)
        v += 0.6 * tanh(s.recent)
        v += 0.5 * min(s.playlists, 3)
        if (s.plays > 0) v -= 1.5 * (s.skips.toDouble() / s.plays)
        if (s.completion >= 0) v += 0.5 * (s.completion - 0.5)
        return v
    }

    private fun normalized(m: Map<String, Double>): Map<String, Double> {
        val max = m.values.maxOrNull() ?: return emptyMap()
        if (max <= 0.0) return emptyMap()
        return m.mapValues { it.value / max }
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
        t: Track, st: TrackStats,
        artistAff: Map<String, Double>, genreAff: Map<String, Double>, albumAff: Map<String, Double>,
        now: Long, coScore: Double, hourBucket: Int,
        seed: Seed?, seedGenres: Set<String>, seedCo: Double,
    ): Double {
        var sc = 0.0
        // радио исполнителя — явная просьба: прошлые пропуски этого исполнителя не должны её перебивать
        val seedMatch = seed != null && key(t.artistName) in seed.artists
        val aff = artistAff[key(t.artistName)] ?: 0.0
        sc += 0.50 * (if (seedMatch) maxOf(aff, 0.0) else aff)
        sc += 0.25 * (genreAff[key(t.genre)] ?: 0.0)
        sc += 0.15 * (albumAff[key(t.albumTitle)] ?: 0.0)
        sc += 0.30 * coScore // обычно слушаете подряд с любимыми
        if (st.liked) sc += 0.35
        if (st.plays == 0) sc += 0.15 // ещё не слушали — небольшой бонус новизны
        if (st.completion >= 0) sc += 0.20 * (st.completion - 0.5)
        if (hourBucket in 0..3 && st.buckets.size == 4) {
            val total = st.buckets.sum()
            if (total >= 3) sc += 0.20 * (st.buckets[hourBucket].toDouble() / total - 0.25) // то, что слушаете в это время суток
        }
        if (st.lastPlayed > 0) {
            val hours = (now - st.lastPlayed) / 3_600_000.0
            if (hours < 2) sc -= 0.7 else if (hours < 24) sc -= 0.25 // не крутим только что игравшее
        }
        if (!seedMatch && st.plays >= 2 && st.skips.toDouble() / st.plays > 0.6) sc -= 0.5
        if (seed != null) {
            if (seedMatch) sc += 2.0
            if (key(t.genre) in seedGenres) sc += 0.3
            sc += 0.8 * seedCo
        }
        sc += random.nextDouble(-0.12, 0.12) // небольшая случайность для разнообразия
        return sc
    }

    /**
     * Берёт трек из верхней части списка (с уклоном к лучшим), избегая 3 подряд одного исполнителя.
     * При strict = true возвращает null, если подходящего трека нет.
     */
    private fun pickFrom(list: MutableList<Track>, recentArtists: List<String?>, strict: Boolean): Track? {
        if (list.isEmpty()) return null
        val window = min(list.size, 40)
        val last2 = recentArtists.takeLast(2)
        fun violates(t: Track): Boolean {
            val k = key(t.artistName)
            return k != null && last2.size == 2 && last2.all { it == k }
        }
        repeat(6) {
            val r = random.nextDouble()
            val idx = (window * r * r * r).toInt().coerceAtMost(window - 1) // уклон к лучшим
            if (!violates(list[idx])) return list.removeAt(idx)
        }
        for (i in 0 until window) if (!violates(list[i])) return list.removeAt(i)
        return if (strict) null else list.removeAt(0)
    }

    private fun key(s: String?): String? = s?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
}
