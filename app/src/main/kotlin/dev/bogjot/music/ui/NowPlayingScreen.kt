package dev.bogjot.music.ui

import androidx.compose.foundation.background
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.R
import dev.bogjot.music.player.PlayerUiState

/** Большой экран плеера: обложка, ползунок, кнопки и очередь. */
@Composable
fun NowPlayingScreen(state: PlayerUiState, main: MainViewModel, onClose: () -> Unit) {
    val player = main.player
    val nav = LocalNavigator.current
    var showLyrics by rememberSaveable { mutableStateOf(false) }
    var showSound by rememberSaveable { mutableStateOf(false) }
    val sound by main.playbackSettings.values.collectAsStateWithLifecycle()
    val soundChanged = sound.bassDb > 0f || sound.speed != 1f || (!sound.pitchWithSpeed && sound.pitchSemitones != 0f)
    if (showSound) SoundEffectsSheet(main.playbackSettings) { showSound = false }
    // Очередь можно переставлять пальцем; плееру сообщаем, когда палец отпущен.
    val listState = rememberLazyListState()
    var queue by remember(state.queue) { mutableStateOf(state.queue) }
    val reorder = rememberReorderableLazyListState(listState) { from, to ->
        val fromKey = from.key as? String ?: return@rememberReorderableLazyListState
        val toKey = to.key as? String ?: return@rememberReorderableLazyListState
        queue = queue.toMutableList().apply {
            val i = indexOfFirst { "q-${it.index}" == fromKey }
            val j = indexOfFirst { "q-${it.index}" == toKey }
            if (i >= 0 && j >= 0) add(j, removeAt(i))
        }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF2E2440), AppColors.Background, AppColors.Background))),
        contentPadding = PaddingValues(bottom = 24.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { AppIcon(R.drawable.ic_down, "Свернуть") }
                Text(
                    "Сейчас играет",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                )
                // Басс-буст, скорость и тон.
                IconButton(onClick = { showSound = true }) {
                    AppIcon(R.drawable.ic_tune, "Звук: басс-буст и скорость", tint = if (soundChanged) AppColors.Accent else null)
                }
                // Сохранить песню как видео (обложка, название, полоски громкости).
                IconButton(onClick = main::exportCurrentVideo) { AppIcon(R.drawable.ic_video, "Сохранить как видео") }
            }
        }
        item {
            Column(Modifier.padding(horizontal = 24.dp)) {
                // Вместо обложки можно показать текст песни.
                if (showLyrics) {
                    LyricsView(
                        state = state,
                        main = main,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(AppColors.Card),
                    )
                } else {
                    Artwork(
                        url = state.artworkUri,
                        corner = 12.dp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clickable { showLyrics = true },
                    )
                }
                Text(
                    state.title ?: "—",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 24.dp),
                )
                // Нажатие на исполнителя — его страница.
                Text(
                    if (state.isBuffering) "Загрузка…" else state.artist.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    color = AppColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clickable(enabled = !state.artist.isNullOrBlank()) {
                        nav.openArtist(null, state.artist.orEmpty())
                    },
                )

                var dragging by remember { mutableStateOf(false) }
                var dragValue by remember { mutableFloatStateOf(0f) }
                val duration = state.durationMs.coerceAtLeast(1).toFloat()
                Slider(
                    value = if (dragging) dragValue else state.positionMs.toFloat().coerceIn(0f, duration),
                    onValueChange = {
                        dragging = true
                        dragValue = it
                    },
                    onValueChangeFinished = {
                        player.seekTo(dragValue.toLong())
                        dragging = false
                    },
                    valueRange = 0f..duration,
                    enabled = state.durationMs > 0,
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = AppColors.Chip,
                    ),
                    modifier = Modifier.padding(top = 16.dp),
                )
                Row {
                    Text(formatTime(if (dragging) dragValue.toLong() else state.positionMs), style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.weight(1f))
                    Text(formatTime(state.durationMs), style = MaterialTheme.typography.labelMedium)
                }

                // «Нравится / не нравится»: в ленте влияет на следующие подборки.
                val radio by main.radioState.collectAsStateWithLifecycle()
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Pill(if (showLyrics) "Обложка" else "Текст", selected = showLyrics) { showLyrics = !showLyrics }
                    Spacer(Modifier.size(12.dp))
                    if (radio.active) {
                        Text("∞ ${radio.title}", color = AppColors.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    RoundButton(R.drawable.ic_thumb_down, "Не нравится", main::dislikeCurrent, size = 44.dp)
                    Spacer(Modifier.size(12.dp))
                    val rating by main.currentRating.collectAsStateWithLifecycle()
                    val liked = rating == 1
                    RoundButton(
                        R.drawable.ic_thumb_up,
                        if (liked) "Убрать лайк" else "Нравится",
                        main::likeCurrent,
                        size = 44.dp,
                        primary = liked,
                    )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 16.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = player::toggleShuffle,
                        colors = if (state.shuffle) {
                            IconButtonDefaults.iconButtonColors(contentColor = AppColors.Accent)
                        } else {
                            IconButtonDefaults.iconButtonColors()
                        },
                    ) { AppIcon(R.drawable.ic_shuffle, if (state.shuffle) "Перемешивание включено" else "Перемешать") }
                    IconButton(onClick = player::previous, modifier = Modifier.size(56.dp)) {
                        AppIcon(R.drawable.ic_prev, "Предыдущий", Modifier.size(32.dp))
                    }
                    RoundButton(
                        if (state.isPlaying) R.drawable.ic_pause else R.drawable.ic_play,
                        "Пауза или играть",
                        player::playPause,
                        size = 76.dp,
                        primary = true,
                    )
                    IconButton(onClick = player::next, modifier = Modifier.size(56.dp)) {
                        AppIcon(R.drawable.ic_next, "Следующий", Modifier.size(32.dp))
                    }
                    Spacer(Modifier.size(48.dp))
                }
            }
        }
        item {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AppIcon(R.drawable.ic_queue, null)
                Text(
                    "Очередь · ${tracksCount(state.queue.size)}",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(start = 8.dp),
                )
                TextButton(onClick = {
                    player.clear()
                    onClose()
                }) { Text("Очистить") }
            }
        }
        items(queue, key = { "q-${it.index}" }) { entry ->
            val index = entry.index
            ReorderableItem(reorder, key = "q-$index") { dragging ->
                TrackRow(
                    title = entry.title,
                    subtitle = entry.artist,
                    artworkUrl = entry.artworkUri,
                    durationMs = null,
                    highlighted = index == state.currentIndex,
                    onClick = { player.playAt(index) },
                    modifier = Modifier.padding(horizontal = 8.dp),
                    menu = { close ->
                        MenuItem("Убрать из очереди") { close(); player.remove(index) }
                    },
                    // При перемешивании порядок задаёт плеер — перетаскивание выключено.
                    dragHandle = {
                        if (!state.shuffle) {
                            IconButton(
                                onClick = {},
                                modifier = Modifier.draggableHandle(
                                    onDragStopped = {
                                        val to = queue.indexOfFirst { it.index == index }
                                        if (to >= 0 && to != index) player.move(index, to)
                                    },
                                ),
                            ) { AppIcon(R.drawable.ic_drag, "Перетащить") }
                        }
                    },
                )
            }
        }
    }
}
