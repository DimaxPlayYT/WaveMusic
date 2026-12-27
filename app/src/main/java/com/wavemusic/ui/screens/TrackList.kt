package com.wavemusic.ui.screens

import android.widget.Toast
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.wavemusic.data.model.Track
import com.wavemusic.ui.ArtistKey
import com.wavemusic.ui.UiDialog
import com.wavemusic.ui.WaveViewModel
import com.wavemusic.ui.components.TrackMenu
import com.wavemusic.ui.components.TrackRow

/**
 * Одна строка трека с полным меню. Нажатие запускает очередь из списка [tracks].
 * Без интернета нескачанные серверные треки затемнены и не запускаются.
 */
@Composable
fun TrackItemRow(
    vm: WaveViewModel,
    tracks: List<Track>,
    index: Int,
    liked: Set<String>,
    disliked: Set<String>,
    downloaded: Set<String>,
    online: Boolean = true,
    onPlay: (() -> Unit)? = null,
    trailing: (@Composable (Track) -> Unit)? = null,
) {
    val t = tracks[index]
    val ctx = LocalContext.current
    val available = online || t.availableOffline
    TrackRow(
        track = t,
        available = available,
        downloaded = t.id in downloaded,
        onClick = {
            if (!available) {
                Toast.makeText(ctx, "Нет интернета — трек не скачан", Toast.LENGTH_SHORT).show()
            } else {
                onPlay?.invoke()
                vm.play(tracks, index)
            }
        },
        menu = TrackMenu(
            liked = t.id in liked,
            onToggleLike = { vm.toggleLike(t.id) },
            disliked = t.id in disliked,
            onToggleDislike = { vm.toggleDislike(t.id) },
            onAddToPlaylist = { vm.dialog.value = UiDialog.AddToPlaylist(t.id) },
            isServer = t.sourceId == "server",
            admin = vm.serverSession.collectAsState().value?.isAdmin == true,
            downloaded = t.id in downloaded,
            onDownload = { vm.download(listOf(t)) },
            onDeleteDownload = { vm.deleteDownload(t.id) },
            onEdit = { vm.dialog.value = UiDialog.EditTrack(t) },
            onRemove = { vm.dialog.value = UiDialog.RemoveTrack(t) },
            onGoToArtist = t.artistName?.let { name -> { vm.openArtist.value = ArtistKey(t.artistId, name) } },
            onRadio = { vm.startTrackRadio(t) },
        ),
        trailing = if (trailing != null) ({ trailing(t) }) else null,
    )
}

/** Список треков: нажатие запускает очередь из этого списка. */
@Composable
fun TrackList(
    vm: WaveViewModel,
    tracks: List<Track>,
    modifier: Modifier = Modifier,
    onPlay: (() -> Unit)? = null,
    trailing: (@Composable (Track) -> Unit)? = null,
) {
    val liked by vm.likedIds.collectAsState()
    val disliked by vm.dislikedIds.collectAsState()
    val downloaded by vm.downloadedIds.collectAsState()
    val online by vm.isOnline.collectAsState()
    LazyColumn(modifier) {
        itemsIndexed(tracks, key = { _, t -> t.id }) { i, _ ->
            TrackItemRow(vm, tracks, i, liked, disliked, downloaded, online, onPlay, trailing)
        }
    }
}
