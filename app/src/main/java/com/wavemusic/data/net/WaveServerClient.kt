package com.wavemusic.data.net

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.wavemusic.data.model.Track
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

private val Context.serverDataStore by preferencesDataStore("wave_server")

data class ServerConfig(
    val baseUrl: String = "",
    val token: String = "",
    val username: String = "",
)

data class ServerTrack(
    val id: String,
    val title: String,
    val artist: String?,
    val album: String?,
    val genre: String?,
    val year: Int?,
    val durationMs: Long?,
)

class WaveServerClient(private val context: Context) {
    private val playbackPrefs = context.getSharedPreferences("wave_server_playback", Context.MODE_PRIVATE)
    private val baseUrlKey = stringPreferencesKey("base_url")
    private val tokenKey = stringPreferencesKey("token")
    private val usernameKey = stringPreferencesKey("username")

    val config: Flow<ServerConfig> = context.serverDataStore.data.map { prefs ->
        ServerConfig(
            baseUrl = prefs[baseUrlKey].orEmpty().trim().trimEnd('/'),
            token = prefs[tokenKey].orEmpty(),
            username = prefs[usernameKey].orEmpty(),
        )
    }

    suspend fun setBaseUrl(baseUrl: String) {
        context.serverDataStore.edit { prefs ->
            prefs[baseUrlKey] = normalize(baseUrl)
        }
        playbackPrefs.edit().putString("base_url", normalize(baseUrl)).apply()
    }

    suspend fun ping(baseUrl: String): String {
        val json = request("GET", normalize(baseUrl) + "/api/ping")
        return json.optString("name", "Wave Server")
    }

    suspend fun register(baseUrl: String, username: String, password: String, inviteCode: String) {
        val body = JSONObject()
            .put("username", username)
            .put("password", password)
            .put("invite_code", inviteCode.ifBlank { null })
            .put("device", "Android")
        val json = request("POST", normalize(baseUrl) + "/api/auth/register", body)
        save(normalize(baseUrl), json.optString("token"), json.optString("username"))
    }

    suspend fun login(baseUrl: String, username: String, password: String) {
        val body = JSONObject()
            .put("username", username)
            .put("password", password)
            .put("device", "Android")
        val json = request("POST", normalize(baseUrl) + "/api/auth/login", body)
        save(normalize(baseUrl), json.optString("token"), json.optString("username"))
    }

    suspend fun logout() {
        val cfg = firstConfig()
        if (cfg.token.isNotEmpty()) {
            runCatching { request("POST", cfg.baseUrl + "/api/auth/logout", token = cfg.token) }
        }
        context.serverDataStore.edit { prefs ->
            prefs[tokenKey] = ""
            prefs[usernameKey] = ""
        }
        playbackPrefs.edit().clear().apply()
    }

    suspend fun tracks(): List<ServerTrack> {
        val cfg = firstConfig()
        if (cfg.baseUrl.isEmpty() || cfg.token.isEmpty()) return emptyList()
        val json = request("GET", cfg.baseUrl + "/api/tracks?limit=20000", token = cfg.token)
        val array = json.optJSONArray("tracks") ?: return emptyList()
        return buildList {
            for (i in 0 until array.length()) {
                val row = array.getJSONObject(i)
                add(
                    ServerTrack(
                        id = row.optString("id"),
                        title = row.optString("title", "Без названия"),
                        artist = row.optString("artist").ifBlank { null },
                        album = row.optString("album").ifBlank { null },
                        genre = row.optString("genre").ifBlank { null },
                        year = row.optInt("year").takeIf { it > 0 },
                        durationMs = row.optLong("duration_ms").takeIf { it > 0 },
                    )
                )
            }
        }
    }

    fun toTrack(serverTrack: ServerTrack, baseUrl: String): Track {
        val id = "wave_server:${serverTrack.id}"
        val streamUrl = "$baseUrl/api/tracks/${serverTrack.id}/stream"
        val coverUrl = "$baseUrl/api/tracks/${serverTrack.id}/cover"
        return Track(
            id = id,
            title = serverTrack.title,
            artistName = serverTrack.artist,
            albumTitle = serverTrack.album,
            genre = serverTrack.genre,
            year = serverTrack.year,
            durationMs = serverTrack.durationMs,
            coverUri = coverUrl,
            sourceId = "wave_server",
            sourceUri = streamUrl,
        )
    }

    private suspend fun save(baseUrl: String, token: String, username: String) {
        context.serverDataStore.edit { prefs ->
            prefs[baseUrlKey] = baseUrl
            prefs[tokenKey] = token
            prefs[usernameKey] = username
        }
        playbackPrefs.edit()
            .putString("base_url", baseUrl)
            .putString("token", token)
            .apply()
    }

    private suspend fun firstConfig(): ServerConfig = config.run {
        kotlinx.coroutines.flow.first()
    }

    private fun normalize(url: String): String {
        val normalized = url.trim().trimEnd('/')
        require(normalized.startsWith("http://") || normalized.startsWith("https://")) {
            "Введите адрес вида http://192.168.1.10:8000"
        }
        return normalized
    }

    private fun request(
        method: String,
        url: String,
        body: JSONObject? = null,
        token: String = "",
    ): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 10_000
            readTimeout = 20_000
            if (token.isNotEmpty()) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            body?.let {
                connection.outputStream.use { out ->
                    out.write(it.toString().toByteArray(StandardCharsets.UTF_8))
                }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                val message = try {
                    JSONObject(text).optString("detail", text)
                } catch (_: Exception) {
                    text
                }
                throw IllegalStateException(message.ifBlank { "Ошибка сервера: $code" })
            }
            return if (text.isBlank()) JSONObject().put("ok", true) else JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }
}
