package com.wavemusic.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wavemusic.data.model.Artist
import com.wavemusic.ui.ArtistKey
import com.wavemusic.ui.WaveViewModel
import com.wavemusic.ui.components.AmbientBackdrop
import com.wavemusic.ui.components.CoverImage

/**
 * Страница исполнителя: фото, описание, все его треки, «радио», скачивание.
 * Администратор может править карточку: имя, описание, фото, объединение дубликатов.
 */
@Composable
fun ArtistScreen(vm: WaveViewModel, key: ArtistKey, onClose: () -> Unit) {
    val allTracks by vm.tracks.collectAsState()
    val artists by vm.artists.collectAsState()
    val session by vm.serverSession.collectAsState()
    val message by vm.artistMessage.collectAsState()
    val liked by vm.likedIds.collectAsState()
    val disliked by vm.dislikedIds.collectAsState()
    val downloaded by vm.downloadedIds.collectAsState()
    val online by vm.isOnline.collectAsState()

    val artist: Artist? = key.id?.let { id -> artists.find { it.id == id } }
    val name = artist?.name ?: key.name
    val lname = name.trim().lowercase()
    val list = remember(allTracks, key, artist) {
        allTracks.filter { t ->
            (key.id != null && t.artistId == key.id) ||
                (t.artistId == null && t.artistName?.trim()?.lowercase() == lname)
        }
    }
    var showEdit by remember { mutableStateOf(false) }
    var showMerge by remember { mutableStateOf(false) }
    var bioExpanded by remember { mutableStateOf(false) }
    val coverFallback = artist?.imageUri ?: list.firstNotNullOfOrNull { it.coverUri }
    val canDownload = list.any { it.sourceId == "server" && it.id !in downloaded }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        LazyColumn(Modifier.fillMaxSize()) {
            item {
                Box(Modifier.fillMaxWidth().height(300.dp)) {
                    AmbientBackdrop(coverFallback, Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(
                        Brush.verticalGradient(listOf(Color(0x55000000), MaterialTheme.colorScheme.background))
                    ))
                    IconButton(onClose, Modifier.statusBarsPadding().padding(4.dp)) {
                        Icon(Icons.Filled.ArrowBack, "Назад", tint = Color.White)
                    }
                    Column(
                        Modifier.fillMaxSize().statusBarsPadding().padding(top = 36.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        if (coverFallback != null) {
                            CoverImage(coverFallback, 150.dp, 75.dp)
                        } else {
                            Box(
                                Modifier.size(150.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)),
                                contentAlignment = Alignment.Center,
                            ) { Text(name.take(1).uppercase(), style = MaterialTheme.typography.displayMedium, color = Color.Black) }
                        }
                    }
                }
            }
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(name, style = MaterialTheme.typography.headlineLarge, textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("Треков: ${list.size}", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            artist?.bio?.takeIf { it.isNotBlank() }?.let { bio ->
                item {
                    Column(Modifier.fillMaxWidth().padding(16.dp, 12.dp, 16.dp, 0.dp).clickable { bioExpanded = !bioExpanded }) {
                        Text(bio, style = MaterialTheme.typography.bodyMedium, maxLines = if (bioExpanded) Int.MAX_VALUE else 3, overflow = TextOverflow.Ellipsis)
                        Text(if (bioExpanded) "Свернуть" else "Читать полностью", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button({ vm.play(list, 0) }, enabled = list.isNotEmpty()) { Text("Играть") }
                    OutlinedButton({ vm.play(list.shuffled(), 0) }, enabled = list.isNotEmpty()) { Text("Перемешать") }
                    OutlinedButton({ vm.startArtistRadio(name) }, enabled = list.isNotEmpty()) { Text("Радио") }
                    if (canDownload) OutlinedButton({ vm.download(list) }) { Text("Скачать всё") }
                }
            }
            if (session?.isAdmin == true && artist != null) {
                item {
                    Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        TextButton({ showEdit = true }) { Text("Изменить карточку (админ)") }
                    }
                }
            }
            message?.let { item { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(horizontal = 16.dp)) } }
            itemsIndexed(list, key = { _, t -> "artist_" + t.id }) { i, _ ->
                TrackItemRow(vm, list, i, liked, disliked, downloaded, online)
            }
            item { Box(Modifier.height(24.dp)) }
        }
    }

    if (showEdit && artist != null) {
        ArtistEditDialog(
            artist = artist,
            onSave = { n, b -> vm.adminSaveArtist(key, n, b); showEdit = false },
            onPhoto = { uri -> vm.adminArtistPhoto(key, uri); showEdit = false },
            onRemovePhoto = { vm.adminRemoveArtistPhoto(key); showEdit = false },
            onMerge = { showEdit = false; showMerge = true },
            onDismiss = { showEdit = false },
        )
    }
    if (showMerge && artist != null) {
        AlertDialog(
            onDismissRequest = { showMerge = false },
            title = { Text("Объединить с…") },
            text = {
                Column {
                    Text("Все треки «${artist.name}» перейдут к выбранному исполнителю.", style = MaterialTheme.typography.bodySmall)
                    LazyColumn(Modifier.height(280.dp)) {
                        itemsIndexed(artists.filter { it.id != artist.id }) { _, other ->
                            Text(other.name, Modifier.fillMaxWidth().clickable { vm.adminMergeArtist(key, other); showMerge = false }.padding(vertical = 12.dp))
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton({ showMerge = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun ArtistEditDialog(
    artist: Artist,
    onSave: (String, String) -> Unit,
    onPhoto: (android.net.Uri) -> Unit,
    onRemovePhoto: () -> Unit,
    onMerge: () -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf(artist.name) }
    var bio by remember { mutableStateOf(artist.bio ?: "") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> if (uri != null) onPhoto(uri) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Карточка исполнителя") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Имя") }, singleLine = true)
                OutlinedTextField(bio, { bio = it }, label = { Text("Описание") }, minLines = 3, maxLines = 6)
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton({ picker.launch(arrayOf("image/*")) }) { Text("Фото…") }
                    if (artist.imageUri != null) OutlinedButton(onRemovePhoto) { Text("Убрать фото") }
                    OutlinedButton(onMerge) { Text("Объединить…") }
                }
            }
        },
        confirmButton = { TextButton({ onSave(name, bio) }, enabled = name.isNotBlank()) { Text("Сохранить") } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена") } },
    )
}
