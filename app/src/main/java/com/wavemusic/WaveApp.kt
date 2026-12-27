package com.wavemusic

import android.app.Application
import com.wavemusic.catalog.LocalCatalogProvider
import com.wavemusic.data.SettingsStore
import com.wavemusic.data.db.WaveDatabase
import com.wavemusic.data.model.ListeningHistory
import com.wavemusic.data.model.MusicSource
import com.wavemusic.data.net.Downloads
import com.wavemusic.data.net.NetworkMonitor
import com.wavemusic.data.net.ServerClient
import com.wavemusic.data.net.ServerStore
import com.wavemusic.data.net.ServerSync
import com.wavemusic.player.AudioFx
import com.wavemusic.player.EqConfig
import com.wavemusic.player.PlayerController
import com.wavemusic.ui.components.CoverCache
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WaveApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val db: WaveDatabase by lazy { WaveDatabase.create(this) }
    val settings: SettingsStore by lazy { SettingsStore(this) }
    val network: NetworkMonitor by lazy { NetworkMonitor(this) }
    val serverStore: ServerStore by lazy { ServerStore(this) }
    val serverClient: ServerClient by lazy { ServerClient(this, serverStore) }
    val sync: ServerSync by lazy { ServerSync(this, db, serverClient, serverStore) }

    val earlySkips = kotlinx.coroutines.flow.MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val player: PlayerController by lazy {
        PlayerController(this) { trackId, listenedMs, skipped ->
            appScope.launch {
                val playedAt = System.currentTimeMillis()
                // трек мог быть удалён из библиотеки — тогда запись просто не сохраняется
                runCatching {
                    db.historyDao().insert(ListeningHistory(trackId = trackId, playedAt = playedAt, listenedMs = listenedMs, skipped = skipped))
                }
                if (skipped && listenedMs < 15_000L) earlySkips.tryEmit(Unit)
                // серверные треки: событие попадает в очередь отправки и уходит, когда есть связь
                runCatching {
                    sync.enqueueHistory(trackId, playedAt, listenedMs, skipped)
                    if (network.online.value) sync.flush()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        CoverCache.remote = { id -> serverClient.coverFile(id) }
        CoverCache.remoteArtist = { key ->
            val parts = key.split(':')
            val id = parts.getOrNull(0)?.toIntOrNull()
            val version = parts.getOrNull(1)?.toLongOrNull()
            if (id == null || version == null) null else serverClient.artistImageFile(id, version)
        }
        Downloads.createChannel(this)
        appScope.launch {
            settings.flow.collect {
                AudioFx.desired.value = EqConfig(it.eqEnabled, it.eqLevels)
                com.wavemusic.player.PlaybackOptions.seconds = it.crossfade
                com.wavemusic.player.PlaybackOptions.kbps = it.streamRate
            }
        }
        appScope.launch { AudioFx.desired.collect { AudioFx.apply(it) } }
        appScope.launch {
            db.sourceDao().insertIfAbsent(
                MusicSource(LocalCatalogProvider.SOURCE_ID, "Моя музыка", allowsOfflineStorage = true)
            )
        }
    }
}
