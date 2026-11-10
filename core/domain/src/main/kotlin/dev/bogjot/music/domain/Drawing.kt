package dev.bogjot.music.domain

/**
 * Одна линия рисунка пальцем. Точки — в долях кадра (x — от ширины, y — от высоты, 0..1),
 * толщина — доля меньшей стороны кадра: рисунок подходит к любому размеру видео.
 */
class Stroke(
    val color: Int,
    val width: Float,
    /** «Неон»: линия со свечением вокруг. */
    val neon: Boolean,
    /** x0, y0, x1, y1, … */
    val points: FloatArray,
) {
    val pointCount: Int get() = points.size / 2
}

/** Рисунок на фоне видео — линии по порядку (последняя — сверху). */
data class Drawing(val strokes: List<Stroke> = emptyList()) {
    val isEmpty: Boolean get() = strokes.isEmpty()

    operator fun plus(stroke: Stroke) = Drawing(strokes + stroke)

    /** Без последней линии. */
    fun undo() = Drawing(strokes.dropLast(1))

    /** В текст для сохранения: линия на строку — «цвет;толщина;неон;x,y,x,y…». */
    fun serialize(): String = strokes.joinToString("\n") { s ->
        buildString {
            append(s.color).append(';').append(s.width).append(';').append(if (s.neon) 1 else 0).append(';')
            s.points.joinTo(this, ",")
        }
    }

    companion object {
        /** Сколько точек храним всего — больше не нужно, а файл остаётся маленьким. */
        const val MAX_POINTS = 40_000

        /** Из текста [serialize]; испорченные строки пропускаются. */
        fun parse(text: String): Drawing {
            val strokes = text.lineSequence().mapNotNull { line ->
                val parts = line.split(';')
                if (parts.size != 4) return@mapNotNull null
                val color = parts[0].toIntOrNull() ?: return@mapNotNull null
                val width = parts[1].toFloatOrNull()?.takeIf { it > 0f } ?: return@mapNotNull null
                val points = parts[3].split(',').map { it.toFloatOrNull() ?: return@mapNotNull null }
                if (points.isEmpty() || points.size % 2 != 0) return@mapNotNull null
                Stroke(color, width, parts[2] == "1", points.map { it.coerceIn(-0.1f, 1.1f) }.toFloatArray())
            }.toList()
            return Drawing(strokes)
        }
    }
}
