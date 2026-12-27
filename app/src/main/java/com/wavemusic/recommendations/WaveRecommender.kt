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
    val early: Double = 0.0, // быстрые пропуски, половинный вес через неделю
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
        tail: List<Track> = emptyList(),
    ): List<Track> {
        if (count <= 0 || candidates.isEmpty()) return emptyList()
        val hidden = allTracks.asSequence().filter { it.id in exclude || stats[it.id]?.disliked == true }
            .map(::recordingKey).toHashSet()
        val pool = candidates.filter {
            it.id !in exclude && stats[it.id]?.disliked != true && recordingKey(it) !in hidden
        }
        if (pool.isEmpty()) return emptyList()

        val artistAff = affinity(allTracks, stats) { it.artistName }
        val genreAff = affinity(allTracks, stats) { it.genre }
        val albumAff = affinity(allTracks, stats, ::albumKey)
        val seeds = seed?.copy(artists = seed.artists.mapNotNull(::key).toSet())
        val seedGenres = allTracks.asSequence().filter {
            seeds != null && (it.id in seeds.trackIds || key(it.artistName) in seeds.artists)
        }.mapNotNull { key(it.genre) }.toSet()
        val last = tail.lastOrNull()?.id
        val co = normalized(pool.associate { t ->
            t.id to (neighbors[t.id]?.entries?.sumOf { (n, w) ->
                val st = stats[n]
                if (st == null || st.disliked) 0.0
                else ln(1.0 + w) * (signal(st).coerceAtLeast(0.0) + if (n == last) 1.0 else 0.0)
            } ?: 0.0)
        })
        val seedCo = if (seeds == null || seeds.trackIds.isEmpty()) emptyMap() else normalized(pool.associate { t ->
            t.id to (neighbors[t.id]?.entries?.sumOf { (n, w) -> if (n in seeds.trackIds) w.toDouble() else 0.0 } ?: 0.0)
        })

        data class Candidate(val track: Track, val artist: String?, val album: String?,
            val fresh: Boolean, val rank: Double, val early: Double)
        val ranked = LinkedHashMap<String, Candidate>()
        for (track in pool) {
            val st = stats[track.id] ?: TrackStats()
            val rank = score(track, st, artistAff, genreAff, albumAff, now, co[track.id] ?: 0.0,
                hourBucket, seeds, seedGenres, seedCo[track.id] ?: 0.0)
            val id = recordingKey(track)
            val existing = ranked[id]
            if (existing == null || rank > existing.rank ||
                (rank == existing.rank && track.availableOffline && !existing.track.availableOffline)) {
                ranked[id] = Candidate(track, key(track.artistName), albumKey(track),
                    st.plays == 0 && !st.liked && st.playlists == 0, rank, st.early)
            }
        }

        val lastTrack = HashMap<String, Int>()
        val lastArtist = HashMap<String, Int>()
        val lastAlbum = HashMap<String, Int>()
        fun remember(t: Track, index: Int) {
            lastTrack[recordingKey(t)] = index
            key(t.artistName)?.let { lastArtist[it] = index }
            albumKey(t)?.let { lastAlbum[it] = index }
        }
        val history = tail.takeLast(30)
        history.forEachIndexed { i, t -> remember(t, i - history.size) }
        val result = ArrayList<Track>(min(count, ranked.size))
        var discoveries = 0
        while (result.size < count && ranked.isNotEmpty()) {
            val i = result.size
            val wantNew = discoveries < ((i + 1) * exploreRatio.coerceIn(0.0, 1.0) + 0.5).toInt()
            val best = ranked.entries.maxByOrNull { (id, c) ->
                val gap = i - (lastTrack[id] ?: -100)
                val repeatCost = when {
                    gap == 1 -> 60.0
                    id in lastTrack -> 16.0 + (31 - gap).coerceAtLeast(0) * 0.25
                    else -> 0.0
                }
                val artistGap = i - (lastArtist[c.artist] ?: -100)
                val artistCost = when {
                    seeds != null && c.artist in seeds.artists -> if (artistGap == 1) 0.85 else 0.0
                    artistGap == 1 -> 8.0
                    artistGap == 2 -> 1.15
                    artistGap == 3 -> 0.42
                    else -> 0.0
                }
                val albumCost = if (i - (lastAlbum[c.album] ?: -100) <= 3) 0.30 else 0.0
                val discovery = if (c.fresh == wantNew && seeds == null) 1.45 else 0.0
                val skipCost = if (seeds != null && c.artist in seeds.artists) 0.0 else 1.6 * c.early.coerceIn(0.0, 2.0)
                c.rank + discovery + random.nextDouble() * 0.42 - repeatCost - artistCost - albumCost - skipCost
            } ?: break
            val chosen = best.value
            ranked.remove(best.key)
            if (chosen.fresh) discoveries++
            result.add(chosen.track)
            remember(chosen.track, i)
        }
        return result
    }

    fun recordingKey(t: Track): String {
        val artist = key(t.artistName) ?: return "id:" + t.id
        val title = key(t.title) ?: return "id:" + t.id
        return artist + "\u0000" + title
    }

    private fun albumKey(t: Track): String? = key(t.albumTitle)?.let { (key(t.artistName) ?: "") + "\u0000" + it }

    /** Не награждаем пропущенные треки за сам факт запуска. */
    fun signal(s: TrackStats): Double {
        if (s.disliked) return -2.5
        val finish = if (s.completion < 0) 0.5 else s.completion
        val effective = (s.plays - s.skips).coerceAtLeast(0) * finish
        val skipShare = s.skips.toDouble() / s.plays.coerceAtLeast(1)
        return (if (s.liked) 3.0 else 0.0) + 0.85 * ln(1 + effective) +
            0.75 * tanh(s.recent) + 0.5 * min(s.playlists, 3) +
            0.7 * (finish - 0.5) - 1.8 * skipShare * (1 - finish) - 0.9 * tanh(s.early)
    }

    private fun normalized(m: Map<String, Double>): Map<String, Double> {
        val max = m.values.maxOrNull() ?: return emptyMap()
        if (max <= 0.0) return emptyMap()
        return m.mapValues { it.value / max }
    }

    private fun affinity(all: List<Track>, stats: Map<String, TrackStats>, attr: (Track) -> String?): Map<String, Double> {
        val sums = HashMap<String, Double>()
        val counts = HashMap<String, Int>()
        for (t in all) {
            val st = stats[t.id] ?: continue
            val k = key(attr(t)) ?: continue
            val v = signal(st)
            if (v != 0.0) {
                sums.merge(k, v) { a, b -> a + b }
                counts.merge(k, 1, Int::plus)
            }
        }
        for ((k, n) in counts) sums[k] = sums.getValue(k) / kotlin.math.sqrt(n + 2.0)
        val max = sums.values.maxOfOrNull { abs(it) } ?: return emptyMap()
        if (max == 0.0) return emptyMap()
        return sums.mapValues { it.value / max.coerceAtLeast(1.25) }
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
        sc += 0.15 * (albumAff[albumKey(t)] ?: 0.0)
        sc += 0.30 * coScore // обычно слушаете подряд с любимыми
        sc += 0.62 * tanh(signal(st) / 2.2)
        if (st.liked) sc += 0.28
        if (st.plays == 0) sc += 0.08 // ещё не слушали — небольшой бонус новизны
        if (st.completion >= 0) sc += 0.20 * (st.completion - 0.5)
        if (hourBucket in 0..3 && st.buckets.size == 4) {
            val total = st.buckets.sum()
            if (total >= 3) sc += 0.20 * (st.buckets[hourBucket].toDouble() / total - 0.25) // то, что слушаете в это время суток
        }
        if (st.lastPlayed > 0) {
            val hours = (now - st.lastPlayed) / 3_600_000.0
            if (hours < 2) sc -= 1.7 else if (hours < 24) sc -= 0.42 // не крутим только что игравшее
        }
        if (!seedMatch && st.completion < 0.6 && st.plays >= 2 && st.skips.toDouble() / st.plays > 0.6) sc -= 0.5
        if (seed != null) {
            if (seedMatch) sc += 3.5
            if (key(t.genre) in seedGenres) sc += 0.3
            sc += 0.8 * seedCo
        }
        return sc
    }

    private val spaces = Regex("\\s+")
    private fun key(s: String?): String? = s?.trim()?.lowercase()?.replace('ё', 'е')
        ?.replace(spaces, " ")?.takeIf { it.isNotEmpty() }
}
