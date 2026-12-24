package com.wavemusic.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.wavemusic.ui.theme.WaveAccent
import com.wavemusic.ui.theme.glass
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.wavemusic.ui.components.AddToPlaylistDialog
import com.wavemusic.ui.components.ConfirmDialog
import com.wavemusic.ui.components.EditTrackDialog
import com.wavemusic.ui.components.FullPlayerSheet
import com.wavemusic.ui.components.MiniPlayer
import com.wavemusic.ui.components.PlaylistEditDialog
import com.wavemusic.ui.screens.HomeScreen
import com.wavemusic.ui.screens.LibraryScreen
import com.wavemusic.ui.screens.ProfileScreen
import com.wavemusic.ui.screens.SearchScreen
import com.wavemusic.ui.screens.WaveScreen

private enum class Dest(val route: String, val label: String, val icon: ImageVector) {
    Home("home", "Главная", Icons.Filled.Home),
    Wave("wave", "Моя волна", Icons.Filled.GraphicEq),
    Search("search", "Поиск", Icons.Filled.Search),
    Library("library", "Медиатека", Icons.Filled.LibraryMusic),
    Profile("profile", "Профиль", Icons.Filled.Person),
}

@Composable
fun WaveRoot(vm: WaveViewModel = viewModel()) {
    val nav = rememberNavController()
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    val playerState by vm.player.state.collectAsState()
    val likedIds by vm.likedIds.collectAsState()
    var showPlayer by remember { mutableStateOf(false) }

    fun goTo(route: String) {
        nav.navigate(route) {
            popUpTo(nav.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            Column(Modifier.navigationBarsPadding()) {
                MiniPlayer(state = playerState, onToggle = vm.player::togglePlay, onOpen = { showPlayer = true })
                Box(Modifier.padding(horizontal = 12.dp, vertical = 6.dp).glass(RoundedCornerShape(28.dp))) {
                    NavigationBar(containerColor = Color.Transparent, windowInsets = WindowInsets(0, 0, 0, 0)) {
                        Dest.entries.forEach { d ->
                            NavigationBarItem(
                                selected = current == d.route,
                                onClick = { goTo(d.route) },
                                icon = { Icon(d.icon, d.label) },
                                label = { Text(d.label, maxLines = 1, style = MaterialTheme.typography.labelSmall) },
                                colors = NavigationBarItemDefaults.colors(indicatorColor = WaveAccent.copy(alpha = 0.22f)),
                            )
                        }
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            // мягкое свечение сверху на чёрном фоне
            Box(
                Modifier.fillMaxWidth().height(260.dp).background(
                    Brush.verticalGradient(listOf(WaveAccent.copy(alpha = 0.16f), Color.Transparent))
                )
            )
            NavHost(nav, startDestination = Dest.Home.route) {
                composable(Dest.Home.route) { HomeScreen(vm, onOpenServer = { goTo(Dest.Profile.route) }) }
                composable(Dest.Wave.route) { WaveScreen(vm) }
                composable(Dest.Search.route) { SearchScreen(vm) }
                composable(Dest.Library.route) { LibraryScreen(vm) }
                composable(Dest.Profile.route) { ProfileScreen(vm) }
            }
        }
    }

    if (showPlayer) {
        val currentId = playerState.current?.id
        FullPlayerSheet(
            player = vm.player,
            liked = currentId != null && currentId in likedIds,
            onToggleLike = { currentId?.let(vm::toggleLike) },
            onDismiss = { showPlayer = false },
        )
    }

    DialogHost(vm)
    MissingFileDialog(vm, playerState.errorTrackId)
}

@Composable
private fun DialogHost(vm: WaveViewModel) {
    val dialog by vm.dialog.collectAsState()
    val playlists by vm.playlists.collectAsState()
    val close = { vm.dialog.value = null }
    when (val d = dialog) {
        null -> Unit
        is UiDialog.AddToPlaylist -> AddToPlaylistDialog(
            playlists,
            onPick = { vm.addToPlaylist(it, d.trackId); close() },
            onNew = { vm.dialog.value = UiDialog.EditPlaylist(null, d.trackId) },
            onDismiss = close,
        )
        is UiDialog.EditTrack -> EditTrackDialog(
            d.track,
            onSave = { t, a, al, c -> vm.editTrack(d.track, t, a, al, c); close() },
            onDismiss = close,
        )
        is UiDialog.RemoveTrack -> ConfirmDialog(
            "Удалить из библиотеки?",
            "«${d.track.title}» будет убрана из Wave Music. Файл на телефоне останется на месте.",
            "Удалить",
            onConfirm = { vm.removeFromLibrary(d.track.id); close() },
            onDismiss = close,
        )
        is UiDialog.EditPlaylist -> PlaylistEditDialog(
            d.playlist,
            onSave = { n, desc -> vm.savePlaylist(d.playlist, n, desc, d.addTrackId); close() },
            onDismiss = close,
        )
    }
}

@Composable
private fun MissingFileDialog(vm: WaveViewModel, missingId: String?) {
    var dismissedFor by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && missingId != null) vm.relink(missingId, uri)
    }
    if (missingId != null && missingId != dismissedFor) {
        AlertDialog(
            onDismissRequest = { dismissedFor = missingId },
            title = { Text("Файл не найден") },
            text = { Text("Возможно, файл был перемещён или удалён. Указать его новое расположение?") },
            confirmButton = { TextButton({ picker.launch(arrayOf("audio/*")) }) { Text("Указать файл") } },
            dismissButton = { TextButton({ dismissedFor = missingId }) { Text("Закрыть") } },
        )
    }
}
