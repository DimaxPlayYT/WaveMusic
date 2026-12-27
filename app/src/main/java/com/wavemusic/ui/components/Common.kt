package com.wavemusic.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wavemusic.data.model.Track
import com.wavemusic.player.PlayerUiState
import com.wavemusic.ui.theme.*
import androidx.compose.material.icons.filled.SkipNext

@Composable
fun EmptyState(title: String, hint: String, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
            Text(
                hint,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

data class TrackMenu(
    val liked: Boolean,
    val onToggleLike: () -> Unit,
    val disliked: Boolean,
    val onToggleDislike: () -> Unit,
    val onAddToPlaylist: () -> Unit,
    /** true — трек с сервера: правка и удаление из библиотеки недоступны, но можно скачать. */
    val isServer: Boolean,
    val downloaded: Boolean,
    val onDownload: () -> Unit,
    val onDeleteDownload: () -> Unit,
    val onEdit: () -> Unit,
    val onRemove: () -> Unit,
    val onGoToArtist: (() -> Unit)? = null,
    val onRadio: (() -> Unit)? = null,
    val admin: Boolean = false,
)

@Composable
fun TrackRow(
    track: Track,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    menu: TrackMenu? = null,
    trailing: @Composable (() -> Unit)? = null,
    available: Boolean = true,
    downloaded: Boolean = false,
) {
    Row(
        modifier.fillMaxWidth().alpha(if (available) 1f else 0.4f)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(track.coverUri, 48.dp, 8.dp)
        Column(Modifier.weight(1f)) {
            Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Text(
                track.artistName ?: "Неизвестный исполнитель",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        trailing?.invoke()
        if (downloaded) {
            Icon(Icons.Filled.DownloadDone, "Скачано", Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
        }
        if (menu != null) {
            var open by remember { mutableStateOf(false) }
            Box {
                IconButton(onClick = { open = true }) { Icon(Icons.Filled.MoreVert, "Меню") }
                DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                    DropdownMenuItem(
                        text = { Text(if (menu.liked) "Убрать из избранного" else "В избранное") },
                        onClick = { open = false; menu.onToggleLike() },
                    )
                    DropdownMenuItem(
                        text = { Text(if (menu.disliked) "Вернуть в рекомендации" else "Не рекомендовать") },
                        onClick = { open = false; menu.onToggleDislike() },
                    )
                    menu.onGoToArtist?.let { go ->
                        DropdownMenuItem(text = { Text("К исполнителю") }, onClick = { open = false; go() })
                    }
                    menu.onRadio?.let { radio ->
                        DropdownMenuItem(text = { Text("Запустить радио") }, onClick = { open = false; radio() })
                    }
                    DropdownMenuItem(text = { Text("В плейлист") }, onClick = { open = false; menu.onAddToPlaylist() })
                    if (menu.isServer) {
                        if (menu.admin) DropdownMenuItem(text = { Text("Изменить на сервере") }, onClick = { open = false; menu.onEdit() })
                        if (menu.downloaded) DropdownMenuItem(text = { Text("Удалить загрузку") }, onClick = { open = false; menu.onDeleteDownload() })
                        else DropdownMenuItem(text = { Text("Скачать на телефон") }, onClick = { open = false; menu.onDownload() })
                    } else {
                        DropdownMenuItem(text = { Text("Редактировать") }, onClick = { open = false; menu.onEdit() })
                        DropdownMenuItem(text = { Text("Удалить из библиотеки") }, onClick = { open = false; menu.onRemove() })
                    }
                }
            }
        }
    }
}

@Composable
fun MiniPlayer(backdrop: Backdrop, onNext: () -> Unit, state: PlayerUiState, onToggle: () -> Unit, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val current = state.current
    Row(
        modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp)
            .liquid(backdrop, RoundedCornerShape(26.dp))
            .clickable(enabled = current != null, onClick = onOpen)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverImage(current?.cover, 44.dp, 15.dp)
        Column(Modifier.weight(1f)) {
            Text(current?.title ?: "Ничего не играет", maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                state.error ?: current?.artist ?: "Wave Music",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = if (state.error != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        IconButton(onClick = onNext, enabled = state.currentIndex < state.queue.lastIndex) {
            Icon(Icons.Filled.SkipNext, "Дальше")
        }
        IconButton(onClick = onToggle, enabled = current != null) {
            Icon(if (state.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, if (state.isPlaying) "Пауза" else "Воспроизвести")
        }
    }
}
