package com.wavemusic.recommendations

import com.wavemusic.data.model.Track
import java.util.Calendar
import kotlin.math.exp
import kotlin.math.ln

data class PlayEvent(val trackId: String, val playedAt: Long, val listenedMs: Long, val skipped: Boolean)
data class AggStat(val trackId: String, val plays: Int, val skips: Int, val listenedMs: Long, val lastPlayed: Long)

/** Время суток: 0 — ночь (0–5), 1 — утро (6–11), 2 — день (12–17), 3 — вечер (18–23). */
fun hourBucket(timeMs: Long): Int {
    val h = Calendar.getInstance().apply { timeInMillis = timeMs }.get(Calendar.HOUR_OF_DAY)
    return h / 6
}

/**
 * Превращает сырую историю в то, что нужно рекомендациям: статистику по трекам и «соседей» —
 * какие треки вы слушаете подряд (разрыв до 20 минут, без пропусков).
 */
object StatsBuilder {
    private const val HALF_LIFE_DAYS = 45.0
    private const val SESSION_GAP_MS = 20 * 60_000L

    fun build(
        tracks: List<Track>,
        agg: List<AggStat>,
        events: List<PlayEvent>,
        favorites: Map<String, Boolean>,      // trackId → liked (false = «не рекомендовать»)
        playlistCounts: Map<String, Int>,
        now: Long = System.currentTimeMillis(),
    ): Pair<Map<String, TrackStats>, Map<String, Map<String, Int>>> {
        val duration = tracks.associate { it.id to (it.durationMs ?: 0L) }
        val early = HashMap<String, Double>()
        val recent = HashMap<String, Double>()
        val complSum = HashMap<String, Double>()
        val complN = HashMap<String, Int>()
        val buckets = HashMap<String, IntArray>()

        for (e in events) {
            val ageDays = (now - e.playedAt).coerceAtLeast(0L) / 86_400_000.0
            val decay = exp(-ln(2.0) * ageDays / HALF_LIFE_DAYS)
            val dur = duration[e.trackId] ?: 0L
            val frac = if (dur > 0) (e.listenedMs.toDouble() / dur).coerceIn(0.0, 1.0) else (e.listenedMs / 90_000.0).coerceIn(0.0, 1.0)
            // Ручное переключение в самом конце не означает, что песня не нравится.
            val quick = e.skipped && e.listenedMs < 15_000 && (dur <= 0 || frac < 0.20)
            if (quick) early.merge(e.trackId, exp(-ln(2.0) * ageDays / 7.0)) { a, b -> a + b }
            val weight = when {
                quick -> -1.0
                e.skipped && frac < 0.55 -> -0.35
                frac >= 0.80 -> 1.0
                else -> frac * 0.7
            }
            recent.merge(e.trackId, decay * weight) { a, b -> a + b }
            complSum.merge(e.trackId, frac) { a, b -> a + b }
            complN.merge(e.trackId, 1) { a, b -> a + b }
            if (weight > 0 && frac >= 0.35) buckets.getOrPut(e.trackId) { IntArray(4) }[hourBucket(e.playedAt)]++
        }

        val stats = HashMap<String, TrackStats>()
        for (a in agg) {
            stats[a.trackId] = TrackStats(
                plays = a.plays, skips = a.skips, listenedMs = a.listenedMs, lastPlayed = a.lastPlayed,
                recent = recent[a.trackId] ?: 0.0,
                early = early[a.trackId] ?: 0.0,
                completion = complN[a.trackId]?.let { complSum[a.trackId]!! / it } ?: -1.0,
                buckets = buckets[a.trackId]?.toList() ?: emptyList(),
            )
        }
        for ((id, liked) in favorites) {
            val cur = stats[id] ?: TrackStats()
            stats[id] = cur.copy(liked = liked, disliked = !liked)
        }
        for ((id, n) in playlistCounts) {
            val cur = stats[id] ?: TrackStats()
            stats[id] = cur.copy(playlists = n)
        }

        // «соседи»: события по времени, соседние прослушивания в одной сессии
        val neighbors = HashMap<String, HashMap<String, Int>>()
        fun positive(e: PlayEvent): Boolean {
            val d = duration[e.trackId] ?: 0L
            return if (d > 0) e.listenedMs >= d * 0.55 else !e.skipped && e.listenedMs >= 30_000L
        }
        val sorted = events.sortedBy { it.playedAt }
        for (i in 1 until sorted.size) {
            val a = sorted[i - 1]
            val b = sorted[i]
            if (a.trackId == b.trackId || !positive(a) || !positive(b)) continue
            if (b.playedAt - a.playedAt > SESSION_GAP_MS) continue
            neighbors.getOrPut(a.trackId) { HashMap() }.merge(b.trackId, 1) { x, y -> x + y }
            neighbors.getOrPut(b.trackId) { HashMap() }.merge(a.trackId, 1) { x, y -> x + y }
        }
        return stats to neighbors
    }
}
