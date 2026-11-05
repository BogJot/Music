package dev.bogjot.music.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.data.Track
import dev.bogjot.music.domain.MoodCategory
import dev.bogjot.music.library.MoodTagger

/** Треки выбранного настроения (null — все). */
fun List<Track>.withMood(mood: MoodCategory?): List<Track> =
    if (mood == null) this else filter { mood in it.moods }

/**
 * Строка выбора настроения над списком треков: «Все», «Тренировка · 12», «Концентрация · 5»…
 * Сама запускает определение настроения для новых треков.
 */
@Composable
fun MoodFilterRow(tracks: List<Track>, selected: MoodCategory?, main: MainViewModel, onSelect: (MoodCategory?) -> Unit) {
    val progress by main.moodProgress.collectAsStateWithLifecycle()
    val unknown = tracks.count { !it.moodKnown }
    LaunchedEffect(unknown) { if (unknown > 0) main.ensureMoods() }

    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Pill("Все", selected = selected == null) { onSelect(null) }
            MoodCategory.entries.forEach { mood ->
                val count = tracks.count { mood in it.moods }
                Pill(if (count > 0) "${mood.title} · $count" else mood.title, selected = selected == mood) {
                    onSelect(if (selected == mood) null else mood)
                }
            }
        }
        when (val p = progress) {
            is MoodTagger.Progress.Tagging -> ProgressLine(
                "Определяю настроение по исполнителям (${p.done} из ${p.total})…",
                if (p.total > 0) p.done.toFloat() / p.total else null,
            )
            is MoodTagger.Progress.Failed -> Row(
                Modifier.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Не получилось определить настроения: ${p.message}",
                    color = AppColors.TextSecondary,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = main::ensureMoods) { Text("Повторить") }
            }
            null -> Unit
        }
    }
}

@Composable
private fun ProgressLine(text: String, fraction: Float?) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Text(text, color = AppColors.TextSecondary, style = MaterialTheme.typography.bodySmall)
        if (fraction != null) {
            LinearProgressIndicator(
                progress = { fraction },
                color = Color.White,
                trackColor = AppColors.Divider,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            )
        } else {
            LinearProgressIndicator(
                color = Color.White,
                trackColor = AppColors.Divider,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp),
            )
        }
    }
}

/** Подсказка, когда в выбранном настроении пусто. */
@Composable
fun EmptyMoodHint(mood: MoodCategory) {
    Text(
        "Нет треков с настроением «${mood.title}». Настроение определяется по подборкам YouTube Music, " +
            "где встречается исполнитель, и не всегда угадывается — у любого трека его можно выбрать вручную: «⋮» → «Настроение…».",
        color = AppColors.TextSecondary,
        modifier = Modifier.padding(24.dp),
    )
}

/** Ручной выбор настроения трека. */
@Composable
fun MoodDialog(track: Track, onSave: (Set<MoodCategory>?) -> Unit, onDismiss: () -> Unit) {
    var chosen by remember(track.id) { mutableStateOf(track.moods) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Card,
        title = { Text("Настроение") },
        text = {
            Column {
                Text(
                    "${track.artist} — ${track.title}",
                    color = AppColors.TextSecondary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                MoodCategory.entries.forEach { mood ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { chosen = if (mood in chosen) chosen - mood else chosen + mood },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(
                            checked = mood in chosen,
                            onCheckedChange = { chosen = if (it) chosen + mood else chosen - mood },
                            colors = CheckboxDefaults.colors(checkedColor = Color.White, checkmarkColor = Color.Black),
                        )
                        Text(mood.title)
                    }
                }
                if (track.moodManual) {
                    TextButton(onClick = { onSave(null) }) { Text("Определять автоматически") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { onSave(chosen) }) { Text("Сохранить") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
