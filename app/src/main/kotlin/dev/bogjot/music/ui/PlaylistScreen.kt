package dev.bogjot.music.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.R
import dev.bogjot.music.data.Track

@Composable
fun PlaylistScreen(playlistId: Long, main: MainViewModel, onBack: () -> Unit) {
    val playlist by remember(playlistId) { main.playlist(playlistId) }.collectAsState(initial = null)
    val tracks by remember(playlistId) { main.playlistTracks(playlistId) }.collectAsState(initial = emptyList())
    val player by main.player.state.collectAsStateWithLifecycle()
    val playlists by main.playlists.collectAsStateWithLifecycle()

    var menuOpen by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var addToPlaylist by remember { mutableStateOf<Track?>(null) }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(playlist?.name ?: "", onBack = onBack) {
            Box {
                IconButton(onClick = { menuOpen = true }) { AppIcon(R.drawable.ic_more, "Ещё") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    MenuItem("Переименовать") { menuOpen = false; renaming = true }
                    MenuItem("Удалить плейлист") { menuOpen = false; confirmDelete = true }
                }
            }
        }

        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            FilledTonalButton(onClick = { main.playTracks(tracks) }, enabled = tracks.isNotEmpty()) {
                AppIcon(R.drawable.ic_play, null)
                Text("Слушать", modifier = Modifier.padding(start = 4.dp))
            }
            OutlinedButton(onClick = { main.playTracks(tracks, shuffle = true) }, enabled = tracks.isNotEmpty()) {
                AppIcon(R.drawable.ic_shuffle, null)
                Text("Перемешать", modifier = Modifier.padding(start = 4.dp))
            }
        }
        Text(
            tracksCount(tracks.size),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        )

        if (tracks.isEmpty()) {
            CenterText("Плейлист пуст. Добавляйте песни через меню «⋮» в поиске или библиотеке.")
        } else {
            LazyColumn(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
                items(tracks, key = { it.id }) { track ->
                    LibraryTrackRow(
                        track = track,
                        highlighted = player.mediaId != null && player.mediaId == track.playbackUrl,
                        onClick = { main.playTracks(tracks, start = track) },
                    ) { close ->
                        MenuItem("Играть следующим") { close(); main.playNext(track) }
                        MenuItem("Добавить в очередь") { close(); main.enqueue(track) }
                        MenuItem("В другой плейлист…") { close(); addToPlaylist = track }
                        MenuItem("Убрать из плейлиста") { close(); main.removeFromPlaylist(playlistId, track) }
                    }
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
            onPick = { id ->
                main.addToPlaylist(track, id)
                addToPlaylist = null
            },
            onCreate = { name ->
                main.createPlaylistWith(name, track)
                addToPlaylist = null
            },
            onDismiss = { addToPlaylist = null },
        )
    }
}
