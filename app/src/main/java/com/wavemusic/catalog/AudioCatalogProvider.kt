package com.wavemusic.catalog

import com.wavemusic.data.model.Track

/** Что источник разрешает делать с композицией. Не обходим ограничения источников. */
data class TrackRights(val canStream: Boolean, val canDownload: Boolean)

/**
 * Единый интерфейс поставщика музыки. Каждый источник (локальная библиотека,
 * Jamendo, будущие каталоги) подключается собственным адаптером.
 * MusicBrainz — только метаданные, поэтому реализует MetadataProvider, а не этот интерфейс.
 */
interface AudioCatalogProvider {
    val sourceId: String
    val displayName: String

    suspend fun search(query: String, limit: Int = 30): List<Track>

    /** Прямой URI/URL для воспроизведения; null, если воспроизведение не разрешено. */
    suspend fun resolveStream(track: Track): String?

    fun rightsFor(track: Track): TrackRights
}

/** Поставщик только метаданных (например, MusicBrainz). */
interface MetadataProvider {
    suspend fun findTrackInfo(title: String, artist: String?): Track?
}
