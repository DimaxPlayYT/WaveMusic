package com.wavemusic.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material3.Button
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wavemusic.ui.WaveMood
import com.wavemusic.ui.WaveViewModel
import com.wavemusic.ui.components.CoverImage
import com.wavemusic.ui.components.EmptyState
import com.wavemusic.ui.theme.glass
import androidx.compose.foundation.shape.RoundedCornerShape

@Composable
fun WaveScreen(vm: WaveViewModel) {
    val count by vm.tracksCount.collectAsState()
    val active by vm.waveActive.collectAsState()
    val mood by vm.waveMood.collectAsState()
    val online by vm.isOnline.collectAsState()
    val ps by vm.player.state.collectAsState()
    val liked by vm.likedIds.collectAsState()
    val message by vm.importMessage.collectAsState()

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Моя волна")
        if (count == 0) {
            EmptyState("Волне нужна музыка", "Добавьте композиции в «Медиатеке» — волна подстроится под ваши лайки и прослушивания.")
            return@Column
        }
        if (!online) {
            Text(
                "Нет интернета: в волне только локальные и скачанные композиции",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        Row(
            Modifier.padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WaveMood.entries.forEach { m ->
                FilterChip(selected = mood == m, onClick = { vm.waveMood.value = m }, label = { Text(m.label) })
            }
        }
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            if (!active) Button({ vm.startWave() }) { Text("Запустить волну") }
            else OutlinedButton({ vm.startWave() }) { Text("Обновить волну") }
        }
        message?.takeIf { !active }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp))
        }

        val cur = ps.current
        if (active && cur != null) {
            Column(
                Modifier.fillMaxWidth().padding(16.dp).glass(RoundedCornerShape(28.dp)).padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CoverImage(cur.cover, 200.dp, 16.dp)
                Text(cur.title, style = MaterialTheme.typography.titleLarge, maxLines = 2,
                    overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 12.dp))
                Text(cur.artist ?: "Неизвестный исполнитель", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton({ vm.waveDislikeCurrent() }) { Icon(Icons.Filled.ThumbDown, "Не рекомендовать") }
                    IconButton({ vm.toggleLike(cur.id) }) {
                        val isLiked = cur.id in liked
                        Icon(if (isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            if (isLiked) "Убрать из избранного" else "Нравится",
                            tint = if (isLiked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    }
                    FilledIconButton({ vm.player.togglePlay() }, Modifier.size(56.dp)) {
                        Icon(if (ps.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            if (ps.isPlaying) "Пауза" else "Воспроизвести")
                    }
                    IconButton({ vm.player.next() }) { Icon(Icons.Filled.SkipNext, "Пропустить") }
                }
            }
            val upcoming = ps.queue.drop(ps.currentIndex + 1).take(10)
            if (upcoming.isNotEmpty()) {
                Text("Далее в волне", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(horizontal = 16.dp))
                LazyColumn(Modifier.weight(1f)) {
                    itemsIndexed(upcoming) { i, q ->
                        Column(Modifier.fillMaxWidth().clickable { vm.player.jumpTo(ps.currentIndex + 1 + i) }
                            .padding(horizontal = 16.dp, vertical = 8.dp)) {
                            Text(q.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(q.artist ?: "Неизвестный исполнитель", maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}
