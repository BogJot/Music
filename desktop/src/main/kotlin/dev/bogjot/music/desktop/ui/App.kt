package dev.bogjot.music.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bogjot.music.desktop.Ffmpeg

/** Окно целиком: меню слева, экран, панель справа (очередь или текст) и проигрыватель снизу. */
@Composable
fun App(ui: DesktopUi) {
    val search = remember { SearchState() }
    AppTheme {
        Column(Modifier.fillMaxSize()) {
            if (Ffmpeg.path == null) {
                Text(
                    "Не найден ffmpeg — без него музыка не играет. Переустановите программу из свежей сборки.",
                    color = Color.White,
                    modifier = Modifier.fillMaxWidth().background(Palette.Accent).padding(10.dp),
                )
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Sidebar(ui)
                Box(Modifier.weight(1f).fillMaxHeight()) {
                    Column(Modifier.fillMaxSize()) {
                        if (ui.canGoBack) {
                            Row(Modifier.padding(start = 16.dp, top = 8.dp)) {
                                IconAction(AppIcons.back, "Назад", size = 20.dp) { ui.goBack() }
                            }
                        }
                        Box(Modifier.weight(1f)) {
                            when (val screen = ui.screen) {
                                Screen.Home -> HomeScreen(ui)
                                Screen.Search -> SearchScreen(ui, search)
                                Screen.Liked -> LikedScreen(ui)
                                Screen.Downloads -> DownloadsScreen(ui)
                                Screen.History -> HistoryScreen(ui)
                                Screen.OpenLink -> OpenLinkScreen(ui)
                                is Screen.Playlist -> PlaylistScreen(ui, screen.id)
                                is Screen.Collection -> CollectionScreen(ui, screen)
                                is Screen.Artist -> ArtistScreen(ui, screen)
                            }
                        }
                    }
                    ui.message?.let { text ->
                        Surface(
                            color = Color.White,
                            contentColor = Color.Black,
                            shape = RoundedCornerShape(8.dp),
                            shadowElevation = 6.dp,
                            modifier = Modifier.align(Alignment.BottomCenter).padding(16.dp),
                        ) {
                            Text(text, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp))
                        }
                    }
                }
                when (ui.panel) {
                    Panel.QUEUE -> QueuePanel(ui)
                    Panel.LYRICS -> LyricsPanel(ui)
                    Panel.SOUND -> SoundPanel(ui)
                    Panel.NONE -> Unit
                }
            }
            HorizontalDivider(color = Palette.Divider)
            PlayerBar(ui)
        }
        if (ui.showNetwork) NetworkDialog(ui) { ui.showNetwork = false }
        ui.newPlaylistFor?.let { songs ->
            NameDialog(
                title = if (songs.isEmpty()) "Новый плейлист" else "Новый плейлист (${songsCount(songs.size)})",
                initial = "",
                confirm = "Создать",
                onDismiss = { ui.newPlaylistFor = null },
            ) { name -> ui.createPlaylist(name, songs) }
        }
    }
}

@Composable
private fun Sidebar(ui: DesktopUi) {
    val library by ui.graph.library.data.collectAsState()
    val tasks by ui.graph.downloads.tasks.collectAsState()
    Column(Modifier.width(232.dp).fillMaxHeight().background(Palette.Sidebar).padding(vertical = 14.dp)) {
        Row(Modifier.padding(horizontal = 20.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(32.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Brush.linearGradient(listOf(Color(0xFF8E5CF7), Color(0xFFE85BB5)))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(AppIcons.note, null, modifier = Modifier.size(20.dp))
            }
            Text("Music", fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 10.dp))
        }
        Spacer(Modifier.height(10.dp))
        NavItem(ui, AppIcons.home, "Главная", Screen.Home)
        NavItem(ui, AppIcons.search, "Поиск", Screen.Search)
        NavItem(ui, AppIcons.link, "Открыть ссылку", Screen.OpenLink)

        Caption("МОЯ МУЗЫКА")
        NavItem(ui, AppIcons.heart, "Понравившиеся", Screen.Liked, badge = library.liked.size.takeIf { it > 0 }?.toString())
        val active = tasks.count { it.error == null }
        NavItem(ui, AppIcons.download, "Скачанные", Screen.Downloads, badge = if (active > 0) "↓$active" else null)
        NavItem(ui, AppIcons.history, "История", Screen.History)
        ActionItem(AppIcons.phone, "Импорт с телефона") { ui.importFromPhone() }
        ActionItem(AppIcons.playlist, "Перенос в Riff") { ui.exportForRiff() }
        ActionItem(AppIcons.globe, "Подключение") { ui.showNetwork = true }

        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("ПЛЕЙЛИСТЫ", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Palette.TextSecondary, modifier = Modifier.weight(1f))
            IconAction(AppIcons.add, "Новый плейлист", size = 18.dp, tint = Palette.TextSecondary) { ui.newPlaylistFor = emptyList() }
        }
        LazyColumn(Modifier.weight(1f)) {
            items(library.playlists, key = { it.id }) { p ->
                NavItem(ui, AppIcons.playlist, p.name, Screen.Playlist(p.id), badge = p.songs.size.toString())
            }
        }
    }
}

@Composable
private fun ActionItem(icon: ImageVector, title: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = Palette.TextSecondary, modifier = Modifier.size(20.dp))
        Text(title, fontSize = 14.sp, color = Color(0xFFDDDDDD), maxLines = 1, modifier = Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun Caption(text: String) {
    Text(
        text,
        fontSize = 11.sp,
        fontWeight = FontWeight.Bold,
        color = Palette.TextSecondary,
        modifier = Modifier.padding(start = 20.dp, top = 18.dp, bottom = 4.dp),
    )
}

@Composable
private fun NavItem(ui: DesktopUi, icon: ImageVector, title: String, target: Screen, badge: String? = null) {
    val selected = ui.screen == target
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 1.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Palette.Chip else Color.Transparent)
            .clickable { ui.openRoot(target) }
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = if (selected) Color.White else Palette.TextSecondary, modifier = Modifier.size(20.dp))
        Text(
            title,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) Color.White else Color(0xFFDDDDDD),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 12.dp),
        )
        if (badge != null) Text(badge, fontSize = 12.sp, color = Palette.TextSecondary)
    }
}
