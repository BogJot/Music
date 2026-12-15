package dev.bogjot.music.ui.recap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.data.YearRecapData
import dev.bogjot.music.domain.YearRecap
import dev.bogjot.music.ui.LocalNavigator
import java.time.LocalDate

private fun label(size: Int, alpha: Float = 0.7f) = TextStyle(color = Color.White.copy(alpha = alpha), fontSize = size.sp, lineHeight = (size * 1.3f).sp)

/** Вкладка «Итоги»: год в цифрах, песни и исполнители, вход в истории. */
@Composable
fun RecapScreen(main: MainViewModel, onOpenStories: (Int) -> Unit) {
    val nav = LocalNavigator.current
    val years by produceState(listOf(LocalDate.now().year)) { value = runCatching { main.recapYears() }.getOrDefault(value) }
    var year by rememberSaveable { mutableIntStateOf(LocalDate.now().year) }
    val data by produceState<YearRecapData?>(null, year) { value = null; value = runCatching { main.yearRecap(year) }.getOrNull() }
    val photoFor = data?.let { rememberArtistPhotos(it.recap, main::artistPhoto) } ?: { _: String -> null }
    RecapHub(
        years = years,
        year = year,
        data = data,
        photoFor = photoFor,
        onYear = { year = it },
        onOpenStories = { onOpenStories(year) },
        onPlayTop = { start -> data?.let { d -> main.playTracks(d.recap.topTracks.mapNotNull { d.tracks[it.track.id] }, start = start?.let { d.tracks[it] }) } },
        onOpenArtist = { name -> nav.openArtist(null, name) },
    )
}

/** Истории итогов года [year] во весь экран. */
@Composable
fun RecapStoriesScreen(main: MainViewModel, year: Int, onClose: () -> Unit) {
    val data by produceState<YearRecapData?>(null, year) { value = runCatching { main.yearRecap(year) }.getOrNull() }
    val d = data
    if (d == null) {
        Box(Modifier.fillMaxSize().background(RecapStyle.Night), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Color.White)
        }
        return
    }
    val photoFor = rememberArtistPhotos(d.recap, main::artistPhoto)
    RecapStories(d, photoFor, onClose)
}

@Composable
fun RecapHub(
    years: List<Int>,
    year: Int,
    data: YearRecapData?,
    photoFor: (String) -> String?,
    onYear: (Int) -> Unit,
    onOpenStories: () -> Unit,
    onPlayTop: (startTrackId: Long?) -> Unit,
    onOpenArtist: (String) -> Unit,
) {
    LazyColumn(
        Modifier.fillMaxSize().background(RecapStyle.Night),
        contentPadding = PaddingValues(bottom = 28.dp),
    ) {
        item {
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 18.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Итоги года", style = RecapStyle.display(26.sp), modifier = Modifier.weight(1f))
            }
            if (years.size > 1) {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(years) { _, y ->
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(if (y == year) Color.White else Color.White.copy(alpha = 0.1f))
                                .clickable { onYear(y) }
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                        ) {
                            Text("$y", style = RecapStyle.display(14.sp, FontWeight.Bold).copy(color = if (y == year) RecapStyle.Ink else Color.White))
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
        }
        val d = data
        if (d == null) {
            item {
                Box(Modifier.fillMaxWidth().padding(64.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Color.White)
                }
            }
            return@LazyColumn
        }
        val r = d.recap
        item { HeroCard(r, onOpenStories) }
        if (r.isEmpty) {
            item {
                Text(
                    "Здесь появятся ваши итоги: сколько минут звучала музыка, любимые песни и исполнители, " +
                        "самые музыкальные дни. Слушайте музыку в приложении — всё посчитается само.",
                    style = label(15, 0.75f),
                    modifier = Modifier.padding(20.dp),
                )
            }
            return@LazyColumn
        }
        item {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard(groupThousands(r.minutes), "${minutesWord(r.minutes)} с музыкой", RecapStyle.Magenta, Modifier.weight(1f))
                    StatCard(groupThousands(r.listens.toLong()), "прослушиваний", RecapStyle.Gold, Modifier.weight(1f))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatCard("${r.daysWithMusic}", "${daysWord(r.daysWithMusic.toLong())} с музыкой", RecapStyle.Mint, Modifier.weight(1f))
                    StatCard("${r.distinctArtists}", artistsWord(r.distinctArtists.toLong()), RecapStyle.Violet, Modifier.weight(1f))
                }
            }
        }
        if (r.topTracks.isNotEmpty()) {
            item {
                SectionTitle("Песни года", action = "Слушать") { onPlayTop(null) }
            }
            itemsIndexed(r.topTracks) { i, t ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { onPlayTop(t.track.id) }
                        .padding(horizontal = 16.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${i + 1}",
                        style = if (i < 3) {
                            RecapStyle.display(20.sp).copy(brush = RecapStyle.GoldText)
                        } else {
                            RecapStyle.display(16.sp).copy(color = Color.White.copy(alpha = 0.6f))
                        },
                        modifier = Modifier.width(36.dp),
                        textAlign = TextAlign.Center,
                    )
                    CoverImage(t.track.artworkUrl, Modifier.size(50.dp).clip(RoundedCornerShape(8.dp)))
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(t.track.title, style = label(16, 1f).copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.track.artist, style = label(14, 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text("${groupThousands(t.listens.toLong())} ${timesWord(t.listens.toLong())}", style = label(13, 0.55f))
                }
            }
        }
        if (r.topArtists.isNotEmpty()) {
            item { SectionTitle("Исполнители года") }
            item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    itemsIndexed(r.topArtists) { i, a ->
                        Column(
                            Modifier.width(104.dp).clickable { onOpenArtist(a.name) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Box {
                                CoverImage(
                                    photoFor(a.name) ?: a.topTrack.artworkUrl,
                                    Modifier
                                        .size(96.dp)
                                        .border(2.dp, Brush.linearGradient(listOf(RecapStyle.Gold, RecapStyle.Magenta)), CircleShape)
                                        .padding(4.dp)
                                        .clip(CircleShape),
                                )
                                Box(
                                    Modifier
                                        .align(Alignment.BottomStart)
                                        .size(30.dp)
                                        .background(RecapStyle.ChipBrush, CircleShape),
                                    contentAlignment = Alignment.Center,
                                ) { Text("${i + 1}", style = RecapStyle.display(13.sp)) }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(a.name, style = label(14, 1f).copy(fontWeight = FontWeight.SemiBold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${groupThousands(a.minutes)} мин", style = label(12, 0.55f))
                        }
                    }
                }
            }
        }
        item {
            SectionTitle("Год по месяцам")
            MonthsChart(r.minutesByMonth, Modifier.fillMaxWidth().height(150.dp).padding(horizontal = 16.dp))
            val best = r.minutesByMonth.withIndex().maxByOrNull { it.value }
            if (best != null && best.value > 0) {
                Text(
                    "Больше всего музыки — ${monthName(best.index + 1).lowercase()}: ${groupThousands(best.value)} ${minutesWord(best.value)}",
                    style = label(14, 0.7f),
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
            }
        }
        item {
            Text(
                "Считается музыка, которую вы слушали в этом приложении. Пропущенные песни (меньше 30 секунд) не считаются прослушиваниями.",
                style = label(12, 0.4f),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 22.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, style = RecapStyle.display(19.sp), modifier = Modifier.weight(1f))
        if (action != null) {
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(Color.White).clickable(onClick = onAction).padding(horizontal = 14.dp, vertical = 7.dp),
            ) { Text("▶ $action", style = RecapStyle.display(12.sp, FontWeight.Bold).copy(color = RecapStyle.Ink)) }
        }
    }
}

/** Большая карточка: ночное небо с гирляндой, год и кнопка «Смотреть итоги». */
@Composable
private fun HeroCard(r: YearRecap, onOpen: () -> Unit) {
    Box(
        Modifier
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .fillMaxWidth()
            .aspectRatio(0.86f)
            .clip(RoundedCornerShape(30.dp))
            .clickable(enabled = !r.isEmpty, onClick = onOpen),
    ) {
        NightSky(strands = listOf(0.05f, 0.93f))
        Column(
            Modifier.fillMaxSize().padding(22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            RecapChip("Итоги года")
            Spacer(Modifier.height(10.dp))
            FitText("${r.year}", RecapStyle.display(96.sp, glow = RecapStyle.Gold), Modifier.fillMaxWidth(), brush = RecapStyle.GoldText)
            Text("ваш год в музыке", style = RecapStyle.display(22.sp, FontWeight.Bold))
            Spacer(Modifier.height(14.dp))
            if (!r.isEmpty) {
                Text(
                    "${groupThousands(r.minutes)} ${minutesWord(r.minutes)} · ${groupThousands(r.listens.toLong())} ${tracksWord(r.listens.toLong())}",
                    style = label(15, 0.85f),
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(18.dp))
                Box(
                    Modifier.clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 24.dp, vertical = 13.dp),
                ) { Text("▶  Смотреть итоги", style = RecapStyle.display(15.sp, FontWeight.Bold).copy(color = RecapStyle.Ink)) }
            } else {
                Text("Пока пусто — итоги копятся,\nпока вы слушаете музыку", style = label(15, 0.8f), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun StatCard(value: String, caption: String, accent: Color, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(accent.copy(alpha = 0.32f), Color.White.copy(alpha = 0.05f))))
            .padding(16.dp),
    ) {
        FitText(value, RecapStyle.display(30.sp), Modifier.fillMaxWidth(), minSize = 16.sp, textAlign = TextAlign.Start)
        Spacer(Modifier.height(4.dp))
        Text(caption, style = label(13, 0.7f))
    }
}

/** Столбики по месяцам с подписями. */
@Composable
private fun MonthsChart(minutes: List<Long>, modifier: Modifier = Modifier) {
    val grow = rememberProgress(durationMs = 1000)
    val max = (minutes.maxOrNull() ?: 0L).coerceAtLeast(1L)
    val letters = listOf("Я", "Ф", "М", "А", "М", "И", "И", "А", "С", "О", "Н", "Д")
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().weight(1f)) {
            val step = size.width / 12f
            val bw = step * 0.62f
            minutes.forEachIndexed { i, m ->
                val k = m.toFloat() / max * grow
                val h = (size.height * k).coerceAtLeast(3.dp.toPx())
                val x = step * i + (step - bw) / 2
                drawRoundRect(
                    if (m == max) Brush.verticalGradient(listOf(RecapStyle.Gold, RecapStyle.Magenta)) else Brush.verticalGradient(listOf(RecapStyle.Violet, RecapStyle.Violet.copy(alpha = 0.5f))),
                    topLeft = Offset(x, size.height - h),
                    size = Size(bw, h),
                    cornerRadius = CornerRadius(bw / 3, bw / 3),
                )
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
            letters.forEach { Text(it, style = label(11, 0.5f), modifier = Modifier.weight(1f), textAlign = TextAlign.Center) }
        }
    }
}
