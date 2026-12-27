package dev.bogjot.music.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.R
import dev.bogjot.music.SearchViewModel
import dev.bogjot.music.player.PlayerUiState
import dev.bogjot.music.sources.api.CatalogItem
import dev.bogjot.music.sources.ytm.Mood

/** Экраны приложения. */
sealed interface Route {
    data object Home : Route
    data object Search : Route
    data object Library : Route
    data object AllTracks : Route
    data class PlaylistDetail(val id: Long) : Route
    data object NowPlaying : Route
    data object Diagnostics : Route
    data object Login : Route
    data object Settings : Route
    data object Stats : Route
    data object Recap : Route
    data class RecapStories(val year: Int) : Route
    data class Artist(val id: String?, val name: String) : Route
    data class Collection(val item: CatalogItem) : Route
    data class MoodPage(val mood: Mood) : Route
}

private val tabs = listOf(Route.Home, Route.Search, Route.Library, Route.Recap)

@Composable
fun AppRoot(main: MainViewModel, search: SearchViewModel) {
    var stack by remember { mutableStateOf(listOf<Route>(Route.Home)) }
    var linkDialog by remember { mutableStateOf(false) }
    val current = stack.last()
    val tab = stack.lastOrNull { it in tabs } ?: Route.Home

    fun push(route: Route) {
        stack = stack + route
    }

    fun pop() {
        if (stack.size > 1) stack = stack.dropLast(1)
    }

    fun switchTab(route: Route) {
        stack = if (route == Route.Home) listOf(Route.Home) else listOf(Route.Home, route)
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

    val navigator = remember {
        Navigator(
            openArtist = { id, name -> stack = stack.filterNot { it == Route.NowPlaying } + Route.Artist(id, name) },
            openCollection = { item -> stack = stack.filterNot { it == Route.NowPlaying } + Route.Collection(item) },
        )
    }

    CompositionLocalProvider(LocalNavigator provides navigator) {
    Scaffold(
        containerColor = AppColors.Background,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (current != Route.NowPlaying && current != Route.Login && current !is Route.RecapStories) {
                Column {
                    if (player.hasMedia) {
                        MiniPlayer(player, main, onOpen = { push(Route.NowPlaying) })
                    }
                    HorizontalDivider(color = AppColors.Divider)
                    NavigationBar(containerColor = AppColors.Background, tonalElevation = 0.dp) {
                        NavTab(tab == Route.Home, R.drawable.ic_home, "Главная") { switchTab(Route.Home) }
                        NavTab(tab == Route.Search, R.drawable.ic_search, "Поиск") { switchTab(Route.Search) }
                        NavTab(tab == Route.Library, R.drawable.ic_library, "Библиотека") { switchTab(Route.Library) }
                        NavTab(tab == Route.Recap, R.drawable.ic_recap, "Итоги") { switchTab(Route.Recap) }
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
                Route.Home -> HomeScreen(
                    main = main,
                    onOpenSearch = { switchTab(Route.Search) },
                    onOpenPlaylist = { push(Route.PlaylistDetail(it)) },
                    onOpenAllTracks = { push(Route.AllTracks) },
                    onAddLink = { linkDialog = true },
                    onOpenMood = { push(Route.MoodPage(it)) },
                )
                Route.Search -> SearchScreen(search, main)
                Route.Library -> LibraryScreen(
                    main = main,
                    onOpenPlaylist = { push(Route.PlaylistDetail(it)) },
                    onOpenAllTracks = { push(Route.AllTracks) },
                    onOpenSearch = { switchTab(Route.Search) },
                    onOpenDiagnostics = { push(Route.Diagnostics) },
                    onAddLink = { linkDialog = true },
                    onSignIn = { push(Route.Login) },
                    onOpenSettings = { push(Route.Settings) },
                    onOpenStats = { push(Route.Stats) },
                )
                Route.AllTracks -> AllTracksScreen(main, onBack = ::pop)
                is Route.PlaylistDetail -> PlaylistScreen(route.id, main, onBack = ::pop)
                Route.NowPlaying -> NowPlayingScreen(player, main, onClose = ::pop)
                Route.Diagnostics -> DiagnosticsScreen(main, onBack = ::pop)
                Route.Settings -> SettingsScreen(main, onBack = ::pop)
                Route.Stats -> StatsScreen(main, onBack = ::pop)
                Route.Recap -> dev.bogjot.music.ui.recap.RecapScreen(main, onOpenStories = { push(Route.RecapStories(it)) })
                // Истории рисуются поверх всего окна (ниже), тут — ничего, чтобы не тратить батарею.
                is Route.RecapStories -> Unit
                is Route.Artist -> ArtistScreen(route.id, route.name, main, onBack = ::pop)
                is Route.Collection -> CollectionScreen(route.item, main, onBack = ::pop)
                is Route.MoodPage -> MoodScreen(route.mood, main, onBack = ::pop)
                Route.Login -> LoginScreen(
                    onSignedIn = {
                        main.onSignedIn(it)
                        pop()
                    },
                    onClose = ::pop,
                )
            }
        }
    }

    }

    // Итоги года историями — во весь экран, под строкой состояния тоже.
    (current as? Route.RecapStories)?.let { route ->
        dev.bogjot.music.ui.recap.RecapStoriesScreen(main, route.year, onClose = ::pop)
    }

    VideoEditorHost(main)
    VideoExportDialog(main)
    CrashReportDialog()

    val trimTarget by main.trimTarget.collectAsStateWithLifecycle()
    trimTarget?.let { track ->
        TrimDialog(track, main, onDismiss = { main.trimTarget.value = null })
    }

    val riffFile by main.riffFile.collectAsStateWithLifecycle()
    riffFile?.let { RiffDialog(it, onDismiss = { main.riffFile.value = null }) }

    val versionTarget by main.versionTarget.collectAsStateWithLifecycle()
    versionTarget?.let { track ->
        VersionDialog(track, main, onDismiss = { main.versionTarget.value = null })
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
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.NavTab(
    selected: Boolean,
    icon: Int,
    label: String,
    onClick: () -> Unit,
) {
    NavigationBarItem(
        selected = selected,
        onClick = onClick,
        icon = { AppIcon(icon, null) },
        label = { Text(label) },
        colors = NavigationBarItemDefaults.colors(
            selectedIconColor = Color.White,
            selectedTextColor = Color.White,
            unselectedIconColor = AppColors.TextSecondary,
            unselectedTextColor = AppColors.TextSecondary,
            indicatorColor = Color.Transparent,
        ),
    )
}

@Composable
private fun MiniPlayer(state: PlayerUiState, main: MainViewModel, onOpen: () -> Unit) {
    Column(Modifier.background(AppColors.Card)) {
        // Тонкая полоска прогресса над мини-плеером.
        val fraction = if (state.durationMs > 0) (state.positionMs.toFloat() / state.durationMs).coerceIn(0f, 1f) else 0f
        Box(
            Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(AppColors.Divider),
        ) {
            Box(
                Modifier
                    .fillMaxWidth(fraction)
                    .height(2.dp)
                    .background(Color.White),
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpen)
                .padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Artwork(state.artworkUri, Modifier.size(48.dp))
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            ) {
                Text(state.title ?: "—", maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                Text(
                    if (state.isBuffering) "Загрузка…" else state.artist.orEmpty(),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    color = AppColors.TextSecondary,
                )
            }
            IconButton(onClick = main.player::previous) { AppIcon(R.drawable.ic_prev, "Предыдущий") }
            if (state.isBuffering) {
                Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp, color = Color.White)
                }
            } else {
                IconButton(onClick = main.player::playPause) {
                    AppIcon(if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play, "Пауза или играть", Modifier.size(32.dp))
                }
            }
            IconButton(onClick = main.player::next) { AppIcon(R.drawable.ic_next, "Следующий") }
        }
    }
}
