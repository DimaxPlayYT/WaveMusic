package com.wavemusic.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.wavemusic.data.model.Artist
import com.wavemusic.data.model.Track
import com.wavemusic.ui.ArtistKey

/** Заголовок полки: «Подборка дня» + необязательное пояснение. */
@Composable
fun ShelfHeader(title: String, subtitle: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 8.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        if (subtitle != null) {
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Карточка трека для горизонтальных полок: квадратная обложка, название и исполнитель. */
@Composable
fun TrackCard(track: Track, onClick: () -> Unit, available: Boolean = true, modifier: Modifier = Modifier) {
    Column(
        modifier.width(148.dp).alpha(if (available) 1f else 0.4f)
            .clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(4.dp),
    ) {
        CoverImage(track.coverUri, 140.dp, 14.dp)
        Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
        Text(track.artistName ?: "Неизвестный исполнитель", maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Круглая карточка исполнителя: фото (или первая буква), имя, число треков. */
@Composable
fun ArtistAvatar(name: String, imageUri: String?, subtitle: String?, size: Dp, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.width(size + 16.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onClick).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (imageUri != null) {
            CoverImage(imageUri, size, size / 2)
        } else {
            Box(
                Modifier.size(size).clip(CircleShape).background(
                    Brush.linearGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = 0.75f), Color(0xFF2DD4BF).copy(alpha = 0.55f)))
                ),
                contentAlignment = Alignment.Center,
            ) { Text(name.take(1).uppercase(), style = MaterialTheme.typography.headlineMedium, color = Color.Black) }
        }
        Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 6.dp))
        if (subtitle != null) {
            Text(subtitle, maxLines = 1, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        }
    }
}

data class ArtistItem(val key: ArtistKey, val imageUri: String?, val trackCount: Int)

/**
 * Исполнители для главной и медиатеки: карточки с сервера (с фото, описанием и правками администратора)
 * и локальные — сгруппированные по имени из тегов, с обложкой первого трека.
 */
fun buildArtistItems(tracks: List<Track>, artists: List<Artist>): List<ArtistItem> {
    val counts = tracks.groupingBy { it.artistId }.eachCount()
    val server = artists.mapNotNull { a ->
        val c = counts[a.id] ?: 0
        if (c > 0) ArtistItem(ArtistKey(a.id, a.name), a.imageUri, c) else null
    }
    val serverNames = artists.map { it.name.trim().lowercase() }.toSet()
    val local = tracks.filter { it.artistId == null }
        .groupBy { (it.artistName ?: "").trim() }
        .filterKeys { it.isNotEmpty() && it.lowercase() !in serverNames }
        .map { (name, list) -> ArtistItem(ArtistKey(null, name), list.firstNotNullOfOrNull { it.coverUri }, list.size) }
    return (server + local).sortedByDescending { it.trackCount }
}
