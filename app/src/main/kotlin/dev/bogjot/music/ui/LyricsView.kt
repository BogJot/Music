package dev.bogjot.music.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.player.PlayerUiState
import dev.bogjot.music.sources.ytm.Lyrics

/**
 * Текст песни. Если он с привязкой ко времени — текущая строка подсвечена и сама
 * прокручивается к середине, а нажатие на строку перематывает песню на неё.
 */
@Composable
fun LyricsView(state: PlayerUiState, main: MainViewModel, modifier: Modifier = Modifier) {
    // null — грузим; Result с null внутри — текста нет.
    val lyrics by produceState<Result<Lyrics?>?>(null, state.mediaId) {
        value = runCatching { main.lyricsFor(state) }
    }
    Box(modifier, contentAlignment = Alignment.Center) {
        val result = lyrics
        when {
            result == null -> CircularProgressIndicator(color = Color.White)
            result.getOrNull() == null -> Text(
                if (result.isFailure) "Не удалось загрузить текст" else "Текст этой песни не нашёлся",
                color = AppColors.TextSecondary,
                textAlign = TextAlign.Center,
            )
            else -> Lines(result.getOrThrow()!!, state, main)
        }
    }
}

@Composable
private fun Lines(lyrics: Lyrics, state: PlayerUiState, main: MainViewModel) {
    val listState = rememberLazyListState()
    // Строку подсвечиваем чуть заранее: позиция обновляется раз в полсекунды.
    val current = if (lyrics.synced) {
        lyrics.lines.indexOfLast { (it.timeMs ?: Long.MAX_VALUE) <= state.songPositionMs + 300 }
    } else {
        -1
    }
    LaunchedEffect(current) {
        if (current >= 0) listState.animateScrollToItem((current - 2).coerceAtLeast(0))
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(vertical = 24.dp),
    ) {
        itemsIndexed(lyrics.lines) { i, line ->
            val active = i == current
            Text(
                line.text.ifBlank { "♪" },
                style = if (lyrics.synced) MaterialTheme.typography.titleLarge else MaterialTheme.typography.bodyLarge,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                color = when {
                    !lyrics.synced -> Color.White
                    active -> Color.White
                    else -> AppColors.TextSecondary
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = line.timeMs != null) { line.timeMs?.let { main.player.seekTo((it - state.clipStartMs).coerceAtLeast(0)) } }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        item {
            Text(
                "Источник: ${lyrics.source}",
                style = MaterialTheme.typography.labelSmall,
                color = AppColors.TextSecondary,
                modifier = Modifier.padding(8.dp),
            )
        }
    }
}
