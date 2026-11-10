package dev.bogjot.music.domain

import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Простая обработка картинок в виде массивов пикселей ARGB (как у Android Bitmap.getPixels). */
object ImageMath {

    /**
     * Радиус «коробки», чтобы три прохода коробкой дали размытие, близкое к гауссову с [sigma]
     * (в точках). 0 — размывать не нужно.
     */
    fun boxRadius(sigma: Float): Int = if (sigma <= 0f) 0 else ((sqrt(4f * sigma * sigma + 1f) - 1f) / 2f).roundToInt()

    /**
     * Размытие непрозрачной картинки на месте: [passes] проходов коробкой радиуса [radius]
     * по горизонтали и вертикали (три прохода — почти как по Гауссу). Края не темнеют.
     */
    fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3) {
        require(pixels.size >= width * height)
        if (radius <= 0 || width <= 0 || height <= 0) return
        val tmp = IntArray(width * height)
        repeat(passes) {
            for (row in 0 until height) blurLine(pixels, tmp, row * width, 1, width, radius)
            for (col in 0 until width) blurLine(tmp, pixels, col, width, height, radius)
        }
    }

    /**
     * Размытие картинки с прозрачностью (рисунок поверх фона): цвета размываются вместе с
     * прозрачностью, поэтому края линий становятся мягкими, без тёмной каймы.
     */
    fun boxBlurWithAlpha(pixels: IntArray, width: Int, height: Int, radius: Int, passes: Int = 3) {
        require(pixels.size >= width * height)
        if (radius <= 0 || width <= 0 || height <= 0) return
        val n = width * height
        // Цвет «с учётом прозрачности»: у прозрачной точки он не чёрный, а просто не считается.
        for (i in 0 until n) pixels[i] = premultiply(pixels[i])
        val tmp = IntArray(n)
        repeat(passes) {
            for (row in 0 until height) blurLine(pixels, tmp, row * width, 1, width, radius, withAlpha = true)
            for (col in 0 until width) blurLine(tmp, pixels, col, width, height, radius, withAlpha = true)
        }
        for (i in 0 until n) pixels[i] = unpremultiply(pixels[i])
    }

    private fun premultiply(p: Int): Int {
        val a = p ushr 24
        if (a == 255) return p
        if (a == 0) return 0
        val r = ((p shr 16 and 0xFF) * a + 127) / 255
        val g = ((p shr 8 and 0xFF) * a + 127) / 255
        val b = ((p and 0xFF) * a + 127) / 255
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun unpremultiply(p: Int): Int {
        val a = p ushr 24
        if (a == 255 || a == 0) return if (a == 0) 0 else p
        val r = minOf(255, ((p shr 16 and 0xFF) * 255 + a / 2) / a)
        val g = minOf(255, ((p shr 8 and 0xFF) * 255 + a / 2) / a)
        val b = minOf(255, ((p and 0xFF) * 255 + a / 2) / a)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    private fun blurLine(src: IntArray, dst: IntArray, start: Int, step: Int, n: Int, r: Int, withAlpha: Boolean = false) {
        val w = 2 * r + 1
        var sa = 0
        var sr = 0
        var sg = 0
        var sb = 0
        for (k in -r..r) {
            val p = src[start + k.coerceIn(0, n - 1) * step]
            sa += p ushr 24
            sr += p shr 16 and 0xFF
            sg += p shr 8 and 0xFF
            sb += p and 0xFF
        }
        for (i in 0 until n) {
            val alpha = if (withAlpha) (sa + w / 2) / w else 0xFF
            dst[start + i * step] = (alpha shl 24) or
                ((sr + w / 2) / w shl 16) or
                ((sg + w / 2) / w shl 8) or
                ((sb + w / 2) / w)
            val out = src[start + (i - r).coerceIn(0, n - 1) * step]
            val inn = src[start + (i + r + 1).coerceIn(0, n - 1) * step]
            sa += (inn ushr 24) - (out ushr 24)
            sr += (inn shr 16 and 0xFF) - (out shr 16 and 0xFF)
            sg += (inn shr 8 and 0xFF) - (out shr 8 and 0xFF)
            sb += (inn and 0xFF) - (out and 0xFF)
        }
    }

    /**
     * Где на картинке само изображение без чёрных полос по краям (у превью YouTube видео 16:9
     * лежит в кадре 4:3 с полосами сверху и снизу). Возвращает [left, top, right, bottom)
     * или всю картинку, если полос нет или после обрезки осталось бы слишком мало.
     */
    fun contentBounds(pixels: IntArray, width: Int, height: Int, threshold: Int = 40): IntArray {
        fun bright(p: Int) = max(p shr 16 and 0xFF, max(p shr 8 and 0xFF, p and 0xFF)) > threshold
        fun rowDark(y: Int): Boolean {
            for (x in 0 until width) if (bright(pixels[y * width + x])) return false
            return true
        }
        fun colDark(x: Int, top: Int, bottom: Int): Boolean {
            for (y in top until bottom) if (bright(pixels[y * width + x])) return false
            return true
        }
        val full = intArrayOf(0, 0, width, height)
        var top = 0
        while (top < height && rowDark(top)) top++
        if (top == height) return full
        var bottom = height
        while (bottom > top && rowDark(bottom - 1)) bottom--
        var left = 0
        while (left < width && colDark(left, top, bottom)) left++
        var right = width
        while (right > left && colDark(right - 1, top, bottom)) right--
        if (right - left < width * MIN_KEEP || bottom - top < height * MIN_KEEP) return full
        return intArrayOf(left, top, right, bottom)
    }

    private const val MIN_KEEP = 0.4f
}
