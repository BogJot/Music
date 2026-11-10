package dev.bogjot.music.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import java.io.File
import kotlin.math.max

/** Размер видео. */
enum class VideoFormat(val title: String, val width: Int, val height: Int) {
    VERTICAL("9:16", 1080, 1920),
    SQUARE("1:1", 1080, 1080),
    HORIZONTAL("16:9", 1920, 1080),
}

/** Что за картинкой. */
enum class BackgroundKind(val title: String) {
    BLURRED("Размытая обложка"),
    COVER("Обложка"),
    GRADIENT("Цвета обложки"),
    BLACK("Без фона"),
    CUSTOM("Своя картинка"),
}

/** Как выглядит полоса длительности. */
enum class BarsStyle(val title: String) {
    COLUMNS("Столбики"),
    WAVE("Волна"),
    DOTS("Точки"),
    THIN("Тонкие"),
    EQUALIZER("Эквалайзер"),
    LINE("Простая линия"),
}

enum class BarsColor(val title: String) {
    WHITE("Белые"),
    COVER("Цвет обложки"),
    GRADIENT("Градиент"),
}

enum class CoverShape(val title: String) {
    ROUNDED("Скруглённая"),
    SQUARE("Квадрат"),
    CIRCLE("Круг"),
    VINYL("Пластинка"),
    NONE("Без обложки"),
}

/** Дополнительные эффекты (можно несколько). Всё плавное — без вспышек и тряски. */
enum class VideoEffect(val title: String) {
    BLACK_WHITE("Ч/Б фон"),
    VIGNETTE("Виньетка"),
    GLOW("Свечение"),
    STARS("Звёзды"),
    GRAIN("Плёнка"),
    DRIFT("Медленный наезд"),
    BREATH("Дыхание фона"),
}

/** Все настройки видео. По умолчанию — как было: размытая обложка и белые столбики. */
data class VideoStyle(
    val format: VideoFormat = VideoFormat.VERTICAL,
    val background: BackgroundKind = BackgroundKind.BLURRED,
    val bars: BarsStyle = BarsStyle.COLUMNS,
    val barsColor: BarsColor = BarsColor.WHITE,
    val cover: CoverShape = CoverShape.ROUNDED,
    val effects: Set<VideoEffect> = setOf(VideoEffect.VIGNETTE),
    val showText: Boolean = true,
    val showTime: Boolean = true,
) {
    fun has(effect: VideoEffect) = effect in effects

    fun toggle(effect: VideoEffect) = copy(effects = if (effect in effects) effects - effect else effects + effect)
}

/** Запоминает последние настройки видео и свою картинку для фона. */
class VideoStyleStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("video_style", Context.MODE_PRIVATE)

    /** Своя картинка для фона (уменьшенная копия выбранной из Галереи). */
    val customBackgroundFile: File get() = File(context.filesDir, "video_background.jpg")

    fun load(): VideoStyle {
        val d = VideoStyle()
        return VideoStyle(
            format = enumOr(prefs.getString("format", null), d.format),
            background = enumOr(prefs.getString("background", null), d.background),
            bars = enumOr(prefs.getString("bars", null), d.bars),
            barsColor = enumOr(prefs.getString("bars_color", null), d.barsColor),
            cover = enumOr(prefs.getString("cover", null), d.cover),
            effects = prefs.getString("effects", null)
                ?.split(',')
                ?.mapNotNull { name -> VideoEffect.entries.firstOrNull { it.name == name } }
                ?.toSet()
                ?: d.effects,
            showText = prefs.getBoolean("show_text", d.showText),
            showTime = prefs.getBoolean("show_time", d.showTime),
        ).let { if (it.background == BackgroundKind.CUSTOM && !customBackgroundFile.exists()) it.copy(background = d.background) else it }
    }

    fun save(style: VideoStyle) {
        prefs.edit()
            .putString("format", style.format.name)
            .putString("background", style.background.name)
            .putString("bars", style.bars.name)
            .putString("bars_color", style.barsColor.name)
            .putString("cover", style.cover.name)
            .putString("effects", style.effects.joinToString(",") { it.name })
            .putBoolean("show_text", style.showText)
            .putBoolean("show_time", style.showTime)
            .apply()
    }

    /** Сохранить картинку из Галереи как фон (уменьшив до 2048 точек по большей стороне). */
    fun setCustomBackground(uri: Uri) {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val size = info.size
            val longest = max(size.width, size.height)
            if (longest > MAX_SIDE) {
                decoder.setTargetSize(size.width * MAX_SIDE / longest, size.height * MAX_SIDE / longest)
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
        customBackgroundFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bitmap.recycle()
    }

    fun loadCustomBackground(): Bitmap? =
        customBackgroundFile.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    private companion object {
        const val MAX_SIDE = 2048
    }
}
