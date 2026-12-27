package com.wavemusic.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.wavemusic.WaveApp
import com.wavemusic.data.AppSettings
import com.wavemusic.data.FolderStore
import com.wavemusic.data.ThemeMode
import com.wavemusic.data.model.Artist
import com.wavemusic.data.model.Download
import com.wavemusic.data.model.Favorite
import com.wavemusic.data.model.Playlist
import com.wavemusic.data.model.PlaylistTrack
import com.wavemusic.data.model.Track
import com.wavemusic.data.net.AdminStats
import com.wavemusic.data.net.AdminUser
import com.wavemusic.data.net.ApiException
import com.wavemusic.data.net.DownloadStatus
import com.wavemusic.data.net.Downloads
import com.wavemusic.localmusic.LocalImporter
import com.wavemusic.recommendations.AggStat
import com.wavemusic.recommendations.PlayEvent
import com.wavemusic.recommendations.Seed
import com.wavemusic.recommendations.Shelf
import com.wavemusic.recommendations.ShelfBuilder
import com.wavemusic.recommendations.StatsBuilder
import com.wavemusic.recommendations.TrackStats
import com.wavemusic.recommendations.hourBucket
import com.wavemusic.recommendations.WaveRecommender
import com.wavemusic.player.AudioFx
import com.wavemusic.player.EqConfig
import com.wavemusic.player.PlayerUiState
import com.wavemusic.ui.components.CoverCache
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID

/** Какого исполнителя открыть: id — у исполнителей сервера (карточка), null — у локальных (по имени). */
data class ArtistKey(val id: String?, val name: String)

data class ProfileStats(
    val topArtists: List<Pair<String, Long>>,
    val topTracks: List<Pair<Track, Int>>,
    val totalMs: Long,
    val plays: Int,
)

enum class WaveMood(val label: String, val exploreRatio: Double) {
    Familiar("Знакомое", 0.10),
    Balanced("Баланс", 0.25),
    Discover("Новое", 0.50),
}

sealed interface UiDialog {
    data class AddToPlaylist(val trackId: String) : UiDialog
    data class EditTrack(val track: Track) : UiDialog
    data class RemoveTrack(val track: Track) : UiDialog
    data class EditPlaylist(val playlist: Playlist?, val addTrackId: String? = null) : UiDialog
}

@OptIn(ExperimentalCoroutinesApi::class)
class WaveViewModel(private val app: Application) : AndroidViewModel(app) {
    private val waveApp = app as WaveApp
    private val db = waveApp.db
    val player = waveApp.player
    private val importer = LocalImporter(app, db.trackDao())
    private val folderStore = FolderStore(app)
    private val client = waveApp.serverClient
    private val serverStore = waveApp.serverStore
    private val sync = waveApp.sync
    private val settingsStore = waveApp.settings

    private fun <T> Flow<T>.state(initial: T) =
        stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), initial)

    val tracks: StateFlow<List<Track>> = db.trackDao().observeAll().state(emptyList())
    val tracksCount: StateFlow<Int> = db.trackDao().observeCount().state(0)
    val likedCount: StateFlow<Int> = db.favoriteDao().observeLikedCount().state(0)
    val historyCount: StateFlow<Int> = db.historyDao().observeCount().state(0)
    val likedIds: StateFlow<Set<String>> = db.favoriteDao().observeLikedIds().map { it.toSet() }.state(emptySet())
    val likedTracks: StateFlow<List<Track>> = db.favoriteDao().observeLikedTracks().state(emptyList())
    val recentTracks: StateFlow<List<Track>> = db.historyDao().observeRecentTracks().state(emptyList())
    val frequentTracks: StateFlow<List<Track>> = db.historyDao().observeFrequentTracks().state(emptyList())
    val playlists: StateFlow<List<Playlist>> = db.playlistDao().observeAll().state(emptyList())
    val playlistCounts: StateFlow<Map<String, Int>> =
        db.playlistDao().observeCounts().map { l -> l.associate { it.playlistId to it.cnt } }.state(emptyMap())
    val playlistCovers = db.playlistDao().observeArtwork().map { rows ->
        rows.groupBy { it.playlistId }.mapValues { it.value.first().coverUri }
    }.flowOn(Dispatchers.Default).state(emptyMap())
    val folders: StateFlow<Set<String>> = folderStore.folders.state(emptySet())

    val openPlaylistId = MutableStateFlow<String?>(null)
    val playlistTracks: StateFlow<List<Track>> = openPlaylistId.flatMapLatest { id ->
        if (id == null) emptyFlow() else db.playlistDao().observeTracks(id)
    }.state(emptyList())

    val dislikedIds: StateFlow<Set<String>> = db.favoriteDao().observeDislikedIds().map { it.toSet() }.state(emptySet())

    // ---------- настройки и статистика ----------
    val settings: StateFlow<AppSettings> = settingsStore.flow.state(AppSettings())
    val eqInfo = AudioFx.info

    val profileStats: StateFlow<ProfileStats> =
        combine(db.trackDao().observeAll(), db.historyDao().observeStats()) { all, stats ->
            val byId = all.associateBy { it.id }
            val artistMs = HashMap<String, Long>()
            var total = 0L
            var plays = 0
            for (st in stats) {
                total += st.listened
                plays += st.plays
                val artist = byId[st.trackId]?.artistName ?: continue
                artistMs.merge(artist, st.listened) { x, y -> x + y }
            }
            ProfileStats(
                topArtists = artistMs.entries.sortedByDescending { it.value }.take(5).map { it.key to it.value },
                topTracks = stats.sortedByDescending { it.plays }.take(5).mapNotNull { st -> byId[st.trackId]?.let { it to st.plays } },
                totalMs = total,
                plays = plays,
            )
        }.flowOn(Dispatchers.Default).state(ProfileStats(emptyList(), emptyList(), 0L, 0))

    // таймер сна
    val sleepRemainingMs = MutableStateFlow<Long?>(null)
    val sleepEndOfTrack = MutableStateFlow(false)
    private var sleepJob: Job? = null
    val showSleepDialog = MutableStateFlow(false)

    // администрирование
    val adminStats = MutableStateFlow<AdminStats?>(null)
    val adminUsers = MutableStateFlow<List<AdminUser>>(emptyList())
    val adminMessage = MutableStateFlow<String?>(null)

    // ---------- сервер и загрузки ----------
    val serverSession = serverStore.session
    val lastServerUrl: String get() = serverStore.url ?: ""
    val lastServerUser: String get() = serverStore.lastUsername
    val serverBusy = MutableStateFlow(false)
    val serverMessage = MutableStateFlow<String?>(null)

    val downloads: StateFlow<List<Download>> = db.downloadDao().observeAll().state(emptyList())
    val downloadedTracks: StateFlow<List<Track>> = db.downloadDao().observeDoneTracks().state(emptyList())
    val downloadedIds: StateFlow<Set<String>> =
        db.downloadDao().observeAll().map { l -> l.filter { it.status == "DONE" }.map { it.trackId }.toSet() }.state(emptySet())
    val downloadProgress: StateFlow<Map<String, Int>> = DownloadStatus.progress

    // ---------- исполнители ----------
    val artists: StateFlow<List<Artist>> = db.artistDao().observeAll().state(emptyList())
    val openArtist = MutableStateFlow<ArtistKey?>(null)
    val artistMessage = MutableStateFlow<String?>(null)

    val query = MutableStateFlow("")
    val searchResults: StateFlow<List<Track>> = query.flatMapLatest { q ->
        if (q.isBlank()) kotlinx.coroutines.flow.flowOf(emptyList<Track>()) else kotlinx.coroutines.flow.flow {
            delay(140)
            db.trackDao().observeAll().collect { all ->
                emit(withContext(Dispatchers.Default) { com.wavemusic.catalog.TrackSearch.find(all, q) })
            }
        }
    }.state(emptyList())

    val importMessage = MutableStateFlow<String?>(null)
    val dialog = MutableStateFlow<UiDialog?>(null)

    // ---------- воспроизведение ----------
    fun play(list: List<Track>, index: Int) {
        if (isOnline.value) { stopWave(); player.play(list, index); return }
        // без интернета в очередь попадают только локальные и скачанные треки
        val tapped = list.getOrNull(index) ?: return
        if (!tapped.availableOffline) {
            importMessage.value = "Нет интернета — этот трек не скачан"
            return
        }
        val playable = list.filter { it.availableOffline }
        stopWave()
        player.play(playable, playable.indexOfFirst { it.id == tapped.id })
    }

    // ---------- Моя волна ----------
    private val recommender = WaveRecommender()
    val waveActive = MutableStateFlow(false)
    val waveMood = MutableStateFlow(WaveMood.Balanced)
    val waveTitle = MutableStateFlow("Моя волна")
    @Volatile private var waveSeed: Seed? = null
    val shelves = MutableStateFlow<List<Shelf>>(emptyList())
    private val shelfBuilder = ShelfBuilder(recommender)
    val isOnline: StateFlow<Boolean> = waveApp.network.online
    private val radioPrefs = app.getSharedPreferences("radio_mode", android.content.Context.MODE_PRIVATE)
    private var radioJob: Job? = null
    private var refillJob: Job? = null

    private fun stopWave() {
        waveActive.value = false
        radioPrefs.edit().clear().apply()
        radioJob?.cancel()
        refillJob?.cancel()
    }

    init {
        viewModelScope.launch {
            val restored = player.restore { ids ->
                withContext(Dispatchers.IO) {
                    val byId = db.trackDao().getAll().associateBy { it.id }
                    ids.map { id -> byId[id]?.takeIf { isOnline.value || it.availableOffline } }
                }
            }
            if (restored && radioPrefs.contains("name")) {
                waveTitle.value = radioPrefs.getString("name", null) ?: "Моя волна"
                val artists = radioPrefs.getStringSet("artists", null).orEmpty().toSet()
                val songs = radioPrefs.getStringSet("songs", null).orEmpty().toSet()
                waveSeed = if (artists.isEmpty() && songs.isEmpty()) null else Seed(artists, songs)
                waveActive.value = true
                maybeRefill(player.state.value)
            }
            while (true) {
                delay(15_000)
                if (player.state.value.isPlaying) player.checkpoint()
            }
        }
        viewModelScope.launch { waveApp.earlySkips.collect { tune() } }
        // автопродолжение: когда в очереди волны остаётся мало треков, дополняем её
        viewModelScope.launch {
            player.state.collect { st -> if (waveActive.value) maybeRefill(st) }
        }
    }

    init {
        // подборки пересобираются, когда меняется библиотека или появляется/пропадает интернет
        viewModelScope.launch {
            combine(tracksCount, isOnline, likedIds, dislikedIds) { n, _, _, _ -> n }.collectLatest { n ->
                if (n > 0) { delay(800); shelves.value = withContext(Dispatchers.Default) { buildShelves() } }
                else shelves.value = emptyList()
            }
        }
    }

    init {
        viewModelScope.launch { isOnline.collect { tune() } }
        // сохранённое настроение волны и тихая синхронизация при запуске
        viewModelScope.launch {
            WaveMood.entries.getOrNull(settingsStore.flow.first().defaultMood)?.let { waveMood.value = it }
        }
        viewModelScope.launch {
            if (serverStore.session.value != null && waveApp.network.online.value) syncSilently()
        }
    }

    private fun maybeRefill(st: PlayerUiState) {
        if (refillJob?.isActive == true || st.current == null || st.queue.size - st.currentIndex > 4) return
        refillJob = viewModelScope.launch {
            val batch = buildWave(12, emptySet(), st.queue.takeLast(30).map { it.id })
            if (waveActive.value && player.state.value.queue == st.queue && batch.isNotEmpty()) {
                player.append(batch)
            }
        }
    }

    /** Пересчитываем будущее, сохраняя текущую песню и позицию. */
    private fun tune() {
        if (!waveActive.value) return
        refillJob?.cancel()
        refillJob = viewModelScope.launch {
            delay(150)
            val st = player.state.value
            val id = st.current?.id ?: return@launch
            val past = st.queue.take(st.currentIndex + 1).takeLast(30).map { it.id }
            val next = buildWave(12, setOf(id), past)
            if (waveActive.value && player.state.value.current?.id == id) {
                player.replaceUpcoming(next)
            } else if (waveActive.value) {
                refillJob = null
                maybeRefill(player.state.value)
            }
        }
    }

    private class Signals(val stats: Map<String, TrackStats>, val neighbors: Map<String, Map<String, Int>>)

    /** История, оценки и плейлисты → сигналы для рекомендаций (с затуханием, временем суток и «соседями»). */
    private suspend fun loadSignals(all: List<Track>): Signals = withContext(Dispatchers.IO) {
        val agg = db.historyDao().stats().map { AggStat(it.trackId, it.plays, it.skips, it.listened, it.lastPlayed) }
        val events = db.historyDao().events(5000).map { PlayEvent(it.trackId, it.playedAt, it.listenedMs, it.skipped) }
        val favs = db.favoriteDao().all().associate { it.trackId to it.liked }
        val playlistCounts = db.playlistDao().membership().associate { it.trackId to it.c }
        val (stats, neighbors) = StatsBuilder.build(all, agg, events, favs, playlistCounts)
        Signals(stats, neighbors)
    }

    /** Без интернета в кандидаты попадают только локальные и скачанные композиции; вкус считается по всей истории. */
    private suspend fun buildWave(count: Int, exclude: Set<String>, previous: List<String> = emptyList()): List<Track> = withContext(Dispatchers.IO) {
        val all = db.trackDao().getAll()
        val candidates = if (isOnline.value) all else all.filter { it.availableOffline }
        val byId = all.associateBy { it.id }
        val tail = if (previous.isNotEmpty()) previous.mapNotNull { byId[it] }
            else db.historyDao().events(15).asReversed().mapNotNull { byId[it.trackId] }
        val sig = loadSignals(all)
        val now = System.currentTimeMillis()
        recommender.recommend(
            candidates, all, sig.stats, count, exclude, waveMood.value.exploreRatio, now,
            sig.neighbors, hourBucket(now), waveSeed, tail,
        )
    }

    private fun launchWave(seed: Seed?, title: String, first: Track? = null) {
        if (first != null && !isOnline.value && !first.availableOffline) {
            importMessage.value = "Этот трек не скачан"
            return
        }
        stopWave()
        radioJob = viewModelScope.launch {
            waveSeed = seed
            val recent = player.state.value.let { it.queue.take(it.currentIndex + 1).takeLast(30).map { item -> item.id } }
            var batch = buildWave(16, first?.let { setOf(it.id) } ?: emptySet(), recent + listOfNotNull(first?.id))
            if (first != null) batch = listOf(first) + batch
            if (batch.isEmpty()) {
                importMessage.value = "Для волны нет подходящих композиций"
                return@launch
            }
            radioPrefs.edit().putString("name", title).putStringSet("artists", seed?.artists)
                .putStringSet("songs", seed?.trackIds).apply()
            waveTitle.value = title
            waveActive.value = true
            player.playWave(batch)
        }
    }

    fun startWave() = launchWave(null, "Моя волна")

    /** «Радио исполнителя»: волна, в которой играют его треки и похожая музыка. */
    fun startArtistRadio(name: String) = launchWave(Seed(artists = setOf(name.trim().lowercase())), "Радио: $name")

    /** «Радио трека»: начинается с выбранного трека. */
    fun startTrackRadio(t: Track) = launchWave(
        Seed(artists = setOfNotNull(t.artistName?.trim()?.lowercase()), trackIds = setOf(t.id)), "Радио: ${t.title}", first = t,
    )

    // ---------- подборки главного экрана ----------
    fun refreshShelves() {
        viewModelScope.launch { shelves.value = withContext(Dispatchers.Default) { buildShelves() } }
    }

    private suspend fun buildShelves(): List<Shelf> {
        val all = db.trackDao().getAll()
        if (all.isEmpty()) return emptyList()
        val online = isOnline.value
        val playable = all.filter { online || it.availableOffline }
        val sig = loadSignals(all)
        val now = System.currentTimeMillis()
        val artistMs = HashMap<String, Long>()
        for (t in all) {
            val a = t.artistName ?: continue
            artistMs.merge(a, sig.stats[t.id]?.listenedMs ?: 0L) { x, y -> x + y }
        }
        val topArtists = artistMs.entries.filter { it.value > 0 }.sortedByDescending { it.value }.map { it.key }
        val recent = db.historyDao().observeRecentTracks().first().filter { online || it.availableOffline }
        val downloaded = db.downloadDao().observeDoneTracks().first()
        return shelfBuilder.build(
            playable, all, sig.stats, sig.neighbors, topArtists, recent, downloaded,
            waveMood.value.exploreRatio, hourBucket(now), now,
        )
    }

    /** «Не рекомендовать»: трек больше не попадёт в волну; если он играет — сразу следующий. */
    fun waveDislikeCurrent() {
        val st = player.state.value
        val cur = st.current ?: return
        viewModelScope.launch {
            db.favoriteDao().set(Favorite(cur.id, liked = false))
            sync.enqueueLike(cur.id, false)
            kickFlush()
            if (player.state.value.current?.id == cur.id) {
                val live = player.state.value
                player.removeFromQueue(live.currentIndex)
                if (live.currentIndex == live.queue.lastIndex) {
                    launchWave(waveSeed, waveTitle.value)
                    return@launch
                }
            }
            tune()
        }
    }

    fun toggleDislike(trackId: String) {
        viewModelScope.launch {
            if (trackId in dislikedIds.value) {
                db.favoriteDao().remove(trackId)
                sync.enqueueLike(trackId, null)
            } else {
                db.favoriteDao().set(Favorite(trackId, liked = false))
                sync.enqueueLike(trackId, false)
            }
            kickFlush()
            tune()
        }
    }

    // ---------- импорт ----------
    private fun runImport(block: suspend ((Int, Int) -> Unit) -> Int) {
        viewModelScope.launch {
            importMessage.value = "Обработка…"
            val added = runCatching {
                block { done, total -> importMessage.value = "Обработано: $done из $total" }
            }.getOrElse { -1 }
            importMessage.value = when {
                added < 0 -> "Не удалось прочитать выбранные файлы или папку"
                added == 0 -> "Новых композиций нет"
                else -> "Добавлено: $added"
            }
        }
    }

    fun importFiles(uris: List<Uri>) {
        if (uris.isNotEmpty()) runImport { p -> importer.importFiles(uris, p) }
    }

    fun addFolder(uri: Uri) {
        viewModelScope.launch { folderStore.add(uri.toString()) }
        runImport { p -> importer.scanFolder(uri, p) }
    }

    fun rescanFolders() = runImport { p ->
        var total = 0
        for (f in folderStore.folders.first()) total += importer.scanFolder(Uri.parse(f), p)
        total
    }

    // ---------- избранное ----------
    fun toggleLike(trackId: String) {
        viewModelScope.launch {
            if (trackId in likedIds.value) {
                db.favoriteDao().remove(trackId)
                sync.enqueueLike(trackId, null)
            } else {
                db.favoriteDao().set(Favorite(trackId))
                sync.enqueueLike(trackId, true)
                if (settings.value.autoDownloadLikes) db.trackDao().getById(trackId)?.let { download(listOf(it)) }
            }
            kickFlush()
            tune()
        }
    }

    // ---------- плейлисты ----------
    fun savePlaylist(existing: Playlist?, name: String, description: String, addTrackId: String?) {
        viewModelScope.launch {
            val pl = existing?.copy(name = name, description = description.ifBlank { null })
                ?: Playlist(UUID.randomUUID().toString(), name, description.ifBlank { null })
            db.playlistDao().upsert(pl)
            if (addTrackId != null) addToPlaylist(pl.id, addTrackId)
            sync.enqueuePlaylistPush(pl.id)
            kickFlush()
        }
    }

    fun deletePlaylist(id: String) {
        viewModelScope.launch {
            db.playlistDao().delete(id)
            sync.enqueuePlaylistDelete(id)
            kickFlush()
        }
    }

    fun addToPlaylist(playlistId: String, trackId: String) {
        viewModelScope.launch {
            val dao = db.playlistDao()
            dao.addTrack(PlaylistTrack(playlistId, trackId, dao.maxPosition(playlistId) + 1))
            sync.enqueuePlaylistPush(playlistId)
            kickFlush()
        }
    }

    fun removeFromPlaylist(playlistId: String, trackId: String) {
        viewModelScope.launch {
            db.playlistDao().removeTrack(playlistId, trackId)
            sync.enqueuePlaylistPush(playlistId)
            kickFlush()
        }
    }

    fun movePlaylistTrack(playlistId: String, trackId: String, delta: Int) {
        viewModelScope.launch {
            val dao = db.playlistDao()
            val entries = dao.entries(playlistId)
            val i = entries.indexOfFirst { it.trackId == trackId }
            val j = i + delta
            if (i < 0 || j !in entries.indices) return@launch
            val reordered = entries.toMutableList().apply { add(j, removeAt(i)) }
            reordered.forEachIndexed { idx, e -> dao.setPosition(playlistId, e.trackId, idx) }
            sync.enqueuePlaylistPush(playlistId)
            kickFlush()
        }
    }

    // ---------- управление треками ----------
    fun editTrack(track: Track, title: String, artist: String, album: String, newCover: Uri?) {
        viewModelScope.launch(Dispatchers.IO) {
            val cover = newCover?.let { importer.saveCoverFromUri(it) } ?: track.coverUri
            val t = title.trim().ifEmpty { track.title }
            val a = artist.trim().ifEmpty { null }
            val al = album.trim().ifEmpty { null }
            if (track.sourceId == "server") {
                try {
                    client.updateTrack(track.id.removePrefix("srv:"), t, a, al)
                    sync.syncAll()
                    importMessage.value = "Изменения сохранены на сервере"
                } catch (e: Exception) { importMessage.value = friendly(e) }
            } else db.trackDao().updateInfo(track.id, t, a, al, cover, Track.buildSearchKey(t, a, al))
        }
    }

    /** Убирает композицию из библиотеки приложения. Оригинальный файл на телефоне не затрагивается. */
    fun removeFromLibrary(trackId: String) {
        viewModelScope.launch { db.trackDao().delete(trackId) }
    }

    fun relink(trackId: String, uri: Uri) {
        runCatching {
            app.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        viewModelScope.launch {
            runCatching { db.trackDao().updateUri(trackId, uri.toString()) }
            player.clearError()
            importMessage.value = "Расположение файла обновлено. Запустите трек снова."
        }
    }

    fun clearHistory() {
        sync.markHistoryCleared()
        viewModelScope.launch { db.historyDao().clear(); tune(); refreshShelves() }
    }

    // ---------- сервер ----------
    private fun kickFlush() {
        if (serverSession.value != null && waveApp.network.online.value) {
            waveApp.appScope.launch { runCatching { sync.flush() } }
        }
    }

    private fun friendly(e: Throwable): String = when (e) {
        is ApiException -> e.message ?: "Ошибка сервера"
        is IOException -> "Не удалось связаться с сервером. Проверьте адрес, что сервер запущен и что включён Tailscale (если вы не дома)"
        else -> e.message ?: "Неизвестная ошибка"
    }

    private suspend fun runSync(): String = try {
        val n = sync.syncAll()
        autoDownloadLiked()
        "Готово. Треков на сервере: $n"
    } catch (e: ApiException) {
        if (e.code == 401) { serverStore.expire(); "Сессия истекла, войдите снова" } else friendly(e)
    } catch (e: Exception) {
        friendly(e)
    }

    fun connect(rawUrl: String, username: String, password: String, invite: String, register: Boolean) {
        if (serverBusy.value) return
        viewModelScope.launch {
            serverBusy.value = true
            serverMessage.value = null
            try {
                val url = client.normalizeUrl(rawUrl)
                client.ping(url)
                val device = Build.MODEL ?: "Android"
                val auth = if (register) client.register(url, username.trim(), password, invite.trim().ifBlank { null }, device)
                else client.login(url, username.trim(), password, device)
                serverStore.save(url, auth.token, auth.username, auth.isAdmin)
                serverMessage.value = "Подключено. Синхронизация…"
                serverMessage.value = runSync()
            } catch (e: Exception) {
                serverMessage.value = friendly(e)
            } finally {
                serverBusy.value = false
            }
        }
    }

    fun syncNow() {
        if (serverBusy.value || serverSession.value == null) return
        viewModelScope.launch {
            serverBusy.value = true
            serverMessage.value = "Синхронизация…"
            serverMessage.value = runSync()
            serverBusy.value = false
        }
    }

    /** Выход: серверные треки и скачанные файлы удаляются с телефона, данные на сервере остаются. */
    fun disconnect() {
        stopWave()
        player.forgetQueue()
        viewModelScope.launch {
            serverBusy.value = true
            runCatching { client.logout() }
            withContext(Dispatchers.IO) {
                db.trackDao().deleteServerTracks()
                File(app.filesDir, "downloads").deleteRecursively()
                sync.clearOutbox()
            }
            serverStore.expire()
            serverMessage.value = "Вы вышли из аккаунта"
            serverBusy.value = false
        }
    }

    // ---------- загрузки ----------
    fun download(list: List<Track>) {
        val todo = list.filter {
            it.sourceId == "server" && it.id !in downloadedIds.value && it.id !in DownloadStatus.progress.value
        }
        if (todo.isEmpty()) return
        val wifiOnly = settings.value.wifiOnlyDownloads
        Downloads.enqueue(app, todo, wifiOnly)
        importMessage.value = "В загрузки добавлено: ${todo.size}" + if (wifiOnly) ". Скачивание начнётся по Wi‑Fi" else ""
    }

    /** Если включено «Скачивать лайки», докачивает понравившиеся серверные треки (до 300). */
    private suspend fun autoDownloadLiked() {
        if (!settings.value.autoDownloadLikes) return
        val liked = db.favoriteDao().observeLikedTracks().first().filter { it.sourceId == "server" }.take(300)
        download(liked)
    }

    fun deleteDownload(trackId: String) {
        Downloads.cancel(app, trackId)
        viewModelScope.launch(Dispatchers.IO) {
            File(app.filesDir, "downloads/${trackId.removePrefix("srv:")}.bin").delete()
            db.downloadDao().delete(trackId)
            db.trackDao().setOffline(trackId, false)
        }
    }

    fun cancelDownloads() = Downloads.cancelAll(app)

    fun deleteAllDownloads() {
        Downloads.cancelAll(app)
        viewModelScope.launch(Dispatchers.IO) {
            for (id in downloadedIds.value) {
                File(app.filesDir, "downloads/${id.removePrefix("srv:")}.bin").delete()
                db.downloadDao().delete(id)
                db.trackDao().setOffline(id, false)
            }
        }
    }

    // ---------- настройки ----------
    fun setTheme(m: ThemeMode) { viewModelScope.launch { settingsStore.setTheme(m) } }
    fun setAmoled(v: Boolean) { viewModelScope.launch { settingsStore.setAmoled(v) } }
    fun setAccent(i: Int) { viewModelScope.launch { settingsStore.setAccent(i) } }
    fun setDisplayName(n: String) { viewModelScope.launch { settingsStore.setName(n) } }
    fun setWifiOnly(v: Boolean) { viewModelScope.launch { settingsStore.setWifiOnly(v) } }
    fun setAutoDownloadLikes(v: Boolean) { viewModelScope.launch { settingsStore.setAutoDownloadLikes(v) } }
    fun setFade(seconds: Int) { viewModelScope.launch { settingsStore.setFade(seconds) } }
    fun setRate(kbps: Int) { viewModelScope.launch { settingsStore.setRate(kbps) } }
    fun setMood(m: WaveMood) {
        waveMood.value = m
        tune()
        refreshShelves()
        viewModelScope.launch { settingsStore.setMood(m.ordinal) }
    }

    // ---------- поиск ----------
    fun commitSearch(q: String) { viewModelScope.launch { settingsStore.addSearch(q) } }
    fun clearSearchHistory() { viewModelScope.launch { settingsStore.clearSearchHistory() } }

    // ---------- эквалайзер ----------
    fun setEqEnabled(on: Boolean) {
        viewModelScope.launch {
            val levels = settings.value.eqLevels.ifEmpty { AudioFx.currentLevels() }
            settingsStore.setEq(on, levels)
        }
    }

    fun applyEqPreset(index: Int) {
        viewModelScope.launch {
            val levels = AudioFx.usePreset(index)
            if (levels.isNotEmpty()) settingsStore.setEq(settings.value.eqEnabled, levels)
        }
    }

    fun previewEq(levels: List<Int>) { AudioFx.desired.value = EqConfig(settings.value.eqEnabled, levels) }
    fun commitEq(levels: List<Int>) { viewModelScope.launch { settingsStore.setEq(settings.value.eqEnabled, levels) } }

    // ---------- таймер сна ----------
    fun cancelSleep() {
        sleepJob?.cancel()
        sleepJob = null
        sleepRemainingMs.value = null
        sleepEndOfTrack.value = false
        com.wavemusic.player.PlaybackOptions.stopAfterTrack = false
    }

    fun startSleepTimer(minutes: Int) {
        cancelSleep()
        val end = SystemClock.elapsedRealtime() + minutes * 60_000L
        sleepJob = waveApp.appScope.launch(Dispatchers.Main.immediate) {
            while (true) {
                val left = end - SystemClock.elapsedRealtime()
                if (left <= 0) break
                sleepRemainingMs.value = left
                delay(1000)
            }
            player.pause()
            sleepRemainingMs.value = null
        }
    }

    fun sleepAfterThisTrack() {
        cancelSleep()
        sleepEndOfTrack.value = true
        com.wavemusic.player.PlaybackOptions.stopAfterTrack = true
        val startId = player.state.value.current?.id
        sleepJob = waveApp.appScope.launch(Dispatchers.Main.immediate) {
            player.state.first { it.current?.id != startId || it.queue.isEmpty() }
            player.pause()
            sleepEndOfTrack.value = false
            com.wavemusic.player.PlaybackOptions.stopAfterTrack = false
        }
    }

    // ---------- данные ----------
    fun resetDislikes() {
        viewModelScope.launch {
            val hidden = db.favoriteDao().all().filter { !it.liked }
            db.favoriteDao().clearDislikes()
            hidden.forEach { sync.enqueueLike(it.trackId, null) }
            kickFlush()
            tune()
        }
    }

    fun clearCoverCache() {
        viewModelScope.launch(Dispatchers.IO) {
            File(app.filesDir, "covers").listFiles()?.filter { it.name.startsWith("srv_") }?.forEach { it.delete() }
            CoverCache.clear()
        }
    }

    // ---------- аккаунт на сервере ----------
    private suspend fun syncSilently() {
        try {
            sync.syncAll()
            autoDownloadLiked()
            serverStore.setAdmin(client.isAdmin())
        } catch (e: ApiException) {
            if (e.code == 401) serverStore.expire()
        } catch (e: Exception) {
            // нет связи — не мешаем пользователю, синхронизируем в следующий раз
        }
    }

    /** Для администратора сначала просит сервер пересканировать папку с музыкой, затем забирает каталог. */
    fun refreshCatalog() {
        val session = serverSession.value ?: return
        if (serverBusy.value) return
        viewModelScope.launch {
            serverBusy.value = true
            try {
                if (session.isAdmin) {
                    serverMessage.value = "Сервер ищет новые файлы…"
                    client.startScan()
                    delay(800)
                    var waited = 0
                    while (waited < 120 && client.scanRunning()) { delay(1000); waited++ }
                }
                serverMessage.value = "Синхронизация…"
                serverMessage.value = runSync()
                runCatching { serverStore.setAdmin(client.isAdmin()) }
            } catch (e: Exception) {
                serverMessage.value = friendly(e)
            } finally {
                serverBusy.value = false
            }
        }
    }

    fun changePassword(old: String, new: String) {
        viewModelScope.launch {
            serverMessage.value = try { client.changePassword(old, new); "Пароль изменён" } catch (e: Exception) { friendly(e) }
        }
    }

    fun logoutEverywhere() {
        viewModelScope.launch {
            runCatching { client.logoutAll() }
            disconnect()
        }
    }

    // ---------- администратор ----------
    fun loadAdmin() {
        viewModelScope.launch {
            try {
                adminStats.value = client.adminStats()
                adminUsers.value = client.adminUsers()
            } catch (e: Exception) {
                adminMessage.value = friendly(e)
            }
        }
    }

    private fun adminAction(okMessage: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            adminMessage.value = try { block(); loadAdmin(); okMessage } catch (e: Exception) { friendly(e) }
        }
    }

    fun adminDeleteUser(id: Int) = adminAction("Пользователь удалён") { client.adminDeleteUser(id) }
    fun adminResetPassword(id: Int, password: String) = adminAction("Пароль сброшен, пользователь вышел из аккаунта") { client.adminResetPassword(id, password) }
    fun adminSetAdmin(id: Int, isAdmin: Boolean) = adminAction(if (isAdmin) "Назначен администратором" else "Права администратора сняты") { client.adminSetAdmin(id, isAdmin) }
    fun adminRotateInvite() = adminAction("Код приглашения обновлён") { client.adminRotateInvite() }
    fun adminRescan() = adminAction("Сканирование запущено") { client.startScan(); Unit }

    // ---------- карточки исполнителей (редактирует администратор) ----------
    private fun serverArtistId(id: String?): Int? = id?.removePrefix("srvA:")?.toIntOrNull()

    private fun artistAction(okMessage: String, block: suspend () -> Unit) {
        viewModelScope.launch {
            artistMessage.value = "Сохранение…"
            artistMessage.value = try {
                block()
                sync.syncAll() // подтягиваем изменённые карточки и названия на телефон
                okMessage
            } catch (e: Exception) {
                friendly(e)
            }
        }
    }

    fun adminSaveArtist(key: ArtistKey, name: String, bio: String) {
        val sid = serverArtistId(key.id) ?: return
        artistAction("Сохранено") {
            client.updateArtist(sid, name.trim().ifBlank { null }, bio)
            if (name.isNotBlank()) openArtist.value = key.copy(name = name.trim())
        }
    }

    fun adminArtistPhoto(key: ArtistKey, uri: Uri) {
        val sid = serverArtistId(key.id) ?: return
        artistAction("Фото обновлено") {
            val bytes = withContext(Dispatchers.IO) { app.contentResolver.openInputStream(uri)?.use { it.readBytes() } }
                ?: throw IOException("Не удалось прочитать файл")
            if (bytes.size > 8 * 1024 * 1024) throw ApiException(413, "Фото больше 8 МБ")
            client.uploadArtistImage(sid, bytes)
        }
    }

    fun adminRemoveArtistPhoto(key: ArtistKey) {
        val sid = serverArtistId(key.id) ?: return
        artistAction("Фото удалено") { client.deleteArtistImage(sid) }
    }

    /** Объединяет этого исполнителя с другим: треки и имена из тегов переходят к выбранному. */
    fun adminMergeArtist(key: ArtistKey, into: Artist) {
        val from = serverArtistId(key.id) ?: return
        val to = serverArtistId(into.id) ?: return
        artistAction("Исполнители объединены") {
            client.mergeArtists(from, to)
            openArtist.value = ArtistKey(into.id, into.name)
        }
    }
}
