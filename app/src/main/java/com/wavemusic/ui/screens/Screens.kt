package com.wavemusic.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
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
import com.wavemusic.ui.theme.glass

@Composable
internal fun ScreenTitle(text: String) =
    Text(text, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(16.dp))

@Composable
fun HomeScreen(vm: WaveViewModel, onOpenServer: () -> Unit) {
    val tracks by vm.tracks.collectAsState()
    val recent by vm.recentTracks.collectAsState()
    val session by vm.serverSession.collectAsState()
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Добро пожаловать")
        if (session == null) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp)
                    .glass(RoundedCornerShape(20.dp)).padding(16.dp),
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
        if (tracks.isEmpty()) {
            EmptyState("Здесь пока тихо", "Подключите сервер или добавьте музыку с телефона в «Медиатеке».")
        } else {
            val (title, list) = if (recent.isNotEmpty()) "Недавно прослушанные" to recent.take(10)
            else "Новые добавления" to tracks.take(10)
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(16.dp, 12.dp, 16.dp, 0.dp))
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
