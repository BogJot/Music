package dev.bogjot.music.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bogjot.music.desktop.RepeatMode
import dev.bogjot.music.sources.ytm.Lyrics
import dev.bogjot.music.sources.ytm.YtmAccount
import kotlinx.coroutines.delay

private val sliderColors
    @Composable get() = SliderDefaults.colors(
        thumbColor = Color.White,
        activeTrackColor = Color.White,
        inactiveTrackColor = Palette.Chip,
    )

/** Нижняя панель: что играет, кнопки, перемотка, громкость. */
@Composable
fun PlayerBar(ui: DesktopUi) {
    val player = ui.graph.player
    val state by player.state.collectAsState()
    val library by ui.graph.library.data.collectAsState()
    var position by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf<Float?>(null) }
    LaunchedEffect(Unit) {
        while (true) {
            position = player.positionMs
            delay(250)
        }
    }
    val song = state.current
    val duration = state.durationMs.coerceAtLeast(0)

    Row(
        Modifier.fillMaxWidth().height(92.dp).background(Palette.Surface).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // Песня.
        Row(Modifier.weight(0.3f), verticalAlignment = Alignment.CenterVertically) {
            if (song != null) {
                Cover(song.artworkUrl, 58.dp, corner = 6.dp)
                Column(Modifier.weight(1f, fill = false).padding(horizontal = 12.dp)) {
                    Text(song.title, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(song.artist, color = Palette.TextSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                val liked = library.liked.any { it.url == song.url }
                IconAction(
                    if (liked) AppIcons.heart else AppIcons.heartOutline,
                    if (liked) "Убрать из понравившихся" else "Нравится",
                    size = 20.dp,
                    tint = if (liked) Palette.Accent else Palette.TextSecondary,
                ) { ui.toggleLike(song) }
            }
        }

        // Кнопки и перемотка.
        Column(Modifier.weight(0.4f), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                IconAction(
                    AppIcons.shuffle,
                    if (state.shuffle) "Перемешивание включено" else "Перемешать",
                    size = 20.dp,
                    tint = if (state.shuffle) Palette.Accent else Palette.TextSecondary,
                ) { player.toggleShuffle() }
                IconAction(AppIcons.prev, "Предыдущая", enabled = song != null) { player.previous() }
                Box(
                    Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable(enabled = song != null) { player.togglePlay() },
                    contentAlignment = Alignment.Center,
                ) {
                    when {
                        state.loading -> CircularProgressIndicator(color = Color.Black, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                        state.playing -> Icon(AppIcons.pause, "Пауза", tint = Color.Black, modifier = Modifier.size(24.dp))
                        else -> Icon(AppIcons.play, "Играть", tint = Color.Black, modifier = Modifier.size(24.dp))
                    }
                }
                IconAction(AppIcons.next, "Следующая", enabled = song != null) { player.next() }
                IconAction(
                    if (state.repeat == RepeatMode.ONE) AppIcons.repeatOne else AppIcons.repeat,
                    when (state.repeat) {
                        RepeatMode.OFF -> "Повтор выключен"
                        RepeatMode.ALL -> "Повтор очереди"
                        RepeatMode.ONE -> "Повтор песни"
                    },
                    size = 20.dp,
                    tint = if (state.repeat != RepeatMode.OFF) Palette.Accent else Palette.TextSecondary,
                ) { player.cycleRepeat() }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                val shown = dragging?.toLong() ?: position.coerceIn(0, if (duration > 0) duration else Long.MAX_VALUE)
                Text(formatTime(shown), fontSize = 12.sp, color = Palette.TextSecondary, modifier = Modifier.width(44.dp), textAlign = TextAlign.End)
                Slider(
                    value = if (duration > 0) shown.toFloat().coerceIn(0f, duration.toFloat()) else 0f,
                    onValueChange = { dragging = it },
                    onValueChangeFinished = {
                        dragging?.let { player.seekTo(it.toLong()) }
                        dragging = null
                    },
                    valueRange = 0f..(if (duration > 0) duration.toFloat() else 1f),
                    enabled = song != null && duration > 0,
                    colors = sliderColors,
                    modifier = Modifier.weight(1f).height(24.dp).padding(horizontal = 8.dp),
                )
                Text(if (duration > 0) formatTime(duration) else "—:—", fontSize = 12.sp, color = Palette.TextSecondary, modifier = Modifier.width(44.dp))
            }
            state.error?.let { err ->
                // Ошибка сети — по нажатию открыть «Подключение».
                val net = "Подключение" in err
                Text(
                    err, color = Palette.Accent, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = if (net) Modifier.clickable { ui.showNetwork = true } else Modifier,
                )
            }
        }

        // Текст, очередь, громкость.
        Row(Modifier.weight(0.3f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            IconAction(AppIcons.lyrics, "Текст песни", size = 20.dp, tint = if (ui.panel == Panel.LYRICS) Palette.Accent else Color.White) {
                ui.togglePanel(Panel.LYRICS)
            }
            IconAction(AppIcons.tune, "Звук: басс-буст, ревёрб и скорость", size = 20.dp, tint = if (ui.panel == Panel.SOUND || library.sound.changed) Palette.Accent else Color.White) {
                ui.togglePanel(Panel.SOUND)
            }
            IconAction(AppIcons.queue, "Очередь", size = 20.dp, tint = if (ui.panel == Panel.QUEUE) Palette.Accent else Color.White) {
                ui.togglePanel(Panel.QUEUE)
            }
            var beforeMute by remember { mutableFloatStateOf(0.8f) }
            IconAction(
                if (state.volume <= 0.001f) AppIcons.volumeOff else AppIcons.volume,
                if (state.volume <= 0.001f) "Включить звук" else "Выключить звук",
                size = 20.dp,
            ) {
                if (state.volume > 0.001f) {
                    beforeMute = state.volume
                    player.setVolume(0f)
                } else {
                    player.setVolume(beforeMute.takeIf { it > 0.05f } ?: 0.8f)
                }
            }
            Slider(
                value = state.volume,
                onValueChange = { player.setVolume(it) },
                colors = sliderColors,
                modifier = Modifier.width(120.dp).height(24.dp),
            )
        }
    }
}

/** Очередь справа: что играет и что дальше. */
@Composable
fun QueuePanel(ui: DesktopUi) {
    val player = ui.graph.player
    val state by player.state.collectAsState()
    val library by ui.graph.library.data.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(state.index) { if (state.index >= 0) list.animateScrollToItem((state.index - 2).coerceAtLeast(0)) }
    Column(Modifier.width(340.dp).fillMaxHeight().background(Palette.Surface)) {
        PanelHeader("Очередь", ui) {
            if (state.queue.size > 1) SmallButton("Очистить") { player.clearQueue() }
        }
        if (state.queue.isEmpty()) {
            EmptyState("Очередь пуста", "Включите песню — здесь появится, что играет дальше.")
        }
        LazyColumn(state = list, modifier = Modifier.weight(1f)) {
            itemsIndexed(state.queue, key = { i, s -> "$i|${s.url}" }) { i, song ->
                val current = i == state.index
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (current) Palette.Chip else Color.Transparent)
                        .clickable { player.jumpTo(i) }
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Cover(song.artworkUrl, 40.dp, corner = 4.dp)
                    Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                        Text(
                            song.title,
                            fontSize = 14.sp,
                            fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                            color = if (current) Palette.Accent else Color.White,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(song.artist, fontSize = 12.sp, color = Palette.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!current) IconAction(AppIcons.close, "Убрать из очереди", size = 16.dp, tint = Palette.TextSecondary) { player.removeFromQueue(i) }
                }
            }
        }
        Row(Modifier.padding(14.dp)) {
            Pill("Потом — похожие песни", selected = library.autoplay) { ui.graph.library.setAutoplay(!library.autoplay) }
        }
    }
}

/** Текст песни справа; если текст со временем — строка подсвечивается под музыку. */
@Composable
fun LyricsPanel(ui: DesktopUi) {
    val player = ui.graph.player
    val state by player.state.collectAsState()
    val song = state.current
    var lyrics by remember(song?.url) { mutableStateOf<Lyrics?>(null) }
    var loading by remember(song?.url) { mutableStateOf(song != null) }
    var position by remember { mutableLongStateOf(0L) }
    LaunchedEffect(song?.url, song?.matchedUrl) {
        if (song == null) return@LaunchedEffect
        loading = true
        lyrics = runCatching {
            ui.graph.lyrics.find(song.title, song.artist, song.durationMs, YtmAccount.videoIdOf(song.matchedUrl ?: song.url))
        }.getOrNull()
        loading = false
    }
    LaunchedEffect(Unit) {
        while (true) {
            position = player.positionMs
            delay(200)
        }
    }
    val lines = lyrics?.lines.orEmpty()
    val synced = lyrics?.synced == true
    val currentLine = if (synced) lines.indexOfLast { (it.timeMs ?: Long.MAX_VALUE) <= position } else -1
    val list = rememberLazyListState()
    LaunchedEffect(currentLine) { if (currentLine >= 0) list.animateScrollToItem((currentLine - 3).coerceAtLeast(0)) }

    Column(Modifier.width(380.dp).fillMaxHeight().background(Palette.Surface)) {
        PanelHeader("Текст песни", ui) {}
        when {
            song == null -> EmptyState("Ничего не играет", "Включите песню — здесь появится её текст.")
            loading -> Loading()
            lines.isEmpty() -> EmptyState("Текст не нашёлся", "Для этой песни в открытых базах нет текста.")
            else -> {
                LazyColumn(state = list, modifier = Modifier.weight(1f).padding(horizontal = 20.dp)) {
                    itemsIndexed(lines) { i, line ->
                        val active = i == currentLine
                        Text(
                            line.text.ifBlank { "♪" },
                            fontSize = if (synced) 19.sp else 16.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                            color = when {
                                !synced -> Color.White
                                active -> Color.White
                                i < currentLine -> Palette.TextSecondary.copy(alpha = 0.6f)
                                else -> Palette.TextSecondary
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = line.timeMs != null) { line.timeMs?.let(player::seekTo) }
                                .padding(vertical = 6.dp),
                        )
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
                Text(
                    "Текст: ${lyrics?.source}" + if (synced) " · нажмите на строку, чтобы перейти к ней" else "",
                    fontSize = 11.sp,
                    color = Palette.TextSecondary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            }
        }
    }
}

@Composable
internal fun PanelHeader(title: String, ui: DesktopUi, actions: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 6.dp, top = 12.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        actions()
        IconAction(AppIcons.close, "Закрыть", size = 18.dp) { ui.panel = Panel.NONE }
    }
}
