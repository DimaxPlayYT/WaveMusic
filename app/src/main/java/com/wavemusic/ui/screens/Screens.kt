package com.wavemusic.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.KeyboardType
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
    val server by vm.serverConfig.collectAsState()
    val serverStatus by vm.serverStatus.collectAsState()
    var baseUrl by remember(server.baseUrl) { mutableStateOf(server.baseUrl) }
    var username by remember(server.username) { mutableStateOf(server.username) }
    var password by remember { mutableStateOf("") }
    var inviteCode by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Профиль")
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("Композиций в библиотеке: $tracks")
            Text("В избранном: $liked")
            Text("Прослушиваний в истории: $history")
            ScreenTitle("Сервер Wave")
            OutlinedTextField(
                value = baseUrl,
                onValueChange = { baseUrl = it },
                label = { Text("Адрес сервера") },
                placeholder = { Text("http://192.168.1.10:8000") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("Имя пользователя") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Пароль") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            OutlinedTextField(
                value = inviteCode,
                onValueChange = { inviteCode = it },
                label = { Text("Код приглашения (для регистрации)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(onClick = { vm.connectServer(baseUrl) }) { Text("Проверить") }
                Button(onClick = { vm.loginServer(baseUrl, username, password) }) { Text("Войти") }
                OutlinedButton(onClick = { vm.registerServer(baseUrl, username, password, inviteCode) }) {
                    Text("Регистрация")
                }
            }
            if (server.username.isNotBlank()) {
                OutlinedButton(
                    onClick = vm::logoutServer,
                    modifier = Modifier.padding(top = 8.dp),
                ) { Text("Выйти (${server.username})") }
            }
            serverStatus?.let {
                Text(it, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}
