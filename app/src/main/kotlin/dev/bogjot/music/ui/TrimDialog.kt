package dev.bogjot.music.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.data.Track

/** Отрывок не короче этого. */
private const val MIN_TRIM_MS = 5_000L

/** «▶ Конец» играет столько последних миллисекунд отрывка. */
const val END_PREVIEW_MS = 4_000L

/**
 * «Обрезать песню»: откуда песня начинается и где заканчивается при прослушивании.
 * Отрывок можно сразу послушать; основной плеер на это время встаёт на паузу.
 */
@Composable
fun TrimDialog(track: Track, main: MainViewModel, onDismiss: () -> Unit) {
    val songMs = track.durationMs ?: 0L
    val url = track.playbackUrl
    if (songMs < MIN_TRIM_MS * 2 || url == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = AppColors.Card,
            title = { Text("Обрезать песню") },
            text = { Text("Длина этой песни неизвестна или она слишком короткая — обрезать нельзя.", color = AppColors.TextSecondary) },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Понятно") } },
        )
        return
    }
    var from by remember(track.id) { mutableLongStateOf(track.trimStartMs?.coerceIn(0, songMs) ?: 0L) }
    var to by remember(track.id) { mutableLongStateOf(track.trimEndMs?.coerceIn(0, songMs) ?: songMs) }
    val preview = rememberSegmentPreview()

    fun listen(fromEnd: Boolean) {
        preview.play(url, from, to, if (fromEnd) (to - from - END_PREVIEW_MS) else 0L)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Card,
        title = {
            Column {
                Text("Обрезать песню")
                Text(
                    "${track.artist} — ${track.title}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = AppColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        },
        text = {
            Column {
                Text(
                    "Песня будет играть только от левого кружка до правого. Так можно убрать долгое вступление или тишину в конце.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
                RangeSlider(
                    value = from.toFloat()..to.toFloat(),
                    onValueChange = { r ->
                        val start = r.start.toLong()
                        val end = r.endInclusive.toLong()
                        if (end - start >= MIN_TRIM_MS) {
                            from = start
                            to = end
                        }
                    },
                    onValueChangeFinished = { if (preview.playing) listen(fromEnd = false) },
                    valueRange = 0f..songMs.toFloat(),
                    colors = SliderDefaults.colors(
                        thumbColor = Color.White,
                        activeTrackColor = Color.White,
                        inactiveTrackColor = AppColors.Chip,
                    ),
                    modifier = Modifier.padding(top = 8.dp),
                )
                TimeAdjustRow("Начало", from) { delta ->
                    from = (from + delta).coerceIn(0, to - MIN_TRIM_MS)
                    if (preview.playing) listen(fromEnd = false)
                }
                TimeAdjustRow("Конец", to) { delta ->
                    to = (to + delta).coerceIn(from + MIN_TRIM_MS, songMs)
                    if (preview.playing) listen(fromEnd = true)
                }
                Text(
                    "Останется ${formatTime(to - from)} из ${formatTime(songMs)}",
                    color = AppColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 4.dp),
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (preview.playing) {
                        Pill("⏸ Пауза", selected = true) { preview.pause() }
                    } else {
                        Pill("▶ С начала") { listen(fromEnd = false) }
                    }
                    Pill("▶ Конец") { listen(fromEnd = true) }
                    if (preview.loading) CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                }
                preview.error?.let { Text(it, color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val start = from.takeIf { it > 0 }
                val end = to.takeIf { it < songMs }
                main.setTrim(track, start, end)
                onDismiss()
            }) { Text("Сохранить") }
        },
        dismissButton = {
            Row {
                if (track.isTrimmed) {
                    TextButton(onClick = { main.setTrim(track, null, null); onDismiss() }) { Text("Убрать обрезку") }
                }
                TextButton(onClick = onDismiss) { Text("Отмена") }
            }
        },
    )
}

/** «Начало 0:12  −1 с  +1 с» — точная подстройка, если кружок трудно поставить пальцем. */
@Composable
fun TimeAdjustRow(label: String, ms: Long, onShift: (Long) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("$label ${formatPrecise(ms)}", color = Color.White, modifier = Modifier.weight(1f))
        Pill("−1 с") { onShift(-1000) }
        Pill("+1 с") { onShift(1000) }
    }
}

/** «1:05.3» — с десятыми долями секунды. */
fun formatPrecise(ms: Long): String {
    val safe = ms.coerceAtLeast(0)
    val minutes = safe / 60_000
    val seconds = (safe % 60_000) / 1000
    val tenths = (safe % 1000) / 100
    return "%d:%02d.%d".format(minutes, seconds, tenths)
}
