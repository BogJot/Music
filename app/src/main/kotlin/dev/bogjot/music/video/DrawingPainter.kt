package dev.bogjot.music.video

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import dev.bogjot.music.domain.Drawing
import dev.bogjot.music.domain.Stroke
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Рисует [Drawing] на холсте размером [width]×[height] (в точках кадра). Одна и та же отрисовка —
 * и на экране рисования, и в готовом видео, поэтому линии выглядят одинаково.
 */
object DrawingPainter {

    fun draw(canvas: Canvas, drawing: Drawing, width: Float, height: Float, extra: Stroke? = null) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val path = Path()
        for (stroke in drawing.strokes) drawStroke(canvas, stroke, width, height, paint, path)
        if (extra != null) drawStroke(canvas, extra, width, height, paint, path)
    }

    private fun drawStroke(canvas: Canvas, stroke: Stroke, width: Float, height: Float, paint: Paint, path: Path) {
        val n = stroke.pointCount
        if (n == 0) return
        val w = stroke.width * min(width, height)
        val p = stroke.points
        if (n == 1) {
            // Просто точка.
            val x = p[0] * width
            val y = p[1] * height
            paint.style = Paint.Style.FILL
            layers(stroke, w) { size, color ->
                paint.color = color
                canvas.drawCircle(x, y, size / 2f, paint)
            }
            return
        }
        // Плавная линия: через середины отрезков.
        path.reset()
        path.moveTo(p[0] * width, p[1] * height)
        for (i in 1 until n - 1) {
            val x = p[2 * i] * width
            val y = p[2 * i + 1] * height
            val nx = p[2 * i + 2] * width
            val ny = p[2 * i + 3] * height
            path.quadTo(x, y, (x + nx) / 2f, (y + ny) / 2f)
        }
        path.lineTo(p[2 * n - 2] * width, p[2 * n - 1] * height)
        paint.style = Paint.Style.STROKE
        layers(stroke, w) { size, color ->
            paint.color = color
            paint.strokeWidth = size
            canvas.drawPath(path, paint)
        }
    }

    /** Обычная линия — один слой; «неон» — широкое мягкое свечение, сама линия и светлая серединка. */
    private inline fun layers(stroke: Stroke, w: Float, draw: (size: Float, color: Int) -> Unit) {
        if (!stroke.neon) {
            draw(w, stroke.color)
            return
        }
        draw(w * 3.4f, withAlpha(stroke.color, 0.10f))
        draw(w * 2.1f, withAlpha(stroke.color, 0.22f))
        draw(w, stroke.color)
        draw(w * 0.4f, withAlpha(Color.WHITE, 0.85f))
    }

    private fun withAlpha(color: Int, alpha: Float): Int =
        (color and 0x00FFFFFF) or ((alpha * 255).roundToInt().coerceIn(0, 255) shl 24)
}
