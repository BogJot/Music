package dev.bogjot.music.video

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import dev.bogjot.music.domain.ImageMath
import dev.bogjot.music.sources.api.ArtworkUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.max
import kotlin.math.min

/**
 * Обложка для видео в самом лучшем качестве, какое есть у сервиса.
 *
 * В списках приложения обложки маленькие (так быстрее), а в видео обложка крупная — маленькая
 * картинка там расплывается. Поэтому пробуем адреса от самого большого ([ArtworkUrl.candidates]);
 * у кадров из видео YouTube обрезаем чёрные полосы.
 */
class ArtworkLoader(private val client: OkHttpClient) {

    /** Последняя загруженная обложка: редактор и само видео берут одну и ту же. */
    @Volatile
    private var last: Pair<String, Bitmap>? = null

    fun load(url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        last?.let { (cachedUrl, bitmap) -> if (cachedUrl == url) return bitmap }
        var best: Bitmap? = null
        for (candidate in ArtworkUrl.candidates(url)) {
            val loaded = fetch(candidate) ?: continue
            val bitmap = if (ArtworkUrl.isVideoFrame(candidate)) trimBars(loaded) else loaded
            val current = best
            if (current == null || side(bitmap) > side(current)) {
                current?.recycle()
                best = bitmap
            } else {
                bitmap.recycle()
            }
            if (side(best!!) >= GOOD_SIDE) break
        }
        best?.let { last = url to it }
        return best
    }

    private fun side(bitmap: Bitmap) = min(bitmap.width, bitmap.height)

    private fun fetch(url: String): Bitmap? = runCatching {
        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) return null
            val body = r.body ?: return null
            if (body.contentLength() > MAX_BYTES) return null
            decode(body.bytes())
        }
    }.getOrNull()

    /** Раскодировать, уменьшив огромные картинки (оригиналы бывают по 3000+ точек). */
    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= MAX_SIDE) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
    }

    /** Без чёрных полос по краям (превью YouTube 4:3 с видео 16:9 внутри и т.п.). */
    private fun trimBars(bitmap: Bitmap): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val (left, top, right, bottom) = ImageMath.contentBounds(pixels, w, h)
        if (left == 0 && top == 0 && right == w && bottom == h) return bitmap
        val trimmed = Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
        if (trimmed !== bitmap) bitmap.recycle()
        return trimmed
    }

    private companion object {
        /** Такой обложки (по меньшей стороне) хватает для видео — дальше не ищем. */
        const val GOOD_SIDE = 640
        const val MAX_SIDE = 2048
        const val MAX_BYTES = 25L * 1024 * 1024
    }
}
