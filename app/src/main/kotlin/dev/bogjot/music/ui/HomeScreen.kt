package dev.bogjot.music.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.fillMaxHeight
import dev.bogjot.music.sources.ytm.Mood
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyHorizontalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.R
import dev.bogjot.music.data.PlaylistSummary
import dev.bogjot.music.data.Track
import dev.bogjot.music.sources.api.RemoteTrack

/** Что показывать плиткой в «Быстром выборе». */
private sealed interface QuickItem {
    data object AllTracks : QuickItem
    data class OfPlaylist(val playlist: PlaylistSummary) : QuickItem
    data class OfTrack(val track: Track) : QuickItem
}

@Composable
fun HomeScreen(
    main: MainViewModel,
    onOpenSearch: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenAllTracks: () -> Unit,
    onAddLink: () -> Unit,
    onOpenMood: (Mood) -> Unit,
) {
    val all by main.allTracks.collectAsStateWithLifecycle()
    val moods by main.moods.collectAsStateWithLifecycle()
    val recent by main.recentTracks.collectAsStateWithLifecycle()
    val frequent by main.frequentTracks.collectAsStateWithLifecycle()
    val forgotten by main.forgottenTracks.collectAsStateWithLifecycle()
    val playlists by main.playlists.collectAsStateWithLifecycle()
    val recommendations by main.recommendations.collectAsStateWithLifecycle()
    val player by main.player.state.collectAsStateWithLifecycle()
    val radio by main.radioState.collectAsStateWithLifecycle()

    var addTrack by remember { mutableStateOf<Track?>(null) }
    var addRemote by remember { mutableStateOf<RemoteTrack?>(null) }

    // «Похожее» подбираем по последнему прослушанному треку.
    val seed = recent.firstOrNull { it.playbackUrl != null }
    LaunchedEffect(seed?.id) { seed?.let(main::loadRecommendations) }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val screenWidth = maxWidth
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppLogo()
                    Spacer(Modifier.weight(1f))
                    IconButton(onClick = onAddLink) { AppIcon(R.drawable.ic_link, "Добавить по ссылке") }
                    IconButton(onClick = onOpenSearch) { AppIcon(R.drawable.ic_search, "Поиск") }
                }
            }
            item {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Pill("Перемешать всё") { main.playTracks(all, shuffle = true) }
                    if (frequent.isNotEmpty()) Pill("Любимое") { main.playTracks(frequent, shuffle = true) }
                    if (recent.isNotEmpty()) Pill("Недавнее") { main.playTracks(recent) }
                    if (forgotten.isNotEmpty()) Pill("Давно не слушал") { main.playTracks(forgotten, shuffle = true) }
                }
            }

            item {
                RadioCard(
                    title = if (radio.active) radio.title else "Моя лента",
                    subtitle = if (radio.active) "Играет без конца · подстраивается под ваши 👍 и 👎"
                    else "Бесконечная подборка из YouTube Music по вашему вкусу",
                    active = radio.active,
                    onClick = { if (radio.active) main.stopRadio() else main.startRadio() },
                )
            }

            if (all.isEmpty() && playlists.isEmpty() && recent.isEmpty()) {
                item { Welcome(onOpenSearch, onAddLink) }
            }

            // ---------- Быстрый выбор ----------
            val quick = buildList {
                if (all.isNotEmpty()) add(QuickItem.AllTracks)
                playlists.take(8).forEach { add(QuickItem.OfPlaylist(it)) }
                recent.take(18 - size).forEach { add(QuickItem.OfTrack(it)) }
            }
            if (quick.isNotEmpty()) {
                item { SectionHeader("Быстрый выбор", overline = "Ваша музыка") }
                item {
                    val tile = (screenWidth - 32.dp - 16.dp) / 3.15f
                    val rows = if (quick.size >= 6) 3 else if (quick.size >= 3) 2 else 1
                    LazyHorizontalGrid(
                        rows = GridCells.Fixed(rows),
                        modifier = Modifier.height(tile * rows + 8.dp * (rows - 1)),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(quick) { item ->
                            when (item) {
                                QuickItem.AllTracks -> QuickTile("Мои треки", onOpenAllTracks, Modifier.size(tile)) {
                                    LibraryCover(it)
                                }
                                is QuickItem.OfPlaylist -> QuickTile(item.playlist.name, { onOpenPlaylist(item.playlist.id) }, Modifier.size(tile)) {
                                    Artwork(item.playlist.coverUrl, it)
                                }
                                is QuickItem.OfTrack -> QuickTile(item.track.title, { main.playTracks(recent, start = item.track) }, Modifier.size(tile)) {
                                    Artwork(item.track.artworkUrl, it, playing = player.mediaId == item.track.playbackUrl)
                                }
                            }
                        }
                    }
                }
            }

            // ---------- Похожее ----------
            recommendations?.let { rec ->
                item { SectionHeader("Похожее", overline = "Потому что вы слушали «${rec.seedTitle}»") }
                item {
                    TrackGridCarousel(screenWidth, rec.tracks) { track ->
                        TrackRow(
                            title = track.title,
                            subtitle = track.artist,
                            artworkUrl = track.artworkUrl,
                            durationMs = track.durationMs,
                            highlighted = player.mediaId == track.ref.url,
                            onClick = { main.playRemoteList(rec.tracks, track) },
                            menu = { close ->
                                MenuItem("Играть следующим") { close(); main.playNextRemote(track) }
                                MenuItem("Добавить в очередь") { close(); main.enqueueRemote(track) }
                                MenuItem("В библиотеку") { close(); main.saveRemote(track) }
                                MenuItem("Скачать") { close(); main.downloadRemote(track) }
                                MenuItem("В плейлист…") { close(); addRemote = track }
                            },
                        )
                    }
                }
            }

            // ---------- Недавно слушали ----------
            if (recent.isNotEmpty()) {
                item { SectionHeader("Недавно слушали") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(recent, key = { it.id }) { track ->
                            MediaCard(track.title, track.artist, onClick = { main.playTracks(recent, start = track) }) {
                                Artwork(track.artworkUrl, it, corner = 8.dp, playing = player.mediaId == track.playbackUrl)
                            }
                        }
                    }
                }
            }

            // ---------- Плейлисты ----------
            if (playlists.isNotEmpty() || all.isNotEmpty()) {
                item { SectionHeader("Ваши плейлисты") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (all.isNotEmpty()) {
                            item {
                                MediaCard("Мои треки", tracksCount(all.size), onClick = onOpenAllTracks) {
                                    LibraryCover(it, corner = 8.dp)
                                }
                            }
                        }
                        items(playlists, key = { it.id }) { playlist ->
                            MediaCard(playlist.name, "Плейлист • ${tracksCount(playlist.trackCount)}", onClick = { onOpenPlaylist(playlist.id) }) {
                                Artwork(playlist.coverUrl, it, corner = 8.dp)
                            }
                        }
                    }
                }
            }

            // ---------- Часто слушаете ----------
            if (frequent.size >= 4) {
                item { SectionHeader("Часто слушаете", onAction = { main.playTracks(frequent) }, actionText = "Слушать") }
                item {
                    TrackGridCarousel(screenWidth, frequent) { track ->
                        TrackRow(
                            title = track.title,
                            subtitle = track.artist,
                            artworkUrl = track.artworkUrl,
                            durationMs = track.durationMs,
                            highlighted = player.mediaId == track.playbackUrl,
                            onClick = { main.playTracks(frequent, start = track) },
                            menu = { close ->
                                MenuItem("Играть следующим") { close(); main.playNext(track) }
                                MenuItem("Добавить в очередь") { close(); main.enqueue(track) }
                                MenuItem("В плейлист…") { close(); addTrack = track }
                                DownloadMenuItem(track, main, close)
                            },
                        )
                    }
                }
            }

            // ---------- Давно не слушали ----------
            if (forgotten.isNotEmpty()) {
                item { SectionHeader("Давно не слушали", onAction = { main.playTracks(forgotten, shuffle = true) }, actionText = "Слушать") }
                item {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(forgotten, key = { it.id }) { track ->
                            MediaCard(track.title, track.artist, onClick = { main.playTracks(forgotten, start = track) }) {
                                Artwork(track.artworkUrl, it, corner = 8.dp)
                            }
                        }
                    }
                }
            }

            // ---------- Настроения и жанры (подборки YouTube Music) ----------
            moods.forEach { group ->
                item { SectionHeader(group.title, overline = "Подборки YouTube Music") }
                item {
                    LazyHorizontalGrid(
                        rows = GridCells.Fixed(if (group.moods.size > 6) 3 else 2),
                        modifier = Modifier.height(if (group.moods.size > 6) 172.dp else 112.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(group.moods) { mood -> MoodChip(mood) { onOpenMood(mood) } }
                    }
                }
            }
        }
    }

    val playlistsForDialog by main.playlists.collectAsStateWithLifecycle()
    addTrack?.let { track ->
        AddToPlaylistDialog(
            playlists = playlistsForDialog,
            onPick = { main.addToPlaylist(track, it); addTrack = null },
            onCreate = { main.createPlaylistWith(it, track); addTrack = null },
            onDismiss = { addTrack = null },
        )
    }
    addRemote?.let { track ->
        AddToPlaylistDialog(
            playlists = playlistsForDialog,
            onPick = { main.addRemoteToPlaylist(track, it); addRemote = null },
            onCreate = { main.createPlaylistWithRemote(it, track); addRemote = null },
            onDismiss = { addRemote = null },
        )
    }
}

/** Карусель «списком»: по 4 трека в колонке, колонки листаются вбок. */
@Composable
private fun <T> TrackGridCarousel(screenWidth: Dp, tracks: List<T>, row: @Composable (T) -> Unit) {
    val rows = minOf(4, tracks.size)
    LazyHorizontalGrid(
        rows = GridCells.Fixed(rows),
        modifier = Modifier.height(72.dp * rows),
    ) {
        items(tracks) { track ->
            Column(Modifier.width(screenWidth * 0.88f)) { row(track) }
        }
    }
}

@Composable
private fun Welcome(onSearch: () -> Unit, onAddLink: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        LibraryCover(Modifier.size(96.dp), corner = 16.dp)
        Text("Добро пожаловать!", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Найдите музыку в поиске или добавьте по ссылке — можно целый плейлист из YouTube Music или Spotify.",
            style = MaterialTheme.typography.bodyLarge,
            color = AppColors.TextSecondary,
        )
        Button(
            onClick = onSearch,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
        ) { Text("Найти музыку") }
        OutlinedButton(onClick = onAddLink) { Text("Добавить по ссылке") }
    }
}

/** Карточка «Моя лента» на главной. */
@Composable
private fun RadioCard(title: String, subtitle: String, active: Boolean, onClick: () -> Unit) {
    androidx.compose.foundation.layout.Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(AppColors.LibraryGradient)
            .clickable(onClick = onClick)
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("∞  $title", style = MaterialTheme.typography.titleLarge, color = Color.White, maxLines = 1)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = Color.White.copy(alpha = 0.85f))
            }
            RoundButton(
                if (active) R.drawable.ic_pause else R.drawable.ic_play,
                if (active) "Выключить ленту" else "Включить ленту",
                onClick,
                size = 52.dp,
                primary = true,
            )
        }
    }
}

/** Кнопка настроения/жанра с цветной полоской слева, как в YouTube Music. */
@Composable
private fun MoodChip(mood: Mood, onClick: () -> Unit) {
    val stripe = mood.color?.let { Color(it.toInt()) } ?: AppColors.Accent
    Row(
        Modifier
            .width(160.dp)
            .height(48.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(AppColors.Card)
            .clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(6.dp)
                .fillMaxHeight()
                .background(stripe),
        )
        Text(
            mood.title,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
    }
}

