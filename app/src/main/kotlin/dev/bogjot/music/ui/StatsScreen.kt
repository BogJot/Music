package dev.bogjot.music.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.data.Stats
import dev.bogjot.music.data.StatsPeriod

/** Что слушал больше всего: за неделю, месяц, год или всё время. */
@Composable
fun StatsScreen(main: MainViewModel, onBack: () -> Unit) {
    var period by rememberSaveable { mutableStateOf(StatsPeriod.MONTH) }
    val stats by produceState<Stats?>(null, period) { value = runCatching { main.stats(period) }.getOrNull() }
    val nav = LocalNavigator.current

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
        item { ScreenHeader("Статистика", onBack = onBack) }
        item {
            Row(
                Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatsPeriod.entries.forEach { p -> Pill(p.title, selected = p == period) { period = p } }
            }
        }
        val s = stats
        if (s == null) {
            item {
                Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
            }
            return@LazyColumn
        }
        item {
            Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                BigNumber(s.plays.toString(), "прослушиваний")
                BigNumber(formatMinutes(s.minutes), "музыки")
            }
        }
        if (s.plays == 0) {
            item {
                Text(
                    "За этот период пока пусто. Статистика копится с того момента, как вы начали слушать в этой версии.",
                    color = AppColors.TextSecondary,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        if (s.topArtists.isNotEmpty()) {
            item { SectionHeader("Исполнители") }
            itemsIndexed(s.topArtists) { i, (artist, plays) ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("${i + 1}", color = AppColors.TextSecondary, modifier = Modifier.width(32.dp))
                    Text(
                        artist,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Text(playsText(plays), color = AppColors.TextSecondary)
                }
            }
        }
        if (s.topTracks.isNotEmpty()) {
            item { SectionHeader("Песни") }
            itemsIndexed(s.topTracks) { _, (track, plays) ->
                TrackRow(
                    title = track.title,
                    subtitle = "${track.artist} • ${playsText(plays)}",
                    artworkUrl = track.artworkUrl,
                    durationMs = null,
                    enabled = track.isPlayable,
                    onClick = { main.playTracks(s.topTracks.map { it.first }, start = track) },
                    menu = { close ->
                        MenuItem("Играть следующим") { close(); main.playNext(track) }
                        MenuItem("К исполнителю") { close(); nav.openArtist(null, track.artist) }
                    },
                )
            }
        }
    }
}

@Composable
private fun BigNumber(value: String, label: String) {
    Column {
        Text(value, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(label, color = AppColors.TextSecondary)
    }
}

private fun formatMinutes(minutes: Long): String =
    if (minutes < 60) "$minutes мин" else "${minutes / 60} ч ${minutes % 60} мин"

/** «1 раз», «3 раза», «5 раз». */
private fun playsText(n: Int): String {
    val mod10 = n % 10
    val mod100 = n % 100
    val word = when {
        mod10 == 1 && mod100 != 11 -> "раз"
        mod10 in 2..4 && mod100 !in 12..14 -> "раза"
        else -> "раз"
    }
    return "$n $word"
}
