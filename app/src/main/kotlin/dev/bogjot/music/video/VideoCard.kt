package dev.bogjot.music.video

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Как выглядит кадр видео (всё по центру, сверху вниз):
 *
 *     обложка песни
 *     название
 *     исполнитель
 *     ▂▅▇▃▆▂▅  ← полоса длительности, которая прыгает в такт музыке;
 *     1:23 3:45   сыгранная часть — яркая, остальное — полупрозрачное
 *
 * Внешний вид задаёт [VideoStyle]. Кадр собирается из слоёв (снизу вверх):
 * [drawBackground] — фон, [stars] — звёзды, [drawCard] — виньетка, свечение, обложка и подписи,
 * [vinyl] — крутящаяся пластинка, [strip] — полоса длительности, [grain] — зерно плёнки.
 * Неподвижные слои рисуются один раз, остальные — для каждого кадра.
 *
 * Движется всё плавно: фон может медленно наезжать или «дышать» на басах, но карточка с
 * обложкой и полосками стоит на месте — без тряски и вспышек.
 */
class VideoCard(
    private val title: String,
    private val artist: String,
    private val artwork: Bitmap?,
    private val customBackground: Bitmap?,
    private val style: VideoStyle,
    private val durationMs: Long,
    private val frames: List<FloatArray>,
    bass: FloatArray,
    private val fps: Int,
) {
    val width = style.format.width
    val height = style.format.height
    private val vertical = height > width

    /** Главный цвет обложки и второй цвет для градиентов. */
    private val accent = accentColor(artwork)
    private val secondary = shiftHue(accent, 48f)

    // ---------- Раскладка ----------

    private val contentWidth = min(width - 2 * SIDE, MAX_CONTENT)
    private val contentLeft = (width - contentWidth) / 2

    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 64f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB3FFFFFF.toInt()
        textSize = 44f
    }
    private val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB3FFFFFF.toInt()
        textSize = 34f
    }
    private val titleLayout = text(title.ifBlank { "—" }, titlePaint, maxLines = if (vertical) 2 else 1)
    private val artistLayout = text(artist.ifBlank { " " }, artistPaint, maxLines = 1)

    private val barsHeight = when {
        style.bars == BarsStyle.LINE -> 40
        vertical -> 220
        else -> 150
    }
    private val stripHeight = barsHeight + if (style.showTime) TIME_GAP + 48 else 0
    private val textHeight = if (style.showText) titleLayout.height + GAP_TITLE + artistLayout.height else 0
    private val hasCover = style.cover != CoverShape.NONE

    /** Размер обложки: сколько влезает, но не больше [MAX_COVER]. */
    private val coverSize: Int = if (!hasCover) {
        0
    } else {
        val margin = if (vertical) 160 else 70
        var other = stripHeight + GAP_COVER
        if (style.showText) other += textHeight + GAP_TEXT
        (height - 2 * margin - other).coerceIn(MIN_COVER, min(MAX_COVER, contentWidth))
    }

    private val coverTop: Int
    private val titleTop: Int
    private val artistTop: Int

    /** Верх полосы длительности (в пикселях кадра). */
    val stripTop: Int

    init {
        var total = stripHeight
        if (hasCover) total += coverSize + GAP_COVER
        if (style.showText) total += textHeight + GAP_TEXT
        var y = (height - total) / 2
        coverTop = y
        if (hasCover) y += coverSize + GAP_COVER
        titleTop = y
        artistTop = y + titleLayout.height + GAP_TITLE
        if (style.showText) y += textHeight + GAP_TEXT
        stripTop = y
    }

    private val coverRect = RectF(
        (width - coverSize) / 2f, coverTop.toFloat(),
        (width + coverSize) / 2f, (coverTop + coverSize).toFloat(),
    )

    /** Середина обложки по вертикали (для слоя с пластинкой). */
    val coverCenterY: Float get() = coverRect.centerY()

    // ---------- Движение фона ----------

    /** Сила баса, ещё сильнее сглаженная: фон «дышит», а не дёргается. */
    private val breath: FloatArray = if (style.has(VideoEffect.BREATH)) slow(bass) else FloatArray(0)

    /** Двигается ли фон вообще (если нет — эффект масштаба не нужен). */
    val backgroundMoves: Boolean = style.has(VideoEffect.DRIFT) || style.has(VideoEffect.BREATH)

    /** Во сколько раз увеличить фон в момент [timeUs] (не меньше 1 — без чёрных краёв). */
    fun backgroundScale(timeUs: Long): Float {
        var scale = 1f
        if (style.has(VideoEffect.DRIFT) && durationMs > 0) {
            val progress = (timeUs / 1000f / durationMs).coerceIn(0f, 1f)
            scale += DRIFT_ZOOM * progress
        }
        if (breath.isNotEmpty()) scale += BREATH_ZOOM * valueAt(breath, timeUs)
        return scale
    }

    // ---------- Фон ----------

    fun drawBackground(): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val full = Rect(0, 0, width, height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (style.has(VideoEffect.BLACK_WHITE)) {
            paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        when (style.background) {
            BackgroundKind.BLURRED -> if (artwork != null) {
                canvas.drawBitmap(blurred(artwork), null, full, paint)
                canvas.drawColor(0x99000000.toInt())
            } else {
                drawGradient(canvas, paint)
            }
            BackgroundKind.COVER -> if (artwork != null) {
                canvas.drawBitmap(artwork, cropToFrame(artwork), full, paint)
                canvas.drawColor(0x8C000000.toInt())
            } else {
                drawGradient(canvas, paint)
            }
            BackgroundKind.GRADIENT -> drawGradient(canvas, paint)
            BackgroundKind.BLACK -> canvas.drawColor(BLACK)
            BackgroundKind.CUSTOM -> {
                val image = customBackground ?: artwork
                if (image != null) {
                    canvas.drawBitmap(image, cropToFrame(image), full, paint)
                    canvas.drawColor(0x66000000)
                } else {
                    drawGradient(canvas, paint)
                }
            }
        }
        return bitmap
    }

    /** Тёмный фон с мягкими пятнами цветов обложки. */
    private fun drawGradient(canvas: Canvas, paint: Paint) {
        canvas.drawColor(BLACK)
        val big = max(width, height).toFloat()
        paint.shader = RadialGradient(
            width * 0.25f, height * 0.2f, big * 0.85f,
            darken(accent, 0.6f), Color.TRANSPARENT, Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = RadialGradient(
            width * 0.85f, height * 0.85f, big * 0.75f,
            darken(secondary, 0.5f), Color.TRANSPARENT, Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
        paint.shader = null
    }

    // ---------- Карточка: виньетка, свечение, обложка, подписи ----------

    fun drawCard(): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        if (style.has(VideoEffect.VIGNETTE)) {
            val radius = hypot(width / 2f, height / 2f)
            val vignette = Paint().apply {
                shader = RadialGradient(
                    width / 2f, height / 2f, radius,
                    intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, 0xC0000000.toInt()),
                    floatArrayOf(0f, 0.5f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), vignette)
        }

        if (hasCover) {
            val round = style.cover == CoverShape.CIRCLE || style.cover == CoverShape.VINYL
            val corner = when (style.cover) {
                CoverShape.ROUNDED -> coverSize * 0.05f
                else -> 0f
            }
            if (style.has(VideoEffect.GLOW)) {
                val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = accent
                    alpha = 170
                    maskFilter = BlurMaskFilter(coverSize * 0.16f, BlurMaskFilter.Blur.NORMAL)
                }
                val r = RectF(coverRect).apply { inset(-coverSize * 0.03f, -coverSize * 0.03f) }
                if (round) canvas.drawOval(r, glow) else canvas.drawRoundRect(r, corner, corner, glow)
            } else {
                val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.BLACK
                    setShadowLayer(48f, 0f, 16f, 0x99000000.toInt())
                }
                if (round) canvas.drawOval(coverRect, shadow) else canvas.drawRoundRect(coverRect, corner, corner, shadow)
            }
            if (style.cover != CoverShape.VINYL) {
                canvas.save()
                canvas.clipPath(
                    Path().apply {
                        if (round) addOval(coverRect, Path.Direction.CW) else addRoundRect(coverRect, corner, corner, Path.Direction.CW)
                    },
                )
                drawArtwork(canvas, coverRect)
                canvas.restore()
            }
        }

        if (style.showText) {
            canvas.save()
            canvas.translate(contentLeft.toFloat(), titleTop.toFloat())
            titleLayout.draw(canvas)
            canvas.restore()
            canvas.save()
            canvas.translate(contentLeft.toFloat(), artistTop.toFloat())
            artistLayout.draw(canvas)
            canvas.restore()
        }
        return bitmap
    }

    private fun drawArtwork(canvas: Canvas, rect: RectF) {
        if (artwork != null) {
            canvas.drawBitmap(artwork, centerCrop(artwork), rect, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        } else {
            canvas.drawRect(rect, Paint().apply { color = 0xFF2A2A30.toInt() })
            val note = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x66FFFFFF
                textSize = rect.height() * 0.45f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("♪", rect.centerX(), rect.centerY() + rect.height() * 0.15f, note)
        }
    }

    // ---------- Пластинка ----------

    /** Пластинка с обложкой в середине (только для [CoverShape.VINYL]); крутится целиком. */
    val vinyl: Bitmap? = if (style.cover == CoverShape.VINYL && coverSize > 0) drawVinyl() else null

    /** Угол поворота пластинки по часовой стрелке в момент [timeUs]. */
    fun vinylAngle(timeUs: Long): Float = (timeUs / 1_000_000f * 360f / VINYL_TURN_SECONDS) % 360f

    private fun drawVinyl(): Bitmap {
        val size = coverSize
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val c = size / 2f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xFF111114.toInt()
        canvas.drawCircle(c, c, c, paint)
        // Дорожки.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 1.5f
        var r = c * 0.38f
        var i = 0
        while (r < c * 0.97f) {
            paint.color = if (i % 3 == 0) 0x30FFFFFF else 0x14FFFFFF
            canvas.drawCircle(c, c, r, paint)
            r += 5f
            i++
        }
        paint.style = Paint.Style.FILL
        // Обложка — «яблоко» в середине.
        val label = RectF(c - c * 0.36f, c - c * 0.36f, c + c * 0.36f, c + c * 0.36f)
        canvas.save()
        canvas.clipPath(Path().apply { addOval(label, Path.Direction.CW) })
        drawArtwork(canvas, label)
        canvas.restore()
        paint.color = BLACK
        canvas.drawCircle(c, c, c * 0.035f, paint)
        return bitmap
    }

    // ---------- Полоса длительности ----------

    /** Полоса с полосками и временем; перерисовывается каждый кадр. */
    val strip: Bitmap = Bitmap.createBitmap(contentWidth + 2 * STRIP_PAD, stripHeight, Bitmap.Config.ARGB_8888)
    private val stripCanvas = Canvas(strip)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barRect = RectF()
    private val wavePath = Path()
    private var drawnStripFrame = -1

    /** Середина полосы по вертикали (в пикселях кадра). */
    val stripCenterY: Float get() = stripTop + stripHeight / 2f

    private val gradientShader: Shader? = if (style.barsColor == BarsColor.GRADIENT) {
        LinearGradient(
            STRIP_PAD.toFloat(), 0f, (STRIP_PAD + contentWidth).toFloat(), 0f,
            intArrayOf(accent, secondary, accent), null, Shader.TileMode.CLAMP,
        )
    } else {
        null
    }

    private fun setBarPaint(played: Boolean) {
        val alpha = if (played) 255 else 89
        when (style.barsColor) {
            BarsColor.WHITE -> {
                barPaint.shader = null
                barPaint.color = Color.WHITE
            }
            BarsColor.COVER -> {
                barPaint.shader = null
                barPaint.color = accent
            }
            BarsColor.GRADIENT -> {
                barPaint.color = Color.WHITE
                barPaint.shader = gradientShader
            }
        }
        barPaint.alpha = alpha
    }

    fun drawStrip(timeUs: Long) {
        val frame = frameAt(timeUs)
        if (frame == drawnStripFrame) return
        drawnStripFrame = frame
        val levels = frames.getOrNull(frame.coerceIn(0, max(0, frames.size - 1)))
        val canvas = stripCanvas
        strip.eraseColor(Color.TRANSPARENT)

        val progress = if (durationMs > 0) (timeUs / 1000f / durationMs).coerceIn(0f, 1f) else 0f
        val left = STRIP_PAD.toFloat()
        val right = left + contentWidth
        val playedX = left + contentWidth * progress
        val phase = (timeUs / 1_000_000f * 2f * PI.toFloat() * WAVE_SPEED)

        if (style.bars == BarsStyle.LINE) {
            drawLine(canvas, left, right, playedX)
        } else {
            // Ещё не сыгранное — полупрозрачное, сыгранное — яркое (граница идёт плавно).
            canvas.save()
            canvas.clipRect(playedX, 0f, strip.width.toFloat(), barsHeight.toFloat())
            setBarPaint(played = false)
            drawLevels(canvas, levels, phase)
            canvas.restore()
            canvas.save()
            canvas.clipRect(0f, 0f, playedX, barsHeight.toFloat())
            setBarPaint(played = true)
            drawLevels(canvas, levels, phase)
            canvas.restore()
        }

        if (style.showTime) {
            val baseline = barsHeight + TIME_GAP + timePaint.textSize
            timePaint.textAlign = Paint.Align.LEFT
            canvas.drawText(formatTime(timeUs / 1000), left, baseline, timePaint)
            timePaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(formatTime(durationMs), right, baseline, timePaint)
        }
    }

    private fun drawLevels(canvas: Canvas, levels: FloatArray?, phase: Float) {
        val count = levels?.size ?: 48
        val step = contentWidth.toFloat() / count
        val center = barsHeight / 2f
        fun level(i: Int) = levels?.getOrNull(i) ?: 0f
        fun x(i: Int) = STRIP_PAD + i * step

        barPaint.style = Paint.Style.FILL
        when (style.bars) {
            BarsStyle.COLUMNS, BarsStyle.THIN -> {
                val w = if (style.bars == BarsStyle.THIN) max(3f, step * 0.26f) else step * 0.62f
                for (i in 0 until count) {
                    val h = MIN_BAR + level(i) * (barsHeight - MIN_BAR)
                    val left = x(i) + (step - w) / 2
                    barRect.set(left, center - h / 2, left + w, center + h / 2)
                    canvas.drawRoundRect(barRect, w / 2, w / 2, barPaint)
                }
            }
            BarsStyle.EQUALIZER -> {
                val w = step * 0.62f
                for (i in 0 until count) {
                    val h = MIN_BAR + level(i) * (barsHeight - MIN_BAR)
                    val left = x(i) + (step - w) / 2
                    barRect.set(left, barsHeight - h, left + w, barsHeight.toFloat())
                    canvas.drawRoundRect(barRect, w / 2, w / 2, barPaint)
                }
            }
            BarsStyle.DOTS -> {
                val r = min(step * 0.32f, 7f)
                val gap = r * 2.7f
                val maxDots = max(1, floor((barsHeight - 2 * r) / gap).toInt() + 1)
                for (i in 0 until count) {
                    val n = max(1, (level(i) * maxDots).roundToInt())
                    val cx = x(i) + step / 2
                    for (k in 0 until n) {
                        canvas.drawCircle(cx, center + (k - (n - 1) / 2f) * gap, r, barPaint)
                    }
                }
            }
            BarsStyle.WAVE -> {
                // Волна, размах которой в каждом месте — высота полосок в этом месте.
                barPaint.style = Paint.Style.STROKE
                barPaint.strokeWidth = 4.5f
                barPaint.strokeCap = Paint.Cap.ROUND
                barPaint.strokeJoin = Paint.Join.ROUND
                wavePath.reset()
                val amplitude = barsHeight / 2f - 6f
                var px = 0f
                while (px <= contentWidth) {
                    val pos = (px / step - 0.5f).coerceIn(0f, count - 1f)
                    val i = pos.toInt()
                    val a = level(i) + (level(min(i + 1, count - 1)) - level(i)) * (pos - i)
                    val y = center + max(a, 0.04f) * amplitude * sin(2f * PI.toFloat() * px / WAVELENGTH + phase)
                    if (px == 0f) wavePath.moveTo(STRIP_PAD + px, y) else wavePath.lineTo(STRIP_PAD + px, y)
                    px += 3f
                }
                canvas.drawPath(wavePath, barPaint)
                barPaint.style = Paint.Style.FILL
            }
            BarsStyle.LINE -> Unit
        }
    }

    /** Простая линия прогресса с кружком. */
    private fun drawLine(canvas: Canvas, left: Float, right: Float, playedX: Float) {
        val center = barsHeight / 2f
        val thickness = 8f
        setBarPaint(played = false)
        barRect.set(left, center - thickness / 2, right, center + thickness / 2)
        canvas.drawRoundRect(barRect, thickness / 2, thickness / 2, barPaint)
        setBarPaint(played = true)
        barRect.set(left, center - thickness / 2, max(playedX, left + thickness), center + thickness / 2)
        canvas.drawRoundRect(barRect, thickness / 2, thickness / 2, barPaint)
        canvas.drawCircle(playedX, center, 14f, barPaint)
    }

    // ---------- Звёзды и плёнка (слои в половину размера, растягиваются на кадр) ----------

    private val fxWidth = width / 2
    private val fxHeight = height / 2

    /** Звёзды, которые медленно плывут вверх и мерцают. */
    val stars: Bitmap? = if (style.has(VideoEffect.STARS)) Bitmap.createBitmap(fxWidth, fxHeight, Bitmap.Config.ARGB_8888) else null
    private val starData = Random(7).let { rnd ->
        FloatArray(STAR_COUNT * 6) { k ->
            when (k % 6) {
                0 -> rnd.nextFloat() * fxWidth // x
                1 -> rnd.nextFloat() * fxHeight // y
                2 -> 3f + rnd.nextFloat() * 10f // скорость, точек/с
                3 -> 0.6f + rnd.nextFloat() * rnd.nextFloat() * 1.8f // размер
                4 -> rnd.nextFloat() * 2f * PI.toFloat() // фаза
                else -> 0.4f + rnd.nextFloat() * 1.2f // скорость мерцания
            }
        }
    }
    private val starPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private var drawnStarsFrame = -1

    fun drawStars(timeUs: Long) {
        val bitmap = stars ?: return
        val frame = frameAt(timeUs)
        if (frame == drawnStarsFrame) return
        drawnStarsFrame = frame
        bitmap.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(bitmap)
        val t = timeUs / 1_000_000f
        for (s in 0 until STAR_COUNT) {
            val o = s * 6
            val y = ((starData[o + 1] - t * starData[o + 2]) % fxHeight + fxHeight) % fxHeight
            val x = starData[o] + sin(t * 0.25f + starData[o + 4]) * 6f
            val twinkle = 0.5f + 0.5f * sin(t * starData[o + 5] + starData[o + 4])
            starPaint.alpha = ((0.2f + 0.55f * twinkle) * 255).toInt()
            canvas.drawCircle(x, y, starData[o + 3], starPaint)
        }
    }

    /** Зерно старой плёнки (меняется 30 раз в секунду). */
    val grain: Bitmap? = if (style.has(VideoEffect.GRAIN)) Bitmap.createBitmap(fxWidth, fxHeight, Bitmap.Config.ARGB_8888) else null
    private val grainPoints = FloatArray(GRAIN_POINTS * 2)
    private val grainPaint = Paint().apply { strokeWidth = 1f }
    private var drawnGrainStep = -1

    fun drawGrain(timeUs: Long) {
        val bitmap = grain ?: return
        val step = (timeUs * GRAIN_FPS / 1_000_000).toInt()
        if (step == drawnGrainStep) return
        drawnGrainStep = step
        bitmap.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(bitmap)
        val rnd = Random(step * 31 + 7)
        for (pass in 0 until 2) {
            for (k in 0 until GRAIN_POINTS) {
                grainPoints[2 * k] = rnd.nextFloat() * fxWidth
                grainPoints[2 * k + 1] = rnd.nextFloat() * fxHeight
            }
            grainPaint.color = if (pass == 0) 0x26FFFFFF else 0x30000000
            canvas.drawPoints(grainPoints, grainPaint)
        }
    }

    // ---------- Превью ----------

    /** Один кадр целиком (для превью в настройках). */
    fun drawPreview(timeUs: Long): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val filter = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
        val full = Rect(0, 0, width, height)

        val scale = backgroundScale(timeUs)
        canvas.save()
        canvas.scale(scale, scale, width / 2f, height / 2f)
        canvas.drawBitmap(drawBackground(), 0f, 0f, filter)
        canvas.restore()
        stars?.let {
            drawStars(timeUs)
            canvas.drawBitmap(it, null, full, filter)
        }
        canvas.drawBitmap(drawCard(), 0f, 0f, null)
        vinyl?.let {
            canvas.save()
            canvas.rotate(vinylAngle(timeUs), width / 2f, coverCenterY)
            canvas.drawBitmap(it, (width - it.width) / 2f, coverCenterY - it.height / 2f, filter)
            canvas.restore()
        }
        drawStrip(timeUs)
        canvas.drawBitmap(strip, (width - strip.width) / 2f, stripTop.toFloat(), null)
        grain?.let {
            drawGrain(timeUs)
            canvas.drawBitmap(it, null, full, filter)
        }
        return out
    }

    // ---------- Вспомогательное ----------

    private fun frameAt(timeUs: Long): Int = (timeUs * fps / 1_000_000).toInt().coerceAtLeast(0)

    /** Значение массива по кадрам в момент [timeUs] (между кадрами — плавно, со сглаженными краями). */
    private fun valueAt(values: FloatArray, timeUs: Long): Float {
        if (values.isEmpty()) return 0f
        val position = (timeUs * fps / 1_000_000f).coerceIn(0f, values.size - 1f)
        val i = position.toInt()
        val next = min(i + 1, values.size - 1)
        val value = (values[i] + (values[next] - values[i]) * (position - i)).coerceIn(0f, 1f)
        return value * value * (3f - 2f * value)
    }

    /** Ещё более плавная огибающая баса: нарастает за ~0,15 с, спадает за ~0,6 с. */
    private fun slow(values: FloatArray): FloatArray {
        val up = 1f - exp(-1000f / fps / 150f)
        val down = 1f - exp(-1000f / fps / 600f)
        var v = 0f
        return FloatArray(values.size) { i ->
            val target = values[i]
            v += (target - v) * if (target > v) up else down
            v
        }
    }

    private fun text(value: String, paint: TextPaint, maxLines: Int): StaticLayout =
        StaticLayout.Builder.obtain(value, 0, value.length, paint, contentWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setMaxLines(maxLines)
            .setEllipsize(TextUtils.TruncateAt.END)
            .setIncludePad(false)
            .build()

    /** Квадратная середина картинки (обложки YouTube бывают 16:9 с полосами). */
    private fun centerCrop(bitmap: Bitmap): Rect {
        val side = min(bitmap.width, bitmap.height)
        val x = (bitmap.width - side) / 2
        val y = (bitmap.height - side) / 2
        return Rect(x, y, x + side, y + side)
    }

    /** Середина картинки с пропорциями кадра. */
    private fun cropToFrame(bitmap: Bitmap): Rect {
        val frameRatio = width.toFloat() / height
        val ratio = bitmap.width.toFloat() / bitmap.height
        return if (ratio > frameRatio) {
            val w = (bitmap.height * frameRatio).toInt()
            val x = (bitmap.width - w) / 2
            Rect(x, 0, x + w, bitmap.height)
        } else {
            val h = (bitmap.width / frameRatio).toInt()
            val y = (bitmap.height - h) / 2
            Rect(0, y, bitmap.width, y + h)
        }
    }

    /** Размытая картинка на весь кадр: уменьшаем до крошечной и в несколько шагов растягиваем обратно. */
    private fun blurred(bitmap: Bitmap): Bitmap {
        val source = cropToFrame(centerCropped(bitmap))
        val big = max(width, height).toFloat()
        val tinyW = max(4, (TINY * width / big).roundToInt())
        val tinyH = max(4, (TINY * height / big).roundToInt())
        var current = Bitmap.createBitmap(tinyW, tinyH, Bitmap.Config.ARGB_8888)
        Canvas(current).drawBitmap(centerCropped(bitmap), source, Rect(0, 0, tinyW, tinyH), Paint(Paint.FILTER_BITMAP_FLAG))
        for (factor in intArrayOf(2, 5, 15)) {
            current = Bitmap.createScaledBitmap(current, tinyW * factor, tinyH * factor, true)
        }
        return current
    }

    private var squareArtwork: Bitmap? = null

    private fun centerCropped(bitmap: Bitmap): Bitmap = squareArtwork ?: run {
        val r = centerCrop(bitmap)
        Bitmap.createBitmap(bitmap, r.left, r.top, r.width(), r.height()).also { squareArtwork = it }
    }

    companion object {
        private const val BLACK = 0xFF0B0B0F.toInt()
        private const val DEFAULT_ACCENT = 0xFFB388FF.toInt()

        private const val SIDE = 80
        private const val MAX_CONTENT = 1000
        private const val MAX_COVER = 720
        private const val MIN_COVER = 240
        private const val GAP_COVER = 64
        private const val GAP_TITLE = 16
        private const val GAP_TEXT = 72

        private const val STRIP_PAD = 20
        private const val MIN_BAR = 10f
        private const val TIME_GAP = 26

        private const val WAVELENGTH = 26f
        private const val WAVE_SPEED = 0.8f

        /** Медленный наезд: за всю песню фон увеличивается на 12 %. */
        private const val DRIFT_ZOOM = 0.12f
        /** «Дыхание»: удар баса увеличивает фон не больше чем на 3 %. */
        private const val BREATH_ZOOM = 0.03f
        private const val VINYL_TURN_SECONDS = 8f

        private const val STAR_COUNT = 90
        private const val GRAIN_POINTS = 2200
        private const val GRAIN_FPS = 30
        private const val TINY = 48f

        fun formatTime(ms: Long): String {
            val total = (ms / 1000).coerceAtLeast(0)
            return "%d:%02d".format(total / 60, total % 60)
        }

        /** Самый заметный цвет обложки, достаточно яркий для полосок и свечения. */
        fun accentColor(bitmap: Bitmap?): Int {
            if (bitmap == null) return DEFAULT_ACCENT
            val small = Bitmap.createScaledBitmap(bitmap, 24, 24, true)
            val hsv = FloatArray(3)
            var bestScore = -1f
            var best = DEFAULT_ACCENT
            for (y in 0 until small.height) {
                for (x in 0 until small.width) {
                    val color = small.getPixel(x, y)
                    Color.colorToHSV(color, hsv)
                    val score = hsv[1] * (0.3f + hsv[2])
                    if (score > bestScore) {
                        bestScore = score
                        best = color
                    }
                }
            }
            Color.colorToHSV(best, hsv)
            if (hsv[1] < 0.15f) return Color.WHITE // ч/б обложка — белые полоски
            hsv[1] = hsv[1].coerceIn(0.35f, 0.8f)
            hsv[2] = max(hsv[2], 0.9f)
            return Color.HSVToColor(hsv)
        }

        private fun shiftHue(color: Int, degrees: Float): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            if (hsv[1] < 0.1f) return color
            hsv[0] = (hsv[0] + degrees + 360f) % 360f
            return Color.HSVToColor(hsv)
        }

        private fun darken(color: Int, factor: Float): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            hsv[2] *= factor
            return Color.HSVToColor(hsv)
        }
    }
}
