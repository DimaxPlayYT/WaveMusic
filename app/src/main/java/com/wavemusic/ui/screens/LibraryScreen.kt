package com.wavemusic.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wavemusic.data.model.Artist
import com.wavemusic.data.model.Track
import com.wavemusic.ui.UiDialog
import com.wavemusic.ui.WaveViewModel
import com.wavemusic.ui.components.ArtistAvatar
import com.wavemusic.ui.components.ConfirmDialog
import com.wavemusic.ui.components.buildArtistItems
import com.wavemusic.ui.components.CoverImage
import com.wavemusic.ui.components.EmptyState
import com.wavemusic.ui.theme.glass

private const val UNKNOWN_ARTIST = "Неизвестный исполнитель"
private const val NO_ALBUM = "Без альбома"

private enum class LibTab(val title: String) {
    All("Все"), Liked("Избранное"), Recent("Недавние"), Frequent("Частые"),
    New("Новые"), Downloads("Загрузки"), Playlists("Плейлисты"), Artists("Исполнители"), Albums("Альбомы"),
}

private sealed interface Detail {
    data class Artist(val name: String) : Detail
    data class Album(val title: String, val artist: String?) : Detail
    data class Playlist(val id: String) : Detail
}

@Composable
fun LibraryScreen(vm: WaveViewModel) {
    val tracks by vm.tracks.collectAsState()
    val liked by vm.likedTracks.collectAsState()
    val recent by vm.recentTracks.collectAsState()
    val frequent by vm.frequentTracks.collectAsState()
    val playlists by vm.playlists.collectAsState()
    val artwork by vm.playlistCovers.collectAsState()
    val counts by vm.playlistCounts.collectAsState()
    val folders by vm.folders.collectAsState()
    val message by vm.importMessage.collectAsState()
    val plTracks by vm.playlistTracks.collectAsState()
    val downloaded by vm.downloadedTracks.collectAsState()
    val downloadInfo by vm.downloads.collectAsState()
    val serverArtists by vm.artists.collectAsState()
    val dlIds by vm.downloadedIds.collectAsState()
    val progress by vm.downloadProgress.collectAsState()

    var tab by remember { mutableStateOf(LibTab.All) }
    var detail by remember { mutableStateOf<Detail?>(null) }
    var confirmDeletePlaylist by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { vm.importFiles(it) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::addFolder) }

    BackHandler(detail != null) { detail = null; vm.openPlaylistId.value = null }

    Column(Modifier.fillMaxSize()) {
        when (val d = detail) {
            is Detail.Artist -> {
                val list = tracks.filter { (it.artistName ?: UNKNOWN_ARTIST) == d.name }
                DetailHeader(d.name, "Композиций: ${list.size}", onBack = { detail = null })
                PlayRow(vm, list)
                TrackList(vm, list)
            }
            is Detail.Album -> {
                val list = tracks.filter { (it.albumTitle ?: NO_ALBUM) == d.title && it.artistName == d.artist }
                DetailHeader(d.title, d.artist ?: UNKNOWN_ARTIST, onBack = { detail = null })
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).glass().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CoverImage(list.firstNotNullOfOrNull { it.coverUri }, 90.dp, 18.dp)
                    Column(Modifier.weight(1f)) {
                        val minutes = list.sumOf { it.durationMs ?: 0L } / 60_000
                        Text(listOfNotNull(list.firstNotNullOfOrNull { it.year }?.toString(),
                            list.firstNotNullOfOrNull { it.genre }).joinToString(" · "), maxLines = 1,
                            style = MaterialTheme.typography.titleMedium)
                        Text("${list.size} тр. · $minutes мин", style = MaterialTheme.typography.bodyMedium)
                        if (list.any { it.sourceId == "server" && it.id !in dlIds }) {
                            TextButton({ vm.download(list) }) { Text("Скачать альбом") }
                        }
                    }
                }
                PlayRow(vm, list)
                TrackList(vm, list)
            }
            is Detail.Playlist -> {
                val pl = playlists.find { it.id == d.id }
                if (pl == null) { detail = null; vm.openPlaylistId.value = null } else {
                    DetailHeader(pl.name, pl.description ?: "Композиций: ${plTracks.size}",
                        onBack = { detail = null; vm.openPlaylistId.value = null })
                    PlayRow(vm, plTracks)
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        TextButton({ vm.dialog.value = UiDialog.EditPlaylist(pl) }) { Text("Переименовать") }
                        TextButton({ confirmDeletePlaylist = pl.id }) { Text("Удалить плейлист") }
                        if (plTracks.any { it.sourceId == "server" }) TextButton({ vm.download(plTracks) }) { Text("Скачать") }
                    }
                    if (plTracks.isEmpty()) EmptyState("Плейлист пуст", "Добавляйте треки через меню «⋮» → «В плейлист».")
                    else TrackList(vm, plTracks, trailing = { t ->
                        IconButton({ vm.movePlaylistTrack(pl.id, t.id, -1) }) { Icon(Icons.Filled.ArrowUpward, "Выше") }
                        IconButton({ vm.movePlaylistTrack(pl.id, t.id, +1) }) { Icon(Icons.Filled.ArrowDownward, "Ниже") }
                        IconButton({ vm.removeFromPlaylist(pl.id, t.id) }) { Icon(Icons.Filled.Close, "Убрать из плейлиста") }
                    })
                }
            }
            null -> {
                ScreenTitle("Медиатека")
                Row(
                    Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button({ filePicker.launch(arrayOf("audio/*")) }) { Text("Добавить музыку") }
                    OutlinedButton({ folderPicker.launch(null) }) { Text("Добавить папку") }
                    if (folders.isNotEmpty()) OutlinedButton({ vm.rescanFolders() }) { Text("Пересканировать папки") }
                }
                message?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(LibTab.entries) { t ->
                        FilterChip(selected = tab == t, onClick = { tab = t }, label = { Text(t.title) })
                    }
                }
                when (tab) {
                    LibTab.All -> if (tracks.isEmpty())
                        EmptyState("Библиотека пуста", "Нажмите «Добавить музыку» или «Добавить папку».") else TrackList(vm, tracks)
                    LibTab.Liked -> if (liked.isEmpty())
                        EmptyState("Избранное пусто", "Нажмите ♥ в плеере или «⋮» → «В избранное».")
                    else {
                        if (liked.any { it.sourceId == "server" && it.id !in dlIds }) {
                            TextButton({ vm.download(liked) }, Modifier.padding(horizontal = 8.dp)) { Text("Скачать всё избранное") }
                        }
                        TrackList(vm, liked)
                    }
                    LibTab.Recent -> {
                        if (recent.isNotEmpty()) TextButton({ vm.clearHistory() }, Modifier.padding(horizontal = 8.dp)) { Text("Очистить историю") }
                        if (recent.isEmpty()) EmptyState("История пуста", "Здесь появятся прослушанные композиции.") else TrackList(vm, recent)
                    }
                    LibTab.Frequent -> if (frequent.isEmpty())
                        EmptyState("Пока нечего показывать", "Часто слушаемые треки появятся после нескольких прослушиваний.") else TrackList(vm, frequent)
                    LibTab.New -> if (tracks.isEmpty())
                        EmptyState("Библиотека пуста", "Добавьте музыку.") else TrackList(vm, tracks.take(50))
                    LibTab.Downloads -> {
                        val totalBytes = downloadInfo.filter { it.status == "DONE" }.sumOf { it.sizeBytes ?: 0L }
                        if (downloaded.isNotEmpty() || progress.isNotEmpty()) {
                            Text("Скачано: ${downloaded.size} · %.1f МБ".format(totalBytes / 1_048_576.0),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 16.dp))
                            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
                                if (progress.isNotEmpty()) TextButton({ vm.cancelDownloads() }) { Text("Отменить загрузки") }
                                if (downloaded.isNotEmpty()) TextButton({ vm.deleteAllDownloads() }) { Text("Удалить все загрузки") }
                            }
                        }
                        progress.forEach { (id, p) ->
                            val title = tracks.find { it.id == id }?.title ?: "Загрузка"
                            Text(if (p == 0) "$title — в очереди" else "$title — $p%", style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                        }
                        if (downloaded.isEmpty() && progress.isEmpty())
                            EmptyState("Загрузок нет", "Откройте меню «⋮» у трека с сервера и выберите «Скачать на телефон».")
                        else {
                            val sizes = downloadInfo.associate { it.trackId to (it.sizeBytes ?: 0L) }
                            TrackList(vm, downloaded, trailing = { t ->
                                Text("%.1f МБ".format((sizes[t.id] ?: 0L) / 1_048_576.0), style = MaterialTheme.typography.bodySmall)
                                IconButton({ vm.deleteDownload(t.id) }) { Icon(Icons.Filled.Close, "Удалить загрузку") }
                            })
                        }
                    }
                    LibTab.Playlists -> {
                        Button({ vm.dialog.value = UiDialog.EditPlaylist(null) }, Modifier.padding(horizontal = 16.dp)) { Text("Создать плейлист") }
                        LazyColumn {
                            items(playlists, key = { it.id }) { p ->
                                GroupRow(p.name, "Композиций: ${counts[p.id] ?: 0}", p.coverUri ?: artwork[p.id]) {
                                    vm.openPlaylistId.value = p.id; detail = Detail.Playlist(p.id)
                                }
                            }
                        }
                    }
                    LibTab.Artists -> ArtistGrid(vm, tracks, serverArtists)
                    LibTab.Albums -> {
                        val albums = remember(tracks) {
                            tracks.groupBy { Detail.Album(it.albumTitle ?: NO_ALBUM, it.artistName) }
                                .entries.sortedBy { it.key.title.lowercase() }
                        }
                        if (albums.isEmpty()) EmptyState("Пока пусто", "Добавьте музыку в библиотеку.")
                        else LazyColumn {
                            items(albums) { (album, songs) ->
                                GroupRow(album.title, (album.artist ?: UNKNOWN_ARTIST) + " · " + songs.size + " тр.",
                                    songs.firstNotNullOfOrNull { it.coverUri }) { detail = album }
                            }
                        }
                    }
                }
            }
        }
    }

    confirmDeletePlaylist?.let { id ->
        ConfirmDialog("Удалить плейлист?", "Сами композиции останутся в библиотеке.", "Удалить",
            onConfirm = { vm.deletePlaylist(id); confirmDeletePlaylist = null; detail = null; vm.openPlaylistId.value = null },
            onDismiss = { confirmDeletePlaylist = null })
    }
}

@Composable
private fun DetailHeader(title: String, subtitle: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp, end = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onBack) { Icon(Icons.Filled.ArrowBack, "Назад") }
        Column {
            Text(title, style = MaterialTheme.typography.titleLarge, maxLines = 1)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
        }
    }
}

@Composable
private fun PlayRow(vm: WaveViewModel, list: List<Track>) {
    if (list.isEmpty()) return
    Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button({ vm.play(list, 0) }) { Text("Играть") }
        OutlinedButton({ vm.play(list.shuffled(), 0) }) { Text("Перемешать") }
    }
}

@Composable
private fun GroupList(groups: Map<String, List<Track>>, onOpen: (String) -> Unit) {
    if (groups.isEmpty()) { EmptyState("Пока пусто", "Добавьте музыку в библиотеку."); return }
    val sorted = groups.entries.sortedBy { it.key.lowercase() }
    LazyColumn {
        items(sorted, key = { it.key }) { e ->
            GroupRow(e.key, "Композиций: ${e.value.size}", e.value.firstNotNullOfOrNull { it.coverUri }) { onOpen(e.key) }
        }
    }
}

@Composable
private fun GroupRow(title: String, subtitle: String, cover: String?, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(cover, 48.dp, 8.dp)
        Column {
            Text(title, maxLines = 1, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, maxLines = 1, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ArtistGrid(vm: WaveViewModel, tracks: List<Track>, artists: List<Artist>) {
    val artistItems = remember(tracks, artists) { buildArtistItems(tracks, artists) }
    if (artistItems.isEmpty()) {
        EmptyState("Исполнителей пока нет", "Они появятся, когда в библиотеке будут треки с тегом «исполнитель».")
        return
    }
    LazyVerticalGrid(columns = GridCells.Fixed(3), contentPadding = PaddingValues(8.dp)) {
        items(artistItems, key = { it.key.id ?: "local:" + it.key.name }) { a ->
            ArtistAvatar(a.key.name, a.imageUri, "${a.trackCount} тр.", 84.dp, onClick = { vm.openArtist.value = a.key })
        }
    }
}
