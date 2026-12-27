package dev.bogjot.music.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bogjot.music.desktop.AppDirs
import dev.bogjot.music.desktop.Song
import dev.bogjot.music.sources.api.CatalogItem
import dev.bogjot.music.sources.api.LinkedCollection
import dev.bogjot.music.sources.ytm.ArtistPage
import kotlinx.coroutines.delay
import java.time.LocalTime

// ---------- Главная ----------

@Composable
fun HomeScreen(ui: DesktopUi) {
    val library by ui.graph.library.data.collectAsState()
    val hour = remember { LocalTime.now().hour }
    val greeting = when (hour) {
        in 5..11 -> "Доброе утро"
        in 12..17 -> "Добрый день"
        in 18..22 -> "Добрый вечер"
        else -> "Доброй ночи"
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        ScreenTitle(greeting)
        if (library.history.isEmpty() && library.liked.isEmpty() && library.playlists.isEmpty()) {
            EmptyState(
                "Здесь будет ваша музыка",
                "Найдите песню через «Поиск» или вставьте ссылку на YouTube, SoundCloud или Spotify в «Открыть ссылку».",
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                Pill("Поиск", selected = true) { ui.openRoot(Screen.Search) }
                Spacer(Modifier.width(10.dp))
                Pill("Открыть ссылку") { ui.openRoot(Screen.OpenLink) }
            }
            return@Column
        }
        if (library.history.isNotEmpty()) {
            SectionTitle("Недавно играли")
            LazyRow(Modifier.padding(horizontal = 20.dp)) {
                items(library.history.take(30).size) { i ->
                    val song = library.history[i]
                    Card(song.title, song.artist, song.artworkUrl) { ui.play(library.history, i) }
                }
            }
        }
        SectionTitle("Мои плейлисты")
        Row(
            Modifier.padding(horizontal = 20.dp).horizontalScroll(rememberScrollState()),
        ) {
            LikedCard(library.liked.size) { ui.openRoot(Screen.Liked) }
            library.playlists.forEach { p ->
                Card(p.name, songsCount(p.songs.size), p.songs.firstOrNull { it.artworkUrl != null }?.artworkUrl) {
                    ui.openRoot(Screen.Playlist(p.id))
                }
            }
            Column(Modifier.width(160.dp).clickable { ui.newPlaylistFor = emptyList() }.padding(8.dp)) {
                Box(Modifier.size(144.dp).clip(RoundedCornerShape(8.dp)).background(Palette.Card), contentAlignment = Alignment.Center) {
                    Icon(AppIcons.add, null, modifier = Modifier.size(40.dp))
                }
                Text("Новый плейлист", fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun LikedCard(count: Int, onClick: () -> Unit) {
    Column(Modifier.width(160.dp).clickable(onClick = onClick).padding(8.dp)) {
        Box(
            Modifier
                .size(144.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(Brush.linearGradient(listOf(Color(0xFF8E5CF7), Color(0xFFE85BB5)))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(AppIcons.heart, null, modifier = Modifier.size(48.dp))
        }
        Text("Понравившиеся", fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
        Text(songsCount(count), fontSize = 12.sp, color = Palette.TextSecondary)
    }
}

// ---------- Поиск ----------

/** Состояние поиска живёт, пока открыта программа: вернулись на экран — результаты на месте. */
class SearchState {
    var query by mutableStateOf("")
    var tab by mutableStateOf(SearchTab.SONGS)
    var results by mutableStateOf<SearchResults?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var searchedFor by mutableStateOf<Pair<String, SearchTab>?>(null)
}

@Composable
fun SearchScreen(ui: DesktopUi, state: SearchState) {
    val library by ui.graph.library.data.collectAsState()
    val focus = remember { FocusRequester() }
    var suggestions by remember { mutableStateOf<List<String>>(emptyList()) }

    fun run(query: String = state.query, tab: SearchTab = state.tab) {
        val q = query.trim()
        if (q.isEmpty()) return
        if (ui.looksLikeLink(q)) {
            ui.open(Screen.Collection(q))
            return
        }
        state.query = q
        state.tab = tab
        suggestions = emptyList()
        ui.graph.library.addSearch(q)
        state.searchedFor = q to tab
    }

    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    LaunchedEffect(state.searchedFor) {
        val (q, tab) = state.searchedFor ?: return@LaunchedEffect
        state.loading = true
        state.error = null
        ui.search(q, tab)
            .onSuccess { state.results = it }
            .onFailure { state.error = ui.errorText(it) }
        state.loading = false
    }
    LaunchedEffect(state.query) {
        val q = state.query.trim()
        if (q.length < 2 || ui.looksLikeLink(q) || state.searchedFor?.first == q) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        delay(250)
        suggestions = ui.suggestions(q).take(6)
    }

    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Поиск")
        OutlinedTextField(
            value = state.query,
            onValueChange = { state.query = it },
            placeholder = { Text("Песня, исполнитель, альбом или ссылка") },
            leadingIcon = { Icon(AppIcons.search, null, tint = Palette.TextSecondary) },
            trailingIcon = {
                if (state.query.isNotEmpty()) IconAction(AppIcons.close, "Очистить", size = 18.dp) { state.query = "" }
            },
            singleLine = true,
            shape = RoundedCornerShape(10.dp),
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Palette.Card,
                unfocusedContainerColor = Palette.Card,
                focusedIndicatorColor = Color.White,
                unfocusedIndicatorColor = Color.Transparent,
                cursorColor = Color.White,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 28.dp).focusRequester(focus)
                .onEnter { run() },
        )
        if (suggestions.isNotEmpty()) {
            Column(Modifier.padding(horizontal = 28.dp).fillMaxWidth().background(Palette.Card, RoundedCornerShape(8.dp))) {
                suggestions.forEach { s ->
                    Text(
                        s,
                        modifier = Modifier.fillMaxWidth().clickable { run(s) }.padding(horizontal = 16.dp, vertical = 10.dp),
                    )
                }
            }
        }
        Row(
            Modifier.padding(horizontal = 28.dp, vertical = 14.dp).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchTab.entries.forEach { t ->
                Pill(t.title, selected = state.tab == t) {
                    state.tab = t
                    if (state.query.isNotBlank()) run(tab = t)
                }
            }
        }
        val results = state.results
        when {
            state.loading -> Loading()
            state.error != null -> EmptyState("Не получилось найти", state.error.orEmpty())
            state.searchedFor == null -> RecentSearches(library.searches) { run(it) }
            results == null -> Unit
            results.songs.isNotEmpty() -> SongList(ui, results.songs)
            results.items.isNotEmpty() -> CatalogGrid(results.items) { ui.openItem(it) }
            else -> EmptyState("Ничего не нашлось", "Попробуйте написать иначе или поискать на другой вкладке.")
        }
    }
}

@Composable
private fun RecentSearches(searches: List<String>, onPick: (String) -> Unit) {
    if (searches.isEmpty()) {
        EmptyState("Что послушаем?", "Напишите название песни или исполнителя и нажмите Enter. Можно вставить ссылку.")
        return
    }
    Column(Modifier.verticalScroll(rememberScrollState())) {
        SectionTitle("Вы искали")
        searches.forEach { s ->
            Row(
                Modifier.fillMaxWidth().clickable { onPick(s) }.padding(horizontal = 28.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AppIcons.history, null, tint = Palette.TextSecondary, modifier = Modifier.size(18.dp))
                Text(s, modifier = Modifier.padding(start = 12.dp))
            }
        }
    }
}

/** Альбомы, плейлисты и исполнители — карточками. */
@Composable
fun CatalogGrid(items: List<CatalogItem>, onOpen: (CatalogItem) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp)) {
        items.chunked(6).forEach { row ->
            Row {
                row.forEach { item ->
                    Card(item.title, item.subtitle, item.artworkUrl, round = item.kind == CatalogItem.Kind.ARTIST) { onOpen(item) }
                }
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
fun Loading() {
    Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Color.White)
    }
}

// ---------- Понравившиеся, плейлист, история ----------

@Composable
fun LikedScreen(ui: DesktopUi) {
    val library by ui.graph.library.data.collectAsState()
    val songs = library.liked
    if (songs.isEmpty()) {
        Column {
            ScreenTitle("Понравившиеся")
            EmptyState("Пока пусто", "Нажмите ♥ у песни — она появится здесь.")
        }
        return
    }
    SongList(ui, songs) {
        item {
            CollectionHeader(
                title = "Понравившиеся",
                subtitle = songsCount(songs.size),
                artworkUrl = songs.firstOrNull()?.artworkUrl,
                onPlay = { ui.play(songs) },
                onShuffle = { ui.shuffle(songs) },
            ) {
                SmallButton("Скачать всё") { ui.download(songs) }
            }
        }
    }
}

@Composable
fun PlaylistScreen(ui: DesktopUi, id: String) {
    val library by ui.graph.library.data.collectAsState()
    val playlist = library.playlists.firstOrNull { it.id == id }
    if (playlist == null) {
        EmptyState("Плейлист удалён", "Выберите другой в меню слева.")
        return
    }
    var rename by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    val songs = playlist.songs
    SongList(ui, songs, playlistId = id) {
        item {
            CollectionHeader(
                title = playlist.name,
                subtitle = "Плейлист · ${songsCount(songs.size)}",
                artworkUrl = songs.firstOrNull { it.artworkUrl != null }?.artworkUrl,
                onPlay = if (songs.isEmpty()) null else ({ ui.play(songs) }),
                onShuffle = if (songs.isEmpty()) null else ({ ui.shuffle(songs) }),
            ) {
                if (songs.isNotEmpty()) SmallButton("Скачать всё") { ui.download(songs) }
                if (songs.isNotEmpty()) SmallButton("Перенести в Riff") { ui.exportForRiff(playlist) }
                IconAction(AppIcons.edit, "Переименовать") { rename = true }
                IconAction(AppIcons.delete, "Удалить плейлист") { confirmDelete = true }
            }
        }
        if (songs.isEmpty()) {
            item { EmptyState("В плейлисте пока нет песен", "Добавляйте их через «⋮» → «Добавить в плейлист» у любой песни.") }
        }
    }
    if (rename) {
        NameDialog(
            title = "Переименовать плейлист",
            initial = playlist.name,
            confirm = "Сохранить",
            onDismiss = { rename = false },
        ) {
            ui.graph.library.renamePlaylist(id, it)
            rename = false
        }
    }
    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Удалить «${playlist.name}»?") },
            text = { Text("Песни останутся в «Понравившихся» и скачанных, удалится только сам плейлист.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    ui.graph.library.deletePlaylist(id)
                    ui.openRoot(Screen.Home)
                }) { Text("Удалить", color = Palette.Accent) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Отмена") } },
        )
    }
}

@Composable
fun HistoryScreen(ui: DesktopUi) {
    val library by ui.graph.library.data.collectAsState()
    val songs = library.history
    if (songs.isEmpty()) {
        Column {
            ScreenTitle("История")
            EmptyState("Вы ещё ничего не слушали", "Здесь будут песни, которые вы включали.")
        }
        return
    }
    SongList(ui, songs) {
        item {
            Row(Modifier.fillMaxWidth().padding(end = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { ScreenTitle("История", songsCount(songs.size)) }
                SmallButton("Очистить") { ui.graph.library.clearHistory() }
            }
        }
    }
}

// ---------- Скачанные ----------

@Composable
fun DownloadsScreen(ui: DesktopUi) {
    val library by ui.graph.library.data.collectAsState()
    val tasks by ui.graph.downloads.tasks.collectAsState()
    val songs = library.downloads
    SongList(ui, songs) {
        item {
            Row(Modifier.fillMaxWidth().padding(end = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    ScreenTitle("Скачанные", "MP3 с обложкой в папке ${AppDirs.music.path}. Играют без интернета.")
                }
                SmallButton("Открыть папку") { ui.openFolder(AppDirs.music) }
            }
        }
        if (tasks.isNotEmpty()) {
            item { SectionTitle("Скачиваются") }
            tasks.forEach { task ->
                item(key = "task|${task.song.url}") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Cover(task.song.artworkUrl, 40.dp, corner = 4.dp)
                        Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                            Text(task.song.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (task.error != null) {
                                Text("Не скачалось: ${task.error}", color = Palette.Accent, fontSize = 12.sp)
                            } else {
                                LinearProgressIndicator(
                                    progress = { task.fraction },
                                    color = Color.White,
                                    trackColor = Palette.Chip,
                                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                                )
                            }
                        }
                        if (task.error != null) {
                            SmallButton("Ещё раз") { ui.graph.downloads.retry(task.song) }
                            IconAction(AppIcons.close, "Убрать") { ui.graph.downloads.dismiss(task.song) }
                        }
                    }
                }
            }
            item { SectionTitle("Готово") }
        }
        if (songs.isEmpty() && tasks.isEmpty()) {
            item { EmptyState("Скачанных песен пока нет", "У любой песни: «⋮» → «Скачать в MP3». Или «Скачать всё» в плейлисте.") }
        }
    }
}

// ---------- Ссылка, альбом, плейлист ----------

@Composable
fun OpenLinkScreen(ui: DesktopUi) {
    var text by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    fun go() {
        if (text.isNotBlank()) ui.open(Screen.Collection(text.trim()))
    }
    Column(Modifier.fillMaxSize()) {
        ScreenTitle("Открыть ссылку", "YouTube, YouTube Music, SoundCloud или Spotify: песня, альбом или плейлист.")
        Row(Modifier.padding(horizontal = 28.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("https://…") },
                singleLine = true,
                leadingIcon = { Icon(AppIcons.link, null, tint = Palette.TextSecondary) },
                shape = RoundedCornerShape(10.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = Palette.Card,
                    unfocusedContainerColor = Palette.Card,
                    focusedIndicatorColor = Color.White,
                    unfocusedIndicatorColor = Color.Transparent,
                    cursorColor = Color.White,
                ),
                modifier = Modifier.weight(1f).focusRequester(focus).onEnter { go() },
            )
            Button(
                onClick = { go() },
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                modifier = Modifier.padding(start = 12.dp),
            ) { Text("Открыть", fontWeight = FontWeight.Bold) }
        }
        Text(
            "Плейлист из Spotify можно сохранить к себе: для каждой песни найдётся пара на YouTube Music.",
            color = Palette.TextSecondary,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 28.dp, vertical = 12.dp),
        )
    }
}

@Composable
fun CollectionScreen(ui: DesktopUi, target: Screen.Collection) {
    var collection by remember(target.url) { mutableStateOf<LinkedCollection?>(null) }
    var error by remember(target.url) { mutableStateOf<String?>(null) }
    LaunchedEffect(target.url) {
        ui.resolveLink(target.url)
            .onSuccess { collection = it }
            .onFailure { error = ui.errorText(it) }
    }
    val c = collection
    when {
        error != null -> Column {
            ScreenTitle(target.title ?: "Ссылка")
            EmptyState("Не получилось открыть", error.orEmpty())
        }
        c == null -> Column {
            ScreenTitle(target.title ?: "Открываю…")
            Loading()
        }
        else -> {
            val songs = remember(c) { c.tracks.map(Song::of) }
            val title = c.title ?: target.title ?: songs.singleOrNull()?.title ?: "Ссылка"
            val kind = when (c.kind) {
                LinkedCollection.Kind.ALBUM -> "Альбом"
                LinkedCollection.Kind.PLAYLIST -> "Плейлист"
                LinkedCollection.Kind.TRACK -> "Песня"
            }
            val note = if (c.truncated) " · сервис отдал не все песни" else ""
            SongList(ui, songs) {
                item {
                    CollectionHeader(
                        title = title,
                        subtitle = "$kind · ${songsCount(songs.size)}$note",
                        artworkUrl = target.artworkUrl ?: songs.firstOrNull { it.artworkUrl != null }?.artworkUrl,
                        onPlay = if (songs.isEmpty()) null else ({ ui.play(songs) }),
                        onShuffle = if (songs.size < 2) null else ({ ui.shuffle(songs) }),
                    ) {
                        if (songs.size > 1) SmallButton("Сохранить как плейлист") { ui.createPlaylist(title, songs) }
                        if (songs.isNotEmpty()) SmallButton("Скачать всё") { ui.download(songs) }
                    }
                }
            }
        }
    }
}

// ---------- Исполнитель ----------

@Composable
fun ArtistScreen(ui: DesktopUi, target: Screen.Artist) {
    var page by remember(target.channelId) { mutableStateOf<ArtistPage?>(null) }
    var error by remember(target.channelId) { mutableStateOf<String?>(null) }
    LaunchedEffect(target.channelId) {
        runCatching { ui.graph.catalog.artist(target.channelId) }
            .onSuccess { page = it }
            .onFailure { error = ui.errorText(it) }
    }
    val p = page
    when {
        error != null -> Column {
            ScreenTitle(target.name)
            EmptyState("Не получилось открыть исполнителя", error.orEmpty())
        }
        p == null -> Column {
            ScreenTitle(target.name)
            Loading()
        }
        else -> {
            val songs = remember(p) {
                p.songs.map { s ->
                    Song("https://music.youtube.com/watch?v=${s.videoId}", s.title, s.artist, s.durationMs, s.artworkUrl)
                }
            }
            val sections = p.sections.filter { it.items.isNotEmpty() }
            SongList(
                ui,
                songs,
                footer = {
                    sections.forEach { section ->
                        item(key = "section|${section.title}") {
                            SectionTitle(section.title)
                            LazyRow(Modifier.padding(horizontal = 20.dp)) {
                                items(section.items) { item ->
                                    Card(item.title, item.subtitle, item.artworkUrl, round = item.kind == CatalogItem.Kind.ARTIST) {
                                        ui.openItem(item)
                                    }
                                }
                            }
                        }
                    }
                },
            ) {
                item {
                    CollectionHeader(
                        title = p.name,
                        subtitle = "Исполнитель",
                        artworkUrl = p.artworkUrl,
                        onPlay = if (songs.isEmpty()) null else ({ ui.play(songs) }),
                        onShuffle = null,
                    ) {
                        p.allSongsPlaylistId?.let { id ->
                            SmallButton("Все песни") {
                                ui.open(Screen.Collection("https://music.youtube.com/playlist?list=$id", "Все песни: ${p.name}", p.artworkUrl))
                            }
                        }
                        if (songs.isNotEmpty()) SmallButton("Радио") { ui.radio(songs.first()) }
                    }
                }
                if (songs.isNotEmpty()) item { SectionTitle("Популярные песни") }
            }
        }
    }
}

// ---------- Диалоги ----------

/** Диалог с полем для названия (новый плейлист, переименование). */
@Composable
fun NameDialog(title: String, initial: String, confirm: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember { mutableStateOf(initial) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                modifier = Modifier.focusRequester(focus).onEnter { onConfirm(name.trim()) },
            )
        },
        confirmButton = { TextButton(onClick = { onConfirm(name.trim()) }) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
