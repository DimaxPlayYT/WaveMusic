package com.wavemusic.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.wavemusic.data.model.Artist
import com.wavemusic.data.model.Download
import com.wavemusic.data.model.Favorite
import com.wavemusic.data.model.ListeningHistory
import com.wavemusic.data.model.MusicSource
import com.wavemusic.data.model.Playlist
import com.wavemusic.data.model.PlaylistTrack
import com.wavemusic.data.model.Track
import kotlinx.coroutines.flow.Flow

data class HistoryEvent(val trackId: String, val playedAt: Long, val listenedMs: Long, val skipped: Boolean)
data class PlaylistCount(val playlistId: String, val cnt: Int)
data class HistoryStat(val trackId: String, val plays: Int, val skips: Int, val listened: Long, val lastPlayed: Long)
data class TrackPlaylistCount(val trackId: String, val c: Int)

@Dao
interface TrackDao {
    @Query("SELECT * FROM tracks ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<Track>>

    @Query("SELECT * FROM tracks WHERE searchKey LIKE '%' || :query || '%' ORDER BY title LIMIT 100")
    fun search(query: String): Flow<List<Track>>

    @Query("SELECT COUNT(*) FROM tracks")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM tracks")
    suspend fun getAll(): List<Track>

    @Query("SELECT sourceUri FROM tracks WHERE sourceId = 'local'")
    suspend fun localUris(): List<String>

    /** IGNORE: повторное сканирование не создаёт дубликатов (уникальный индекс sourceId+sourceUri). */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(tracks: List<Track>): List<Long>

    @Query("UPDATE tracks SET title = :title, artistName = :artist, albumTitle = :album, coverUri = :cover, searchKey = :key WHERE id = :id")
    suspend fun updateInfo(id: String, title: String, artist: String?, album: String?, cover: String?, key: String)

    @Query("UPDATE tracks SET sourceUri = :uri WHERE id = :id")
    suspend fun updateUri(id: String, uri: String)

    @Query("DELETE FROM tracks WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT * FROM tracks WHERE id = :id")
    suspend fun getById(id: String): Track?

    @Query("SELECT id FROM tracks WHERE sourceId = 'server'")
    suspend fun serverTrackIds(): List<String>

    @Query("UPDATE tracks SET title = :title, artistName = :artist, albumTitle = :album, genre = :genre, year = :year, durationMs = :duration, searchKey = :key, artistId = :artistId WHERE id = :id")
    suspend fun updateServerMeta(id: String, title: String, artist: String?, album: String?, genre: String?, year: Int?, duration: Long?, key: String, artistId: String?)

    @Query("DELETE FROM tracks WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM tracks WHERE sourceId = 'server'")
    suspend fun deleteServerTracks()

    @Query("UPDATE tracks SET availableOffline = :offline WHERE id = :id")
    suspend fun setOffline(id: String, offline: Boolean)
}

@Dao
interface DownloadDao {
    @Query("SELECT * FROM downloads")
    fun observeAll(): Flow<List<Download>>

    @Query("SELECT t.* FROM tracks t JOIN downloads d ON d.trackId = t.id WHERE d.status = 'DONE' ORDER BY t.title")
    fun observeDoneTracks(): Flow<List<Track>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(download: Download)

    @Query("DELETE FROM downloads WHERE trackId = :id")
    suspend fun delete(id: String)
}

@Dao
interface PlaylistDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<Playlist>>

    @Query("SELECT playlistId, COUNT(*) AS cnt FROM playlist_tracks GROUP BY playlistId")
    fun observeCounts(): Flow<List<PlaylistCount>>

    @Query("SELECT t.* FROM tracks t JOIN playlist_tracks p ON p.trackId = t.id WHERE p.playlistId = :id ORDER BY p.position")
    fun observeTracks(id: String): Flow<List<Track>>

    @Query("SELECT * FROM playlists")
    suspend fun all(): List<Playlist>

    @Query("SELECT * FROM playlists WHERE id = :id")
    suspend fun get(id: String): Playlist?

    @Query("SELECT trackId, COUNT(*) AS c FROM playlist_tracks GROUP BY trackId")
    suspend fun membership(): List<TrackPlaylistCount>

    @Query("SELECT * FROM playlist_tracks WHERE playlistId = :id ORDER BY position")
    suspend fun entries(id: String): List<PlaylistTrack>

    // REPLACE удаляет исходную запись и через CASCADE очищает состав плейлиста.
    @androidx.room.Upsert
    suspend fun upsert(playlist: Playlist)

    @Query("""SELECT p.playlistId, t.coverUri FROM playlist_tracks p
        JOIN tracks t ON t.id = p.trackId WHERE t.coverUri IS NOT NULL ORDER BY p.position""")
    fun observeArtwork(): Flow<List<PlaylistArt>>

    @Query("DELETE FROM playlists WHERE id = :id")
    suspend fun delete(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun addTrack(entry: PlaylistTrack)

    @Query("SELECT COALESCE(MAX(position), -1) FROM playlist_tracks WHERE playlistId = :id")
    suspend fun maxPosition(id: String): Int

    @Query("DELETE FROM playlist_tracks WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun removeTrack(playlistId: String, trackId: String)

    @Query("UPDATE playlist_tracks SET position = :position WHERE playlistId = :playlistId AND trackId = :trackId")
    suspend fun setPosition(playlistId: String, trackId: String, position: Int)
}

@Dao
interface FavoriteDao {
    @Query("SELECT COUNT(*) FROM favorites WHERE liked = 1")
    fun observeLikedCount(): Flow<Int>

    @Query("SELECT trackId FROM favorites WHERE liked = 1")
    fun observeLikedIds(): Flow<List<String>>

    @Query("SELECT trackId FROM favorites WHERE liked = 0")
    fun observeDislikedIds(): Flow<List<String>>

    @Query("SELECT * FROM favorites")
    suspend fun all(): List<Favorite>

    @Query("DELETE FROM favorites WHERE liked = 0")
    suspend fun clearDislikes()

    @Query("SELECT t.* FROM tracks t JOIN favorites f ON f.trackId = t.id WHERE f.liked = 1 ORDER BY f.likedAt DESC")
    fun observeLikedTracks(): Flow<List<Track>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun set(favorite: Favorite)

    @Query("DELETE FROM favorites WHERE trackId = :trackId")
    suspend fun remove(trackId: String)
}

@Dao
interface HistoryDao {
    @Query("SELECT COUNT(*) FROM listening_history")
    fun observeCount(): Flow<Int>

    @Query("SELECT t.* FROM tracks t JOIN (SELECT trackId, MAX(playedAt) AS lastPlayed FROM listening_history GROUP BY trackId) h ON h.trackId = t.id ORDER BY h.lastPlayed DESC LIMIT 100")
    fun observeRecentTracks(): Flow<List<Track>>

    @Query("SELECT t.* FROM tracks t JOIN (SELECT trackId, COUNT(*) AS c FROM listening_history GROUP BY trackId) h ON h.trackId = t.id ORDER BY h.c DESC LIMIT 50")
    fun observeFrequentTracks(): Flow<List<Track>>

    @Query("SELECT trackId, COUNT(*) AS plays, SUM(CASE WHEN skipped = 1 THEN 1 ELSE 0 END) AS skips, SUM(listenedMs) AS listened, MAX(playedAt) AS lastPlayed FROM listening_history GROUP BY trackId")
    suspend fun stats(): List<HistoryStat>

    @Query("SELECT trackId, COUNT(*) AS plays, SUM(CASE WHEN skipped = 1 THEN 1 ELSE 0 END) AS skips, SUM(listenedMs) AS listened, MAX(playedAt) AS lastPlayed FROM listening_history GROUP BY trackId")
    fun observeStats(): Flow<List<HistoryStat>>

    @Query("SELECT trackId, playedAt, listenedMs, skipped FROM listening_history ORDER BY playedAt DESC LIMIT :limit")
    suspend fun events(limit: Int): List<HistoryEvent>

    @Insert
    suspend fun insertAll(entries: List<ListeningHistory>)

    @Insert
    suspend fun insert(entry: ListeningHistory)

    @Query("DELETE FROM listening_history")
    suspend fun clear()
}

@Dao
interface SourceDao {
    @Query("SELECT * FROM music_sources")
    fun observeAll(): Flow<List<MusicSource>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(source: MusicSource)
}

@Dao
interface ArtistDao {
    @Query("SELECT * FROM artists ORDER BY name COLLATE NOCASE")
    fun observeAll(): Flow<List<Artist>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(artists: List<Artist>)

    @Query("SELECT id FROM artists")
    suspend fun ids(): List<String>

    @Query("DELETE FROM artists WHERE id IN (:ids)")
    suspend fun deleteByIds(ids: List<String>)

    @Query("DELETE FROM artists")
    suspend fun deleteAll()
}

data class PlaylistArt(val playlistId: String, val coverUri: String)
