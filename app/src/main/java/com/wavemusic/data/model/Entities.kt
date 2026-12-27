package com.wavemusic.data.model

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Источник музыки: локальная библиотека, Jamendo и т.д. */
@Entity(tableName = "music_sources")
data class MusicSource(
    @PrimaryKey val id: String,          // "local", "jamendo", ...
    val displayName: String,
    val enabled: Boolean = true,
    val allowsOfflineStorage: Boolean = false,
)

@Entity(tableName = "artists", indices = [Index("name", unique = true)])
data class Artist(
    @PrimaryKey val id: String,
    val name: String,
    val imageUri: String? = null,
    val bio: String? = null,
    val updatedAt: Long? = null,
)

@Entity(tableName = "albums", indices = [Index("artistId")])
data class Album(
    @PrimaryKey val id: String,
    val title: String,
    val artistId: String? = null,
    val year: Int? = null,
    val coverUri: String? = null,
)

@Entity(tableName = "genres", indices = [Index("name", unique = true)])
data class Genre(
    @PrimaryKey val id: String,
    val name: String,
)

/**
 * Единая композиция библиотеки. sourceId говорит, откуда получено аудио,
 * sourceUri — как его получить (content:// для локальных, URL для онлайн).
 */
@Entity(
    tableName = "tracks",
    indices = [Index(value = ["sourceId", "sourceUri"], unique = true), Index("searchKey")],
)
data class Track(
    @PrimaryKey val id: String,
    val title: String,
    val artistId: String? = null,
    val albumId: String? = null,
    val artistName: String? = null,
    val albumTitle: String? = null,
    val genre: String? = null,
    val year: Int? = null,
    val durationMs: Long? = null,
    val coverUri: String? = null,
    val sourceId: String,
    val sourceUri: String,
    val availableOffline: Boolean = false,
    val addedAt: Long = System.currentTimeMillis(),
    /** title + artist + album в нижнем регистре — для поиска по кириллице и латинице */
    val searchKey: String = buildSearchKey(title, artistName, albumTitle),
) {
    companion object {
        fun buildSearchKey(title: String, artist: String?, album: String?): String =
            listOfNotNull(title, artist, album).joinToString(" ").lowercase()
    }
}

@Entity(tableName = "playlists")
data class Playlist(
    @PrimaryKey val id: String,
    val name: String,
    val description: String? = null,
    val coverUri: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "playlist_tracks",
    primaryKeys = ["playlistId", "trackId"],
    foreignKeys = [
        ForeignKey(Playlist::class, ["id"], ["playlistId"], onDelete = ForeignKey.CASCADE),
        ForeignKey(Track::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [Index("trackId")],
)
data class PlaylistTrack(
    val playlistId: String,
    val trackId: String,
    val position: Int,
)

@Entity(
    tableName = "favorites",
    foreignKeys = [ForeignKey(Track::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)],
)
data class Favorite(
    @PrimaryKey val trackId: String,
    val likedAt: Long = System.currentTimeMillis(),
    /** false — дизлайк / исключить из «Моей волны» */
    val liked: Boolean = true,
)

@Entity(
    tableName = "listening_history",
    foreignKeys = [ForeignKey(Track::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("trackId"), Index("playedAt")],
)
data class ListeningHistory(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackId: String,
    val playedAt: Long = System.currentTimeMillis(),
    val listenedMs: Long = 0,
    val skipped: Boolean = false,
)

@Entity(
    tableName = "downloads",
    foreignKeys = [ForeignKey(Track::class, ["id"], ["trackId"], onDelete = ForeignKey.CASCADE)],
)
data class Download(
    @PrimaryKey val trackId: String,
    val filePath: String? = null,
    val sizeBytes: Long? = null,
    val status: String = "PENDING", // PENDING, DOWNLOADING, DONE, FAILED
)
