package com.wavemusic

import com.wavemusic.catalog.TrackSearch
import com.wavemusic.data.model.Track
import com.wavemusic.recommendations.*
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class WaveTest {
    private val engine = WaveRecommender(Random(42))
    private val tracks = List(100) { n ->
        Track(n.toString(), "Song $n", artistName = "Artist $n", durationMs = 180000,
            sourceId = "local", sourceUri = "content://songs/$n", availableOffline = n % 2 == 0)
    }

    @Test fun exclusionsAndCopies() {
        val copy = tracks[0].copy(id = "copy", title = " SONG   0 ")
        val all = tracks + copy
        assertEquals(100, engine.recommend(all, all, emptyMap(), 120).size)
        val result = engine.recommend(all, all, mapOf("0" to TrackStats(disliked = true)), 120, setOf("1"))
        assertEquals(98, result.size)
        assertFalse(result.any { it.id == "copy" || it.id == "0" || it.id == "1" })
    }

    @Test fun offlineAndTinyPools() {
        val offline = tracks.filter { it.availableOffline }
        assertTrue(engine.recommend(offline, tracks, emptyMap(), 100).all { it.availableOffline })
        assertTrue(engine.recommend(emptyList(), tracks, emptyMap(), 1).isEmpty())
        assertEquals(1, engine.recommend(tracks.take(1), tracks, emptyMap(), 20).size)
        assertEquals("1", engine.recommend(tracks.take(2), tracks, emptyMap(), 1, tail = listOf(tracks[0])).single().id)
    }

    @Test fun discoveryUsesUnplayedSongsEvenInFamiliarGenre() {
        val all = tracks.map { it.copy(genre = "Rock") }
        val known = all.take(50).associate { it.id to TrackStats(plays = 1) }
        for ((ratio, expected) in listOf(0.10 to 2, 0.25 to 5, 0.50 to 10)) {
            val result = engine.recommend(all, all, known, 20, exploreRatio = ratio)
            assertEquals(expected, result.count { it.id !in known })
        }
    }

    @Test fun refillAndArtistSpacing() {
        val all = tracks.mapIndexed { i, t -> t.copy(artistName = "Band " + (i % 6)) }
        val out = engine.recommend(all, all, emptyMap(), 25, tail = all.take(30))
        assertTrue(out.none { it in all.take(30) })
        assertTrue((listOf(all[29]) + out).zipWithNext().all { (a, b) -> a.artistName != b.artistName })
    }

    @Test fun earlySkipIsNotAPlayReward() {
        fun reaction(ms: Long, skipped: Boolean) = StatsBuilder.build(tracks,
            listOf(AggStat("0", 1, if (skipped) 1 else 0, ms, 1000)),
            listOf(PlayEvent("0", 1000, ms, skipped)), emptyMap(), emptyMap(), 1000).first.getValue("0")
        val skip = reaction(4000, true)
        val late = reaction(174000, true)
        assertTrue(skip.early > 0 && late.early == 0.0)
        assertTrue(engine.signal(skip) < 0)
        assertTrue(engine.signal(late) > 0)
        assertTrue(engine.signal(reaction(180000, false)) > engine.signal(late))
        assertTrue(engine.signal(TrackStats(plays = 50, skips = 50)) < 0)
    }

    @Test fun explicitRadioAndLike() {
        val target = tracks[70]
        val stats = mapOf(target.id to TrackStats(liked = true))
        assertEquals(target, engine.recommend(tracks, tracks, stats, 1).first())
        val seed = Seed(artists = setOf("Artist 50"))
        assertEquals(tracks[50], engine.recommend(tracks, tracks, stats, 1, seed = seed).first())
    }

    @Test fun randomizedQueuesRespectFeedbackAndAvailability() {
        val random = Random(721)
        repeat(250) {
            val catalog = tracks.shuffled(random).take(random.nextInt(101))
            val allowed = catalog.filter { it.availableOffline }
            val stats = catalog.associate { it.id to TrackStats(disliked = random.nextInt(5) == 0) }
            val count = random.nextInt(30)
            val queue = engine.recommend(allowed + allowed, catalog, stats, count, tail = tracks.take(6))
            assertEquals(minOf(count, allowed.count { stats.getValue(it.id).disliked.not() }), queue.size)
            assertTrue(queue.all { it.availableOffline && !stats.getValue(it.id).disliked })
            assertEquals(queue.size, queue.distinctBy { it.id }.size)
        }
    }

    @Test fun captions() {
        val lines = com.wavemusic.player.Lyrics.parse("[offset:50]\n[00:02.3][00:01.25]one\n[01:00]two")
        assertEquals(listOf(1200L, 2250L, 59950L), lines.map { it.ms })
        assertEquals(-1L, com.wavemusic.player.Lyrics.parse("plain").single().ms)
    }

    @Test fun typoSearch() {
        val song = tracks[0].copy(title = "Зелёный свет", searchKey = "зелёный свет группа")
        for (q in listOf("зеленый", "свте", "група", "ГРУППА свет", "зелленый"))
            assertEquals(song, TrackSearch.find(listOf(song), q).single())
        assertTrue(TrackSearch.find(listOf(song), "ночь").isEmpty())
    }
}
