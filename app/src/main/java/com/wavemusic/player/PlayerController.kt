package com.wavemusic.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.wavemusic.data.model.Track
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.File

data class QueueItem(val id: String, val title: String, val artist: String?, val cover: String?)

data class PlayerUiState(
    val queue: List<QueueItem> = emptyList(),
    val currentIndex: Int = -1,
    val isPlaying: Boolean = false,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val durationMs: Long = 0,
    val error: String? = null,
    /** Трек, который не удалось воспроизвести (файл перемещён/удалён) — для предложения указать файл заново. */
    val errorTrackId: String? = null,
) {
    val current: QueueItem? get() = queue.getOrNull(currentIndex)
}

/**
 * Мост между интерфейсом и PlaybackService через MediaController.
 * Заодно считает время реального прослушивания и сообщает о нём через onHistory(trackId, listenedMs, skipped).
 */
class PlayerController(
    context: Context,
    private val onHistory: (String, Long, Boolean) -> Unit,
) {
    private val appContext = context.applicationContext
    private val _state = MutableStateFlow(PlayerUiState())
    val state: StateFlow<PlayerUiState> = _state.asStateFlow()

    private val snapshot = appContext.getSharedPreferences("playback_resume", Context.MODE_PRIVATE)
    private var controller: MediaController? = null
    private var selectionMade = false
    private var lastSavedQueue: List<QueueItem>? = null

    fun checkpoint() {
        val c = controller ?: return
        val active = c.currentMediaItem ?: return
        val idx = c.currentMediaItemIndex
        if (cachedQueue.getOrNull(idx)?.id != active.mediaId) return
        val edit = snapshot.edit().putInt("index", idx).putLong("position", c.currentPosition.coerceAtLeast(0))
            .putBoolean("shuffle", c.shuffleModeEnabled).putInt("repeat", c.repeatMode)
        if (lastSavedQueue !== cachedQueue) {
            edit.putString("ids", org.json.JSONArray(cachedQueue.map { it.id }).toString())
            lastSavedQueue = cachedQueue
        }
        edit.apply()
    }

    /** Только идентификаторы из локальной БД, без адресов, ключей и автозапуска. */
    suspend fun restore(resolve: suspend (List<String>) -> List<Track?>): Boolean {
        val raw = snapshot.getString("ids", null) ?: return false
        val ids = runCatching {
            val a = org.json.JSONArray(raw)
            List(a.length().coerceAtMost(501)) { a.getString(it) }
        }.getOrNull() ?: return false
        val idx = snapshot.getInt("index", 0)
        if (idx !in ids.indices || selectionMade) return false
        val found = resolve(ids)
        val restored = found.filterNotNull()
        if (restored.isEmpty() || selectionMade || controller?.currentMediaItem != null) return false
        val start = found.take(idx).count { it != null }.coerceAtMost(restored.lastIndex)
        val position = if (found[idx] != null) snapshot.getLong("position", 0L) else 0L
        val repeat = snapshot.getInt("repeat", 0).coerceIn(0, 2)
        val shuffle = snapshot.getBoolean("shuffle", false)
        withController { c ->
            if (!selectionMade && c.mediaItemCount == 0) {
                c.playWhenReady = false
                c.setMediaItems(restored.map { it.toMediaItem() }, start, position)
                c.shuffleModeEnabled = shuffle
                c.repeatMode = repeat
            }
        }
        return true
    }

    fun forgetQueue() {
        selectionMade = true
        lastSavedQueue = null
        snapshot.edit().clear().apply()
        withController { it.clearMediaItems() }
    }
    private val pending = mutableListOf<(MediaController) -> Unit>()
    private var cachedQueue: List<QueueItem> = emptyList()

    // --- учёт прослушивания ---
    private var curId: String? = null
    private var accumulated = 0L
    private var playStart = 0L

    private fun now() = SystemClock.elapsedRealtime()

    private fun flush(skipped: Boolean) {
        val id = curId ?: return
        val listened = accumulated + if (playStart > 0) now() - playStart else 0L
        accumulated = 0L
        if (playStart > 0) playStart = now()
        if (listened >= 1_000) onHistory(id, listened, skipped)
    }

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            if (isPlaying) playStart = now()
            else if (playStart > 0) { accumulated += now() - playStart; playStart = 0 }
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            flush(skipped = reason == Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
            curId = mediaItem?.mediaId
            accumulated = 0L
            playStart = if (controller?.isPlaying == true) now() else 0L
            _state.update { it.copy(error = null, errorTrackId = null) }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) flush(skipped = false)
        }

        override fun onEvents(player: Player, events: Player.Events) {
            refresh(player, rebuildQueue = events.contains(Player.EVENT_TIMELINE_CHANGED))
            if (player.mediaItemCount > 0) checkpoint()
            else if (events.contains(Player.EVENT_TIMELINE_CHANGED) && selectionMade) snapshot.edit().clear().apply()
        }

        override fun onPlayerError(error: PlaybackException) {
            val id = controller?.currentMediaItem?.mediaId
            _state.update {
                it.copy(
                    error = "Не удалось воспроизвести файл. Возможно, он перемещён или удалён.",
                    errorTrackId = id,
                )
            }
        }
    }

    init {
        val token = SessionToken(appContext, ComponentName(appContext, PlaybackService::class.java))
        val future = MediaController.Builder(appContext, token).buildAsync()
        future.addListener({
            val c = future.get()
            controller = c
            curId = c.currentMediaItem?.mediaId
            if (c.isPlaying) playStart = now()
            c.addListener(listener)
            refresh(c, rebuildQueue = true)
            pending.forEach { it(c) }
            pending.clear()
        }, ContextCompat.getMainExecutor(appContext))
    }

    private fun refresh(p: Player, rebuildQueue: Boolean) {
        if (rebuildQueue) {
            cachedQueue = (0 until p.mediaItemCount).map { i ->
                val m = p.getMediaItemAt(i)
                QueueItem(
                    id = m.mediaId,
                    title = m.mediaMetadata.title?.toString() ?: "Без названия",
                    artist = m.mediaMetadata.artist?.toString(),
                    cover = m.mediaMetadata.extras?.getString("cover") ?: m.mediaMetadata.artworkUri?.path,
                )
            }
        }
        _state.update {
            it.copy(
                queue = cachedQueue,
                currentIndex = if (cachedQueue.isEmpty()) -1 else p.currentMediaItemIndex,
                isPlaying = p.isPlaying,
                shuffle = p.shuffleModeEnabled,
                repeatMode = p.repeatMode,
                durationMs = p.duration.takeIf { d -> d != C.TIME_UNSET } ?: 0L,
            )
        }
    }

    private fun withController(block: (MediaController) -> Unit) {
        val c = controller
        if (c != null) block(c) else pending += block
    }

    /** Файл обложки для уведомления: свой для локальных, из кэша для серверных. */
    private fun Track.artworkFile(): File? {
        val c = coverUri ?: return null
        val f = if (c.startsWith("wave-server-cover:")) File(appContext.filesDir, "covers/srv_${c.removePrefix("wave-server-cover:")}.jpg") else File(c)
        return f.takeIf { it.exists() }
    }

    private fun Track.toMediaItem(): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setUri(sourceUri)
        .setMediaMetadata(
            MediaMetadata.Builder()
                .setTitle(title)
                .setArtist(artistName)
                .setAlbumTitle(albumTitle)
                .setArtworkUri(artworkFile()?.let { Uri.fromFile(it) })
                .setExtras(Bundle().apply { putString("cover", coverUri) })
                .build()
        )
        .build()

    /** Запустить очередь. Окно до 500 треков вокруг выбранного, чтобы не перегружать IPC. */
    fun play(tracks: List<Track>, startIndex: Int) {
        if (tracks.isEmpty()) return
        selectionMade = true
        val from = (startIndex - 100).coerceAtLeast(0)
        val to = (from + 500).coerceAtMost(tracks.size)
        val window = tracks.subList(from, to)
        withController { c ->
            c.setMediaItems(window.map { it.toMediaItem() }, startIndex - from, 0L)
            c.prepare()
            c.play()
        }
    }

    /** Очередь «Моей волны»: без перемешивания и повтора, чтобы порядок задавал алгоритм. */
    fun playWave(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        selectionMade = true
        withController { c ->
            c.shuffleModeEnabled = false
            c.repeatMode = Player.REPEAT_MODE_OFF
            c.setMediaItems(tracks.map { it.toMediaItem() }, 0, 0L)
            c.prepare()
            c.play()
        }
    }

    /** Дополняет очередь волны; уже прослушанный хвост обрезается, чтобы очередь не росла бесконечно. */
    fun append(tracks: List<Track>) {
        if (tracks.isEmpty()) return
        withController { c ->
            val idx = c.currentMediaItemIndex
            if (idx > 40) c.removeMediaItems(0, idx - 20)
            c.addMediaItems(tracks.map { it.toMediaItem() })
        }
    }

    fun replaceUpcoming(tracks: List<Track>) = withController { c ->
        if (c.currentMediaItem != null) {
            val from = c.currentMediaItemIndex + 1
            c.replaceMediaItems(from, c.mediaItemCount, tracks.map { it.toMediaItem() })
        }
    }

    fun pause() = withController { it.pause() }

    fun clearError() = _state.update { it.copy(error = null, errorTrackId = null) }

    fun togglePlay() = withController { c ->
        if (c.isPlaying) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            c.play()
        }
    }

    fun next() = withController { c ->
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.seekToNextMediaItem()
    }

    fun previous() = withController { c ->
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.seekToPreviousMediaItem()
    }

    fun seekTo(ms: Long) = withController { it.seekTo(ms) }

    fun toggleShuffle() = withController { it.shuffleModeEnabled = !it.shuffleModeEnabled }

    /** выкл → повтор очереди → повтор трека */
    fun cycleRepeat() = withController {
        it.repeatMode = when (it.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun jumpTo(index: Int) = withController { c ->
        c.seekTo(index, 0L)
        if (c.playbackState == Player.STATE_IDLE) c.prepare()
        c.play()
    }

    fun removeFromQueue(index: Int) = withController {
        if (index in 0 until it.mediaItemCount) {
            selectionMade = true
            it.removeMediaItem(index)
        }
    }

    fun position(): Long = controller?.currentPosition ?: 0L
}
