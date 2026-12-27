package com.wavemusic.player

import android.content.Context
import android.os.Handler
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import java.io.File
import kotlin.math.cos
import kotlin.math.sin

internal object PlaybackOptions {
    @Volatile var kbps = 0
    @Volatile var seconds = 0
    @Volatile var stopAfterTrack = false
}

@UnstableApi
internal class Crossfade(
    private val context: Context,
    private val main: ExoPlayer,
    private val create: () -> ExoPlayer,
) : Player.Listener, Runnable {
    private val handler = Handler(main.applicationLooper)
    private var preview: ExoPlayer? = null
    private var nextId: String? = null
    private var gain = 1f
    private var failed = false

    init {
        main.addListener(this)
        handler.post(this)
    }

    private fun local(item: MediaItem): Boolean {
        val uri = item.localConfiguration?.uri ?: return false
        return when (uri.scheme) {
            "content", "file" -> true
            "wave-server" -> File(context.filesDir, "downloads/" + uri.schemeSpecificPart + ".bin").isFile
            else -> false
        }
    }

    private fun reset() {
        val other = preview ?: return
        preview = null
        nextId = null
        other.release()
        main.volume = gain
    }

    override fun run() {
        val span = PlaybackOptions.seconds * 1000L
        val remaining = main.duration - main.currentPosition
        val index = main.nextMediaItemIndex
        val eligible = span > 0 && main.isPlaying && !PlaybackOptions.stopAfterTrack &&
            main.repeatMode != Player.REPEAT_MODE_ONE && main.duration > 2 * span &&
            remaining in 1..(span + 1500L) && index in 0 until main.mediaItemCount
        if (!eligible || failed) {
            reset()
            handler.postDelayed(this, if (span == 0L || !main.isPlaying) 800L else 240L)
            return
        }
        val next = main.getMediaItemAt(index)
        if (nextId != next.mediaId) reset()
        if (preview == null && local(next) && main.currentMediaItem?.let(::local) == true) {
            gain = main.volume
            nextId = next.mediaId
            val other = create()
            preview = other
            other.volume = 0f
            other.setMediaItem(next)
            other.prepare()
        }
        val other = preview
        if (other != null && (other.playerError != null ||
            (other.duration > 0 && other.duration <= span * 2))) {
            failed = true
            reset()
        } else if (other != null && remaining <= span && other.playbackState == Player.STATE_READY) {
            if (!other.playWhenReady) other.play()
            val phase = (1.0 - remaining.toDouble() / span) * Math.PI / 2
            main.volume = gain * cos(phase).toFloat()
            other.volume = gain * sin(phase).toFloat()
        }
        handler.postDelayed(this, if (preview != null) 40L else 300L)
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val played = if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO && nextId == mediaItem?.mediaId)
            preview?.currentPosition ?: 0L else 0L
        failed = false
        reset()
        if (played > 0L) main.seekTo(played)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (!isPlaying) reset()
    }

    override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) reset()
    }

    fun close() {
        handler.removeCallbacks(this)
        main.removeListener(this)
        reset()
    }
}
