package dev.bogjot.music.ui

import androidx.compose.foundation.horizontalScroll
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
import dev.bogjot.music.sources.api.SearchSource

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
                listOf(SearchSource.YOUTUBE_MUSIC, SearchSource.YOUTUBE, SearchSource.SOUNDCLOUD).forEach { source ->
                    Pill(source.title, selected = state.source == source) { search.setSource(source) }
                }
            }
        }

        Box(Modifier.fillMaxSize()) {
            when {
                state.loading || linkBusy -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
                state.error != null -> CenterText("Не получилось найти: ${state.error}")
                state.searched && state.results.isEmpty() -> CenterText("Ничего не нашлось")
                !state.searched -> CenterText(
                    "Найдите песню по названию или исполнителю.\n\n" +
                        "Сюда же можно вставить ссылку на трек или плейлист из YouTube, YouTube Music, SoundCloud или Spotify.",
                )
                else -> LazyColumn(
                    contentPadding = PaddingValues(vertical = 4.dp),
                ) {
                    items(state.results) { track ->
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
