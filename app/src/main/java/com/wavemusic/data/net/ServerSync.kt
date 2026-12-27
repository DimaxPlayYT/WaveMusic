package com.wavemusic.data.net

import android.content.Context
import androidx.room.withTransaction
import com.wavemusic.data.db.WaveDatabase
import com.wavemusic.data.model.Artist
import com.wavemusic.data.model.Favorite
import com.wavemusic.data.model.Playlist
import com.wavemusic.data.model.PlaylistTrack
import com.wavemusic.data.model.Track
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

const val SERVER_PREFIX = "srv:"
const val SERVER_COVER_PREFIX = "wave-server-cover:"
const val SERVER_ARTIST_PREFIX = "wave-server-artist:"
const val SERVER_ARTIST_ID = "srvA:"

/**
 * Синхронизация с сервером. Изменения (лайки, история, плейлисты) сначала пишутся в очередь на диске
 * (outbox) и отправляются, когда есть связь — поэтому офлайн-прослушивание не теряется.
 */
class ServerSync(
    private val ctx: Context,
    private val db: WaveDatabase,
    private val client: ServerClient,
    private val store: ServerStore,
) {
    private val outboxLock = Mutex()
    private val syncLock = Mutex()
    private val outbox = File(ctx.filesDir, "outbox.jsonl")

    private fun sid(trackId: String) = trackId.removePrefix(SERVER_PREFIX)
    private fun loggedIn() = store.session.value != null

    // ---------- очередь ----------
    private suspend fun enqueue(op: JSONObject) {
        if (!loggedIn()) return
        outboxLock.withLock { outbox.appendText(op.toString() + "\n") }
    }

    suspend fun enqueueHistory(trackId: String, playedAt: Long, listenedMs: Long, skipped: Boolean) {
        if (!trackId.startsWith(SERVER_PREFIX)) return
        enqueue(JSONObject().put("op", "history").put("track_id", sid(trackId)).put("played_at", playedAt)
            .put("listened_ms", listenedMs).put("skipped", skipped))
    }

    /** liked: true/false — лайк/дизлайк, null — снять оценку. */
    suspend fun enqueueLike(trackId: String, liked: Boolean?) {
        if (!trackId.startsWith(SERVER_PREFIX)) return
        val op = JSONObject().put("op", "like").put("track_id", sid(trackId))
        if (liked != null) op.put("liked", liked)
        enqueue(op)
    }

    suspend fun enqueuePlaylistPush(id: String) = enqueue(JSONObject().put("op", "playlist_push").put("id", id))
    suspend fun enqueuePlaylistDelete(id: String) = enqueue(JSONObject().put("op", "playlist_delete").put("id", id))

    suspend fun clearOutbox() = outboxLock.withLock { outbox.delete(); Unit }

    /** Отправляет накопленное. Останавливается на первой сетевой ошибке и оставляет остаток на потом. */
    suspend fun flush(): Boolean = outboxLock.withLock {
        if (!loggedIn() || !outbox.exists()) return@withLock true
        val ops = outbox.readLines().filter { it.isNotBlank() }.mapNotNull { runCatching { JSONObject(it) }.getOrNull() }
        var i = 0
        try {
            while (i < ops.size) {
                val op = ops[i]
                try {
                    when (op.getString("op")) {
                        "history" -> {
                            val batch = ArrayList<JSONObject>()
                            var j = i
                            while (j < ops.size && ops[j].getString("op") == "history" && batch.size < 500) {
                                batch += ops[j]; j++
                            }
                            client.postHistory(batch)
                            i = j
                            continue
                        }
                        "like" -> {
                            val id = op.getString("track_id")
                            if (op.has("liked")) client.putLike(id, op.getBoolean("liked")) else client.deleteLike(id)
                        }
                        "playlist_push" -> pushPlaylist(op.getString("id"))
                        "playlist_delete" -> client.deletePlaylist(op.getString("id"))
                    }
                } catch (e: ApiException) {
                    // 4xx (кроме входа/лимитов) — запись безнадёжна, пропускаем её; иначе остановка до следующего раза
                    val hopeless = e.code in 400..499 && e.code != 401 && e.code != 408 && e.code != 429
                    if (!hopeless) throw e
                }
                i++
            }
        } catch (e: Exception) {
            rewrite(ops.drop(i))
            return@withLock false
        }
        rewrite(emptyList())
        true
    }

    private fun rewrite(rest: List<JSONObject>) {
        if (rest.isEmpty()) outbox.delete()
        else outbox.writeText(rest.joinToString("\n", postfix = "\n") { it.toString() })
    }

    private suspend fun pushPlaylist(id: String) {
        val pl = db.playlistDao().get(id) ?: return
        val ids = db.playlistDao().entries(id).map { it.trackId }.filter { it.startsWith(SERVER_PREFIX) }.map { sid(it) }
        client.putPlaylist(id, pl.name, pl.description, ids)
    }

    // ---------- полная синхронизация ----------
    /** Возвращает число треков на сервере. */
    suspend fun syncAll(): Int = syncLock.withLock {
        flush()
        val n = syncLibrary()
        try { syncArtists() } catch (e: ApiException) { if (e.code != 404) throw e }
        syncLikes()
        syncPlaylists()
        restoreListening()
        flush()
        n
    }

    // Не восстанавливаем историю поверх существующей или после осознанной очистки.
    private val resumePrefs = ctx.getSharedPreferences("wave_history_resume", Context.MODE_PRIVATE)

    fun markHistoryCleared() {
        resumePrefs.edit().putBoolean("skip", true).apply()
    }

    private suspend fun restoreListening() = withContext(Dispatchers.IO) {
        if (resumePrefs.getBoolean("skip", false)) return@withContext
        if (db.historyDao().events(1).isNotEmpty()) return@withContext
        val valid = db.trackDao().serverTrackIds().toHashSet()
        if (valid.isEmpty()) return@withContext
        val rows = client.recentHistory().filter { it.trackId in valid }
            .distinctBy { it.trackId to it.playedAt }
        if (rows.isNotEmpty()) db.withTransaction {
            if (!resumePrefs.getBoolean("skip", false) && db.historyDao().events(1).isEmpty()) {
                db.historyDao().insertAll(rows)
            }
        }
    }

    private suspend fun syncLibrary(): Int = withContext(Dispatchers.IO) {
        val remote = client.tracks()
        val dao = db.trackDao()
        remote.chunked(500).forEach { chunk ->
            val tracks = chunk.map {
                Track(
                    id = SERVER_PREFIX + it.id, title = it.title, artistName = it.artist, albumTitle = it.album,
                    genre = it.genre, year = it.year, durationMs = it.durationMs,
                    coverUri = SERVER_COVER_PREFIX + it.id, artistId = it.artistId?.let { a -> SERVER_ARTIST_ID + a },
                    sourceId = "server", sourceUri = "wave-server:${it.id}", availableOffline = false,
                )
            }
            val res = dao.insertAll(tracks)
            tracks.forEachIndexed { i, t ->
                if (res[i] == -1L) dao.updateServerMeta(t.id, t.title, t.artistName, t.albumTitle, t.genre, t.year, t.durationMs, t.searchKey, t.artistId)
            }
        }
        val keep = remote.map { SERVER_PREFIX + it.id }.toHashSet()
        val stale = dao.serverTrackIds().filter { it !in keep }
        stale.chunked(400).forEach { dao.deleteByIds(it) }
        stale.forEach { File(ctx.filesDir, "downloads/${sid(it)}.bin").delete() }
        remote.size
    }

    private suspend fun syncArtists() = withContext(Dispatchers.IO) {
        val remote = client.artists()
        val dao = db.artistDao()
        dao.upsertAll(remote.map {
            Artist(
                id = SERVER_ARTIST_ID + it.id, name = it.name,
                imageUri = it.imageVersion?.let { v -> "$SERVER_ARTIST_PREFIX${it.id}:$v" },
                bio = it.bio, updatedAt = System.currentTimeMillis(),
            )
        })
        val keep = remote.map { SERVER_ARTIST_ID + it.id }.toHashSet()
        dao.ids().filter { it !in keep }.chunked(400).forEach { dao.deleteByIds(it) }
    }

    private suspend fun syncLikes() = withContext(Dispatchers.IO) {
        val remote = client.likes().associateBy { it.trackId }
        val existing = db.trackDao().serverTrackIds().toHashSet()
        val fav = db.favoriteDao()
        val local = fav.all().filter { it.trackId.startsWith(SERVER_PREFIX) }.associateBy { sid(it.trackId) }
        for ((id, l) in local) {
            val r = remote[id]
            if (r == null || l.likedAt > r.at) client.putLike(id, l.liked)
        }
        for ((id, r) in remote) {
            val l = local[id]
            if ((l == null || r.at > l.likedAt) && (SERVER_PREFIX + id) in existing) {
                fav.set(Favorite(SERVER_PREFIX + id, r.at, r.liked))
            }
        }
    }

    private suspend fun syncPlaylists() = withContext(Dispatchers.IO) {
        val remote = client.playlists()
        val pdao = db.playlistDao()
        val existing = db.trackDao().serverTrackIds().toHashSet()
        val local = pdao.all()
        val localIds = local.map { it.id }.toSet()
        for (rp in remote) {
            if (rp.id in localIds) continue
            pdao.upsert(Playlist(rp.id, rp.name, rp.description))
            rp.trackIds.map { SERVER_PREFIX + it }.filter { it in existing }
                .forEachIndexed { i, tid -> pdao.addTrack(PlaylistTrack(rp.id, tid, i)) }
        }
        val remoteIds = remote.map { it.id }.toSet()
        for (lp in local) if (lp.id !in remoteIds) pushPlaylist(lp.id)
    }
}
