package com.wavemusic.ui.screens

import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.wavemusic.data.model.Track
import com.wavemusic.ui.UiDialog
import com.wavemusic.ui.WaveViewModel
import com.wavemusic.ui.components.TrackMenu
import com.wavemusic.ui.components.TrackRow

/** Список треков: нажатие запускает очередь из этого списка, меню — избранное/плейлист/правка/удаление. */
@Composable
fun TrackList(
    vm: WaveViewModel,
    tracks: List<Track>,
    modifier: Modifier = Modifier,
    trailing: (@Composable (Track) -> Unit)? = null,
) {
    val liked by vm.likedIds.collectAsState()
    val disliked by vm.dislikedIds.collectAsState()
    val downloaded by vm.downloadedIds.collectAsState()
    LazyColumn(modifier) {
        itemsIndexed(tracks, key = { _, t -> t.id }) { i, t ->
            TrackRow(
                track = t,
                onClick = { vm.play(tracks, i) },
                menu = TrackMenu(
                    liked = t.id in liked,
                    onToggleLike = { vm.toggleLike(t.id) },
                    disliked = t.id in disliked,
                    onToggleDislike = { vm.toggleDislike(t.id) },
                    onAddToPlaylist = { vm.dialog.value = UiDialog.AddToPlaylist(t.id) },
                    isServer = t.sourceId == "server",
                    downloaded = t.id in downloaded,
                    onDownload = { vm.download(listOf(t)) },
                    onDeleteDownload = { vm.deleteDownload(t.id) },
                    onEdit = { vm.dialog.value = UiDialog.EditTrack(t) },
                    onRemove = { vm.dialog.value = UiDialog.RemoveTrack(t) },
                ),
                trailing = if (trailing != null) ({ trailing(t) }) else null,
            )
        }
    }
}
