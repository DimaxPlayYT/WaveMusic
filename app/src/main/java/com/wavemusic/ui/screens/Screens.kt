package com.wavemusic.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.wavemusic.ui.WaveViewModel
import com.wavemusic.ui.components.EmptyState

@Composable
internal fun ScreenTitle(text: String) =
    Text(text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(16.dp))

@Composable
fun HomeScreen(vm: WaveViewModel) {
    val tracks by vm.tracks.collectAsState()
    val recent by vm.recentTracks.collectAsState()
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Добро пожаловать")
        if (tracks.isEmpty()) {
            EmptyState("Здесь пока тихо", "Откройте «Медиатека» и нажмите «Добавить музыку» или «Добавить папку».")
        } else {
            val (title, list) = if (recent.isNotEmpty()) "Недавно прослушанные" to recent.take(10)
            else "Новые добавления" to tracks.take(10)
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
            TrackList(vm, list)
        }
    }
}

@Composable
fun SearchScreen(vm: WaveViewModel) {
    val query by vm.query.collectAsState()
    val results by vm.searchResults.collectAsState()
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Поиск")
        OutlinedTextField(
            value = query, onValueChange = { vm.query.value = it },
            label = { Text("Песни, исполнители, альбомы") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        if (query.isNotBlank() && results.isEmpty()) {
            EmptyState("Ничего не найдено", "Попробуйте другой запрос.")
        } else {
            TrackList(vm, results)
        }
    }
}

@Composable
fun ProfileScreen(vm: WaveViewModel) {
    val tracks by vm.tracksCount.collectAsState()
    val liked by vm.likedCount.collectAsState()
    val history by vm.historyCount.collectAsState()
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Профиль")
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Композиций в библиотеке: $tracks")
            Text("В избранном: $liked")
            Text("Прослушиваний в истории: $history")
        }
    }
}
