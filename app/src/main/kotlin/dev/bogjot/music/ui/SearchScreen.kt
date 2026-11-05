package dev.bogjot.music.ui

import androidx.compose.foundation.horizontalScroll
import dev.bogjot.music.sources.api.CatalogItem
import dev.bogjot.music.SearchUiState
import dev.bogjot.music.SearchTab
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material3.TextButton
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.R
import dev.bogjot.music.SearchViewModel
import dev.bogjot.music.sources.api.RemoteTrack

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(search: SearchViewModel, main: MainViewModel) {
    val state by search.state.collectAsStateWithLifecycle()
    val player by main.player.state.collectAsStateWithLifecycle()
    val playlists by main.playlists.collectAsStateWithLifecycle()
    val linkBusy by main.linkBusy.collectAsStateWithLifecycle()
    val focus = LocalFocusManager.current
    var addToPlaylist by remember { mutableStateOf<RemoteTrack?>(null) }

    val isLink = main.isLink(state.query)
    val nav = LocalNavigator.current

    fun submit() {
        focus.clearFocus()
        if (isLink) {
            main.importLink(state.query, playIfSingle = true)
            search.onQueryChange("")
        } else {
            search.search()
        }
    }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader("Поиск")
        OutlinedTextField(
            value = state.query,
            onValueChange = search::onQueryChange,
            placeholder = { Text("Песня, исполнитель или ссылка") },
            singleLine = true,
            leadingIcon = { AppIcon(R.drawable.ic_search, null) },
            trailingIcon = {
                if (state.query.isNotEmpty()) {
                    IconButton(onClick = { search.onQueryChange("") }) { AppIcon(R.drawable.ic_close, "Очистить") }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { submit() }),
            shape = RoundedCornerShape(28.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = AppColors.Card,
                unfocusedContainerColor = AppColors.Card,
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                cursorColor = Color.White,
            ),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
        )

        if (isLink) {
            // В поиск вставили ссылку — предлагаем добавить её.
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Это ссылка. Добавить трек или плейлист в библиотеку?",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(
                    onClick = ::submit,
                    enabled = !linkBusy,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                ) { Text("Добавить") }
            }
        } else {
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SearchTab.entries.forEach { tab ->
                    Pill(tab.title, selected = state.tab == tab) { search.setTab(tab) }
                }
            }
        }

        Box(Modifier.fillMaxSize()) {
            when {
                linkBusy -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                // Печатают запрос: подсказки, а при пустом поле — история.
                !isLink && state.typing -> SuggestionsList(state, search, onPick = { search.search(it); focus.clearFocus() })
                state.loading -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                state.error != null -> CenterText("Не получилось найти: ${state.error}")
                state.tracks.isEmpty() && state.items.isEmpty() -> CenterText("Ничего не нашлось")
                state.items.isNotEmpty() -> LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(state.items) { item ->
                        CatalogItemRow(item) { openItem(item, nav, main) }
                    }
                }
                else -> LazyColumn(
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    items(state.tracks) { track ->
                        TrackRow(
                            title = track.title,
                            subtitle = track.artist,
                            artworkUrl = track.artworkUrl,
                            durationMs = track.durationMs,
                            highlighted = player.mediaId == track.ref.url,
                            onClick = { main.playRemote(track) },
                            menu = { close ->
                                MenuItem("Играть следующим") { close(); main.playNextRemote(track) }
                                MenuItem("Добавить в очередь") { close(); main.enqueueRemote(track) }
                                MenuItem("В библиотеку") { close(); main.saveRemote(track) }
                                MenuItem("Скачать") { close(); main.downloadRemote(track) }
                                MenuItem("В плейлист…") { close(); addToPlaylist = track }
                                MenuItem("К исполнителю") { close(); nav.openArtist(null, track.artist) }
                            },
                        )
                    }
                }
            }
        }
    }

    addToPlaylist?.let { track ->
        AddToPlaylistDialog(
            playlists = playlists,
            onPick = { id ->
                main.addRemoteToPlaylist(track, id)
                addToPlaylist = null
            },
            onCreate = { name ->
                main.createPlaylistWithRemote(name, track)
                addToPlaylist = null
            },
            onDismiss = { addToPlaylist = null },
        )
    }
}

@Composable
fun CenterText(text: String) {
    Box(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.bodyLarge,
            color = AppColors.TextSecondary,
        )
    }
}

/** Подсказки при наборе или история поиска (когда поле пустое). */
@Composable
private fun SuggestionsList(state: SearchUiState, search: SearchViewModel, onPick: (String) -> Unit) {
    val showHistory = state.query.isBlank()
    val lines = if (showHistory) state.history else state.suggestions
    if (lines.isEmpty()) {
        if (showHistory) {
            CenterText(
                "Найдите песню, исполнителя или альбом.\n\n" +
                    "Сюда же можно вставить ссылку на трек или плейлист из YouTube, YouTube Music, SoundCloud или Spotify.",
            )
        }
        return
    }
    LazyColumn(contentPadding = PaddingValues(vertical = 4.dp)) {
        if (showHistory) {
            item {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Недавние запросы", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = search::clearHistory) { Text("Очистить") }
                }
            }
        }
        items(lines) { line ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { onPick(line) }
                    .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(if (showHistory) R.drawable.ic_history else R.drawable.ic_search, null, tint = AppColors.TextSecondary)
                Text(line, modifier = Modifier.weight(1f).padding(horizontal = 16.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (showHistory) {
                    IconButton(onClick = { search.removeFromHistory(line) }) {
                        AppIcon(R.drawable.ic_close, "Удалить из истории", tint = AppColors.TextSecondary)
                    }
                } else {
                    // Подставить подсказку в поле, не запуская поиск.
                    IconButton(onClick = { search.onQueryChange("$line ") }) {
                        AppIcon(R.drawable.ic_north_west, "Подставить", tint = AppColors.TextSecondary)
                    }
                }
            }
        }
    }
}

/** Строка исполнителя или альбома в результатах поиска. */
@Composable
fun CatalogItemRow(item: CatalogItem, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val round = item.kind == CatalogItem.Kind.ARTIST
        Artwork(item.artworkUrl, Modifier.size(56.dp), corner = if (round) 28.dp else 4.dp)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            val sub = when (item.kind) {
                CatalogItem.Kind.ARTIST -> "Исполнитель"
                CatalogItem.Kind.PLAYLIST -> listOfNotNull("Альбом", item.subtitle).joinToString(" • ")
                CatalogItem.Kind.SONG -> item.subtitle.orEmpty()
            }
            Text(sub, maxLines = 1, overflow = TextOverflow.Ellipsis, color = AppColors.TextSecondary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
