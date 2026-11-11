package dev.bogjot.music.video

import android.graphics.Bitmap

/**
 * Картинка для слоёв видео (Media3) с «обычными» цветами.
 *
 * Media3 кладёт слой на кадр как `цвет·прозрачность + кадр·(1 − прозрачность)`, то есть ждёт
 * цвета без учёта прозрачности. А Android хранит картинки с цветами, уже умноженными на
 * прозрачность. Без перевода всё полупрозрачное (свечение, несыгранные полоски, края частиц)
 * умножалось бы дважды и в видео выходило заметно темнее, чем в превью.
 *
 * Копия пересчитывается, только когда исходная картинка изменилась.
 */
class StraightAlpha(private val source: Bitmap) {
    private val pixels = IntArray(source.width * source.height)
    private val target: Bitmap = blank(source)
    private var copiedGeneration = -1

    fun get(): Bitmap {
        val generation = source.generationId
        if (generation != copiedGeneration) {
            copy(source, target, pixels)
            copiedGeneration = generation
        }
        return target
    }

    companion object {
        /** Одна копия неподвижной картинки. */
        fun copyOf(source: Bitmap): Bitmap =
            blank(source).also { copy(source, it, IntArray(source.width * source.height)) }

        private fun blank(source: Bitmap): Bitmap =
            Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888).apply {
                // Без умножения на прозрачность: setPixels кладёт цвета как есть.
                isPremultiplied = false
            }

        /** getPixels отдаёт «обычные» цвета; в картинку без умножения они ложатся без изменений. */
        private fun copy(source: Bitmap, target: Bitmap, pixels: IntArray) {
            source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
            target.setPixels(pixels, 0, source.width, 0, 0, source.width, source.height)
        }
    }
}
