package com.wavemusic

import android.app.Application
import com.wavemusic.catalog.LocalCatalogProvider
import com.wavemusic.data.db.WaveDatabase
import com.wavemusic.data.net.NetworkMonitor
import com.wavemusic.data.model.ListeningHistory
import com.wavemusic.data.model.MusicSource
import com.wavemusic.player.PlayerController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class WaveApp : Application() {
    val db: WaveDatabase by lazy { WaveDatabase.create(this) }
    val network: NetworkMonitor by lazy { NetworkMonitor(this) }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val player: PlayerController by lazy {
        PlayerController(this) { trackId, listenedMs, skipped ->
            appScope.launch {
                // трек мог быть удалён из библиотеки — тогда запись просто не сохраняется
                runCatching {
                    db.historyDao().insert(ListeningHistory(trackId = trackId, listenedMs = listenedMs, skipped = skipped))
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        appScope.launch {
            db.sourceDao().insertIfAbsent(
                MusicSource(LocalCatalogProvider.SOURCE_ID, "Моя музыка", allowsOfflineStorage = true)
            )
            db.sourceDao().insertIfAbsent(
                MusicSource("wave_server", "Сервер Wave", allowsOfflineStorage = false)
            )
        }
    }
}
