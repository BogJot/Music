package dev.bogjot.music.video

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import kotlin.math.min

/**
 * Как выглядит кадр видео (вертикальное 1080×1920, всё по центру):
 *
 *     обложка песни
 *     название
 *     исполнитель
 *     ▂▅▇▃▆▂▅  ← полоса длительности из полосок, которые прыгают в такт громкости;
 *     1:23 3:45   сыгранная часть — белая, остальное — полупрозрачное
 *
 * [drawBackground] рисует неподвижную часть один раз, [drawStrip] — полосу для каждого кадра.
 */
class VideoCard(
    private val title: String,
    private val artist: String,
    private val artwork: Bitmap?,
    private val durationMs: Long,
    private val frames: List<FloatArray>,
    private val fps: Int,
) {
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

    private val titleLayout = text(title.ifBlank { "—" }, titlePaint, maxLines = 2)
    private val artistLayout = text(artist.ifBlank { " " }, artistPaint, maxLines = 1)

    // Вертикальная раскладка: весь блок по центру кадра.
    private val blockHeight = COVER + GAP_COVER + titleLayout.height + GAP_TITLE + artistLayout.height + GAP_ARTIST + STRIP_HEIGHT
    private val coverTop = (HEIGHT - blockHeight) / 2
    private val titleTop = coverTop + COVER + GAP_COVER
    private val artistTop = titleTop + titleLayout.height + GAP_TITLE

    /** Верх полосы с полосками (в пикселях кадра). */
    val stripTop = artistTop + artistLayout.height + GAP_ARTIST

    /** Полоса с полосками и временем; перерисовывается каждый кадр. */
    val strip: Bitmap = Bitmap.createBitmap(WIDTH, STRIP_HEIGHT, Bitmap.Config.ARGB_8888)
    private val stripCanvas = Canvas(strip)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barRect = RectF()
    private var drawnFrame = -1

    /** Неподвижная часть кадра: размытый фон, обложка, название, исполнитель. */
    fun drawBackground(): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        if (artwork != null) {
            canvas.drawBitmap(blurred(artwork), null, Rect(0, 0, WIDTH, HEIGHT), paint)
            canvas.drawColor(0x8C000000.toInt())
        } else {
            paint.shader = LinearGradient(
                0f, 0f, 0f, HEIGHT.toFloat(),
                0xFF2E2440.toInt(), 0xFF0B0B0F.toInt(), Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), paint)
            paint.shader = null
        }

        // Обложка с закруглёнными углами и мягкой тенью.
        val left = (WIDTH - COVER) / 2f
        val cover = RectF(left, coverTop.toFloat(), left + COVER, coverTop + COVER.toFloat())
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.BLACK
            setShadowLayer(48f, 0f, 16f, 0x99000000.toInt())
        }
        canvas.drawRoundRect(cover, CORNER, CORNER, shadow)
        canvas.save()
        canvas.clipPath(Path().apply { addRoundRect(cover, CORNER, CORNER, Path.Direction.CW) })
        if (artwork != null) {
            canvas.drawBitmap(artwork, centerCrop(artwork), cover, paint)
        } else {
            canvas.drawColor(0xFF2A2A30.toInt())
            val note = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = 0x66FFFFFF
                textSize = 320f
                textAlign = Paint.Align.CENTER
            }
            canvas.drawText("♪", cover.centerX(), cover.centerY() + 110f, note)
        }
        canvas.restore()

        canvas.save()
        canvas.translate(SIDE.toFloat(), titleTop.toFloat())
        titleLayout.draw(canvas)
        canvas.restore()
        canvas.save()
        canvas.translate(SIDE.toFloat(), artistTop.toFloat())
        artistLayout.draw(canvas)
        canvas.restore()
        return bitmap
    }

    /** Перерисовать полосу для момента [timeUs]. */
    fun drawStrip(timeUs: Long) {
        val frame = if (frames.isEmpty()) 0 else (timeUs * fps / 1_000_000).toInt().coerceIn(0, frames.size - 1)
        if (frame == drawnFrame) return
        drawnFrame = frame
        val levels = frames.getOrNull(frame)
        val canvas = stripCanvas
        strip.eraseColor(Color.TRANSPARENT)

        val width = (WIDTH - 2 * BARS_SIDE).toFloat()
        val bars = levels?.size ?: 1
        val step = width / bars
        val barWidth = step * 0.62f
        val center = BARS_HEIGHT / 2f
        val progress = if (durationMs > 0) (timeUs / 1000f / durationMs).coerceIn(0f, 1f) else 0f
        val playedX = BARS_SIDE + width * progress

        fun drawBars(color: Int) {
            barPaint.color = color
            for (i in 0 until bars) {
                val level = levels?.getOrNull(i) ?: 0f
                val h = MIN_BAR + level * (BARS_HEIGHT - MIN_BAR)
                val x = BARS_SIDE + i * step + (step - barWidth) / 2
                barRect.set(x, center - h / 2, x + barWidth, center + h / 2)
                canvas.drawRoundRect(barRect, barWidth / 2, barWidth / 2, barPaint)
            }
        }
        // Ещё не сыгранное — полупрозрачное, сыгранное — белое (плавно, прямо по середине полоски).
        canvas.save()
        canvas.clipRect(playedX, 0f, WIDTH.toFloat(), BARS_HEIGHT.toFloat())
        drawBars(0x59FFFFFF)
        canvas.restore()
        canvas.save()
        canvas.clipRect(0f, 0f, playedX, BARS_HEIGHT.toFloat())
        drawBars(Color.WHITE)
        canvas.restore()

        val baseline = BARS_HEIGHT + TIME_GAP + timePaint.textSize
        timePaint.textAlign = Paint.Align.LEFT
        canvas.drawText(formatTime(timeUs / 1000), BARS_SIDE.toFloat(), baseline, timePaint)
        timePaint.textAlign = Paint.Align.RIGHT
        canvas.drawText(formatTime(durationMs), (WIDTH - BARS_SIDE).toFloat(), baseline, timePaint)
    }

    private fun text(value: String, paint: TextPaint, maxLines: Int): StaticLayout =
        StaticLayout.Builder.obtain(value, 0, value.length, paint, WIDTH - 2 * SIDE)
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

    /** Сильно размытая обложка на весь кадр: уменьшаем до крошечной и растягиваем обратно. */
    private fun blurred(bitmap: Bitmap): Bitmap {
        val crop = centerCrop(bitmap)
        // Берём середину обложки с пропорциями кадра.
        val w = crop.width() * WIDTH / HEIGHT
        val source = Rect(crop.centerX() - w / 2, crop.top, crop.centerX() + w / 2, crop.bottom)
        var current = Bitmap.createBitmap(9, 16, Bitmap.Config.ARGB_8888)
        Canvas(current).drawBitmap(bitmap, source, Rect(0, 0, 9, 16), Paint(Paint.FILTER_BITMAP_FLAG))
        // Несколько шагов увеличения — получается мягче, чем один.
        for ((w2, h2) in listOf(36 to 64, 135 to 240)) {
            current = Bitmap.createScaledBitmap(current, w2, h2, true)
        }
        return current
    }

    companion object {
        const val WIDTH = 1080
        const val HEIGHT = 1920

        private const val COVER = 720
        private const val CORNER = 36f
        private const val SIDE = 80
        private const val GAP_COVER = 72
        private const val GAP_TITLE = 16
        private const val GAP_ARTIST = 80

        private const val BARS_SIDE = 100
        private const val BARS_HEIGHT = 170
        private const val MIN_BAR = 10f
        private const val TIME_GAP = 26
        private const val STRIP_HEIGHT = BARS_HEIGHT + TIME_GAP + 48

        fun formatTime(ms: Long): String {
            val total = (ms / 1000).coerceAtLeast(0)
            return "%d:%02d".format(total / 60, total % 60)
        }
    }
}
