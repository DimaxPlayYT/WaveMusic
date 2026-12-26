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
import com.wavemusic.data.model.Download
import com.wavemusic.data.model.Favorite
import com.wavemusic.data.model.Playlist
import com.wavemusic.data.model.PlaylistTrack
import com.wavemusic.data.model.Track
import com.wavemusic.data.net.AdminStats
import com.wavemusic.data.net.AdminUser
import com.wavemusic.data.net.ApiException
import com.wavemusic.localmusic.LocalImporter
import com.wavemusic.recommendations.TrackStats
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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.UUID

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
    val downloadProgress = MutableStateFlow<Map<String, Int>>(emptyMap())

    val query = MutableStateFlow("")
    val searchResults: StateFlow<List<Track>> = query.flatMapLatest { q ->
        if (q.isBlank()) emptyFlow() else db.trackDao().search(q.trim().lowercase())
    }.state(emptyList())

    val importMessage = MutableStateFlow<String?>(null)
    val dialog = MutableStateFlow<UiDialog?>(null)

    // ---------- воспроизведение ----------
    fun play(list: List<Track>, index: Int) {
        waveActive.value = false
        player.play(list, index)
    }

    // ---------- Моя волна ----------
    private val recommender = WaveRecommender()
    val waveActive = MutableStateFlow(false)
    val waveMood = MutableStateFlow(WaveMood.Balanced)
    val isOnline: StateFlow<Boolean> = waveApp.network.online
    private var refilling = false

    init {
        // автопродолжение: когда в очереди волны остаётся мало треков, дополняем её
        viewModelScope.launch {
            player.state.collect { st -> if (waveActive.value) maybeRefill(st) }
        }
    }

    init {
        // сохранённое настроение волны и тихая синхронизация при запуске
        viewModelScope.launch {
            WaveMood.entries.getOrNull(settingsStore.flow.first().defaultMood)?.let { waveMood.value = it }
        }
        viewModelScope.launch {
            if (serverStore.session.value != null && waveApp.network.online.value) syncSilently()
        }
    }

    private fun maybeRefill(st: PlayerUiState) {
        if (refilling || st.queue.isEmpty() || st.currentIndex < 0) return
        if (st.queue.size - st.currentIndex > 4) return
        refilling = true
        viewModelScope.launch {
            try {
                val recent = st.queue.takeLast(15).map { it.id }.toSet()
                var batch = buildWave(20, recent)
                if (batch.isEmpty()) batch = buildWave(20, st.current?.id?.let { setOf(it) } ?: emptySet())
                if (batch.isNotEmpty()) player.append(batch)
            } finally {
                refilling = false
            }
        }
    }

    private suspend fun loadStats(): Map<String, TrackStats> = withContext(Dispatchers.IO) {
        val map = HashMap<String, TrackStats>()
        for (h in db.historyDao().stats()) {
            map[h.trackId] = TrackStats(plays = h.plays, skips = h.skips, listenedMs = h.listened, lastPlayed = h.lastPlayed)
        }
        for (f in db.favoriteDao().all()) {
            val cur = map[f.trackId] ?: TrackStats()
            map[f.trackId] = cur.copy(liked = f.liked, disliked = !f.liked)
        }
        for (m in db.playlistDao().membership()) {
            val cur = map[m.trackId] ?: TrackStats()
            map[m.trackId] = cur.copy(playlists = m.c)
        }
        map
    }

    /** Без интернета в кандидаты попадают только локальные и скачанные композиции; вкус считается по всей истории. */
    private suspend fun buildWave(count: Int, exclude: Set<String>): List<Track> = withContext(Dispatchers.IO) {
        val all = db.trackDao().getAll()
        val candidates = if (isOnline.value) all else all.filter { it.availableOffline }
        recommender.recommend(candidates, all, loadStats(), count, exclude, waveMood.value.exploreRatio)
    }

    fun startWave() {
        viewModelScope.launch {
            val batch = buildWave(30, emptySet())
            if (batch.isEmpty()) {
                importMessage.value = "Для волны нет подходящих композиций"
                return@launch
            }
            waveActive.value = true
            player.playWave(batch)
        }
    }

    /** «Не рекомендовать»: трек больше не попадёт в волну; если он играет — сразу следующий. */
    fun waveDislikeCurrent() {
        val st = player.state.value
        val cur = st.current ?: return
        val index = st.currentIndex
        viewModelScope.launch {
            db.favoriteDao().set(Favorite(cur.id, liked = false))
            sync.enqueueLike(cur.id, false)
            kickFlush()
            player.removeFromQueue(index)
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
            }
            kickFlush()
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
            db.trackDao().updateInfo(track.id, t, a, al, cover, Track.buildSearchKey(t, a, al))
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
        viewModelScope.launch { db.historyDao().clear() }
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
        val todo = list.filter { it.sourceId == "server" && it.id !in downloadedIds.value && it.id !in downloadProgress.value }
        if (todo.isEmpty()) return
        todo.forEach { t -> downloadProgress.update { it + (t.id to 0) } }
        waveApp.appScope.launch {
            for (t in todo) {
                val sid = t.id.removePrefix("srv:")
                val dest = File(app.filesDir, "downloads/$sid.bin")
                try {
                    client.download(sid, dest) { p -> downloadProgress.update { it + (t.id to p) } }
                    db.downloadDao().upsert(Download(t.id, dest.absolutePath, dest.length(), "DONE"))
                    db.trackDao().setOffline(t.id, true)
                } catch (e: Exception) {
                    importMessage.value = "Не удалось скачать «${t.title}»: ${friendly(e)}"
                } finally {
                    downloadProgress.update { it - t.id }
                }
            }
        }
    }

    fun deleteDownload(trackId: String) {
        viewModelScope.launch(Dispatchers.IO) {
            File(app.filesDir, "downloads/${trackId.removePrefix("srv:")}.bin").delete()
            db.downloadDao().delete(trackId)
            db.trackDao().setOffline(trackId, false)
        }
    }

    // ---------- настройки ----------
    fun setTheme(m: ThemeMode) { viewModelScope.launch { settingsStore.setTheme(m) } }
    fun setAmoled(v: Boolean) { viewModelScope.launch { settingsStore.setAmoled(v) } }
    fun setAccent(i: Int) { viewModelScope.launch { settingsStore.setAccent(i) } }
    fun setDisplayName(n: String) { viewModelScope.launch { settingsStore.setName(n) } }
    fun setMood(m: WaveMood) {
        waveMood.value = m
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
    }

    fun startSleepTimer(minutes: Int) {
        cancelSleep()
        val end = SystemClock.elapsedRealtime() + minutes * 60_000L
        sleepJob = waveApp.appScope.launch {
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
        val startId = player.state.value.current?.id
        sleepJob = waveApp.appScope.launch {
            player.state.first { it.current?.id != startId || it.queue.isEmpty() }
            player.pause()
            sleepEndOfTrack.value = false
        }
    }

    // ---------- данные ----------
    fun resetDislikes() { viewModelScope.launch { db.favoriteDao().clearDislikes() } }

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
}
