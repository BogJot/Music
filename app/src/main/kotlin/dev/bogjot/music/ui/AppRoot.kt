package dev.bogjot.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.R
import dev.bogjot.music.SearchViewModel
import dev.bogjot.music.player.PlayerUiState

/** Экраны приложения. */
sealed interface Route {
    data object Search : Route
    data object Library : Route
    data class PlaylistDetail(val id: Long) : Route
    data object NowPlaying : Route
    data object Diagnostics : Route
}

@Composable
fun AppRoot(main: MainViewModel, search: SearchViewModel) {
    var stack by remember { mutableStateOf(listOf<Route>(Route.Library)) }
    val current = stack.last()
    val tab = stack.lastOrNull { it == Route.Search || it == Route.Library } ?: Route.Library

    fun push(route: Route) {
        stack = stack + route
    }

    fun pop() {
        if (stack.size > 1) stack = stack.dropLast(1)
    }

    fun switchTab(route: Route) {
        stack = listOf(route)
    }

    BackHandler(enabled = stack.size > 1) { pop() }

    val player by main.player.state.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        main.messages.collect { snackbar.showSnackbar(it) }
    }
    LaunchedEffect(player.lastError) {
        player.lastError?.let { snackbar.showSnackbar(it) }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (current != Route.NowPlaying) {
                Column {
                    if (player.hasMedia) {
                        MiniPlayer(player, main, onOpen = { push(Route.NowPlaying) })
                    }
                    NavigationBar {
                        NavigationBarItem(
                            selected = tab == Route.Search,
                            onClick = { switchTab(Route.Search) },
                            icon = { AppIcon(R.drawable.ic_search, null) },
                            label = { Text("Поиск") },
                        )
                        NavigationBarItem(
                            selected = tab == Route.Library,
                            onClick = { switchTab(Route.Library) },
                            icon = { AppIcon(R.drawable.ic_library, null) },
                            label = { Text("Библиотека") },
                        )
                    }
                }
            }
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when (val route = current) {
                Route.Search -> SearchScreen(search, main)
                Route.Library -> LibraryScreen(
                    main = main,
                    onOpenPlaylist = { push(Route.PlaylistDetail(it)) },
                    onOpenDiagnostics = { push(Route.Diagnostics) },
                )
                is Route.PlaylistDetail -> PlaylistScreen(route.id, main, onBack = ::pop)
                Route.NowPlaying -> NowPlayingScreen(player, main, onClose = ::pop)
                Route.Diagnostics -> DiagnosticsScreen(main, onBack = ::pop)
            }
        }
    }
}

@Composable
private fun MiniPlayer(state: PlayerUiState, main: MainViewModel, onOpen: () -> Unit) {
    Surface(tonalElevation = 3.dp) {
        Column {
            val fraction = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpen)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Artwork(state.artworkUri, 44.dp)
                Column(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp),
                ) {
                    Text(state.title ?: "—", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium)
                    Text(
                        if (state.isBuffering) "Загрузка…" else state.artist.orEmpty(),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (state.isBuffering) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                } else {
                    IconButton(onClick = main.player::playPause) {
                        AppIcon(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play, "Пауза или играть")
                    }
                }
                IconButton(onClick = main.player::next) { AppIcon(R.drawable.ic_next, "Следующий") }
            }
        }
    }
}
