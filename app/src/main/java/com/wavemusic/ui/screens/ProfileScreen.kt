package com.wavemusic.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.wavemusic.ui.WaveViewModel
import com.wavemusic.ui.components.ConfirmDialog
import com.wavemusic.ui.theme.glass

@Composable
fun ProfileScreen(vm: WaveViewModel) {
    val tracks by vm.tracksCount.collectAsState()
    val liked by vm.likedCount.collectAsState()
    val history by vm.historyCount.collectAsState()
    val session by vm.serverSession.collectAsState()
    val busy by vm.serverBusy.collectAsState()
    val message by vm.serverMessage.collectAsState()

    var url by rememberSaveable { mutableStateOf(vm.lastServerUrl) }
    var user by rememberSaveable { mutableStateOf(vm.lastServerUser) }
    var pass by rememberSaveable { mutableStateOf("") }
    var invite by rememberSaveable { mutableStateOf("") }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenTitle("Профиль")

        Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(16.dp)) {
            Text("Статистика", style = MaterialTheme.typography.titleMedium)
            Text("Композиций в библиотеке: $tracks")
            Text("В избранном: $liked")
            Text("Прослушиваний в истории: $history")
        }

        Column(
            Modifier.padding(16.dp).fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Сервер", style = MaterialTheme.typography.titleMedium)
            val s = session
            if (s != null) {
                Text("Адрес: ${s.url}")
                Text("Аккаунт: ${s.username}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.syncNow() }, enabled = !busy) { Text("Синхронизировать") }
                    OutlinedButton(onClick = { confirmLogout = true }, enabled = !busy) { Text("Выйти") }
                }
            } else {
                Text(
                    "Адрес вашего Wave Server, например http://100.64.0.1:8000 (адрес из Tailscale) или http://192.168.1.5:8000 дома.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedTextField(url, { url = it }, label = { Text("Адрес сервера") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(user, { user = it }, label = { Text("Имя пользователя") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    pass, { pass = it }, label = { Text("Пароль") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    invite, { invite = it }, label = { Text("Код приглашения (только для регистрации)") },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                val ready = url.isNotBlank() && user.isNotBlank() && pass.isNotBlank() && !busy
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { vm.connect(url, user, pass, invite, register = false) }, enabled = ready) { Text("Войти") }
                    OutlinedButton(onClick = { vm.connect(url, user, pass, invite, register = true) }, enabled = ready) { Text("Создать аккаунт") }
                }
                Text(
                    "Первый аккаунт на сервере создаётся без кода и становится администратором.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        }
    }

    if (confirmLogout) {
        ConfirmDialog(
            "Выйти из аккаунта?",
            "Музыка с сервера и скачанные треки будут удалены с телефона. На сервере всё сохранится.",
            "Выйти",
            onConfirm = { confirmLogout = false; vm.disconnect() },
            onDismiss = { confirmLogout = false },
        )
    }
}
