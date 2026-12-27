package com.wavemusic.catalog

import com.wavemusic.data.model.Track
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** Поиск тегов только по нажатию. Результат никогда не попадает в очередь плеера. */
object MetadataSearch : MetadataProvider {
    private val lock = Mutex()
    private var previous = 0L

    private fun encode(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun read(url: String): JSONObject {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = 8000
            connection.readTimeout = 12000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "WaveMusic/0.8.0 (https://github.com/DimaxPlayYT/WaveMusic)")
            connection.setRequestProperty("Accept", "application/json")
            check(connection.responseCode == 200)
            connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
        } finally {
            connection.disconnect()
        }
    }

    override suspend fun findTrackInfo(title: String, artist: String?): Track? = withContext(Dispatchers.IO) {
        lock.withLock {
            val wait = previous + 1100 - android.os.SystemClock.elapsedRealtime()
            if (wait > 0) delay(wait)
            val query = "recording:\"" + title.replace('"', ' ') + "\"" +
                if (artist.isNullOrBlank()) "" else " AND artist:\"" + artist.replace('"', ' ') + "\""
            previous = android.os.SystemClock.elapsedRealtime()
            val r = read("https://musicbrainz.org/ws/2/recording/?fmt=json&limit=1&query=" + encode(query))
                .getJSONArray("recordings").optJSONObject(0) ?: return@withLock null
            val credit = r.optJSONArray("artist-credit")?.optJSONObject(0)
            Track(id = r.getString("id"), title = r.getString("title"),
                artistName = credit?.optString("name") ?: credit?.optJSONObject("artist")?.optString("name"),
                albumTitle = r.optJSONArray("releases")?.optJSONObject(0)?.optString("title"),
                sourceId = "musicbrainz", sourceUri = "")
        }
    }

    suspend fun jamendo(title: String, artist: String, clientId: String): Track? = withContext(Dispatchers.IO) {
        require(clientId.isNotBlank())
        val query = encode("$title $artist".trim())
        val root = read("https://api.jamendo.com/v3.0/tracks/?format=json&limit=1&client_id=" +
            encode(clientId.trim()) + "&search=" + query)
        check(root.getJSONObject("headers").getString("status") == "success")
        val r = root.getJSONArray("results").optJSONObject(0) ?: return@withContext null
        Track(id = r.getString("id"), title = r.getString("name"),
            artistName = r.optString("artist_name"), albumTitle = r.optString("album_name"),
            sourceId = "jamendo", sourceUri = "")
    }
}
