package com.wavemusic.catalog

import com.wavemusic.data.db.TrackDao
import com.wavemusic.data.model.Track
import kotlinx.coroutines.flow.first

/** Локальная библиотека — гарантированно доступный источник. */
class LocalCatalogProvider(private val trackDao: TrackDao) : AudioCatalogProvider {
    override val sourceId = SOURCE_ID
    override val displayName = "Моя музыка"

    override suspend fun search(query: String, limit: Int): List<Track> =
        trackDao.search(query.lowercase().trim()).first()
            .filter { it.sourceId == SOURCE_ID }
            .take(limit)

    override suspend fun resolveStream(track: Track): String? = track.sourceUri

    override fun rightsFor(track: Track) = TrackRights(canStream = true, canDownload = false)

    companion object { const val SOURCE_ID = "local" }
}
