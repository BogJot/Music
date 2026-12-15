package dev.bogjot.music.ui.recap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bogjot.music.domain.YearRecap
import kotlin.math.min

/** Размер открытки «как нарисовано»; на экране она масштабируется под место. */
private val POSTER_W = 360.dp
private val POSTER_H = 640.dp

/**
 * Открытка с итогами — чтобы отправить друзьям: песня года, списки песен и исполнителей,
 * минуты, дни и прослушивания. Рисуется в размере 360×640 и масштабируется под место.
 */
@Composable
fun RecapPoster(recap: YearRecap, photoFor: (String) -> String?, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val scale = min(maxWidth / POSTER_W, maxHeight / POSTER_H)
        Box(
            Modifier
                .size(POSTER_W * scale, POSTER_H * scale),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .requiredSize(POSTER_W, POSTER_H)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(RoundedCornerShape(28.dp)),
            ) {
                PosterContent(recap, photoFor)
            }
        }
    }
}

private fun small(size: Int, alpha: Float = 0.75f, color: Color = Color.White) =
    TextStyle(color = color.copy(alpha = alpha), fontSize = size.sp, lineHeight = (size * 1.3f).sp)

@Composable
private fun PosterContent(recap: YearRecap, photoFor: (String) -> String?) {
    Box(Modifier.fillMaxSize()) {
        NightSky(strands = emptyList(), snow = true)
        Column(Modifier.fillMaxSize().padding(start = 20.dp, end = 20.dp, top = 34.dp, bottom = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Мои итоги", style = RecapStyle.display(14.sp, FontWeight.Bold).copy(color = RecapStyle.Pink))
                    Text("${recap.year}", style = RecapStyle.display(52.sp, glow = RecapStyle.Gold).copy(brush = RecapStyle.GoldText, lineHeight = 56.sp))
                }
                Text("♪ Music", style = RecapStyle.display(12.sp, FontWeight.Bold).copy(color = Color.White.copy(alpha = 0.6f)))
            }
            Spacer(Modifier.height(12.dp))
            // Песня года.
            recap.topTracks.firstOrNull()?.let { one ->
                Row(
                    Modifier.fillMaxWidth().glass(RoundedCornerShape(20.dp)).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CoverImage(one.track.artworkUrl, Modifier.size(84.dp).clip(RoundedCornerShape(14.dp)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("ПЕСНЯ ГОДА", style = small(10, 1f, RecapStyle.Gold).copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp))
                        Text(one.track.title, style = RecapStyle.display(17.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(one.track.artist, style = small(13), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("Песни", style = RecapStyle.display(13.sp, FontWeight.Bold).copy(color = RecapStyle.Pink))
                    Spacer(Modifier.height(6.dp))
                    recap.topTracks.take(5).forEachIndexed { i, t -> PosterLine(i + 1, t.track.title) }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Исполнители", style = RecapStyle.display(13.sp, FontWeight.Bold).copy(color = RecapStyle.Pink))
                    Spacer(Modifier.height(6.dp))
                    recap.topArtists.take(5).forEachIndexed { i, a -> PosterLine(i + 1, a.name) }
                }
            }
            Spacer(Modifier.weight(1f))
            recap.topArtists.firstOrNull()?.let { a ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(bottom = 12.dp)) {
                    CoverImage(photoFor(a.name) ?: a.topTrack.artworkUrl, Modifier.size(40.dp).clip(CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Исполнитель года", style = small(11, 0.6f))
                        Text(a.name, style = RecapStyle.display(14.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PosterTile(groupThousands(recap.minutes), minutesWord(recap.minutes), Modifier.weight(1f))
                PosterTile(groupThousands(recap.listens.toLong()), "прослушиваний", Modifier.weight(1f))
                PosterTile("${recap.daysWithMusic}", "${daysWord(recap.daysWithMusic.toLong())} с музыкой", Modifier.weight(1f))
            }
            val extra = listOfNotNull(
                recap.timeOfDay?.let { "Время: ${it.part.title.lowercase()}" },
                recap.topMood?.let { "Настроение: ${it.mood.title.lowercase()}" },
            )
            if (extra.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                Text(extra.joinToString("  ·  "), style = small(11, 0.6f), modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun PosterLine(rank: Int, text: String) {
    Row(Modifier.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("$rank", style = RecapStyle.display(13.sp).copy(brush = RecapStyle.GoldText), modifier = Modifier.width(18.dp))
        Text(text, style = small(13, 0.95f), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PosterTile(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.16f), Color.White.copy(alpha = 0.07f))), RoundedCornerShape(16.dp))
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        FitText(value, RecapStyle.display(20.sp), Modifier.fillMaxWidth(), minSize = 12.sp)
        Text(label, style = small(10, 0.65f), textAlign = TextAlign.Center, maxLines = 2)
    }
}
