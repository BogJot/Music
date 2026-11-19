package dev.bogjot.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.LibrarySort
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.R
import dev.bogjot.music.data.DownloadState
import dev.bogjot.music.data.MatchStatus
import dev.bogjot.music.data.Track
import dev.bogjot.music.domain.MoodCategory

@Composable
fun LibraryScreen(
    main: MainViewModel,
    onOpenPlaylist: (Long) -> Unit,
    onOpenAllTracks: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onAddLink: () -> Unit,
    onSignIn: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenStats: () -> Unit,
) {
    // 0 — плейлисты, 1 — треки, 2 — скачанные.
    var tab by rememberSaveable { mutableStateOf(0) }
    var newPlaylistDialog by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var createMenu by remember { mutableStateOf(false) }
    var addToPlaylist by remember { mutableStateOf<Track?>(null) }
    val progress by main.importProgress.collectAsStateWithLifecycle()
    val playlists by main.playlists.collectAsStateWithLifecycle()
    val all by main.allTracks.collectAsStateWithLifecycle()
    val tracks by main.libraryTracks.collectAsStateWithLifecycle()
    val query by main.libraryQuery.collectAsStateWithLifecycle()
    val sort by main.librarySort.collectAsStateWithLifecycle()
    val player by main.player.state.collectAsStateWithLifecycle()
    val downloadProgress by main.downloadProgress.collectAsStateWithLifecycle()
    val downloaded by main.downloadedTracks.collectAsStateWithLifecycle()
    val downloadIssues by main.downloadIssues.collectAsStateWithLifecycle()
    var showIssues by rememberSaveable { mutableStateOf(false) }
    val signedIn by main.signedIn.collectAsStateWithLifecycle()
    val busy by main.linkBusy.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 96.dp)) {
            item {
                ScreenHeader("Библиотека") {
                    IconButton(onClick = onAddLink) { AppIcon(R.drawable.ic_link, "Добавить по ссылке") }
                    IconButton(onClick = onOpenSearch) { AppIcon(R.drawable.ic_search, "Поиск") }
                    Box {
                        IconButton(onClick = { menuOpen = true }) { AppIcon(R.drawable.ic_more, "Ещё") }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            if (signedIn) {
                                MenuItem("Обновить лайки из YouTube Music") { menuOpen = false; main.syncLiked() }
                                MenuItem("Выйти из Google") { menuOpen = false; main.signOut() }
                            } else {
                                MenuItem("Войти через Google") { menuOpen = false; onSignIn() }
                            }
                            MenuItem("Статистика") { menuOpen = false; onOpenStats() }
                            MenuItem("Настройки звука") { menuOpen = false; onOpenSettings() }
                            MenuItem("Диагностика") { menuOpen = false; onOpenDiagnostics() }
                        }
                    }
                }
            }
            item {
                Row(
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Pill("Плейлисты", selected = tab == 0) { tab = 0 }
                    Pill("Треки", selected = tab == 1) { tab = 1 }
                    Pill("Скачанные", selected = tab == 2) { tab = 2 }
                }
            }
            progress?.let { p ->
                item {
                    Card(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        colors = CardDefaults.cardColors(containerColor = AppColors.Card),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                "Ищу песни на YouTube: ${p.done} из ${p.total}" +
                                    if (p.notFound > 0) " (не найдено: ${p.notFound})" else "",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            LinearProgressIndicator(
                                progress = { if (p.total > 0) p.done.toFloat() / p.total else 0f },
                                color = Color.White,
                                trackColor = AppColors.Divider,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                            )
                        }
                    }
                }
            }

            downloadProgress?.let { d ->
                item {
                    Card(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        colors = CardDefaults.cardColors(containerColor = AppColors.Card),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                if (d.waitingForNetwork) {
                                    "Нет интернета — докачаю, когда появится (осталось ${d.remaining})"
                                } else {
                                    "Скачиваю (осталось ${d.remaining}): ${d.title}"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            LinearProgressIndicator(
                                progress = { d.fraction },
                                color = Color.White,
                                trackColor = AppColors.Divider,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                            )
                        }
                    }
                }
            }

            if (tab == 2 && downloadIssues.isNotEmpty()) {
                val failedCount = downloadIssues.count { it.downloadState == DownloadState.FAILED }
                val waitingCount = downloadIssues.size - failedCount
                item {
                    Card(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        colors = CardDefaults.cardColors(containerColor = AppColors.Card),
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(
                                listOfNotNull(
                                    if (failedCount > 0) "Не скачались: $failedCount" else null,
                                    if (waitingCount > 0) "ждут пары на YouTube: $waitingCount" else null,
                                ).joinToString(" · "),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Row(
                                Modifier.padding(top = 8.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (failedCount > 0) {
                                    Pill("Скачать заново", selected = true) { main.retryDownloads() }
                                }
                                Pill(if (showIssues) "Скрыть" else "Показать", selected = false) {
                                    showIssues = !showIssues
                                }
                            }
                        }
                    }
                }
                if (showIssues) {
                    items(downloadIssues, key = { "issue-${it.id}" }) { track ->
                        LibraryTrackRow(
                            track = track,
                            highlighted = player.mediaId != null && player.mediaId == track.playbackUrl,
                            onClick = { if (track.isPlayable) main.playTracks(listOf(track)) },
                        ) { close ->
                            if (track.isPlayable) {
                                MenuItem("Скачать заново") { close(); main.download(track) }
                                MenuItem("Выбрать другую версию…") { close(); main.versionTarget.value = track }
                            }
                            MenuItem("Не скачивать") { close(); main.deleteDownload(track) }
                        }
                    }
                }
            }

            if (tab == 2) {
                if (downloaded.isEmpty()) {
                    item {
                        Text(
                            "Скачанных треков пока нет. Нажмите «⋮» → «Скачать» у трека " +
                                "или кнопку скачивания на странице плейлиста.",
                            color = AppColors.TextSecondary,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                } else {
                    item {
                        Text(
                            "${tracksCount(downloaded.size)} на телефоне — играют без интернета",
                            color = AppColors.TextSecondary,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                items(downloaded, key = { it.id }) { track ->
                    LibraryTrackRow(
                        track = track,
                        highlighted = player.mediaId != null && player.mediaId == track.playbackUrl,
                        onClick = { main.playTracks(downloaded, start = track) },
                    ) { close ->
                        MenuItem("Играть следующим") { close(); main.playNext(track) }
                        MenuItem("В плейлист…") { close(); addToPlaylist = track }
                        MenuItem("Сохранить как видео") { close(); main.exportVideo(track) }
                        MenuItem("Удалить с телефона") { close(); main.deleteDownload(track) }
                    }
                }
            } else if (tab == 0) {
                item {
                    LikedCard(signedIn = signedIn, busy = busy, onSignIn = onSignIn, onSync = main::syncLiked)
                }
                playlistItems(
                    allCount = all.size,
                    playlists = playlists,
                    onOpenAllTracks = onOpenAllTracks,
                    onOpenPlaylist = onOpenPlaylist,
                )
            } else {
                item {
                    SortAndFilter(
                        sort = sort,
                        onSort = { main.librarySort.value = it },
                        query = query,
                        onQuery = { main.libraryQuery.value = it },
                    )
                }
                if (tracks.isEmpty()) {
                    item {
                        Text(
                            if (query.isBlank()) "Треков пока нет. Найдите музыку в поиске или добавьте по ссылке." else "Ничего не нашлось",
                            color = AppColors.TextSecondary,
                            modifier = Modifier.padding(24.dp),
                        )
                    }
                }
                items(tracks, key = { it.id }) { track ->
                    LibraryTrackRow(
                        track = track,
                        highlighted = player.mediaId != null && player.mediaId == track.playbackUrl,
                        onClick = { main.playTracks(tracks, start = track) },
                    ) { close ->
                        MenuItem("Играть следующим") { close(); main.playNext(track) }
                        MenuItem("Добавить в очередь") { close(); main.enqueue(track) }
                        MenuItem("В плейлист…") { close(); addToPlaylist = track }
                        DownloadMenuItem(track, main, close)
                        MenuItem("Убрать из библиотеки") { close(); main.removeFromLibrary(track) }
                    }
                }
            }
        }

        // Кнопка «Создать», как в больших музыкальных приложениях.
        Box(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(16.dp),
        ) {
            ExtendedFloatingActionButton(
                onClick = { createMenu = true },
                containerColor = Color.White,
                contentColor = Color.Black,
                shape = RoundedCornerShape(28.dp),
                icon = { AppIcon(R.drawable.ic_add, null) },
                text = { Text("Создать", fontWeight = FontWeight.SemiBold) },
            )
            DropdownMenu(expanded = createMenu, onDismissRequest = { createMenu = false }) {
                MenuItem("Новый плейлист") { createMenu = false; newPlaylistDialog = true }
                MenuItem("Добавить по ссылке") { createMenu = false; onAddLink() }
            }
        }
    }

    if (newPlaylistDialog) {
        TextInputDialog(
            title = "Новый плейлист",
            label = "Название",
            confirmText = "Создать",
            onConfirm = {
                main.createPlaylist(it)
                newPlaylistDialog = false
                tab = 0
            },
            onDismiss = { newPlaylistDialog = false },
        )
    }
    addToPlaylist?.let { track ->
        AddToPlaylistDialog(
            playlists = playlists,
            onPick = { main.addToPlaylist(track, it); addToPlaylist = null },
            onCreate = { main.createPlaylistWith(it, track); addToPlaylist = null },
            onDismiss = { addToPlaylist = null },
        )
    }
}

private fun LazyListScope.playlistItems(
    allCount: Int,
    playlists: List<dev.bogjot.music.data.PlaylistSummary>,
    onOpenAllTracks: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
) {
    item {
        CollectionRow(
            title = "Мои треки",
            subtitle = "Создан автоматически • ${tracksCount(allCount)}",
            onClick = onOpenAllTracks,
            pinned = true,
        ) { LibraryCover(it) }
    }
    items(playlists, key = { it.id }) { playlist ->
        CollectionRow(
            title = playlist.name,
            subtitle = "Плейлист • ${tracksCount(playlist.trackCount)}",
            onClick = { onOpenPlaylist(playlist.id) },
        ) { Artwork(playlist.coverUrl, it) }
    }
}

/** Строка плейлиста в библиотеке. */
@Composable
private fun CollectionRow(
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    pinned: Boolean = false,
    cover: @Composable (Modifier) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (pinned) AppColors.Surface else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        cover(Modifier.size(64.dp))
        Column(
            Modifier
                .weight(1f)
                .padding(start = 16.dp),
        ) {
            Text(title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SortAndFilter(
    sort: LibrarySort,
    onSort: (LibrarySort) -> Unit,
    query: String,
    onQuery: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Box {
            Row(
                Modifier
                    .clickable { open = true }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(sort.title, style = MaterialTheme.typography.titleMedium)
                AppIcon(R.drawable.ic_down, "Сортировка", Modifier.padding(start = 4.dp))
            }
            DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
                LibrarySort.entries.forEach { option ->
                    MenuItem(option.title) { open = false; onSort(option) }
                }
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            placeholder = { Text("Найти в библиотеке") },
            leadingIcon = { AppIcon(R.drawable.ic_search, null) },
            singleLine = true,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 8.dp),
        )
    }
}

/** Пункт меню «Скачать» / «Удалить с телефона». */
@Composable
fun DownloadMenuItem(track: Track, main: MainViewModel, close: () -> Unit) {
    if (track.isPlayable) {
        MenuItem("Лента по этому треку") { close(); main.startRadio(track) }
    }
    MenuItem("Заменить версию") { close(); main.versionTarget.value = track }
    if (track.isPlayable) {
        MenuItem(if (track.isTrimmed) "Обрезка песни…" else "Обрезать песню…") { close(); main.trimTarget.value = track }
    }
    if (track.isDownloaded) {
        MenuItem("Удалить с телефона") { close(); main.deleteDownload(track) }
    } else {
        MenuItem("Скачать") { close(); main.download(track) }
    }
    if (track.isPlayable) {
        MenuItem("Сохранить как видео") { close(); main.exportVideo(track) }
    }
}

/** Строка трека из библиотеки: показывает, если звук ещё ищется или не найден. */
@Composable
fun LibraryTrackRow(
    track: Track,
    highlighted: Boolean,
    onClick: () -> Unit,
    dragHandle: (@Composable () -> Unit)? = null,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val base = when (track.matchStatus) {
        MatchStatus.PENDING -> "ищу на YouTube…"
        MatchStatus.NOT_FOUND -> "не нашлось на YouTube"
        MatchStatus.UNCERTAIN -> "≈ ${track.artist}"
        else -> track.artist
    }
    val subtitle = when (track.downloadState) {
        DownloadState.QUEUED -> "ждёт скачивания · $base"
        DownloadState.FAILED -> "не скачалось: ${track.downloadError ?: "ошибка"}"
        else -> base
    }
    val trimmedMs = track.durationMs?.let { (track.trimEndMs ?: it) - (track.trimStartMs ?: 0L) }
    TrackRow(
        title = track.title,
        subtitle = if (track.isTrimmed) "✂ $subtitle" else subtitle,
        artworkUrl = track.artworkUrl,
        durationMs = if (track.isTrimmed) trimmedMs else track.durationMs,
        highlighted = highlighted,
        enabled = track.isPlayable,
        downloaded = track.isDownloaded,
        onClick = onClick,
        menu = menu,
        dragHandle = dragHandle,
    )
}

/**
 * Шапка страницы плейлиста: большая обложка по центру, название, число треков и кнопки
 * «перемешать», «играть», «ещё».
 */
@Composable
fun CollectionHeader(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    playEnabled: Boolean,
    menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)?,
    allDownloaded: Boolean = false,
    onDownload: (() -> Unit)? = null,
    cover: @Composable (Modifier) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    Box(
        Modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0xFF2E2440), AppColors.Background))),
    ) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(Modifier.fillMaxWidth().padding(4.dp)) {
                IconButton(onClick = onBack) { AppIcon(R.drawable.ic_back, "Назад") }
            }
            cover(Modifier.size(220.dp))
            Text(
                title,
                style = MaterialTheme.typography.headlineMedium,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp),
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = AppColors.TextSecondary,
                modifier = Modifier.padding(top = 6.dp),
            )
            Row(
                Modifier.padding(vertical = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onDownload != null) {
                    RoundButton(
                        if (allDownloaded) R.drawable.ic_download_done else R.drawable.ic_download,
                        if (allDownloaded) "Всё скачано" else "Скачать всё",
                        onDownload,
                    )
                }
                RoundButton(R.drawable.ic_shuffle, "Перемешать", onShuffle, enabled = playEnabled)
                RoundButton(R.drawable.ic_play, "Слушать", onPlay, size = 72.dp, primary = true, enabled = playEnabled)
                if (menu != null) {
                    Box {
                        RoundButton(R.drawable.ic_more, "Ещё", { menuOpen = true })
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            menu(this) { menuOpen = false }
                        }
                    }
                } else {
                    Spacer(Modifier.size(56.dp))
                }
            }
        }
    }
}

/** Страница «Мои треки» — вся библиотека в виде плейлиста. */
@Composable
fun AllTracksScreen(main: MainViewModel, onBack: () -> Unit) {
    val tracks by main.allTracks.collectAsStateWithLifecycle()
    val playlists by main.playlists.collectAsStateWithLifecycle()
    val player by main.player.state.collectAsStateWithLifecycle()
    var addToPlaylist by remember { mutableStateOf<Track?>(null) }
    var moodFor by remember { mutableStateOf<Track?>(null) }
    var moodName by rememberSaveable { mutableStateOf<String?>(null) }
    val mood = MoodCategory.entries.firstOrNull { it.name == moodName }
    val visible = tracks.withMood(mood)

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item {
            CollectionHeader(
                title = "Мои треки",
                subtitle = (mood?.let { "${it.title} • " } ?: "") + collectionSubtitle(visible),
                onBack = onBack,
                onPlay = { main.playTracks(visible) },
                onShuffle = { main.playTracks(visible, shuffle = true) },
                playEnabled = visible.any { it.isPlayable },
                menu = null,
                allDownloaded = tracks.isNotEmpty() && tracks.all { it.isDownloaded },
                onDownload = { main.download(tracks) },
            ) { LibraryCover(it, corner = 8.dp) }
        }
        if (tracks.isNotEmpty()) {
            item { MoodFilterRow(tracks, mood, main) { moodName = it?.name } }
        }
        if (mood != null && visible.isEmpty()) {
            item { EmptyMoodHint(mood) }
        }
        items(visible, key = { it.id }) { track ->
            LibraryTrackRow(
                track = track,
                highlighted = player.mediaId != null && player.mediaId == track.playbackUrl,
                onClick = { main.playTracks(visible, start = track) },
            ) { close ->
                MenuItem("Играть следующим") { close(); main.playNext(track) }
                MenuItem("Добавить в очередь") { close(); main.enqueue(track) }
                MenuItem("В плейлист…") { close(); addToPlaylist = track }
                MenuItem("Настроение…") { close(); moodFor = track }
                DownloadMenuItem(track, main, close)
                MenuItem("Убрать из библиотеки") { close(); main.removeFromLibrary(track) }
            }
        }
    }

    moodFor?.let { track ->
        MoodDialog(
            track = track,
            onSave = { main.setTrackMoods(track, it); moodFor = null },
            onDismiss = { moodFor = null },
        )
    }
    addToPlaylist?.let { track ->
        AddToPlaylistDialog(
            playlists = playlists,
            onPick = { main.addToPlaylist(track, it); addToPlaylist = null },
            onCreate = { main.createPlaylistWith(it, track); addToPlaylist = null },
            onDismiss = { addToPlaylist = null },
        )
    }
}

/** «25 треков • 1 ч 32 мин». */
fun collectionSubtitle(tracks: List<Track>): String {
    val total = tracks.sumOf { it.durationMs ?: 0L }
    return if (total > 0) "${tracksCount(tracks.size)} • ${formatTotal(total)}" else tracksCount(tracks.size)
}

/** Перенос «Понравившейся музыки» из YouTube Music: вход или обновление. */
@Composable
private fun LikedCard(signedIn: Boolean, busy: Boolean, onSignIn: () -> Unit, onSync: () -> Unit) {
    Card(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = AppColors.Card),
    ) {
        Row(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            AppIcon(R.drawable.ic_thumb_up, null)
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            ) {
                Text("Лайки из YouTube Music", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (signedIn) "Новые лайки подтягиваются сами (раз в несколько часов)"
                    else "Войдите в Google, и «Понравившаяся музыка» появится здесь",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
            }
            Button(
                onClick = if (signedIn) onSync else onSignIn,
                enabled = !busy,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            ) { Text(if (signedIn) "Обновить" else "Войти") }
        }
    }
}
