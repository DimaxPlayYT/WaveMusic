package com.wavemusic.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.media3.common.Player
import com.wavemusic.player.PlayerController
import com.wavemusic.ui.theme.*
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(total / 60, total % 60)
}

/**
 * Полноэкранный плеер. Фон — размытая обложка (или живая «волна», если играет Моя волна).
 * Закрывается кнопкой «вниз», жестом вниз и кнопкой «Назад».
 */
@Composable
fun FullPlayerScreen(
    player: PlayerController,
    waveActive: Boolean,
    liked: Boolean,
    onToggleLike: () -> Unit,
    sleepLabel: String?,
    onSleepClick: () -> Unit,
    onDismiss: () -> Unit,
) {
    val state by player.state.collectAsState()
    var showLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var pos by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var dragValue by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val white = Color.White
    val backdrop = rememberBackdrop()
    val dim = white.copy(alpha = 0.65f)

    LaunchedEffect(state.isPlaying, state.currentIndex) {
        while (true) {
            if (!dragging) pos = player.position()
            delay(400)
        }
    }
    val coverScale by animateFloatAsState(if (state.isPlaying) 1f else 0.88f, spring(Spring.DampingRatioMediumBouncy), label = "cover")

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .offset { IntOffset(0, dragY.roundToInt().coerceAtLeast(0)) }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragEnd = { if (dragY > 260f) onDismiss() else dragY = 0f },
                    onDragCancel = { dragY = 0f },
                ) { _, d -> dragY = (dragY + d).coerceAtLeast(0f) }
            },
    ) {
        Box(Modifier.fillMaxSize().behindGlass(backdrop)) {
            if (waveActive) WaveBlobs(active = state.isPlaying, modifier = Modifier.fillMaxSize())
            else AmbientBackdrop(state.current?.cover, Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x66000000), Color(0xCC000000)))))

        Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 24.dp)) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onDismiss) { Icon(Icons.Filled.KeyboardArrowDown, "Свернуть", Modifier.size(32.dp), tint = white) }
                Text(
                    if (waveActive) "Моя волна" else "Сейчас играет",
                    color = white, style = MaterialTheme.typography.titleSmall,
                    textAlign = TextAlign.Center, modifier = Modifier.weight(1f),
                )
                androidx.compose.material3.TextButton(onClick = { showLyrics = !showLyrics; showQueue = false }) {
                    Text(if (showLyrics) "Обложка" else "Текст", color = white)
                }
                IconButton({ showQueue = !showQueue; showLyrics = false }) {
                    Icon(if (showQueue) Icons.Filled.Close else Icons.Filled.QueueMusic, "Очередь", tint = white)
                }
            }

            if (showLyrics && state.current != null) {
                androidx.compose.runtime.key(state.current?.id) {
                    LyricsPane(state.current!!.id, pos, player::seekTo, Modifier.fillMaxWidth().weight(1f))
                }
            } else if (showQueue) {
                LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
                    itemsIndexed(state.queue) { i, item ->
                        Row(Modifier.fillMaxWidth().clickable { player.jumpTo(i) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            CoverImage(item.cover, 44.dp, 8.dp)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    color = if (i == state.currentIndex) MaterialTheme.colorScheme.primary else white)
                                Text(item.artist ?: "Неизвестный исполнитель", maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall, color = dim)
                            }
                            IconButton({ player.removeFromQueue(i) }) { Icon(Icons.Filled.Close, "Убрать из очереди", tint = dim) }
                        }
                    }
                }
            } else {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(
                        Modifier.fillMaxWidth().aspectRatio(1f)
                            .graphicsLayer { scaleX = coverScale; scaleY = coverScale },
                    ) { CoverImageFill(state.current?.cover, 24.dp, Modifier.fillMaxSize()) }
                }
            }

            Row(Modifier.fillMaxWidth().padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(state.current?.title ?: "Ничего не играет", color = white, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                    Text(state.error ?: state.current?.artist ?: "Неизвестный исполнитель", maxLines = 1,
                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
                        color = if (state.error != null) MaterialTheme.colorScheme.error else dim)
                }
                IconButton(onToggleLike, enabled = state.current != null) {
                    Icon(if (liked) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        if (liked) "Убрать из избранного" else "В избранное",
                        Modifier.size(28.dp), tint = if (liked) MaterialTheme.colorScheme.primary else white)
                }
            }

            val dur = state.durationMs.coerceAtLeast(1L)
            Slider(
                value = if (dragging) dragValue else (pos.toFloat() / dur).coerceIn(0f, 1f),
                onValueChange = { dragging = true; dragValue = it },
                onValueChangeFinished = {
                    val target = (dragValue * dur).toLong()
                    player.seekTo(target); pos = target; dragging = false
                },
                colors = SliderDefaults.colors(thumbColor = white, activeTrackColor = white, inactiveTrackColor = white.copy(alpha = 0.25f)),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(formatTime(if (dragging) (dragValue * dur).toLong() else pos), style = MaterialTheme.typography.bodySmall, color = dim)
                Text(formatTime(state.durationMs), style = MaterialTheme.typography.bodySmall, color = dim)
            }

            Row(Modifier.fillMaxWidth().padding(top = 8.dp).liquid(backdrop, CircleShape, onArtwork = true).padding(vertical = 5.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                IconButton(player::toggleShuffle) {
                    Icon(Icons.Filled.Shuffle, "Перемешать", tint = if (state.shuffle) MaterialTheme.colorScheme.primary else dim)
                }
                IconButton(player::previous) { Icon(Icons.Filled.SkipPrevious, "Предыдущий", Modifier.size(36.dp), tint = white) }
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(white).clickable { player.togglePlay() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (state.isPlaying) "Пауза" else "Воспроизвести", Modifier.size(40.dp), tint = Color.Black)
                }
                IconButton(player::next) { Icon(Icons.Filled.SkipNext, "Следующий", Modifier.size(36.dp), tint = white) }
                IconButton(player::cycleRepeat) {
                    val on = state.repeatMode != Player.REPEAT_MODE_OFF
                    Icon(if (state.repeatMode == Player.REPEAT_MODE_ONE) Icons.Filled.RepeatOne else Icons.Filled.Repeat,
                        "Повтор", tint = if (on) MaterialTheme.colorScheme.primary else dim)
                }
            }
            Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                IconButton(onSleepClick) {
                    Icon(Icons.Filled.Bedtime, "Таймер сна", tint = if (sleepLabel != null) MaterialTheme.colorScheme.primary else dim)
                }
                if (sleepLabel != null) Text(sleepLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}
