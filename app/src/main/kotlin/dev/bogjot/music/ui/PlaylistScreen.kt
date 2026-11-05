package dev.bogjot.music.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.IconButton
import dev.bogjot.music.R
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.data.Track

@Composable
fun PlaylistScreen(playlistId: Long, main: MainViewModel, onBack: () -> Unit) {
    val playlist by remember(playlistId) { main.playlist(playlistId) }.collectAsState(initial = null)
    val tracks by remember(playlistId) { main.playlistTracks(playlistId) }.collectAsState(initial = emptyList())
    val player by main.player.state.collectAsStateWithLifecycle()
    val playlists by main.playlists.collectAsStateWithLifecycle()

    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var addToPlaylist by remember { mutableStateOf<Track?>(null) }

    // Порядок можно менять пальцем за ручку «=»; в базу сохраняем, когда палец отпущен.
    val listState = rememberLazyListState()
    var order by remember(tracks) { mutableStateOf(tracks) }
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val fromKey = from.key as? Long ?: return@rememberReorderableLazyListState
        val toKey = to.key as? Long ?: return@rememberReorderableLazyListState
        order = order.toMutableList().apply {
            val i = indexOfFirst { it.id == fromKey }
            val j = indexOfFirst { it.id == toKey }
            if (i >= 0 && j >= 0) add(j, removeAt(i))
        }
    }

    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            CollectionHeader(
                title = playlist?.name.orEmpty(),
                subtitle = "Плейлист • ${collectionSubtitle(tracks)}",
                onBack = onBack,
                onPlay = { main.playTracks(tracks) },
                onShuffle = { main.playTracks(tracks, shuffle = true) },
                playEnabled = tracks.any { it.isPlayable },
                menu = { close ->
                    MenuItem("Скачать плейлист") { close(); main.download(tracks) }
                    MenuItem("Переименовать") { close(); renaming = true }
                    MenuItem("Удалить плейлист") { close(); confirmDelete = true }
                },
                allDownloaded = tracks.isNotEmpty() && tracks.all { it.isDownloaded },
                onDownload = { main.download(tracks) },
            ) { Artwork(tracks.firstOrNull { it.artworkUrl != null }?.artworkUrl, it, corner = 8.dp) }
        }
        if (tracks.isEmpty()) {
            item {
                Text(
                    "Плейлист пуст. Добавляйте песни через меню «⋮» в поиске или библиотеке.",
                    color = AppColors.TextSecondary,
                    modifier = Modifier.padding(24.dp),
                )
            }
        }
        items(order, key = { it.id }) { track ->
            ReorderableItem(reorder, key = track.id) { dragging ->
                LibraryTrackRow(
                    track = track,
                    highlighted = player.mediaId != null && player.mediaId == track.playbackUrl,
                    onClick = { main.playTracks(order, start = track) },
                    dragHandle = {
                        IconButton(
                            onClick = {},
                            modifier = Modifier.draggableHandle(
                                onDragStopped = { main.reorderPlaylist(playlistId, order.map { it.id }) },
                            ),
                        ) { AppIcon(R.drawable.ic_drag, "Перетащить") }
                    },
                ) { close ->
                    MenuItem("Играть следующим") { close(); main.playNext(track) }
                    MenuItem("Добавить в очередь") { close(); main.enqueue(track) }
                    MenuItem("В другой плейлист…") { close(); addToPlaylist = track }
                    DownloadMenuItem(track, main, close)
                    MenuItem("Убрать из плейлиста") { close(); main.removeFromPlaylist(playlistId, track) }
                }
            }
        }
    }

    if (renaming) {
        TextInputDialog(
            title = "Переименовать",
            label = "Название",
            confirmText = "Сохранить",
            initial = playlist?.name.orEmpty(),
            onConfirm = {
                main.renamePlaylist(playlistId, it)
                renaming = false
            },
            onDismiss = { renaming = false },
        )
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = AppColors.Card,
            title = { Text("Удалить плейлист?") },
            text = { Text("Сами треки останутся в библиотеке.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    main.deletePlaylist(playlistId)
                    onBack()
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } },
        )
    }
    addToPlaylist?.let { track ->
        AddToPlaylistDialog(
            playlists = playlists.filter { it.id != playlistId },
            onPick = { main.addToPlaylist(track, it); addToPlaylist = null },
            onCreate = { main.createPlaylistWith(it, track); addToPlaylist = null },
            onDismiss = { addToPlaylist = null },
        )
    }
}
