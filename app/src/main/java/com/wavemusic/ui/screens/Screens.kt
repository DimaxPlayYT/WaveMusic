package com.wavemusic.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.wavemusic.ui.WaveViewModel
import com.wavemusic.ui.components.ArtistAvatar
import com.wavemusic.ui.components.EmptyState
import com.wavemusic.ui.components.ShelfHeader
import com.wavemusic.ui.components.TrackCard
import com.wavemusic.ui.components.buildArtistItems
import com.wavemusic.ui.components.WaveHero
import com.wavemusic.ui.theme.glass
import java.util.Calendar

@Composable
internal fun ScreenTitle(text: String) =
    Text(text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(16.dp))

private fun greeting(): String = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
    in 5..11 -> "Доброе утро"
    in 12..17 -> "Добрый день"
    in 18..22 -> "Добрый вечер"
    else -> "Доброй ночи"
}

@Composable
fun HomeScreen(vm: WaveViewModel, bottom: androidx.compose.ui.unit.Dp, onOpenServer: () -> Unit) {
    val tracks by vm.tracks.collectAsState()
    val shelves by vm.shelves.collectAsState()
    val artists by vm.artists.collectAsState()
    val session by vm.serverSession.collectAsState()
    val settings by vm.settings.collectAsState()
    val online by vm.isOnline.collectAsState()
    val downloaded by vm.downloadedIds.collectAsState()

    val name = settings.displayName.ifBlank { session?.username ?: "" }
    val artistItems = remember(tracks, artists) { buildArtistItems(tracks, artists).take(15) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = bottom + 10.dp)) {
        item {
            Text(
                if (name.isBlank()) greeting() else "${greeting()}, $name",
                style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(16.dp),
            )
        }
        if (!online) {
            item {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp).glass(RoundedCornerShape(16.dp)).padding(12.dp)) {
                    Text("Офлайн-режим", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Доступны локальные и скачанные треки: ${tracks.count { it.availableOffline }} из ${tracks.size}.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
        item { WaveHero(vm, Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) }
        if (session == null) {
            item {
                Column(
                    Modifier.fillMaxWidth().padding(16.dp).glass(RoundedCornerShape(20.dp)).padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("Подключите свой сервер", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Музыка с вашего ПК, личный аккаунт и синхронизация лайков и плейлистов.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Button(onClick = onOpenServer) { Text("Подключить") }
                }
            }
        }
        if (tracks.isEmpty()) {
            item { EmptyState("Здесь пока тихо", "Подключите сервер или добавьте музыку с телефона в «Медиатеке».", Modifier.padding(top = 24.dp)) }
        }

        // полки: подборка дня, «если вам нравится…», давно не слушали, новое, часто слушаете, недавние, скачано
        shelves.forEach { shelf ->
            item(key = "shelf_${shelf.id}") {
                Column {
                    ShelfHeader(shelf.title, shelf.subtitle)
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(shelf.tracks, key = { _, t -> t.id }) { i, t ->
                            TrackCard(t, available = online || t.availableOffline, onClick = { vm.play(shelf.tracks, i) })
                        }
                    }
                }
            }
            // исполнители — после первой полки, как вторая «витрина»
            if (shelf.id == "daily" && artistItems.isNotEmpty()) {
                item(key = "artists") {
                    Column {
                        ShelfHeader("Исполнители", "Нажмите, чтобы увидеть все песни")
                        LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) {
                            items(artistItems, key = { it.key.id ?: "local:" + it.key.name }) { a ->
                                ArtistAvatar(a.key.name, a.imageUri, "${a.trackCount} тр.", 92.dp,
                                    onClick = { vm.openArtist.value = a.key })
                            }
                        }
                    }
                }
            }
        }
        if (shelves.none { it.id == "daily" } && artistItems.isNotEmpty()) {
            item(key = "artists") {
                Column {
                    ShelfHeader("Исполнители")
                    LazyRow(contentPadding = PaddingValues(horizontal = 8.dp)) {
                        items(artistItems, key = { it.key.id ?: "local:" + it.key.name }) { a ->
                            ArtistAvatar(a.key.name, a.imageUri, "${a.trackCount} тр.", 92.dp, onClick = { vm.openArtist.value = a.key })
                        }
                    }
                }
            }
        }
        if (tracks.isNotEmpty()) {
            item {
                TextButton(onClick = { vm.refreshShelves() }, modifier = Modifier.padding(8.dp)) { Text("Обновить подборки") }
            }
        }
    }
}

@Composable
fun SearchScreen(vm: WaveViewModel) {
    val query by vm.query.collectAsState()
    val results by vm.searchResults.collectAsState()
    val history = vm.settings.collectAsState().value.searchHistory
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Поиск")
        OutlinedTextField(
            value = query, onValueChange = { vm.query.value = it },
            label = { Text("Песни, исполнители, альбомы") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { vm.commitSearch(query) }),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (query.isBlank()) {
            if (history.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Недавние запросы", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton({ vm.clearSearchHistory() }) { Text("Очистить") }
                }
                LazyRow(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(history) { h -> AssistChip(onClick = { vm.query.value = h }, label = { Text(h) }) }
                }
            } else {
                EmptyState("Найдите свою музыку", "Поиск работает по названию, исполнителю и альбому — на кириллице и латинице.")
            }
        } else if (results.isEmpty()) {
            EmptyState("Ничего не найдено", "Попробуйте другой запрос.")
        } else {
            TrackList(vm, results, onPlay = { vm.commitSearch(query) })
        }
    }
}
