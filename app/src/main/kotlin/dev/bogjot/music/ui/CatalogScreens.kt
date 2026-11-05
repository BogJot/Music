package dev.bogjot.music.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.sources.api.CatalogItem
import dev.bogjot.music.sources.api.LinkedCollection
import dev.bogjot.music.sources.api.RemoteTrack
import dev.bogjot.music.sources.ytm.ArtistPage
import dev.bogjot.music.sources.ytm.CatalogSection
import dev.bogjot.music.sources.ytm.Mood
import dev.bogjot.music.toRemote
import kotlinx.coroutines.CancellationException

/** Загрузка страницы: null — грузится, иначе результат или ошибка. */
@Composable
private fun <T> load(vararg keys: Any?, block: suspend () -> T): Result<T>? {
    val state by produceState<Result<T>?>(null, *keys) {
        value = try {
            Result.success(block())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
    return state
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Color.White)
    }
}

/** Страница исполнителя: популярные песни, альбомы, синглы, похожие исполнители. */
@Composable
fun ArtistScreen(id: String?, name: String, main: MainViewModel, onBack: () -> Unit) {
    val result = load(id, name) { main.loadArtist(id, name) }
    when {
        result == null -> Loading()
        result.isFailure -> ErrorPage(result.exceptionOrNull()?.message, onBack)
        else -> ArtistContent(result.getOrThrow(), main, onBack)
    }
}

@Composable
private fun ArtistContent(page: ArtistPage, main: MainViewModel, onBack: () -> Unit) {
    val nav = LocalNavigator.current
    val player by main.player.state.collectAsStateWithLifecycle()
    val songs = page.songs.map { it.toRemote() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            CollectionHeader(
                title = page.name,
                subtitle = "Исполнитель",
                onBack = onBack,
                onPlay = { main.playRemoteList(songs) },
                onShuffle = { main.playRemoteList(songs, shuffle = true) },
                playEnabled = songs.isNotEmpty(),
                menu = null,
            ) { Artwork(page.artworkUrl, it.clip(CircleShape), corner = 999.dp) }
        }
        if (songs.isNotEmpty()) {
            item {
                SectionHeader("Популярные песни")
            }
            items(songs) { track ->
                RemoteTrackRow(track, songs, main, highlighted = player.mediaId == track.ref.url)
            }
            page.allSongsPlaylistId?.let { listId ->
                item {
                    TextButton(
                        onClick = { nav.openCollection(CatalogItem(CatalogItem.Kind.PLAYLIST, listId, "Все песни: ${page.name}", page.name, page.artworkUrl)) },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) { Text("Все песни") }
                }
            }
        }
        items(page.sections) { section ->
            CatalogRow(section, main)
        }
    }
}

/** Ряд карточек: альбомы, синглы, похожие исполнители, плейлисты. */
@Composable
fun CatalogRow(section: CatalogSection, main: MainViewModel) {
    val nav = LocalNavigator.current
    if (section.title.isNotBlank()) SectionHeader(section.title)
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(section.items) { item ->
            MediaCard(
                title = item.title,
                subtitle = item.subtitle,
                onClick = { openItem(item, nav, main) },
            ) { m ->
                if (item.kind == CatalogItem.Kind.ARTIST) Artwork(item.artworkUrl, m.clip(CircleShape), corner = 999.dp)
                else Artwork(item.artworkUrl, m, corner = 8.dp)
            }
        }
    }
}

fun openItem(item: CatalogItem, nav: Navigator, main: MainViewModel) {
    when (item.kind) {
        CatalogItem.Kind.ARTIST -> nav.openArtist(item.id, item.title)
        CatalogItem.Kind.PLAYLIST -> nav.openCollection(item)
        CatalogItem.Kind.SONG -> main.playRemote(
            RemoteTrack(
                ref = dev.bogjot.music.sources.api.ExternalRef(dev.bogjot.music.sources.api.ServiceId.YOUTUBE_MUSIC, item.id, item.url),
                title = item.title,
                artist = item.subtitle.orEmpty(),
                durationMs = null,
                artworkUrl = item.artworkUrl,
            ),
        )
    }
}

/** Альбом или плейлист из каталога: послушать сразу или сохранить себе. */
@Composable
fun CollectionScreen(item: CatalogItem, main: MainViewModel, onBack: () -> Unit) {
    val result = load(item) { main.loadCollection(item) }
    when {
        result == null -> Loading()
        result.isFailure -> ErrorPage(result.exceptionOrNull()?.message, onBack)
        else -> CollectionContent(item, result.getOrThrow(), main, onBack)
    }
}

@Composable
private fun CollectionContent(item: CatalogItem, collection: LinkedCollection, main: MainViewModel, onBack: () -> Unit) {
    val player by main.player.state.collectAsStateWithLifecycle()
    val tracks = collection.tracks.map { it.toRemote() }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            CollectionHeader(
                title = collection.title ?: item.title,
                subtitle = listOfNotNull(item.subtitle, tracksCount(tracks.size)).joinToString(" • "),
                onBack = onBack,
                onPlay = { main.playRemoteList(tracks) },
                onShuffle = { main.playRemoteList(tracks, shuffle = true) },
                playEnabled = tracks.isNotEmpty(),
                menu = { close ->
                    MenuItem("Сохранить в библиотеку") { close(); main.saveCollection(item) }
                },
            ) { Artwork(item.artworkUrl ?: tracks.firstOrNull()?.artworkUrl, it, corner = 8.dp) }
        }
        items(tracks) { track ->
            RemoteTrackRow(track, tracks, main, highlighted = player.mediaId == track.ref.url)
        }
    }
}

/** Трек из каталога с обычным меню. */
@Composable
fun RemoteTrackRow(track: RemoteTrack, list: List<RemoteTrack>, main: MainViewModel, highlighted: Boolean) {
    val nav = LocalNavigator.current
    TrackRow(
        title = track.title,
        subtitle = track.artist,
        artworkUrl = track.artworkUrl,
        durationMs = track.durationMs,
        highlighted = highlighted,
        onClick = { main.playRemoteList(list, track) },
        menu = { close ->
            MenuItem("Играть следующим") { close(); main.playNextRemote(track) }
            MenuItem("Добавить в очередь") { close(); main.enqueueRemote(track) }
            MenuItem("В библиотеку") { close(); main.saveRemote(track) }
            MenuItem("Скачать") { close(); main.downloadRemote(track) }
            MenuItem("К исполнителю") { close(); nav.openArtist(null, track.artist) }
        },
    )
}

@Composable
private fun ErrorPage(message: String?, onBack: () -> Unit) {
    Box(Modifier.fillMaxSize()) {
        CenterText("Не получилось открыть: ${message ?: "неизвестная ошибка"}")
        TextButton(onClick = onBack, modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp)) { Text("Назад") }
    }
}

/** Подборки одного настроения или жанра: ряды плейлистов YouTube Music. */
@Composable
fun MoodScreen(mood: Mood, main: MainViewModel, onBack: () -> Unit) {
    val result = load(mood) { main.moodPlaylists(mood) }
    when {
        result == null -> Loading()
        result.isFailure -> ErrorPage(result.exceptionOrNull()?.message, onBack)
        else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
            item { ScreenHeader(mood.title, onBack = onBack) }
            items(result.getOrThrow()) { section -> CatalogRow(section, main) }
        }
    }
}

