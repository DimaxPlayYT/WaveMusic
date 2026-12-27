package com.wavemusic.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wavemusic.WaveApp
import com.wavemusic.player.Caption
import com.wavemusic.player.Lyrics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun LyricsPane(id: String, position: Long, seek: (Long) -> Unit, modifier: Modifier) {
    val context = LocalContext.current
    val app = context.applicationContext as WaveApp
    val scope = rememberCoroutineScope()
    val file = remember(id) { File(app.filesDir, "lyrics/" + android.net.Uri.encode(id) + ".lrc") }
    var lines by remember(id) { mutableStateOf(emptyList<Caption>()) }
    var status by remember(id) { mutableStateOf("Ищем текст…") }
    var revision by remember(id) { mutableIntStateOf(0) }
    val state = rememberLazyListState()
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) scope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)!!.use { input ->
                        val buffer = ByteArray(262145)
                        var n = 0
                        while (n < buffer.size) {
                            val read = input.read(buffer, n, buffer.size - n)
                            if (read <= 0) break
                            n += read
                        }
                        require(n in 1..262144)
                        buffer.copyOf(n)
                    }
                    val raw = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
                    require('\u0000' !in raw && '\uFFFD' !in raw && Lyrics.parse(raw).isNotEmpty())
                    file.parentFile?.mkdirs()
                    file.writeText(raw)
                }.isSuccess
            }
            if (saved) revision++ else status = "Выберите текст UTF-8 размером до 256 КБ"
        }
    }
    LaunchedEffect(id, revision) {
        lines = withContext(Dispatchers.IO) {
            val raw = runCatching {
                when {
                    file.isFile -> file.readText()
                    id.startsWith("srv:") -> app.serverClient.lyrics(id.removePrefix("srv:"))
                    else -> ""
                }
            }.getOrDefault("")
            Lyrics.parse(raw)
        }
        status = if (lines.isEmpty()) "Загрузите свой файл LRC или TXT" else ""
    }
    val current = lines.indexOfLast { it.ms in 0..position }
    LaunchedEffect(current) {
        if (current >= 0) state.animateScrollToItem((current - 1).coerceAtLeast(0))
    }
    Column(modifier) {
        TextButton({ picker.launch(arrayOf("text/*", "application/octet-stream", "application/x-subrip", "application/x-lrc")) }) {
            Text(if (lines.isEmpty()) "Открыть файл" else "Заменить текст", color = Color.White)
        }
        if (status.isNotEmpty()) Text(status, color = Color.White)
        LazyColumn(state = state) {
            itemsIndexed(lines) { i, line ->
                Text(line.text, style = MaterialTheme.typography.titleLarge,
                    color = Color.White.copy(alpha = if (i == current || line.ms < 0) 1f else .58f),
                    modifier = Modifier.fillMaxWidth().clickable(enabled = line.ms >= 0) { seek(line.ms) }.padding(vertical = 8.dp))
            }
        }
    }
}
