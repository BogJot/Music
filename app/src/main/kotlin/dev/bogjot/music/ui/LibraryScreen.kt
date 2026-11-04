package dev.bogjot.music.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.R
import dev.bogjot.music.data.MatchStatus
import dev.bogjot.music.data.Track

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    main: MainViewModel,
    onOpenPlaylist: (Long) -> Unit,
    onOpenDiagnostics: () -> Unit,
) {
    var showPlaylists by rememberSaveable { mutableStateOf(false) }
    var linkDialog by remember { mutableStateOf(false) }
    var newPlaylistDialog by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    val progress by main.importProgress.collectAsStateWithLifecycle()

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Библиотека") {
            IconButton(onClick = { linkDialog = true }) { AppIcon(R.drawable.ic_link, "Добавить по ссылке") }
            Box {
                IconButton(onClick = { menuOpen = true }) { AppIcon(R.drawable.ic_more, "Ещё") }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    MenuItem("Добавить по ссылке") { menuOpen = false; linkDialog = true }
                    MenuItem("Новый плейлист") { menuOpen = false; newPlaylistDialog = true }
                    MenuItem("Диагностика") { menuOpen = false; onOpenDiagnostics() }
                }
            }
        }

        progress?.let { p ->
            Card(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text(
                        "Ищу песни на YouTube: ${p.done} из ${p.total}" +
                            if (p.notFound > 0) " (не найдено: ${p.notFound})" else "",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    LinearProgressIndicator(
                        progress = { if (p.total > 0) p.done.toFloat() / p.total else 0f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )
                }
            }
        }

        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilterChip(selected = !showPlaylists, onClick = { showPlaylists = false }, label = { Text("Треки") })
            FilterChip(selected = showPlaylists, onClick = { showPlaylists = true }, label = { Text("Плейлисты") })
        }

        if (showPlaylists) {
            PlaylistsTab(main, onOpenPlaylist, onCreate = { newPlaylistDialog = true })
        } else {
            TracksTab(main, onAddLink = { linkDialog = true })
        }
    }

    if (linkDialog) {
        TextInputDialog(
            title = "Добавить по ссылке",
            label = "Ссылка",
            confirmText = "Добавить",
            hint = "Трек, плейлист или альбом из YouTube, YouTube Music, SoundCloud или Spotify. " +
                "Проще всего: в нужном приложении «Поделиться» → «Музыка».",
            onConfirm = {
                main.importLink(it)
                linkDialog = false
            },
            onDismiss = { linkDialog = false },
        )
    }
    if (newPlaylistDialog) {
        TextInputDialog(
            title = "Новый плейлист",
            label = "Название",
            confirmText = "Создать",
            onConfirm = {
                main.createPlaylist(it)
                newPlaylistDialog = false
                showPlaylists = true
            },
            onDismiss = { newPlaylistDialog = false },
        )
    }
}

@Composable
private fun TracksTab(main: MainViewModel, onAddLink: () -> Unit) {
    val query by main.libraryQuery.collectAsStateWithLifecycle()
    val tracks by main.libraryTracks.collectAsStateWithLifecycle()
    val player by main.player.state.collectAsStateWithLifecycle()
    val playlists by main.playlists.collectAsStateWithLifecycle()
    var addToPlaylist by remember { mutableStateOf<Track?>(null) }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { main.libraryQuery.value = it },
            placeholder = { Text("Найти в библиотеке") },
            leadingIcon = { AppIcon(R.drawable.ic_search, null) },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )
        if (tracks.isEmpty()) {
            if (query.isBlank()) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        "Здесь будут ваши треки.\n\nНайдите музыку во вкладке «Поиск» или добавьте по ссылке — " +
                            "можно целый плейлист из YouTube Music или Spotify.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(onClick = onAddLink, modifier = Modifier.padding(top = 16.dp)) {
                        Text("Добавить по ссылке")
                    }
                }
            } else {
                CenterText("Ничего не нашлось")
            }
            return@Column
        }
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            FilledTonalButton(onClick = { main.playTracks(tracks) }) {
                AppIcon(R.drawable.ic_play, null)
                Text("Слушать", modifier = Modifier.padding(start = 4.dp))
            }
            OutlinedButton(onClick = { main.playTracks(tracks, shuffle = true) }) {
                AppIcon(R.drawable.ic_shuffle, null)
                Text("Перемешать", modifier = Modifier.padding(start = 4.dp))
            }
        }
        LazyColumn(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
            items(tracks, key = { it.id }) { track ->
                LibraryTrackRow(
                    track = track,
                    highlighted = player.mediaId != null && player.mediaId == track.playbackUrl,
                    onClick = { main.playTracks(tracks, start = track) },
                ) { close ->
                    MenuItem("Играть следующим") { close(); main.playNext(track) }
                    MenuItem("Добавить в очередь") { close(); main.enqueue(track) }
                    MenuItem("В плейлист…") { close(); addToPlaylist = track }
                    MenuItem("Убрать из библиотеки") { close(); main.removeFromLibrary(track) }
                }
            }
        }
    }

    addToPlaylist?.let { track ->
        AddToPlaylistDialog(
            playlists = playlists,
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

/** Строка трека из библиотеки: показывает, если звук ещё ищется или не найден. */
@Composable
fun LibraryTrackRow(
    track: Track,
    highlighted: Boolean,
    onClick: () -> Unit,
    menu: @Composable androidx.compose.foundation.layout.ColumnScope.(close: () -> Unit) -> Unit,
) {
    val subtitle = when (track.matchStatus) {
        MatchStatus.PENDING -> "ищу на YouTube…"
        MatchStatus.NOT_FOUND -> "не нашлось на YouTube"
        MatchStatus.UNCERTAIN -> "≈ ${track.artist}"
        else -> track.artist
    }
    TrackRow(
        title = track.title,
        subtitle = subtitle,
        artworkUrl = track.artworkUrl,
        durationMs = track.durationMs,
        highlighted = highlighted,
        enabled = track.isPlayable,
        onClick = onClick,
        menu = menu,
    )
}

@Composable
private fun PlaylistsTab(main: MainViewModel, onOpen: (Long) -> Unit, onCreate: () -> Unit) {
    val playlists by main.playlists.collectAsStateWithLifecycle()
    LazyColumn(contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)) {
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onCreate)
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.padding(12.dp)) { AppIcon(R.drawable.ic_add, null) }
                Text("Новый плейлист", fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 12.dp))
            }
        }
        if (playlists.isEmpty()) {
            item {
                Text(
                    "Плейлистов пока нет. Создайте свой или добавьте по ссылке из YouTube Music или Spotify.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        items(playlists, key = { it.id }) { playlist ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onOpen(playlist.id) }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(playlist.coverUrl, 56.dp)
                Column(Modifier.padding(start = 12.dp)) {
                    Text(playlist.name, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        tracksCount(playlist.trackCount),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
