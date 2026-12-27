package com.wavemusic.recommendations

import com.wavemusic.data.model.Track

data class Shelf(val id: String, val title: String, val subtitle: String?, val tracks: List<Track>)

/** Собирает персональные подборки для главного экрана из тех же сигналов, что и «Моя волна». */
class ShelfBuilder(private val recommender: WaveRecommender) {

    fun build(
        playable: List<Track>,
        all: List<Track>,
        stats: Map<String, TrackStats>,
        neighbors: Map<String, Map<String, Int>>,
        topArtists: List<String>,
        recent: List<Track>,
        downloaded: List<Track>,
        exploreRatio: Double,
        hourBucket: Int,
        now: Long = System.currentTimeMillis(),
    ): List<Shelf> {
        if (playable.isEmpty()) return emptyList()
        val shelves = ArrayList<Shelf>()
        val used = HashSet<String>()

        fun add(id: String, title: String, subtitle: String?, tracks: List<Track>, min: Int = 3) {
            val t = tracks.distinctBy { it.id }
            if (t.size >= min) { shelves += Shelf(id, title, subtitle, t); used += t.map { it.id } }
        }

        // 1. Подборка дня — персональная, с учётом времени суток
        add("daily", "Подборка дня", "Собрана по вашим лайкам и прослушиваниям",
            recommender.recommend(playable, all, stats, 20, emptySet(), exploreRatio, now, neighbors, hourBucket))

        // 2. «Если вам нравится …» — радио по главному исполнителю
        topArtists.firstOrNull()?.let { artist ->
            add("artist:$artist", "Если вам нравится $artist", "Похожая музыка и треки исполнителя",
                recommender.recommend(playable, all, stats, 15, used, exploreRatio, now, neighbors, hourBucket,
                    Seed(artists = setOf(artist.trim().lowercase()))))
        }

        // 3. Давно не слушали — любимое, к чему давно не возвращались
        val forgotten = playable.filter {
            val st = stats[it.id]
            st != null && !st.disliked && (st.liked || st.plays >= 2) && st.lastPlayed in 1 until (now - 14L * 86_400_000)
        }.sortedByDescending { recommender.signal(stats[it.id]!!) }.take(15)
        add("forgotten", "Давно не слушали", "Любимое, к чему стоит вернуться", forgotten)

        // 4. Новое в библиотеке — ещё не слушали
        add("new", "Новое в библиотеке", null,
            playable.filter { (stats[it.id]?.plays ?: 0) == 0 && stats[it.id]?.disliked != true }
                .sortedByDescending { it.addedAt }.take(15))

        // 5. Вы часто слушаете
        add("frequent", "Вы часто слушаете", null,
            playable.filter { (stats[it.id]?.plays ?: 0) >= 3 && stats[it.id]?.disliked != true && recommender.signal(stats.getValue(it.id)) > 0 }.sortedByDescending { stats[it.id]!!.plays }.take(15))

        // 6. Недавно слушали
        add("recent", "Недавно слушали", null, recent.take(15), min = 1)

        // 7. Скачано — доступно без интернета
        add("downloaded", "Скачано", "Играет без интернета", downloaded.take(20), min = 1)

        return shelves
    }
}
