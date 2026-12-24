package com.wavemusic.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import com.wavemusic.data.model.Album
import com.wavemusic.data.model.Artist
import com.wavemusic.data.model.Download
import com.wavemusic.data.model.Favorite
import com.wavemusic.data.model.Genre
import com.wavemusic.data.model.ListeningHistory
import com.wavemusic.data.model.MusicSource
import com.wavemusic.data.model.Playlist
import com.wavemusic.data.model.PlaylistTrack
import com.wavemusic.data.model.Track

@Database(
    entities = [
        Track::class, Artist::class, Album::class, Genre::class, Playlist::class,
        PlaylistTrack::class, Favorite::class, ListeningHistory::class,
        Download::class, MusicSource::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class WaveDatabase : RoomDatabase() {
    abstract fun trackDao(): TrackDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun favoriteDao(): FavoriteDao
    abstract fun historyDao(): HistoryDao
    abstract fun sourceDao(): SourceDao
    abstract fun downloadDao(): DownloadDao

    companion object {
        fun create(context: Context): WaveDatabase =
            Room.databaseBuilder(context, WaveDatabase::class.java, "wave.db").build()
    }
}
