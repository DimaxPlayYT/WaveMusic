package com.wavemusic.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.ThumbDown
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wavemusic.ui.WaveMood
import com.wavemusic.ui.WaveViewModel

/** Карточка «Моя волна» на главном экране: живой фон, запуск волны, оценка и пропуск треков. */
@Composable
fun WaveHero(vm: WaveViewModel, modifier: Modifier = Modifier) {
    val count by vm.tracksCount.collectAsState()
    val active by vm.waveActive.collectAsState()
    val mood by vm.waveMood.collectAsState()
    val online by vm.isOnline.collectAsState()
    val ps by vm.player.state.collectAsState()
    val liked by vm.likedIds.collectAsState()
    val message by vm.importMessage.collectAsState()
    val waveTitle by vm.waveTitle.collectAsState()

    val playing = active && ps.isPlaying
    val cur = ps.current
    val white = Color.White

    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(Color(0xFF07100C))) {
        WaveBlobs(active = playing, modifier = Modifier.matchParentSize())
        // затемнение снизу, чтобы текст читался на ярких пятнах
        Box(Modifier.matchParentSize().background(
            androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000)))
        ))
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (active) waveTitle else "Моя волна", style = MaterialTheme.typography.headlineMedium, color = white,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    count == 0 -> "Добавьте музыку, и волна подстроится под вас"
                    active && cur != null -> cur.title
                    else -> "Музыка под ваше настроение"
                },
                style = MaterialTheme.typography.bodyMedium,
                color = white.copy(alpha = 0.85f),
                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
            if (active && cur != null) {
                Text(
                    cur.artist ?: "Неизвестный исполнитель",
                    style = MaterialTheme.typography.bodySmall, color = white.copy(alpha = 0.65f), maxLines = 1,
                )
            }

            Box(Modifier.padding(vertical = 14.dp).size(132.dp), contentAlignment = Alignment.Center) {
                PulseRings(active = playing, modifier = Modifier.matchParentSize())
                Box(
                    Modifier.size(84.dp).clip(CircleShape).background(white),
                    contentAlignment = Alignment.Center,
                ) {
                    IconButton(
                        onClick = { if (active) vm.player.togglePlay() else vm.startWave() },
                        enabled = count > 0,
                        modifier = Modifier.size(84.dp),
                    ) {
                        Icon(
                            if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            if (playing) "Пауза" else "Запустить волну",
                            Modifier.size(44.dp), tint = Color.Black,
                        )
                    }
                }
            }

            if (active && cur != null) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                    IconButton({ vm.waveDislikeCurrent() }) { Icon(Icons.Filled.ThumbDown, "Не рекомендовать", tint = white) }
                    IconButton({ vm.toggleLike(cur.id) }) {
                        val isLiked = cur.id in liked
                        Icon(
                            if (isLiked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                            if (isLiked) "Убрать из избранного" else "Нравится",
                            tint = if (isLiked) MaterialTheme.colorScheme.primary else white,
                        )
                    }
                    IconButton({ vm.player.next() }) { Icon(Icons.Filled.SkipNext, "Пропустить", tint = white) }
                }
            }

            Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                WaveMood.entries.forEach { m ->
                    FilterChip(
                        selected = mood == m,
                        onClick = { vm.setMood(m) },
                        label = { Text(m.label) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color(0x33FFFFFF),
                            labelColor = white,
                            selectedContainerColor = white,
                            selectedLabelColor = Color.Black,
                        ),
                        border = null,
                    )
                }
            }
            if (!online) {
                Text(
                    "Нет интернета: в волне только скачанные и локальные треки",
                    style = MaterialTheme.typography.bodySmall, color = white.copy(alpha = 0.8f),
                    textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp),
                )
            }
            message?.takeIf { !active }?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = white.copy(alpha = 0.8f), modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}
