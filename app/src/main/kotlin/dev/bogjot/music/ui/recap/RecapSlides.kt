package dev.bogjot.music.ui.recap

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bogjot.music.domain.MoodCategory
import dev.bogjot.music.domain.YearRecap
import java.time.LocalDate
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin

// ---------- Общее ----------

/** Слайд: фон на весь экран, содержимое по центру с отступами под полоски и кнопки. */
@Composable
fun SlideBox(
    background: @Composable BoxScope.() -> Unit,
    verticalArrangement: Arrangement.Vertical = Arrangement.Center,
    content: @Composable ColumnScope.() -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        background()
        Column(
            Modifier
                .fillMaxSize()
                .padding(start = 24.dp, end = 24.dp, top = 72.dp, bottom = 76.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = verticalArrangement,
            content = content,
        )
    }
}

private val body = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 17.sp, lineHeight = 23.sp, textAlign = TextAlign.Center)
private fun bodyStyle(size: Int = 17, alpha: Float = 0.85f) =
    body.copy(fontSize = size.sp, lineHeight = (size * 1.35f).sp, color = Color.White.copy(alpha = alpha))

@Composable
private fun Caption(text: String, size: Int = 17, alpha: Float = 0.85f) =
    Text(text, style = bodyStyle(size, alpha), textAlign = TextAlign.Center)

/** Маленькая «стеклянная» плашка с цифрой. */
@Composable
fun StatPill(text: String, modifier: Modifier = Modifier) {
    Box(modifier.glass(RoundedCornerShape(50)).padding(horizontal = 16.dp, vertical = 9.dp)) {
        Text(text, style = RecapStyle.display(14.sp, FontWeight.Bold))
    }
}

// ---------- 1. Заставка ----------

@Composable
fun IntroSlide(year: Int) {
    SlideBox(background = { NightSky(strands = listOf(0.07f, 0.2f, 0.9f)) }) {
        Reveal(delayMs = 100) { RecapChip("Итоги года") }
        Spacer(Modifier.height(20.dp))
        PopIn(delayMs = 300) {
            FitText("$year", RecapStyle.display(124.sp, glow = RecapStyle.Gold), Modifier.fillMaxWidth(), brush = RecapStyle.GoldText)
        }
        Reveal(delayMs = 800) {
            Text("ваш год\nв музыке", style = RecapStyle.display(36.sp), textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(28.dp))
        Reveal(delayMs = 1300) {
            Caption("Песни, исполнители, минуты —\nвсё, что звучало у вас в $year")
        }
    }
}

// ---------- 2. Вопрос ----------

@Composable
fun QuizSlide(options: List<Long>, correct: Long, answer: Long?, onAnswer: (Long) -> Unit) {
    SlideBox(background = { NightSky(strands = listOf(0.06f), glowA = RecapStyle.Violet, glowB = RecapStyle.Magenta) }) {
        Reveal { Text("Сколько минут\nвы провели\nс музыкой?", style = RecapStyle.display(32.sp), textAlign = TextAlign.Center) }
        Spacer(Modifier.height(36.dp))
        options.forEachIndexed { i, v ->
            Reveal(delayMs = 350 + i * 130) {
                QuizOption(
                    value = v,
                    state = when {
                        answer == null -> 0
                        v == correct -> 1
                        v == answer -> -1
                        else -> 2
                    },
                    onClick = { if (answer == null) onAnswer(v) },
                )
            }
            Spacer(Modifier.height(14.dp))
        }
        Spacer(Modifier.height(10.dp))
        Reveal(delayMs = 900) {
            Caption(
                when {
                    answer == null -> "Выберите ответ"
                    answer == correct -> "Точно! Вы знаете себя"
                    else -> "Почти! Правильный ответ — зелёный"
                },
                size = 15,
                alpha = 0.7f,
            )
        }
    }
}

/** [state]: 0 — ещё не ответили, 1 — правильный, −1 — выбран неправильный, 2 — остальные. */
@Composable
private fun QuizOption(value: Long, state: Int, onClick: () -> Unit) {
    val bg by animateColorAsState(
        when (state) {
            1 -> RecapStyle.Correct
            -1 -> RecapStyle.Wrong
            2 -> Color.White.copy(alpha = 0.06f)
            else -> Color.White.copy(alpha = 0.13f)
        },
        tween(400),
        label = "quiz",
    )
    Box(
        Modifier
            .fillMaxWidth(0.84f)
            .height(66.dp)
            .shadow(if (state == 1) 24.dp else 0.dp, RoundedCornerShape(22.dp), spotColor = RecapStyle.Correct)
            .clip(RoundedCornerShape(22.dp))
            .background(bg)
            .border(1.dp, Color.White.copy(alpha = if (state == 0) 0.18f else 0f), RoundedCornerShape(22.dp))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            groupThousands(value) + if (state == 1) "  ✓" else if (state == -1) "  ✕" else "",
            style = RecapStyle.display(24.sp, FontWeight.Bold).copy(color = Color.White.copy(alpha = if (state == 2) 0.45f else 1f)),
        )
    }
}

// ---------- 3. Минуты ----------

fun minutesCaption(m: Long): String = when {
    m < 60 -> "Хорошее начало! Дальше будет больше музыки"
    m < 600 -> "Музыка была рядом в важные моменты"
    m < 3_000 -> "Отличный саундтрек к году"
    m < 10_000 -> "Музыка звучала почти каждый день"
    m < 30_000 -> "Впечатляет! Вы проводили с музыкой часы"
    else -> "Невероятно! Похоже, музыка у вас не умолкала ни на день"
}

@Composable
fun MinutesSlide(minutes: Long) {
    SlideBox(background = {
        NightSky(strands = listOf(0.06f))
        Confetti(seed = 3)
    }) {
        Reveal { RecapChip("Минуты с музыкой") }
        Spacer(Modifier.height(18.dp))
        val shown = rememberCountUp(minutes, delayMs = 300, durationMs = 2000)
        FitText(groupThousands(shown), RecapStyle.display(112.sp, glow = RecapStyle.Magenta), Modifier.fillMaxWidth(), brush = RecapStyle.PinkText)
        Reveal(delayMs = 500) { Text(minutesWord(minutes), style = RecapStyle.display(40.sp)) }
        Spacer(Modifier.height(22.dp))
        Reveal(delayMs = 1700) { Caption(minutesCaption(minutes), size = 19, alpha = 0.95f) }
        Spacer(Modifier.height(22.dp))
        val hours = minutes / 60
        if (hours >= 2) {
            Reveal(delayMs = 2200) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    StatPill("≈ ${groupThousands(hours)} ${plural(hours, "час", "часа", "часов")}")
                    val days = minutes / 1_440
                    if (days >= 1) StatPill("$days ${plural(days, "сутки", "суток", "суток")} без пауз")
                }
            }
        }
    }
}

// ---------- 4. Дни с музыкой ----------

@Composable
fun DaysSlide(recap: YearRecap) {
    SlideBox(background = { NightSky(strands = listOf(0.05f), glowA = RecapStyle.Gold, glowB = RecapStyle.Magenta) }) {
        Reveal { RecapChip("Дни с музыкой") }
        Spacer(Modifier.height(14.dp))
        val days = recap.daysWithMusic.toLong()
        FitText(groupThousands(rememberCountUp(days)), RecapStyle.display(104.sp, glow = RecapStyle.Gold), Modifier.fillMaxWidth(), brush = RecapStyle.GoldText)
        Reveal(delayMs = 400) {
            Text("${daysWord(days)} в году\nвы слушали музыку", style = RecapStyle.display(22.sp, FontWeight.Bold), textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(26.dp))
        Reveal(delayMs = 700) { YearDots(recap.year, recap.minutesByDay, Modifier.fillMaxWidth()) }
        Spacer(Modifier.height(18.dp))
        if (recap.longestStreak > 1) {
            Reveal(delayMs = 2600) {
                val s = recap.longestStreak.toLong()
                StatPill("Рекорд: $s ${daysWord(s)} подряд")
            }
        }
    }
}

/** Календарь года точками: 12 строк-месяцев по 31 точке; дни с музыкой светятся. */
@Composable
fun YearDots(year: Int, minutesByDay: Map<LocalDate, Long>, modifier: Modifier = Modifier) {
    val sweep = rememberProgress(delayMs = 600, durationMs = 2200)
    val max = max(1L, minutesByDay.values.maxOrNull() ?: 1L)
    val letters = listOf("Я", "Ф", "М", "А", "М", "И", "И", "А", "С", "О", "Н", "Д")
    BoxWithConstraints(modifier) {
        val cell = maxWidth / 33f
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            for (m in 1..12) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.width(cell * 2), contentAlignment = Alignment.CenterStart) {
                        Text(letters[m - 1], style = bodyStyle(10, 0.5f).copy(textAlign = TextAlign.Start))
                    }
                    Canvas(Modifier.width(cell * 31).height(cell)) {
                        val step = size.width / 31f
                        val len = java.time.YearMonth.of(year, m).lengthOfMonth()
                        for (d in 1..31) {
                            val c = Offset(step * (d - 0.5f), size.height / 2)
                            if (d > len) continue
                            val date = LocalDate.of(year, m, d)
                            val shownUpTo = sweep * 366f
                            val lit = (minutesByDay[date] ?: 0L).takeIf { date.dayOfYear <= shownUpTo } ?: 0L
                            if (lit > 0) {
                                val k = (lit.toFloat() / max).coerceIn(0.15f, 1f)
                                val color = lerp(RecapStyle.Magenta, RecapStyle.Gold, k)
                                drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.6f), Color.Transparent), c, step * 0.9f), step * 0.9f, c)
                                drawCircle(color, step * 0.32f, c)
                            } else {
                                drawCircle(Color.White.copy(alpha = 0.13f), step * 0.2f, c)
                            }
                        }
                    }
                }
            }
        }
    }
}

// ---------- 5. Сколько песен ----------

@Composable
fun ListensSlide(recap: YearRecap) {
    SlideBox(
        background = {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(RecapStyle.Ink, RecapStyle.Plum, Color(0xFF3B0D47)))))
            Confetti(seed = 5, count = 50)
            Vinyl(
                recap.topTracks.getOrNull(1)?.track?.artworkUrl ?: recap.topTracks.firstOrNull()?.track?.artworkUrl,
                Modifier
                    .size(340.dp)
                    .align(Alignment.TopEnd)
                    .offset(x = 120.dp, y = 40.dp),
            )
        },
        verticalArrangement = Arrangement.Bottom,
    ) {
        val n = recap.listens.toLong()
        Reveal { RecapChip("Прослушивания") }
        Spacer(Modifier.height(14.dp))
        FitText(groupThousands(rememberCountUp(n)), RecapStyle.display(108.sp, glow = RecapStyle.Gold), Modifier.fillMaxWidth(), brush = RecapStyle.GoldText)
        Reveal(delayMs = 400) {
            Text("${tracksWord(n)} вы послушали\nза год", style = RecapStyle.display(24.sp, FontWeight.Bold), textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(18.dp))
        Reveal(delayMs = 1500) {
            val songs = recap.distinctTracks.toLong()
            val artists = recap.distinctArtists.toLong()
            val fromArtists = if (artists % 10 == 1L && artists % 100 != 11L) "исполнителя" else "исполнителей"
            Caption("Это ${groupThousands(songs)} ${songsWord(songs)} от ${groupThousands(artists)} $fromArtists —\nцелая фонотека за один год")
        }
        Spacer(Modifier.height(12.dp))
    }
}

// ---------- 6. Самый музыкальный день ----------

@Composable
fun BestDaySlide(day: YearRecap.DayStat) {
    SlideBox(background = { NightSky(strands = listOf(0.06f, 0.92f), glowA = RecapStyle.Violet, glowB = RecapStyle.Pink) }) {
        Reveal { RecapChip("Самый музыкальный день") }
        Spacer(Modifier.height(32.dp))
        PopIn(delayMs = 250) { CalendarPage(day.date, Modifier.rotate(-4f)) }
        Spacer(Modifier.height(34.dp))
        Reveal(delayMs = 900) { Caption("В этот день музыка звучала", size = 18) }
        Spacer(Modifier.height(6.dp))
        val m = rememberCountUp(day.minutes, delayMs = 1100, durationMs = 1300)
        Reveal(delayMs = 1000) {
            Text("${groupThousands(m)} ${minutesWord(day.minutes)}", style = RecapStyle.display(34.sp, glow = RecapStyle.Magenta).copy(brush = RecapStyle.PinkText))
        }
        Spacer(Modifier.height(10.dp))
        Reveal(delayMs = 1800) { Caption("Это ваш рекорд года!", size = 16, alpha = 0.7f) }
    }
}

/** Листок отрывного календаря. */
@Composable
fun CalendarPage(date: LocalDate, modifier: Modifier = Modifier) {
    Box(modifier.width(210.dp).height(236.dp)) {
        Column(
            Modifier
                .fillMaxSize()
                .padding(top = 10.dp)
                .shadow(28.dp, RoundedCornerShape(26.dp), spotColor = RecapStyle.Magenta)
                .clip(RoundedCornerShape(26.dp))
                .background(Color(0xFFFFF8F1)),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .background(RecapStyle.ChipBrush),
                contentAlignment = Alignment.Center,
            ) {
                Text(monthName(date.monthValue), style = RecapStyle.display(18.sp, FontWeight.Bold).copy(letterSpacing = 1.sp))
            }
            Spacer(Modifier.height(6.dp))
            Text("${date.dayOfMonth}", style = RecapStyle.display(96.sp).copy(color = RecapStyle.Ink, lineHeight = 100.sp))
            Text(weekdayName(date), style = bodyStyle(16, 1f).copy(color = Color(0xFF6B6580)))
        }
        // Кольца, на которых висит листок.
        Row(Modifier.align(Alignment.TopCenter), horizontalArrangement = Arrangement.spacedBy(86.dp)) {
            repeat(2) {
                Box(
                    Modifier
                        .size(width = 12.dp, height = 28.dp)
                        .background(Brush.verticalGradient(listOf(Color(0xFFE9E4F5), Color(0xFF8F87A8))), RoundedCornerShape(6.dp)),
                )
            }
        }
    }
}

// ---------- 7. Время суток ----------

private fun partTitle(p: YearRecap.DayPart) = when (p) {
    YearRecap.DayPart.NIGHT -> "Ночной\nслушатель"
    YearRecap.DayPart.MORNING -> "Утренний\nслушатель"
    YearRecap.DayPart.DAY -> "Дневной\nслушатель"
    YearRecap.DayPart.EVENING -> "Вечерний\nслушатель"
}

private fun partRange(p: YearRecap.DayPart) = when (p) {
    YearRecap.DayPart.NIGHT -> "с полуночи до 6 утра"
    YearRecap.DayPart.MORNING -> "с 6 утра до полудня"
    YearRecap.DayPart.DAY -> "с полудня до 6 вечера"
    YearRecap.DayPart.EVENING -> "с 6 вечера до полуночи"
}

private fun partEmoji(p: YearRecap.DayPart) = when (p) {
    YearRecap.DayPart.NIGHT -> "🌙"
    YearRecap.DayPart.MORNING -> "🌅"
    YearRecap.DayPart.DAY -> "☀️"
    YearRecap.DayPart.EVENING -> "🌆"
}

@Composable
fun TimeOfDaySlide(recap: YearRecap, stat: YearRecap.TimeOfDayStat) {
    val (glowA, glowB) = when (stat.part) {
        YearRecap.DayPart.NIGHT -> RecapStyle.Violet to RecapStyle.Ice
        YearRecap.DayPart.MORNING -> RecapStyle.Gold to RecapStyle.Pink
        YearRecap.DayPart.DAY -> RecapStyle.Ice to RecapStyle.Gold
        YearRecap.DayPart.EVENING -> RecapStyle.Magenta to RecapStyle.Violet
    }
    SlideBox(background = { NightSky(strands = emptyList(), snow = stat.part == YearRecap.DayPart.NIGHT, glowA = glowA, glowB = glowB) }) {
        Reveal { RecapChip("Ваше время для музыки") }
        Spacer(Modifier.height(22.dp))
        PopIn(delayMs = 200) { HourClock(recap.minutesByHour, stat.part, Modifier.size(260.dp)) }
        Spacer(Modifier.height(26.dp))
        Reveal(delayMs = 900) { Text(partTitle(stat.part), style = RecapStyle.display(32.sp), textAlign = TextAlign.Center) }
        Spacer(Modifier.height(12.dp))
        Reveal(delayMs = 1400) {
            Caption("${(stat.share * 100).roundToInt()}% вашей музыки звучало ${partRange(stat.part)}")
        }
    }
}

/** Часы-диаграмма: 24 луча, длина — сколько музыки в этот час. */
@Composable
fun HourClock(minutesByHour: List<Long>, part: YearRecap.DayPart, modifier: Modifier = Modifier) {
    val grow = rememberProgress(delayMs = 400, durationMs = 1600)
    val max = max(1L, minutesByHour.maxOrNull() ?: 1L)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r0 = size.minDimension * 0.24f
            val r1 = size.minDimension * 0.5f
            drawCircle(Color.White.copy(alpha = 0.08f), r0 * 0.95f)
            drawCircle(Color.White.copy(alpha = 0.12f), r1, style = Stroke(1.dp.toPx()))
            for (h in 0 until 24) {
                val a = (h / 24f * 2 * PI - PI / 2).toFloat()
                val k = (minutesByHour.getOrElse(h) { 0L }.toFloat() / max) * grow
                val inPart = h in part.hours
                val color = if (inPart) lerp(RecapStyle.Magenta, RecapStyle.Gold, k) else Color.White.copy(alpha = 0.35f)
                val start = Offset(center.x + cos(a) * r0, center.y + sin(a) * r0)
                val len = r0 + (r1 - r0) * (0.06f + 0.94f * k)
                val end = Offset(center.x + cos(a) * len, center.y + sin(a) * len)
                drawLine(color, start, end, strokeWidth = size.minDimension * 0.034f, cap = StrokeCap.Round)
            }
        }
        Text(partEmoji(part), fontSize = 52.sp)
        // Подписи 0, 6, 12, 18.
        listOf(0 to Alignment.TopCenter, 6 to Alignment.CenterEnd, 12 to Alignment.BottomCenter, 18 to Alignment.CenterStart).forEach { (h, align) ->
            Text("$h", style = bodyStyle(12, 0.55f), modifier = Modifier.align(align).padding(2.dp))
        }
    }
}

// ---------- 8. Песни года ----------

@Composable
fun TrackRankSlide(rank: Int, stat: YearRecap.TrackStat) {
    SlideBox(background = { CoverBackdrop(stat.track.artworkUrl) }) {
        Reveal { RecapChip("#$rank") }
        Spacer(Modifier.height(28.dp))
        SleeveWithVinyl(stat.track.artworkUrl, Modifier.fillMaxWidth(0.86f))
        Spacer(Modifier.height(30.dp))
        Reveal(delayMs = 600) {
            Text(
                stat.track.title,
                style = RecapStyle.display(30.sp),
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(8.dp))
        Reveal(delayMs = 800) { Caption(stat.track.artist, size = 18) }
        Spacer(Modifier.height(18.dp))
        Reveal(delayMs = 1200) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val n = stat.listens.toLong()
                StatPill("${groupThousands(n)} ${timesWord(n)}")
                StatPill("${groupThousands(stat.minutes)} мин")
            }
        }
    }
}

/** Обложка-конверт, из которого выезжает крутящаяся пластинка. */
@Composable
fun SleeveWithVinyl(url: String?, modifier: Modifier = Modifier) {
    val slide = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(350)
        slide.animateTo(1f, tween(1100, easing = FastOutSlowInEasing))
    }
    BoxWithConstraints(modifier.aspectRatio(1.32f)) {
        val side = maxHeight
        Vinyl(
            url,
            Modifier
                .size(side * 0.94f)
                .align(Alignment.CenterStart)
                .graphicsLayer { translationX = (side * 0.06f + side * 0.32f * slide.value).toPx() },
        )
        PopIn(Modifier.align(Alignment.CenterStart), from = 0.85f) {
            CoverImage(
                url,
                Modifier
                    .size(side)
                    .shadow(30.dp, RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp)),
            )
        }
    }
}

@Composable
fun TrackOneSlide(stat: YearRecap.TrackStat) {
    SlideBox(background = {
        CoverBackdrop(stat.track.artworkUrl)
        Rays(Modifier.fillMaxSize().padding(bottom = 120.dp))
        Confetti(seed = 9, count = 70)
    }) {
        Reveal { RecapChip("Песня года", brush = Brush.horizontalGradient(listOf(RecapStyle.Gold, RecapStyle.Magenta))) }
        Spacer(Modifier.height(26.dp))
        PopIn(delayMs = 200, from = 0.4f) {
            CoverImage(
                stat.track.artworkUrl,
                Modifier
                    .size(248.dp)
                    .shadow(48.dp, RoundedCornerShape(20.dp), spotColor = RecapStyle.Gold, ambientColor = RecapStyle.Gold)
                    .clip(RoundedCornerShape(20.dp)),
            )
        }
        Spacer(Modifier.height(28.dp))
        Reveal(delayMs = 800) {
            Text(stat.track.title, style = RecapStyle.display(32.sp), textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.height(6.dp))
        Reveal(delayMs = 950) { Caption(stat.track.artist, size = 18) }
        Spacer(Modifier.height(18.dp))
        Reveal(delayMs = 1500) {
            Text(
                "играла у вас ${groupThousands(stat.minutes)} ${minutesWord(stat.minutes)}",
                style = RecapStyle.display(18.sp, FontWeight.Bold).copy(brush = RecapStyle.GoldText),
                textAlign = TextAlign.Center,
            )
        }
        Spacer(Modifier.height(6.dp))
        Reveal(delayMs = 1800) {
            val n = stat.listens.toLong()
            Caption("Вы включали её ${groupThousands(n)} ${timesWord(n)}", size = 15, alpha = 0.7f)
        }
    }
}

// ---------- 9. Исполнители ----------

@Composable
fun ArtistsSlide(artists: List<YearRecap.ArtistStat>, photoFor: (String) -> String?) {
    SlideBox(background = { NightSky(strands = listOf(0.05f), glowA = RecapStyle.Violet, glowB = RecapStyle.Magenta) }) {
        Reveal { RecapChip("Исполнители года") }
        Spacer(Modifier.height(26.dp))
        val top = artists.take(5)
        val maxMin = max(1L, top.maxOfOrNull { it.minutes } ?: 1L)
        top.forEachIndexed { i, a ->
            Reveal(delayMs = 250 + i * 160) { ArtistRow(i + 1, a, photoFor(a.name) ?: a.topTrack.artworkUrl, a.minutes.toFloat() / maxMin, 300 + i * 160) }
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun ArtistRow(rank: Int, a: YearRecap.ArtistStat, photo: String?, fraction: Float, delayMs: Int) {
    val grow = rememberProgress(delayMs = delayMs + 300, durationMs = 1100)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "$rank",
            style = RecapStyle.display(if (rank == 1) 30.sp else 24.sp).copy(brush = RecapStyle.GoldText),
            modifier = Modifier.width(40.dp),
            textAlign = TextAlign.Center,
        )
        val s = if (rank == 1) 64.dp else 54.dp
        CoverImage(
            photo,
            Modifier
                .size(s)
                .border(2.dp, Brush.linearGradient(listOf(RecapStyle.Gold, RecapStyle.Magenta)), CircleShape)
                .padding(3.dp)
                .clip(CircleShape),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(a.name, style = RecapStyle.display(if (rank == 1) 19.sp else 16.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f).height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.12f))) {
                    Box(
                        Modifier
                            .fillMaxWidth((fraction * grow).coerceIn(0.02f, 1f))
                            .height(6.dp)
                            .background(Brush.horizontalGradient(listOf(RecapStyle.Magenta, RecapStyle.Gold)), RoundedCornerShape(3.dp)),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text("${groupThousands(a.minutes)} мин", style = bodyStyle(13, 0.75f))
            }
        }
    }
}

@Composable
fun ArtistOneSlide(a: YearRecap.ArtistStat, photo: String?) {
    val image = photo ?: a.topTrack.artworkUrl
    SlideBox(background = {
        CoverBackdrop(image)
        Confetti(seed = 13, count = 50)
    }) {
        Reveal { RecapChip("Исполнитель года") }
        Spacer(Modifier.height(26.dp))
        PopIn(delayMs = 200, from = 0.5f) { HaloAvatar(image, Modifier.size(232.dp)) }
        Spacer(Modifier.height(26.dp))
        Reveal(delayMs = 700) { FitText(a.name, RecapStyle.display(40.sp), Modifier.fillMaxWidth(), minSize = 22.sp) }
        Spacer(Modifier.height(16.dp))
        Reveal(delayMs = 1100) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatTile(groupThousands(a.minutes), "${minutesWord(a.minutes)}\nвместе")
                val n = a.trackCount.toLong()
                StatTile("$n", "${songsWord(n)}\nза год")
            }
        }
        Spacer(Modifier.height(14.dp))
        Reveal(delayMs = 1600) {
            Row(
                Modifier.glass(RoundedCornerShape(18.dp)).padding(10.dp).fillMaxWidth(0.9f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CoverImage(a.topTrack.artworkUrl, Modifier.size(44.dp).clip(RoundedCornerShape(10.dp)))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Любимая песня", style = bodyStyle(12, 0.6f).copy(textAlign = TextAlign.Start))
                    Text(a.topTrack.title, style = RecapStyle.display(14.sp, FontWeight.Bold), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Круглое фото с переливающимся кольцом. */
@Composable
fun HaloAvatar(url: String?, modifier: Modifier = Modifier) {
    val time = rememberSeconds()
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            softGlow(RecapStyle.Magenta, 0.62f)
            rotate(time.value * 50f) {
                drawCircle(
                    Brush.sweepGradient(listOf(RecapStyle.Gold, RecapStyle.Magenta, RecapStyle.Violet, RecapStyle.Mint, RecapStyle.Gold)),
                    size.minDimension / 2 * 0.98f,
                    style = Stroke(size.minDimension * 0.035f),
                )
            }
        }
        CoverImage(url, Modifier.fillMaxSize(0.88f).clip(CircleShape))
    }
}

@Composable
private fun StatTile(value: String, label: String) {
    Column(
        Modifier.glass(RoundedCornerShape(20.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, style = RecapStyle.display(24.sp))
        Text(label, style = bodyStyle(12, 0.7f))
    }
}

// ---------- 10. Сезоны ----------

private fun seasonEmoji(s: YearRecap.Season) = when (s) {
    YearRecap.Season.WINTER -> "❄️"
    YearRecap.Season.SPRING -> "🌸"
    YearRecap.Season.SUMMER -> "☀️"
    YearRecap.Season.AUTUMN -> "🍂"
}

private fun seasonColor(s: YearRecap.Season) = when (s) {
    YearRecap.Season.WINTER -> Color(0xFF7EC8FF)
    YearRecap.Season.SPRING -> Color(0xFFFF8FC8)
    YearRecap.Season.SUMMER -> Color(0xFF7EE07A)
    YearRecap.Season.AUTUMN -> Color(0xFFFFA24D)
}

@Composable
fun SeasonsSlide(seasons: List<YearRecap.SeasonStat>) {
    SlideBox(background = {
        NightSky(strands = emptyList(), top = Color(0xFF1B1446), bottom = Color(0xFF5B3BB5), glowA = RecapStyle.Pink, glowB = RecapStyle.Ice)
    }) {
        Reveal { RecapChip("Песни сезонов") }
        Spacer(Modifier.height(14.dp))
        Reveal(delayMs = 200) { Text("Что звучало\nв разное время года", style = RecapStyle.display(24.sp), textAlign = TextAlign.Center) }
        Spacer(Modifier.height(26.dp))
        val tilts = listOf(-6f, 5f, 4f, -5f)
        seasons.chunked(2).forEachIndexed { row, pair ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                pair.forEachIndexed { col, s ->
                    val i = row * 2 + col
                    PopIn(delayMs = 400 + i * 200, from = 0.7f) {
                        Polaroid(s, Modifier.width(148.dp).rotate(tilts[i % tilts.size]))
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun Polaroid(s: YearRecap.SeasonStat, modifier: Modifier = Modifier) {
    Column(
        modifier
            .shadow(20.dp, RoundedCornerShape(6.dp))
            .background(seasonColor(s.season), RoundedCornerShape(6.dp))
            .padding(start = 8.dp, end = 8.dp, top = 8.dp, bottom = 10.dp),
    ) {
        CoverImage(s.track.artworkUrl, Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(3.dp)))
        Spacer(Modifier.height(8.dp))
        Text("${seasonEmoji(s.season)} ${s.season.title}", style = RecapStyle.display(12.sp, FontWeight.Bold).copy(color = RecapStyle.Ink))
        Text(s.track.title, style = bodyStyle(12, 1f).copy(color = RecapStyle.Ink, textAlign = TextAlign.Start), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(s.track.artist, style = bodyStyle(11, 1f).copy(color = RecapStyle.Ink.copy(alpha = 0.65f), textAlign = TextAlign.Start), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------- 11. Настроение ----------

private fun moodEmoji(m: MoodCategory) = when (m) {
    MoodCategory.WORKOUT -> "🔥"
    MoodCategory.FOCUS -> "🎧"
    MoodCategory.CHILL -> "🌙"
    MoodCategory.PARTY -> "🎉"
    MoodCategory.SAD -> "🌧️"
}

@Composable
fun MoodSlide(mood: YearRecap.MoodStat) {
    SlideBox(background = { NightSky(strands = listOf(0.06f), glowA = RecapStyle.Mint, glowB = RecapStyle.Violet) }) {
        Reveal { RecapChip("Настроение года") }
        Spacer(Modifier.height(24.dp))
        PopIn(delayMs = 200) { PercentRing(mood.share, moodEmoji(mood.mood), Modifier.size(220.dp)) }
        Spacer(Modifier.height(26.dp))
        Reveal(delayMs = 800) { FitText(mood.mood.title, RecapStyle.display(44.sp), Modifier.fillMaxWidth()) }
        Spacer(Modifier.height(12.dp))
        Reveal(delayMs = 1200) {
            Caption("${(mood.share * 100).roundToInt()}% вашей музыки — с этим настроением")
        }
    }
}

@Composable
private fun PercentRing(share: Float, emoji: String, modifier: Modifier = Modifier) {
    val p = rememberProgress(delayMs = 400, durationMs = 1500)
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.minDimension * 0.07f
            drawCircle(Color.White.copy(alpha = 0.12f), size.minDimension / 2 - w, style = Stroke(w))
            drawArc(
                Brush.sweepGradient(listOf(RecapStyle.Mint, RecapStyle.Ice, RecapStyle.Violet, RecapStyle.Magenta, RecapStyle.Mint)),
                -90f, 360f * share * p, false,
                topLeft = Offset(w, w), size = androidx.compose.ui.geometry.Size(size.width - 2 * w, size.height - 2 * w),
                style = Stroke(w, cap = StrokeCap.Round),
            )
        }
        Text(emoji, fontSize = 72.sp)
    }
}

// ---------- 12. На повторе ----------

@Composable
fun RepeatSlide(r: YearRecap.RepeatStat) {
    SlideBox(background = { CoverBackdrop(r.track.artworkUrl, tint = Color(0xFF12082E)) }) {
        Reveal { RecapChip("На повторе") }
        Spacer(Modifier.height(26.dp))
        PopIn(delayMs = 200) { RepeatRing(r.track.artworkUrl, Modifier.size(230.dp)) }
        Spacer(Modifier.height(24.dp))
        val n = r.times.toLong()
        Reveal(delayMs = 700) { Text("${groupThousands(n)} ${timesWord(n)}", style = RecapStyle.display(56.sp, glow = RecapStyle.Magenta).copy(brush = RecapStyle.PinkText)) }
        Spacer(Modifier.height(10.dp))
        Reveal(delayMs = 1100) {
            Caption("за один день — ${r.date.dayOfMonth} ${monthGenitive(r.date.monthValue)} —\nвы включали «${r.track.title}»")
        }
    }
}

/** Обложка, вокруг которой бегут стрелки «повтора». */
@Composable
private fun RepeatRing(url: String?, modifier: Modifier = Modifier) {
    val time = rememberSeconds()
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.minDimension * 0.03f
            val r = size.minDimension / 2 - w * 2
            rotate(time.value * 90f) {
                for (k in 0 until 3) {
                    val start = k * 120f
                    drawArc(
                        RecapStyle.Pink, start, 90f, false,
                        topLeft = Offset(center.x - r, center.y - r), size = androidx.compose.ui.geometry.Size(2 * r, 2 * r),
                        style = Stroke(w, cap = StrokeCap.Round),
                    )
                    val a = Math.toRadians((start + 90f).toDouble())
                    val tip = Offset(center.x + (r * cos(a)).toFloat(), center.y + (r * sin(a)).toFloat())
                    drawCircle(RecapStyle.Pink, w * 1.6f, tip)
                }
            }
        }
        CoverImage(url, Modifier.fillMaxSize(0.66f).clip(CircleShape))
    }
}

// ---------- 13. С чего всё началось ----------

@Composable
fun FirstSlide(first: YearRecap.FirstListen?, added: YearRecap.FirstListen?, addedCount: Int) {
    SlideBox(background = { NightSky(strands = listOf(0.05f, 0.93f), glowA = RecapStyle.Pink, glowB = RecapStyle.Violet) }) {
        Reveal { RecapChip("С чего всё началось") }
        Spacer(Modifier.height(24.dp))
        if (first != null) {
            PopIn(delayMs = 200, from = 0.8f) { Ticket("Первая песня года", first, Modifier.rotate(-3f)) }
            Spacer(Modifier.height(18.dp))
        }
        if (added != null) {
            PopIn(delayMs = 600, from = 0.8f) { Ticket("Первая в коллекции", added, Modifier.rotate(2.5f)) }
            Spacer(Modifier.height(22.dp))
            Reveal(delayMs = 1200) {
                val n = addedCount.toLong()
                Caption("За год вы добавили в коллекцию ${groupThousands(n)} ${songsWord(n)}")
            }
        }
    }
}

/** Билетик: дата слева, песня справа. */
@Composable
private fun Ticket(label: String, item: YearRecap.FirstListen, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .shadow(22.dp, RoundedCornerShape(22.dp), spotColor = RecapStyle.Magenta)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFFFFF7F0)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier
                .background(RecapStyle.ChipBrush)
                .padding(horizontal = 16.dp, vertical = 18.dp)
                .width(70.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("${item.date.dayOfMonth}", style = RecapStyle.display(34.sp))
            Text(monthGenitive(item.date.monthValue), style = bodyStyle(12, 0.9f))
        }
        CoverImage(item.track.artworkUrl, Modifier.padding(start = 14.dp).size(54.dp).clip(RoundedCornerShape(10.dp)))
        Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
            Text(label.uppercase(), style = bodyStyle(10, 1f).copy(color = RecapStyle.Magenta, textAlign = TextAlign.Start, letterSpacing = 1.sp, fontWeight = FontWeight.Bold))
            Text(item.track.title, style = RecapStyle.display(15.sp, FontWeight.Bold).copy(color = RecapStyle.Ink), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.track.artist, style = bodyStyle(13, 1f).copy(color = Color(0xFF6B6580), textAlign = TextAlign.Start), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
