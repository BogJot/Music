package dev.bogjot.music.ui.recap

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bogjot.music.R

/** Оформление «Итогов года»: свой шрифт, ночная палитра с гирляндой, крупные цифры. */
object RecapStyle {
    /** Unbounded — широкий жирный шрифт с кириллицей (OFL), для заголовков и больших цифр. */
    val Display = FontFamily(
        Font(R.font.unbounded_black, FontWeight.Black),
        Font(R.font.unbounded_bold, FontWeight.Bold),
    )

    val Night = Color(0xFF07051A)
    val Ink = Color(0xFF140C33)
    val Plum = Color(0xFF2B0F55)
    val Violet = Color(0xFF7C4DFF)
    val Magenta = Color(0xFFFF3D9A)
    val Pink = Color(0xFFFF8AD0)
    val Gold = Color(0xFFFFC960)
    val Mint = Color(0xFF55F0C8)
    val Ice = Color(0xFF8FD3FF)
    val Correct = Color(0xFF2BD47D)
    val Wrong = Color(0xFFFF4D6D)

    /** Огоньки гирлянды. */
    val Lights = listOf(Gold, Pink, Mint, Ice, Magenta, Color(0xFFFFE6A8))

    val ChipBrush = Brush.horizontalGradient(listOf(Magenta, Violet))
    val GoldText = Brush.verticalGradient(listOf(Color(0xFFFFF1C9), Gold, Color(0xFFFF9F5A)))
    val PinkText = Brush.verticalGradient(listOf(Color.White, Pink, Magenta))

    fun display(size: TextUnit, weight: FontWeight = FontWeight.Black, glow: Color? = null) = TextStyle(
        fontFamily = Display,
        fontWeight = weight,
        fontSize = size,
        lineHeight = size * 1.08f,
        letterSpacing = (-0.02).sp * size.value / 10,
        color = Color.White,
        shadow = glow?.let { Shadow(it, blurRadius = size.value * 0.6f) },
    )
}

/** Подпись-«таблетка» над слайдом. */
@Composable
fun RecapChip(text: String, modifier: Modifier = Modifier, brush: Brush = RecapStyle.ChipBrush) {
    Box(
        modifier
            .shadow(16.dp, RoundedCornerShape(50), ambientColor = RecapStyle.Magenta, spotColor = RecapStyle.Magenta)
            .background(brush, RoundedCornerShape(50))
            .padding(horizontal = 18.dp, vertical = 8.dp),
    ) {
        Text(text, style = RecapStyle.display(15.sp, FontWeight.Bold), textAlign = TextAlign.Center)
    }
}

/**
 * Текст, который сам уменьшается, чтобы влезть в ширину (большие числа вроде «51 749»).
 * [maxSize] — желаемый размер, меньше [minSize] не делает.
 */
@Composable
fun FitText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxSize: TextUnit = style.fontSize,
    minSize: TextUnit = 20.sp,
    brush: Brush? = null,
    textAlign: TextAlign = TextAlign.Center,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val measurer = rememberTextMeasurer()
        val widthPx = constraints.maxWidth
        val size = remember(text, widthPx, maxSize) {
            var s = maxSize.value
            while (s > minSize.value) {
                val w = measurer.measure(text, style.copy(fontSize = s.sp), softWrap = false).size.width
                if (w <= widthPx) break
                s -= 2f
            }
            s.sp
        }
        val st = style.copy(fontSize = size, lineHeight = size * 1.05f).let { if (brush != null) it.copy(brush = brush) else it }
        Text(text, style = st, maxLines = 1, softWrap = false, textAlign = textAlign)
    }
}

/** «51 749» — тысячи через неразрывный пробел. */
fun groupThousands(n: Long): String {
    val s = n.toString()
    val sb = StringBuilder()
    for ((i, c) in s.withIndex()) {
        if (i > 0 && (s.length - i) % 3 == 0) sb.append(' ')
        sb.append(c)
    }
    return sb.toString()
}

/** Русские окончания: 1 минута, 2 минуты, 5 минут. */
fun plural(n: Long, one: String, few: String, many: String): String {
    val m10 = n % 10
    val m100 = n % 100
    return when {
        m10 == 1L && m100 != 11L -> one
        m10 in 2..4 && m100 !in 12..14 -> few
        else -> many
    }
}

fun minutesWord(n: Long) = plural(n, "минута", "минуты", "минут")
fun timesWord(n: Long) = plural(n, "раз", "раза", "раз")
fun daysWord(n: Long) = plural(n, "день", "дня", "дней")
fun tracksWord(n: Long) = plural(n, "трек", "трека", "треков")
fun songsWord(n: Long) = plural(n, "песня", "песни", "песен")
fun artistsWord(n: Long) = plural(n, "исполнитель", "исполнителя", "исполнителей")

private val monthsGenitive = listOf(
    "января", "февраля", "марта", "апреля", "мая", "июня",
    "июля", "августа", "сентября", "октября", "ноября", "декабря",
)
private val monthsNominative = listOf(
    "Январь", "Февраль", "Март", "Апрель", "Май", "Июнь",
    "Июль", "Август", "Сентябрь", "Октябрь", "Ноябрь", "Декабрь",
)
private val weekdays = listOf("понедельник", "вторник", "среда", "четверг", "пятница", "суббота", "воскресенье")

fun monthGenitive(month: Int) = monthsGenitive[month - 1]
fun monthName(month: Int) = monthsNominative[month - 1]
fun weekdayName(date: java.time.LocalDate) = weekdays[date.dayOfWeek.value - 1]

/** Полупрозрачная «стеклянная» подложка. */
fun Modifier.glass(shape: Shape = RoundedCornerShape(20.dp), alpha: Float = 0.12f) =
    this.background(Color.White.copy(alpha = alpha), shape)
