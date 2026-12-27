package com.wavemusic.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wavemusic.data.ThemeMode
import com.wavemusic.data.net.AdminUser
import com.wavemusic.ui.WaveMood
import com.wavemusic.ui.WaveViewModel
import com.wavemusic.ui.components.ConfirmDialog
import com.wavemusic.ui.theme.AccentPresets
import com.wavemusic.ui.theme.glass

private const val APP_VERSION = "0.8.0"

private fun formatDuration(ms: Long): String {
    val min = ms / 60_000
    return if (min >= 60) "${min / 60} ч ${min % 60} мин" else "$min мин"
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth()
            .glass(RoundedCornerShape(20.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium)
        content()
    }
}

@Composable
private fun Hint(text: String) =
    Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun TextInputDialog(
    title: String, label: String, initial: String = "", secret: Boolean = false, confirm: String = "Сохранить",
    onConfirm: (String) -> Unit, onDismiss: () -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value, { value = it }, label = { Text(label) }, singleLine = true,
                visualTransformation = if (secret) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
            )
        },
        confirmButton = { TextButton({ onConfirm(value) }, enabled = value.isNotBlank()) { Text(confirm) } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена") } },
    )
}

@Composable
private fun ChangePasswordDialog(onConfirm: (String, String) -> Unit, onDismiss: () -> Unit) {
    var old by remember { mutableStateOf("") }
    var new by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Смена пароля") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(old, { old = it }, label = { Text("Старый пароль") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
                OutlinedTextField(new, { new = it }, label = { Text("Новый пароль (от 6 символов)") }, singleLine = true, visualTransformation = PasswordVisualTransformation())
            }
        },
        confirmButton = { TextButton({ onConfirm(old, new) }, enabled = old.isNotBlank() && new.length >= 6) { Text("Сменить") } },
        dismissButton = { TextButton(onDismiss) { Text("Отмена") } },
    )
}

@Composable
fun ProfileScreen(vm: WaveViewModel) {
    val tracks by vm.tracksCount.collectAsState()
    val liked by vm.likedCount.collectAsState()
    val stats by vm.profileStats.collectAsState()
    val session by vm.serverSession.collectAsState()
    val settings by vm.settings.collectAsState()
    val mood by vm.waveMood.collectAsState()

    var showNameDialog by rememberSaveable { mutableStateOf(false) }
    var confirmHistory by rememberSaveable { mutableStateOf(false) }
    var confirmDislikes by rememberSaveable { mutableStateOf(false) }

    val name = settings.displayName.ifBlank { session?.username ?: "Слушатель" }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        // ---------- шапка ----------
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(72.dp).clip(CircleShape).background(
                    Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary, Color(0xFF2DD4BF)))
                ),
                contentAlignment = Alignment.Center,
            ) {
                Text(name.take(1).uppercase(), style = MaterialTheme.typography.headlineMedium, color = Color.Black)
            }
            Column(Modifier.padding(start = 16.dp).weight(1f)) {
                Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    session?.let { "Аккаунт: ${it.username}" + if (it.isAdmin) " · администратор" else "" } ?: "Локальный профиль",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton({ showNameDialog = true }) { Icon(Icons.Filled.Edit, "Изменить имя") }
        }

        Section("Статистика") {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                StatCell("$tracks", "треков")
                StatCell("$liked", "в избранном")
                StatCell("${stats.plays}", "прослушиваний")
            }
            if (stats.totalMs > 0) Hint("Всего прослушано: ${formatDuration(stats.totalMs)}")
        }

        if (stats.topArtists.isNotEmpty() || stats.topTracks.isNotEmpty()) {
            Section("Любимое") {
                if (stats.topArtists.isNotEmpty()) {
                    Text("Исполнители", style = MaterialTheme.typography.titleSmall)
                    val max = stats.topArtists.first().second.coerceAtLeast(1L)
                    stats.topArtists.forEach { (artist, ms) ->
                        Column {
                            Row {
                                Text(artist, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(formatDuration(ms), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Box(Modifier.padding(top = 2.dp).fillMaxWidth().height(4.dp).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant)) {
                                Box(Modifier.fillMaxWidth(ms.toFloat() / max).fillMaxHeight().clip(CircleShape).background(MaterialTheme.colorScheme.primary))
                            }
                        }
                    }
                }
                if (stats.topTracks.isNotEmpty()) {
                    Text("Треки", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
                    stats.topTracks.forEachIndexed { i, (t, plays) ->
                        Row {
                            Text("${i + 1}. ${t.title}", Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("$plays ×", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // ---------- тема ----------
        Section("Оформление") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { m ->
                    FilterChip(selected = settings.themeMode == m, onClick = { vm.setTheme(m) }, label = { Text(m.label) })
                }
            }
            val effectiveDark = settings.themeMode == ThemeMode.Dark ||
                (settings.themeMode == ThemeMode.System && isSystemInDarkTheme())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("AMOLED")
                    Hint(if (effectiveDark) "Чисто чёрный фон — экономит заряд на OLED" else "Доступно в тёмной теме")
                }
                Switch(checked = settings.amoled, onCheckedChange = { vm.setAmoled(it) }, enabled = effectiveDark)
            }
            Text("Цвет акцента", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 4.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AccentPresets.forEachIndexed { i, (_, color) ->
                    Box(
                        Modifier.size(38.dp).clip(CircleShape).background(color)
                            .then(if (settings.accentIndex == i) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                            .clickable { vm.setAccent(i) },
                    )
                }
            }
        }

        // ---------- звук ----------
        Section("Звук") {
            EqualizerBlock(vm)
            val sleepMs by vm.sleepRemainingMs.collectAsState()
            val sleepEnd by vm.sleepEndOfTrack.collectAsState()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Таймер сна")
                    Hint(
                        sleepMs?.let { "Остановка через ${it / 60_000 + 1} мин" }
                            ?: if (sleepEnd) "Остановка после текущего трека" else "Выключен",
                    )
                }
                OutlinedButton({ vm.showSleepDialog.value = true }) { Text("Настроить") }
            }
        }

        DownloadsSection(vm)

        // ---------- рекомендации ----------
        Section("Звучание") {
            Text("Плавный переход между треками", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 2, 4, 6, 8).forEach { s ->
                    FilterChip(settings.crossfade == s, { vm.setFade(s) },
                        label = { Text(if (s == 0) "Выкл." else "$s с") })
                }
            }
            Hint("Для локальных и скачанных песен. Пропускается при повторе трека и таймере до конца песни.")
            Text("Качество с сервера", style = MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 128, 192).forEach { kbps ->
                    FilterChip(settings.streamRate == kbps, { vm.setRate(kbps) },
                        label = { Text(if (kbps == 0) "Оригинал" else "$kbps кбит/с") })
                }
            }
            Hint("Сжатие требует Wave Server 0.8 с FFmpeg. Иначе играет оригинал. Загрузки всегда в исходном качестве.")
        }

        Section("Рекомендации") {
            Text("Настроение «Моей волны»", style = MaterialTheme.typography.titleSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WaveMood.entries.forEach { m ->
                    FilterChip(selected = mood == m, onClick = { vm.setMood(m) }, label = { Text(m.label) })
                }
            }
            Hint("Доля новых треков — примерно 10%, 25% или 50%. При смене режима текущая песня продолжит играть.")
            OutlinedButton({ confirmDislikes = true }) { Text("Сбросить «Не рекомендовать»") }
        }

        // ---------- сервер ----------
        ServerSection(vm)

        // ---------- администратор ----------
        if (session?.isAdmin == true) AdminSection(vm)

        // ---------- данные ----------
        Section("Данные") {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ confirmHistory = true }) { Text("Очистить историю") }
                OutlinedButton({ vm.clearCoverCache() }) { Text("Очистить кэш обложек") }
            }
        }

        Section("О приложении") {
            Text("Wave Music $APP_VERSION")
            Hint("Личный музыкальный сервис: своя библиотека, свой сервер, свои рекомендации.")
        }
        Box(Modifier.size(24.dp))
    }

    if (showNameDialog) {
        TextInputDialog("Ваше имя", "Имя в приложении", settings.displayName,
            onConfirm = { vm.setDisplayName(it); showNameDialog = false }, onDismiss = { showNameDialog = false })
    }
    if (confirmHistory) {
        ConfirmDialog("Очистить историю?", "Рекомендации «Моей волны» станут менее точными.", "Очистить",
            onConfirm = { vm.clearHistory(); confirmHistory = false }, onDismiss = { confirmHistory = false })
    }
    if (confirmDislikes) {
        ConfirmDialog("Сбросить «Не рекомендовать»?", "Все скрытые из рекомендаций треки снова смогут попадать в волну.", "Сбросить",
            onConfirm = { vm.resetDislikes(); confirmDislikes = false }, onDismiss = { confirmDislikes = false })
    }
}

@Composable
private fun StatCell(value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.primary)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------------------------------------------------------------- эквалайзер
@Composable
private fun EqualizerBlock(vm: WaveViewModel) {
    val info by vm.eqInfo.collectAsState()
    val settings by vm.settings.collectAsState()
    val i = info
    if (i == null) {
        Text("Эквалайзер")
        Hint("Станет доступен после первого запуска трека. Если не появился — устройство не поддерживает системный эквалайзер.")
        return
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Эквалайзер", Modifier.weight(1f))
        Switch(checked = settings.eqEnabled, onCheckedChange = { vm.setEqEnabled(it) })
    }
    if (i.presets.isNotEmpty()) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            i.presets.forEachIndexed { idx, name ->
                FilterChip(selected = false, onClick = { vm.applyEqPreset(idx) }, label = { Text(name) })
            }
        }
    }
    val bands = i.centerFreqsHz.size
    val levels = remember(settings.eqLevels, bands) {
        mutableStateListOf<Int>().apply {
            addAll(settings.eqLevels.take(bands))
            while (size < bands) add(0)
        }
    }
    for (b in 0 until bands) {
        val hz = i.centerFreqsHz[b]
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (hz >= 1000) "${hz / 1000} кГц" else "$hz Гц", Modifier.width(64.dp), style = MaterialTheme.typography.bodySmall)
            Slider(
                value = levels[b].toFloat(),
                onValueChange = { levels[b] = it.toInt(); vm.previewEq(levels.toList()) },
                onValueChangeFinished = { vm.commitEq(levels.toList()) },
                valueRange = i.minLevel.toFloat()..i.maxLevel.toFloat(),
                modifier = Modifier.weight(1f),
            )
            Text("%+d дБ".format(levels[b] / 100), Modifier.width(52.dp), style = MaterialTheme.typography.bodySmall)
        }
    }
}

// ---------------------------------------------------------------- сервер
@Composable
private fun ServerSection(vm: WaveViewModel) {
    val session by vm.serverSession.collectAsState()
    val busy by vm.serverBusy.collectAsState()
    val message by vm.serverMessage.collectAsState()

    var url by rememberSaveable { mutableStateOf(vm.lastServerUrl) }
    var user by rememberSaveable { mutableStateOf(vm.lastServerUser) }
    var pass by rememberSaveable { mutableStateOf("") }
    var invite by rememberSaveable { mutableStateOf("") }
    var confirmLogout by rememberSaveable { mutableStateOf(false) }
    var confirmEverywhere by rememberSaveable { mutableStateOf(false) }
    var showPassword by rememberSaveable { mutableStateOf(false) }

    Section("Сервер") {
        val s = session
        if (s != null) {
            Text("Адрес: ${s.url}")
            Text("Аккаунт: ${s.username}")
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ vm.refreshCatalog() }, enabled = !busy) { Text("Обновить каталог") }
                OutlinedButton({ vm.syncNow() }, enabled = !busy) { Text("Синхронизировать") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ showPassword = true }, enabled = !busy) { Text("Сменить пароль") }
                OutlinedButton({ confirmLogout = true }, enabled = !busy) { Text("Выйти") }
                OutlinedButton({ confirmEverywhere = true }, enabled = !busy) { Text("Выйти везде") }
            }
        } else {
            Hint("Адрес вашего Wave Server: http://100.x.y.z:8000 (адрес из Tailscale) или http://192.168.x.x:8000 дома.")
            OutlinedTextField(url, { url = it }, label = { Text("Адрес сервера") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(user, { user = it }, label = { Text("Имя пользователя") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(pass, { pass = it }, label = { Text("Пароль") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(invite, { invite = it }, label = { Text("Код приглашения (только для регистрации)") },
                singleLine = true, modifier = Modifier.fillMaxWidth())
            val ready = url.isNotBlank() && user.isNotBlank() && pass.isNotBlank() && !busy
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ vm.connect(url, user, pass, invite, register = false) }, enabled = ready) { Text("Войти") }
                OutlinedButton({ vm.connect(url, user, pass, invite, register = true) }, enabled = ready) { Text("Создать аккаунт") }
            }
            Hint("Первый аккаунт на сервере создаётся без кода и становится администратором.")
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    }

    if (confirmLogout) {
        ConfirmDialog("Выйти из аккаунта?", "Музыка с сервера и скачанные треки будут удалены с телефона. На сервере всё сохранится.", "Выйти",
            onConfirm = { confirmLogout = false; vm.disconnect() }, onDismiss = { confirmLogout = false })
    }
    if (confirmEverywhere) {
        ConfirmDialog("Выйти на всех устройствах?", "Придётся войти заново везде, включая этот телефон.", "Выйти везде",
            onConfirm = { confirmEverywhere = false; vm.logoutEverywhere() }, onDismiss = { confirmEverywhere = false })
    }
    if (showPassword) {
        ChangePasswordDialog(onConfirm = { o, n -> vm.changePassword(o, n); showPassword = false }, onDismiss = { showPassword = false })
    }
}

// ---------------------------------------------------------------- администратор
@Composable
private fun AdminSection(vm: WaveViewModel) {
    val stats by vm.adminStats.collectAsState()
    val users by vm.adminUsers.collectAsState()
    val message by vm.adminMessage.collectAsState()
    val clipboard = LocalClipboardManager.current

    var resetFor by remember { mutableStateOf<AdminUser?>(null) }
    var deleteFor by remember { mutableStateOf<AdminUser?>(null) }
    var confirmInvite by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { vm.loadAdmin() }

    Section("Администрирование") {
        val st = stats
        if (st == null) {
            Hint("Загрузка данных сервера…")
        } else {
            Text("Пользователей: ${st.users} · Треков: ${st.tracks} · Плейлистов: ${st.playlists}")
            Text("Размер библиотеки: %.2f ГБ".format(st.libraryBytes / 1_073_741_824.0))
            Hint("Прослушиваний в истории: ${st.historyEvents}. Версия сервера: ${st.version}")
            Hint("Папка с музыкой: ${st.musicDir}")
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Код приглашения")
                    Text(st.inviteCode, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
                }
                TextButton({ clipboard.setText(AnnotatedString(st.inviteCode)) }) { Text("Копировать") }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ vm.adminRescan() }, enabled = !st.scanRunning) { Text(if (st.scanRunning) "Сканирование…" else "Пересканировать музыку") }
                OutlinedButton({ confirmInvite = true }) { Text("Новый код") }
                OutlinedButton({ vm.loadAdmin() }) { Text("Обновить") }
            }
        }
        Text("Пользователи", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp))
        users.forEach { u ->
            Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Text(u.username + if (u.isAdmin) "  ·  админ" else "", style = MaterialTheme.typography.bodyLarge)
                Hint("Устройств: ${u.sessions} · прослушиваний: ${u.plays}")
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    TextButton({ resetFor = u }) { Text("Пароль") }
                    TextButton({ vm.adminSetAdmin(u.id, !u.isAdmin) }) { Text(if (u.isAdmin) "Снять админа" else "Сделать админом") }
                    TextButton({ deleteFor = u }) { Text("Удалить") }
                }
            }
        }
        message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
    }

    resetFor?.let { u ->
        TextInputDialog("Новый пароль для ${u.username}", "Пароль (от 6 символов)", secret = true, confirm = "Сбросить",
            onConfirm = { if (it.length >= 6) { vm.adminResetPassword(u.id, it); resetFor = null } }, onDismiss = { resetFor = null })
    }
    deleteFor?.let { u ->
        ConfirmDialog("Удалить пользователя?", "Аккаунт «${u.username}», его лайки, история и плейлисты будут удалены с сервера. Музыка останется.", "Удалить",
            onConfirm = { vm.adminDeleteUser(u.id); deleteFor = null }, onDismiss = { deleteFor = null })
    }
    if (confirmInvite) {
        ConfirmDialog("Обновить код приглашения?", "Старый код перестанет работать. Уже созданные аккаунты не затрагиваются.", "Обновить",
            onConfirm = { vm.adminRotateInvite(); confirmInvite = false }, onDismiss = { confirmInvite = false })
    }
}

@Composable
private fun DownloadsSection(vm: WaveViewModel) {
    val settings by vm.settings.collectAsState()
    val info by vm.downloads.collectAsState()
    val progress by vm.downloadProgress.collectAsState()
    var confirm by rememberSaveable { mutableStateOf(false) }
    val done = info.filter { it.status == "DONE" }
    val bytes = done.sumOf { it.sizeBytes ?: 0L }

    Section("Загрузки и офлайн") {
        Text("Скачано: ${done.size} · %.1f МБ".format(bytes / 1_048_576.0))
        if (progress.isNotEmpty()) Hint("В очереди и в процессе: ${progress.size}")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Только по Wi‑Fi")
                Hint("Не тратить мобильный интернет на загрузки")
            }
            Switch(checked = settings.wifiOnlyDownloads, onCheckedChange = { vm.setWifiOnly(it) })
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Скачивать понравившееся")
                Hint("Треки с ♥ сохраняются на телефон автоматически")
            }
            Switch(checked = settings.autoDownloadLikes, onCheckedChange = { vm.setAutoDownloadLikes(it) })
        }
        Hint("Скачанные треки играют без интернета. Загрузки продолжаются, даже если закрыть приложение.")
        if (done.isNotEmpty()) OutlinedButton({ confirm = true }) { Text("Удалить все загрузки") }
    }
    if (confirm) {
        ConfirmDialog("Удалить все загрузки?", "Скачанные треки будут удалены с телефона. На сервере они останутся.", "Удалить",
            onConfirm = { vm.deleteAllDownloads(); confirm = false }, onDismiss = { confirm = false })
    }
}
