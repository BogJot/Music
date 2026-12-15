package dev.bogjot.music.ui.recap

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Секунды с появления на экране (для анимаций, которые рисуются без перекомпоновки). */
@Composable
fun rememberSeconds(): State<Float> {
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var start = -1L
        while (true) {
            androidx.compose.runtime.withFrameNanos { now ->
                if (start < 0) start = now
                time.floatValue = (now - start) / 1_000_000_000f
            }
        }
    }
    return time
}

/** Псевдослучайное 0..1 — одно и то же для одних и тех же чисел (картинка не «прыгает»). */
internal fun rnd(i: Int, salt: Int): Float {
    var x = i * 374761393 + salt * 668265263
    x = (x xor (x ushr 13)) * 1274126177
    x = x xor (x ushr 16)
    return (x and 0xFFFFFF) / 16777215f
}

/**
 * Ночное небо с гирляндой: глубокий фиолетовый, мягкие цветные пятна, нити с мерцающими
 * огоньками и падающий снег.
 */
@Composable
fun NightSky(
    modifier: Modifier = Modifier,
    /** Высоты нитей гирлянды (доли экрана); пусто — без гирлянды. */
    strands: List<Float> = listOf(0.1f, 0.24f),
    snow: Boolean = true,
    top: Color = RecapStyle.Night,
    bottom: Color = RecapStyle.Plum,
    glowA: Color = RecapStyle.Magenta,
    glowB: Color = RecapStyle.Violet,
) {
    val time = rememberSeconds()
    Canvas(modifier.fillMaxSize()) {
        val t = time.value
        drawRect(Brush.verticalGradient(listOf(top, RecapStyle.Ink, bottom)))
        // Медленно плывущие цветные пятна.
        val w = size.width
        val h = size.height
        val a = Offset(w * (0.15f + 0.08f * sin(t * 0.21f)), h * (0.32f + 0.05f * cos(t * 0.17f)))
        val b = Offset(w * (0.9f + 0.06f * cos(t * 0.19f)), h * (0.78f + 0.05f * sin(t * 0.23f)))
        drawCircle(Brush.radialGradient(listOf(glowA.copy(alpha = 0.38f), Color.Transparent), a, w * 0.75f), w * 0.75f, a)
        drawCircle(Brush.radialGradient(listOf(glowB.copy(alpha = 0.42f), Color.Transparent), b, w * 0.85f), w * 0.85f, b)
        strands.forEachIndexed { k, y -> garland(t, y, k) }
        if (snow) snow(t)
    }
}

/** Нить гирлянды поперёк экрана на высоте [yFrac] с провисанием и огоньками. */
private fun DrawScope.garland(t: Float, yFrac: Float, strand: Int) {
    val w = size.width
    val h = size.height
    val y0 = h * yFrac
    val sag = h * 0.06f
    fun pointAt(u: Float): Offset {
        // Две «волны» провисания между креплениями.
        val sagShape = abs(sin(u * PI.toFloat() * 2f + strand)) * sag
        return Offset(-w * 0.05f + u * w * 1.1f, y0 + sagShape - sag * 0.3f + (strand % 2) * h * 0.01f)
    }
    val path = Path()
    val steps = 60
    for (i in 0..steps) {
        val p = pointAt(i / steps.toFloat())
        if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
    }
    drawPath(path, Color(0x55E8D7B0), style = Stroke(width = 1.4.dp.toPx()))
    val count = 16
    for (i in 0 until count) {
        val u = (i + 0.5f) / count
        val p = pointAt(u)
        val color = RecapStyle.Lights[(i + strand * 3) % RecapStyle.Lights.size]
        // Мерцание: у каждого огонька свой ритм.
        val tw = 0.55f + 0.45f * sin(t * (1.2f + rnd(i, strand) * 1.6f) + rnd(i, strand + 7) * 6.28f)
        val r = (3.2f + rnd(i, strand + 3) * 1.4f).dp.toPx()
        val glow = r * (4.2f + tw * 2.2f)
        val c = Offset(p.x, p.y + r * 1.1f)
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.55f * tw), Color.Transparent), c, glow), glow, c)
        drawCircle(color.copy(alpha = 0.75f + 0.25f * tw), r, c)
        drawCircle(Color.White.copy(alpha = 0.55f * tw), r * 0.45f, c - Offset(r * 0.25f, r * 0.25f))
    }
}

private fun DrawScope.snow(t: Float) {
    val w = size.width
    val h = size.height
    for (i in 0 until 70) {
        val speed = (18f + rnd(i, 11) * 34f).dp.toPx()
        val x = w * rnd(i, 12) + sin(t * (0.4f + rnd(i, 13)) + i) * 14.dp.toPx()
        val y = ((rnd(i, 14) * h + t * speed) % (h + 20f)) - 10f
        val r = (0.9f + rnd(i, 15) * 1.8f).dp.toPx()
        drawCircle(Color.White.copy(alpha = 0.25f + rnd(i, 16) * 0.5f), r, Offset(x, y))
    }
}

/** Конфетти: высыпается сверху и медленно падает, кружась (на 4–5 секунд). */
@Composable
fun Confetti(modifier: Modifier = Modifier, seed: Int = 1, count: Int = 90, colors: List<Color> = RecapStyle.Lights + RecapStyle.Violet) {
    val time = rememberSeconds()
    Canvas(modifier.fillMaxSize()) {
        val t = time.value
        if (t > 6f) return@Canvas
        val w = size.width
        val h = size.height
        val fade = ((5.5f - t) / 1.2f).coerceIn(0f, 1f)
        for (i in 0 until count) {
            val delay = rnd(i, seed) * 0.6f
            val tt = (t - delay).coerceAtLeast(0f)
            if (tt <= 0f) continue
            val startX = w * rnd(i, seed + 1)
            val startY = -h * 0.08f - rnd(i, seed + 2) * h * 0.2f
            val vy = h * (0.18f + rnd(i, seed + 3) * 0.22f)
            val drift = sin(tt * (1.5f + rnd(i, seed + 4) * 2f) + i) * w * 0.04f
            val x = startX + drift
            val y = startY + vy * tt + 0.5f * h * 0.05f * tt * tt
            if (y > h + 40f) continue
            val pw = (5f + rnd(i, seed + 5) * 5f).dp.toPx()
            val ph = pw * (1.6f + rnd(i, seed + 6))
            val angle = tt * (120f + rnd(i, seed + 7) * 240f) + rnd(i, seed + 8) * 360f
            val flip = cos(tt * (5f + rnd(i, seed + 9) * 6f))
            val color = colors[i % colors.size]
            withTransform({
                translate(x, y)
                rotate(angle, Offset.Zero)
                scale(flip, 1f, Offset.Zero)
            }) {
                if (i % 3 == 0) {
                    drawCircle(color.copy(alpha = fade), pw * 0.55f, Offset.Zero)
                } else {
                    drawRect(color.copy(alpha = fade), Offset(-pw / 2, -ph / 2), Size(pw, ph))
                }
            }
        }
    }
}

/** Вращающиеся лучи — за обложкой «песни года». */
@Composable
fun Rays(modifier: Modifier = Modifier, color: Color = RecapStyle.Gold, count: Int = 18) {
    val time = rememberSeconds()
    Canvas(modifier) {
        val c = center
        val r = size.minDimension * 0.75f
        rotate(time.value * 8f, c) {
            for (i in 0 until count) {
                val a0 = (i * 2 * PI / count).toFloat()
                val a1 = a0 + (PI / count).toFloat() * 0.6f
                val p = Path().apply {
                    moveTo(c.x, c.y)
                    lineTo(c.x + r * cos(a0), c.y + r * sin(a0))
                    lineTo(c.x + r * cos(a1), c.y + r * sin(a1))
                    close()
                }
                drawPath(p, Brush.radialGradient(listOf(color.copy(alpha = 0.35f), Color.Transparent), c, r))
            }
        }
    }
}

/** Фон из обложки: она же, сильно размытая и затемнённая (как в плеерах). */
@Composable
fun CoverBackdrop(url: String?, modifier: Modifier = Modifier, tint: Color = RecapStyle.Night) {
    Box(modifier.fillMaxSize().background(tint)) {
        if (url != null) {
            AsyncImage(
                model = remember(url) { dev.bogjot.music.sources.api.ArtworkUrl.sized(url, 226) },
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer { scaleX = 1.4f; scaleY = 1.4f; alpha = 0.85f }
                    .blur(48.dp),
            )
        }
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.55f), tint.copy(alpha = 0.25f), tint.copy(alpha = 0.85f)))),
        )
    }
}

/**
 * Пластинка: чёрный диск с дорожками, по центру — обложка; крутится. Блик неподвижен,
 * как свет лампы.
 */
@Composable
fun Vinyl(url: String?, modifier: Modifier = Modifier, spinning: Boolean = true) {
    val time = rememberSeconds()
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer { rotationZ = if (spinning) time.value * 40f else 0f },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val r = size.minDimension / 2
                drawCircle(Brush.radialGradient(listOf(Color(0xFF2A2A30), Color(0xFF0B0B0E)), center, r), r)
                for (k in 0 until 16) {
                    val rr = r * (0.42f + k * 0.035f)
                    drawCircle(Color.White.copy(alpha = if (k % 3 == 0) 0.07f else 0.035f), rr, style = Stroke(1.dp.toPx()))
                }
                drawCircle(Color.Black, r, style = Stroke(2.dp.toPx()))
            }
            CoverImage(
                url,
                Modifier
                    .fillMaxSize(0.38f)
                    .clip(CircleShape),
            )
            Box(Modifier.fillMaxSize(0.04f).background(RecapStyle.Night, CircleShape))
        }
        // Неподвижный блик.
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            rotate(-35f) {
                drawCircle(
                    Brush.sweepGradient(
                        0f to Color.Transparent, 0.08f to Color.White.copy(alpha = 0.16f), 0.16f to Color.Transparent,
                        0.5f to Color.Transparent, 0.58f to Color.White.copy(alpha = 0.12f), 0.66f to Color.Transparent,
                        center = center,
                    ),
                    r,
                )
            }
        }
    }
}

/** Обложка (или цветная заглушка с нотой); у сервиса просим картинку под размер на экране. */
@Composable
fun CoverImage(url: String?, modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.BoxWithConstraints(
        modifier.background(Brush.linearGradient(listOf(RecapStyle.Violet, RecapStyle.Magenta))),
        contentAlignment = Alignment.Center,
    ) {
        if (url != null) {
            val px = if (constraints.hasBoundedWidth) constraints.maxWidth else 544
            val sized = remember(url, px) {
                dev.bogjot.music.sources.api.ArtworkUrl.sized(url, if (px <= 226) 226 else if (px <= 544) 544 else dev.bogjot.music.sources.api.ArtworkUrl.LARGE)
            }
            AsyncImage(model = sized, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.matchParentSize())
        } else {
            androidx.compose.material3.Text("♪", style = RecapStyle.display(androidx.compose.ui.unit.TextUnit(28f, androidx.compose.ui.unit.TextUnitType.Sp)))
        }
    }
}

/** Мягкое свечение-подложка под карточкой. */
fun DrawScope.softGlow(color: Color, radiusFrac: Float = 0.6f) {
    val r = size.minDimension * radiusFrac
    drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.55f), Color.Transparent), center, r), r)
}
