package com.wavemusic.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.wavemusic.catalog.MetadataSearch
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wavemusic.data.model.Playlist
import com.wavemusic.data.model.Track

@Composable
fun PlaylistEditDialog(initial: Playlist?, onSave: (String, String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial?.name ?: "") }
    var desc by remember { mutableStateOf(initial?.description ?: "") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Новый плейлист" else "Плейлист") },
        text = {
            Column {
                OutlinedTextField(name, { name = it }, label = { Text("Название") }, singleLine = true)
                OutlinedTextField(desc, { desc = it }, label = { Text("Описание") }, modifier = Modifier.padding(top = 8.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = { onSave(name.trim(), desc.trim()) }, enabled = name.isNotBlank()) { Text("Сохранить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
fun AddToPlaylistDialog(
    playlists: List<Playlist>,
    onPick: (String) -> Unit,
    onNew: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("В плейлист") },
        text = {
            if (playlists.isEmpty()) Text("Плейлистов пока нет.")
            else LazyColumn {
                items(playlists, key = { it.id }) { p ->
                    Text(p.name, Modifier.fillMaxWidth().clickable { onPick(p.id) }.padding(vertical = 12.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = onNew) { Text("Новый плейлист") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
fun EditTrackDialog(
    track: Track,
    onSave: (title: String, artist: String, album: String, cover: Uri?) -> Unit,
    onDismiss: () -> Unit,
) {
    var title by remember { mutableStateOf(track.title) }
    var artist by remember { mutableStateOf(track.artistName ?: "") }
    var album by remember { mutableStateOf(track.albumTitle ?: "") }
    var cover by remember { mutableStateOf<Uri?>(null) }
    val scope = rememberCoroutineScope()
    var clientId by remember { mutableStateOf("") }
    var showLookup by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var candidate by remember { mutableStateOf<Track?>(null) }
    var hint by remember { mutableStateOf("") }
    fun lookup(jamendo: Boolean) {
        if (busy || title.isBlank()) return
        busy = true
        hint = "Поиск…"
        candidate = null
        scope.launch {
            try {
                candidate = if (jamendo) MetadataSearch.jamendo(title, artist, clientId)
                    else MetadataSearch.findTrackInfo(title, artist)
                hint = if (candidate == null) "Совпадений нет" else ""
            } catch (e: java.io.IOException) {
                hint = "Сервис недоступен"
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                hint = "Не удалось получить данные"
            } finally { busy = false }
        }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { cover = it }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Редактировать") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(title, { title = it }, label = { Text("Название") }, singleLine = true)
                OutlinedTextField(artist, { artist = it }, label = { Text("Исполнитель") }, singleLine = true, modifier = Modifier.padding(top = 8.dp))
                OutlinedTextField(album, { album = it }, label = { Text("Альбом") }, singleLine = true, modifier = Modifier.padding(top = 8.dp))
                if (track.sourceId != "server") OutlinedButton(onClick = { picker.launch(arrayOf("image/*")) }, modifier = Modifier.padding(top = 8.dp)) {
                    Text(if (cover == null) "Выбрать обложку" else "Обложка выбрана")
                }
                TextButton({ showLookup = !showLookup }) { Text(if (showLookup) "Скрыть поиск" else "Найти данные о песне") }
                if (showLookup) {
                    Text("По нажатию выбранный сервис получит название и исполнителя.")
                    TextButton({ lookup(false) }, enabled = !busy && title.isNotBlank()) { Text("Найти в MusicBrainz") }
                    OutlinedTextField(clientId, { clientId = it }, singleLine = true, label = { Text("Jamendo Client ID") })
                    TextButton({ lookup(true) }, enabled = !busy && clientId.isNotBlank() && title.isNotBlank()) {
                        Text("Найти в Jamendo")
                    }
                    if (hint.isNotEmpty()) Text(hint)
                    candidate?.let { hit ->
                        Text(listOfNotNull(hit.title, hit.artistName, hit.albumTitle).joinToString(" · "))
                        OutlinedButton({
                            title = hit.title
                            artist = hit.artistName?.takeIf { it.isNotBlank() } ?: artist
                            album = hit.albumTitle?.takeIf { it.isNotBlank() } ?: album
                            showLookup = false
                            candidate = null
                        }) { Text("Подставить в форму") }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(title, artist, album, cover) }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}

@Composable
fun ConfirmDialog(title: String, text: String, confirmLabel: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
