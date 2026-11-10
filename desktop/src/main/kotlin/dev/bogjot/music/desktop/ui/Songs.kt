package dev.bogjot.music.desktop.ui

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.unit.sp
import dev.bogjot.music.desktop.Song

/** Список песен с прокруткой; [header] — что показать над ним (заголовок, кнопки). */
@Composable
fun SongList(
    ui: DesktopUi,
    songs: List<Song>,
    modifier: Modifier = Modifier,
    playlistId: String? = null,
    footer: LazyListScope.() -> Unit = {},
    header: LazyListScope.() -> Unit = {},
) {
    val library by ui.graph.library.data.collectAsState()
    val player by ui.graph.player.state.collectAsState()
    val liked = remember(library.liked) { library.liked.map { it.url }.toSet() }
    val downloaded = remember(library.downloads) { library.downloads.map { it.url }.toSet() }
    val state = rememberLazyListState()
    Box(modifier.fillMaxSize()) {
        LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
            header()
            itemsIndexed(songs, key = { i, s -> "$i|${s.url}" }) { i, song ->
                SongRow(
                    ui = ui,
                    song = song,
                    number = i + 1,
                    current = player.current?.url == song.url,
                    liked = song.url in liked,
                    downloaded = song.url in downloaded,
                    playlistId = playlistId,
                    onPlay = { ui.play(songs, i) },
                )
            }
            footer()
            item { Spacer(Modifier.height(32.dp)) }
        }
        VerticalScrollbar(
            adapter = rememberScrollbarAdapter(state),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
        )
    }
}

@Composable
fun SongRow(
    ui: DesktopUi,
    song: Song,
    number: Int,
    current: Boolean,
    liked: Boolean,
    downloaded: Boolean,
    playlistId: String?,
    onPlay: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onPlay)
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(36.dp), contentAlignment = Alignment.Center) {
            if (current) {
                Icon(AppIcons.play, null, tint = Palette.Accent, modifier = Modifier.size(18.dp))
            } else {
                Text("$number", color = Palette.TextSecondary, fontSize = 13.sp)
            }
        }
        Cover(song.artworkUrl, 44.dp, corner = 4.dp)
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(
                song.title,
                fontSize = 15.sp,
                fontWeight = if (current) FontWeight.Bold else FontWeight.Medium,
                color = if (current) Palette.Accent else Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (downloaded) {
                    Icon(AppIcons.downloadDone, "Скачано", tint = Palette.TextSecondary, modifier = Modifier.size(14.dp).padding(end = 2.dp))
                }
                Text(
                    song.artist + if (!song.playable && song.matchedUrl == null) "  ·  из Spotify" else "",
                    fontSize = 13.sp,
                    color = Palette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        song.durationMs?.let {
            Text(formatTime(it), fontSize = 13.sp, color = Palette.TextSecondary, modifier = Modifier.padding(horizontal = 8.dp))
        }
        IconAction(
            if (liked) AppIcons.heart else AppIcons.heartOutline,
            if (liked) "Убрать из понравившихся" else "Нравится",
            size = 18.dp,
            tint = if (liked) Palette.Accent else Palette.TextSecondary,
        ) { ui.toggleLike(song) }
        SongMenu(ui, song, downloaded, playlistId, onPlay)
    }
}

/** «⋮» у песни: очередь, плейлисты, загрузка, похожие. */
@Composable
fun SongMenu(ui: DesktopUi, song: Song, downloaded: Boolean, playlistId: String?, onPlay: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    var choosePlaylist by remember { mutableStateOf(false) }
    val library by ui.graph.library.data.collectAsState()
    Box {
        IconAction(AppIcons.more, "Ещё", size = 18.dp, tint = Palette.TextSecondary) {
            choosePlaylist = false
            open = true
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            fun close(action: () -> Unit): () -> Unit = {
                open = false
                action()
            }
            if (!choosePlaylist) {
                MenuItem("Играть", close(onPlay))
                MenuItem("Сыграть следующей", close { ui.playNext(song) })
                MenuItem("Добавить в очередь", close { ui.addToQueue(listOf(song)) })
                MenuItem("Похожие песни", close { ui.radio(song) })
                HorizontalDivider(color = Palette.Divider)
                MenuItem("Добавить в плейлист…") { choosePlaylist = true }
                if (playlistId != null) MenuItem("Убрать из этого плейлиста", close { ui.graph.library.removeFromPlaylist(playlistId, song) })
                if (downloaded) {
                    MenuItem("Удалить скачанный файл", close { ui.graph.library.removeDownload(song) })
                } else {
                    MenuItem("Скачать в MP3", close { ui.download(listOf(song)) })
                }
            } else {
                MenuItem("Новый плейлист…", close { ui.newPlaylistFor = listOf(song) })
                HorizontalDivider(color = Palette.Divider)
                library.playlists.forEach { p ->
                    MenuItem(p.name, close { ui.addToPlaylist(p.id, listOf(song)) })
                }
            }
        }
    }
}

@Composable
fun MenuItem(text: String, onClick: () -> Unit) {
    DropdownMenuItem(text = { Text(text) }, onClick = onClick)
}

/** Шапка альбома или плейлиста: обложка, название и кнопки. */
@Composable
fun CollectionHeader(
    title: String,
    subtitle: String,
    artworkUrl: String?,
    onPlay: (() -> Unit)?,
    onShuffle: (() -> Unit)?,
    extra: @Composable () -> Unit = {},
) {
    Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 16.dp), verticalAlignment = Alignment.Bottom) {
        Cover(artworkUrl, 180.dp, corner = 8.dp)
        Column(Modifier.weight(1f).padding(start = 24.dp)) {
            Text(title, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(subtitle, fontSize = 14.sp, color = Palette.TextSecondary, modifier = Modifier.padding(top = 6.dp))
            Row(Modifier.padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (onPlay != null) {
                    Button(
                        onClick = onPlay,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    ) {
                        Icon(AppIcons.play, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                        Text("Играть", fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp))
                    }
                }
                if (onShuffle != null) {
                    OutlinedButton(onClick = onShuffle) {
                        Icon(AppIcons.shuffle, null, modifier = Modifier.size(18.dp))
                        Text("Перемешать", modifier = Modifier.padding(start = 6.dp))
                    }
                }
                extra()
            }
        }
    }
}

/** Небольшая кнопка с обводкой (для шапок экранов). */
@Composable
fun SmallButton(text: String, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(text, maxLines = 1, softWrap = false)
    }
}

/** Карточка (обложка + подпись) для горизонтальных рядов. */
@Composable
fun Card(title: String, subtitle: String?, artworkUrl: String?, round: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier
            .width(160.dp)
            .clickable(onClick = onClick)
            .background(Color.Transparent)
            .padding(8.dp),
    ) {
        Cover(artworkUrl, 144.dp, corner = if (round) 72.dp else 8.dp)
        Text(title, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        if (!subtitle.isNullOrBlank()) {
            Text(subtitle, fontSize = 12.sp, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
