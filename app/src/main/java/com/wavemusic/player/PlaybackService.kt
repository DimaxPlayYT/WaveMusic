package com.wavemusic.player

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.ResolvingDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.wavemusic.data.net.ServerStore
import java.io.File
import java.io.IOException

/**
 * Превращает адрес wave-server:<id> в скачанный файл (офлайн) или запрос к серверу с токеном.
 * Токен и адрес читаются при каждом запросе, поэтому смена аккаунта действует сразу.
 */
@UnstableApi
class ServerResolver(private val context: Context, private val store: ServerStore) : ResolvingDataSource.Resolver {
    override fun resolveDataSpec(dataSpec: DataSpec): DataSpec {
        val uri = dataSpec.uri
        if (uri.scheme != "wave-server") return dataSpec
        val id = uri.schemeSpecificPart
        val local = File(context.filesDir, "downloads/$id.bin")
        if (local.exists()) return dataSpec.buildUpon().setUri(Uri.fromFile(local)).build()
        val base = store.url ?: throw IOException("Сервер не настроен")
        val token = store.token ?: throw IOException("Нет входа на сервер")
        val rate = PlaybackOptions.kbps
        val query = if (rate == 0) "" else "?kbps=$rate"
        return dataSpec.buildUpon()
            .setUri(Uri.parse("$base/api/tracks/$id/stream$query"))
            .setHttpRequestHeaders(mapOf("Authorization" to "Bearer $token"))
            .build()
    }
}

/**
 * Служба фонового воспроизведения. Media3 сама создаёт уведомление с управлением,
 * экран блокировки и Bluetooth/гарнитурные кнопки работают через MediaSession.
 */
@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private var crossfade: Crossfade? = null

    override fun onCreate() {
        super.onCreate()
        val http = DefaultHttpDataSource.Factory().setConnectTimeoutMs(15_000).setReadTimeoutMs(30_000)
        val upstream = DefaultDataSource.Factory(this, http)
        val factory = ResolvingDataSource.Factory(upstream, ServerResolver(applicationContext, (application as com.wavemusic.WaveApp).serverStore))
        val player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(true) // пауза при отключении наушников
            .setWakeMode(C.WAKE_MODE_NETWORK)  // не засыпать при выключенном экране, в том числе при стриминге
            .build()
        AudioFx.attach(player.audioSessionId)
        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) = AudioFx.attach(audioSessionId)
        })
        crossfade = Crossfade(this, player) {
            ExoPlayer.Builder(this).setMediaSourceFactory(DefaultMediaSourceFactory(factory))
                .setAudioAttributes(player.audioAttributes, false).build()
        }
        session = MediaSession.Builder(this, player).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = session?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        crossfade?.close()
        crossfade = null
        AudioFx.attach(0)
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}
