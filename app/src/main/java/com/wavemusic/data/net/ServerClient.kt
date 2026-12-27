package com.wavemusic.data.net

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

class ApiException(val code: Int, message: String) : Exception(message)

data class AuthResult(val token: String, val username: String, val isAdmin: Boolean)
data class ServerTrack(
    val id: String, val title: String, val artist: String?, val album: String?,
    val genre: String?, val year: Int?, val durationMs: Long?, val size: Long, val artistId: Int?,
)
data class ServerArtist(val id: Int, val name: String, val bio: String?, val imageVersion: Long?, val trackCount: Int)
data class AdminStats(
    val version: String, val users: Int, val tracks: Int, val libraryBytes: Long, val playlists: Int,
    val historyEvents: Int, val musicDir: String, val inviteCode: String, val scanRunning: Boolean, val lastScan: Long?,
)
data class AdminUser(val id: Int, val username: String, val isAdmin: Boolean, val sessions: Int, val plays: Int)
data class ServerLike(val trackId: String, val liked: Boolean, val at: Long)
data class ServerPlaylist(val id: String, val name: String, val description: String?, val trackIds: List<String>)

private fun JSONObject.str(key: String): String? = if (isNull(key)) null else getString(key)
private fun JSONObject.lng(key: String): Long? = if (isNull(key)) null else getLong(key)

/** Клиент API Wave Server (без сторонних библиотек). */
class ServerClient(private val context: Context, private val store: ServerStore) {

    fun normalizeUrl(raw: String): String {
        var u = raw.trim().trimEnd('/')
        if (!u.startsWith("http://") && !u.startsWith("https://")) u = "http://$u"
        return u
    }

    private fun open(method: String, url: String, token: String?, body: String? = null): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 10_000
        c.readTimeout = 30_000
        c.setRequestProperty("Accept", "application/json")
        if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            c.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        return c
    }

    private fun errorMessage(code: Int, text: String): String {
        val detail = runCatching { JSONObject(text).opt("detail") }.getOrNull()
        if (detail is String) return detail
        return when (code) {
            401 -> "Требуется вход"
            422 -> "Проверьте данные: имя от 3 символов (буквы, цифры, . _ -), пароль от 6 символов"
            else -> "Ошибка сервера ($code)"
        }
    }

    private fun call(
        method: String, path: String, body: JSONObject? = null,
        base: String? = null, token: String? = store.token,
    ): String {
        val baseUrl = base ?: store.url ?: throw ApiException(0, "Сервер не настроен")
        val c = open(method, baseUrl + path, token, body?.toString())
        try {
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
            if (code !in 200..299) throw ApiException(code, errorMessage(code, text))
            return text
        } finally {
            c.disconnect()
        }
    }

    // ---------- вход ----------
    suspend fun ping(base: String): String = withContext(Dispatchers.IO) {
        JSONObject(call("GET", "/api/ping", base = base, token = null)).getString("name")
    }

    private fun parseAuth(text: String): AuthResult {
        val j = JSONObject(text)
        return AuthResult(j.getString("token"), j.getString("username"), j.optBoolean("is_admin"))
    }

    suspend fun login(base: String, user: String, pass: String, device: String): AuthResult = withContext(Dispatchers.IO) {
        val body = JSONObject().put("username", user).put("password", pass).put("device", device)
        parseAuth(call("POST", "/api/auth/login", body, base = base, token = null))
    }

    suspend fun register(base: String, user: String, pass: String, invite: String?, device: String): AuthResult =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("username", user).put("password", pass).put("device", device)
            if (invite != null) body.put("invite_code", invite)
            parseAuth(call("POST", "/api/auth/register", body, base = base, token = null))
        }

    suspend fun logout() = withContext(Dispatchers.IO) { call("POST", "/api/auth/logout"); Unit }

    // ---------- аккаунт ----------
    suspend fun isAdmin(): Boolean = withContext(Dispatchers.IO) { JSONObject(call("GET", "/api/me")).optBoolean("is_admin") }

    suspend fun changePassword(old: String, new: String) = withContext(Dispatchers.IO) {
        call("POST", "/api/me/password", JSONObject().put("old_password", old).put("new_password", new)); Unit
    }

    suspend fun logoutAll() = withContext(Dispatchers.IO) { call("POST", "/api/auth/logout_all"); Unit }

    // ---------- сканирование и администрирование ----------
    suspend fun startScan(): Boolean = withContext(Dispatchers.IO) { JSONObject(call("POST", "/api/scan")).optBoolean("started") }

    suspend fun scanRunning(): Boolean = withContext(Dispatchers.IO) {
        JSONObject(call("GET", "/api/scan/status")).optBoolean("running")
    }

    suspend fun adminStats(): AdminStats = withContext(Dispatchers.IO) {
        val j = JSONObject(call("GET", "/api/admin/stats"))
        val scan = j.getJSONObject("scan")
        AdminStats(
            j.getString("version"), j.getInt("users"), j.getInt("tracks"), j.getLong("library_bytes"), j.getInt("playlists"),
            j.getInt("history_events"), j.getString("music_dir"), j.getString("invite_code"),
            scan.optBoolean("running"), scan.lng("finished_at"),
        )
    }

    suspend fun adminUsers(): List<AdminUser> = withContext(Dispatchers.IO) {
        val arr = JSONObject(call("GET", "/api/admin/users")).getJSONArray("users")
        (0 until arr.length()).map {
            val u = arr.getJSONObject(it)
            AdminUser(u.getInt("id"), u.getString("username"), u.getBoolean("is_admin"), u.getInt("sessions"), u.getInt("plays"))
        }
    }

    suspend fun adminDeleteUser(id: Int) = withContext(Dispatchers.IO) { call("DELETE", "/api/admin/users/$id"); Unit }

    suspend fun adminResetPassword(id: Int, password: String) = withContext(Dispatchers.IO) {
        call("POST", "/api/admin/users/$id/password", JSONObject().put("password", password)); Unit
    }

    suspend fun adminSetAdmin(id: Int, isAdmin: Boolean) = withContext(Dispatchers.IO) {
        call("POST", "/api/admin/users/$id/admin", JSONObject().put("is_admin", isAdmin)); Unit
    }

    suspend fun adminRotateInvite(): String = withContext(Dispatchers.IO) {
        JSONObject(call("POST", "/api/admin/invite/rotate")).getString("invite_code")
    }

    // ---------- исполнители ----------
    suspend fun artists(): List<ServerArtist> = withContext(Dispatchers.IO) {
        val arr = JSONObject(call("GET", "/api/artists")).getJSONArray("artists")
        (0 until arr.length()).map {
            val a = arr.getJSONObject(it)
            ServerArtist(a.getInt("id"), a.getString("name"), a.str("bio"), a.lng("image_version"), a.getInt("track_count"))
        }
    }

    suspend fun updateArtist(id: Int, name: String?, bio: String?) = withContext(Dispatchers.IO) {
        val body = JSONObject()
        if (name != null) body.put("name", name)
        if (bio != null) body.put("bio", bio)
        call("PUT", "/api/admin/artists/$id", body); Unit
    }

    suspend fun uploadArtistImage(id: Int, bytes: ByteArray) = withContext(Dispatchers.IO) {
        val base = store.url ?: throw ApiException(0, "Сервер не настроен")
        val c = open("POST", "$base/api/admin/artists/$id/image", store.token)
        try {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/octet-stream")
            c.setFixedLengthStreamingMode(bytes.size)
            c.outputStream.use { it.write(bytes) }
            val code = c.responseCode
            if (code !in 200..299) {
                val text = c.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                throw ApiException(code, errorMessage(code, text))
            }
        } finally {
            c.disconnect()
        }
    }

    suspend fun deleteArtistImage(id: Int) = withContext(Dispatchers.IO) { call("DELETE", "/api/admin/artists/$id/image"); Unit }

    suspend fun mergeArtists(from: Int, into: Int) = withContext(Dispatchers.IO) {
        call("POST", "/api/admin/artists/$from/merge", JSONObject().put("into_id", into)); Unit
    }

    /** Фото исполнителя с учётом версии: после смены фото администратором грузится новое. */
    suspend fun artistImageFile(id: Int, version: Long): File? = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "covers").apply { mkdirs() }
        val file = File(dir, "artist_${id}_$version.jpg")
        if (file.exists()) return@withContext file
        val base = store.url ?: return@withContext null
        try {
            val c = open("GET", "$base/api/artists/$id/image", store.token)
            try {
                if (c.responseCode == 200) {
                    c.inputStream.use { i -> file.outputStream().use { i.copyTo(it) } }
                    // старые версии фото этого исполнителя больше не нужны
                    dir.listFiles()?.filter { it.name.startsWith("artist_${id}_") && it != file }?.forEach { it.delete() }
                    file
                } else null
            } finally {
                c.disconnect()
            }
        } catch (e: IOException) {
            null
        }
    }

    // ---------- каталог ----------
    suspend fun tracks(): List<ServerTrack> = withContext(Dispatchers.IO) {
        val out = ArrayList<ServerTrack>()
        var offset = 0
        while (true) {
            ensureActive()
            val j = JSONObject(call("GET", "/api/tracks?limit=5000&offset=$offset"))
            val arr = j.getJSONArray("tracks")
            for (i in 0 until arr.length()) {
                val t = arr.getJSONObject(i)
                out += ServerTrack(
                    t.getString("id"), t.getString("title"), t.str("artist"), t.str("album"), t.str("genre"),
                    t.lng("year")?.toInt(), t.lng("duration_ms"), t.optLong("size"), t.lng("artist_id")?.toInt(),
                )
            }
            offset += arr.length()
            if (arr.length() == 0 || offset >= j.getInt("total")) break
        }
        out
    }

    suspend fun lyrics(id: String): String = withContext(Dispatchers.IO) {
        JSONObject(call("GET", "/api/tracks/$id/lyrics")).optString("text")
    }

    suspend fun updateTrack(id: String, title: String, artist: String?, album: String?) = withContext(Dispatchers.IO) {
        val body = JSONObject().put("title", title).put("artist", artist ?: "").put("album", album ?: "")
        call("PUT", "/api/admin/tracks/$id", body)
        Unit
    }

    // ---------- лайки ----------
    suspend fun likes(): List<ServerLike> = withContext(Dispatchers.IO) {
        val arr = JSONObject(call("GET", "/api/likes")).getJSONArray("likes")
        (0 until arr.length()).map {
            val l = arr.getJSONObject(it)
            ServerLike(l.getString("track_id"), l.getBoolean("liked"), l.getLong("at"))
        }
    }

    suspend fun putLike(trackId: String, liked: Boolean) = withContext(Dispatchers.IO) {
        call("PUT", "/api/likes/$trackId", JSONObject().put("liked", liked)); Unit
    }

    suspend fun deleteLike(trackId: String) = withContext(Dispatchers.IO) {
        call("DELETE", "/api/likes/$trackId"); Unit
    }

    // ---------- история ----------
    suspend fun recentHistory() = withContext(Dispatchers.IO) {
        val entries = JSONObject(call("GET", "/api/history/recent?limit=1000")).getJSONArray("history")
        List(entries.length()) {
            val e = entries.getJSONObject(it)
            com.wavemusic.data.model.ListeningHistory(
                trackId = SERVER_PREFIX + e.getString("track_id"),
                playedAt = e.getLong("played_at"), listenedMs = e.getLong("listened_ms"),
                skipped = e.optBoolean("skipped") || e.optInt("skipped") == 1
            )
        }
    }

    suspend fun postHistory(entries: List<JSONObject>) = withContext(Dispatchers.IO) {
        call("POST", "/api/history", JSONObject().put("entries", JSONArray(entries))); Unit
    }

    // ---------- плейлисты ----------
    suspend fun playlists(): List<ServerPlaylist> = withContext(Dispatchers.IO) {
        val arr = JSONObject(call("GET", "/api/playlists")).getJSONArray("playlists")
        (0 until arr.length()).map {
            val p = arr.getJSONObject(it)
            val ids = p.getJSONArray("track_ids")
            ServerPlaylist(p.getString("id"), p.getString("name"), p.str("description"), (0 until ids.length()).map { i -> ids.getString(i) })
        }
    }

    suspend fun putPlaylist(id: String, name: String, description: String?, trackIds: List<String>) =
        withContext(Dispatchers.IO) {
            val body = JSONObject().put("name", name).put("track_ids", JSONArray(trackIds))
            if (description != null) body.put("description", description)
            call("PUT", "/api/playlists/$id", body); Unit
        }

    suspend fun deletePlaylist(id: String) = withContext(Dispatchers.IO) { call("DELETE", "/api/playlists/$id"); Unit }

    // ---------- обложки и загрузка ----------
    suspend fun coverFile(id: String): File? = withContext(Dispatchers.IO) {
        val dir = File(context.filesDir, "covers").apply { mkdirs() }
        val file = File(dir, "srv_$id.jpg")
        if (file.exists()) return@withContext file
        val none = File(dir, "srv_$id.none")
        if (none.exists()) return@withContext null
        val base = store.url ?: return@withContext null
        try {
            val c = open("GET", "$base/api/tracks/$id/cover", store.token)
            try {
                when (c.responseCode) {
                    200 -> { c.inputStream.use { i -> file.outputStream().use { i.copyTo(it) } }; file }
                    404 -> { none.createNewFile(); null }
                    else -> null
                }
            } finally {
                c.disconnect()
            }
        } catch (e: IOException) {
            null
        }
    }

    suspend fun download(id: String, dest: File, onProgress: (Int) -> Unit) = withContext(Dispatchers.IO) {
        val base = store.url ?: throw ApiException(0, "Сервер не настроен")
        val c = open("GET", "$base/api/tracks/$id/stream", store.token)
        c.readTimeout = 60_000
        try {
            if (c.responseCode != 200) throw ApiException(c.responseCode, "Сервер не отдал файл")
            val total = c.contentLengthLong
            dest.parentFile?.mkdirs()
            val part = File(dest.path + ".part")
            c.inputStream.use { input ->
                part.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var read = 0L
                    var last = -1
                    while (true) {
                        ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val p = (read * 100 / total).toInt()
                            if (p != last) { last = p; onProgress(p) }
                        }
                    }
                }
            }
            if (!part.renameTo(dest)) throw IOException("Не удалось сохранить файл")
        } finally {
            c.disconnect()
        }
    }
}
