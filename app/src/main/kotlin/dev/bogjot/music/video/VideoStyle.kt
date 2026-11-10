package dev.bogjot.music.video

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import dev.bogjot.music.domain.BandGains
import dev.bogjot.music.domain.ParticleField
import dev.bogjot.music.domain.ParticleKind
import java.io.File
import kotlin.math.max

/** Размер видео. */
enum class VideoFormat(val title: String, val width: Int, val height: Int) {
    VERTICAL("9:16", 1080, 1920),
    SQUARE("1:1", 1080, 1080),
    HORIZONTAL("16:9", 1920, 1080),
}

/** Что за картинкой. Размытие и затемнение картинки — ползунками ([VideoStyle.blur], [VideoStyle.dim]). */
enum class BackgroundKind(val title: String) {
    COVER("Обложка"),
    GRADIENT("Цвета обложки"),
    BLACK("Без фона"),
    CUSTOM("Своя картинка"),
    ;

    /** Фон — картинка (его можно размыть и затемнить). */
    val isImage: Boolean get() = this == COVER || this == CUSTOM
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
    GRAIN("Плёнка"),
    DRIFT("Медленный наезд"),
    BREATH("Дыхание фона"),
}

enum class ParticleColor(val title: String) {
    WHITE("Белые"),
    COVER("Цвет обложки"),
    GOLD("Золотые"),
    RAINBOW("Разноцветные"),
}

/** Частицы поверх фона: какие, сколько, какого размера и как быстро летят. Ползунки — 0..1, середина — обычные. */
data class ParticleSettings(
    val kind: ParticleKind = ParticleKind.NONE,
    val amount: Float = 0.5f,
    val size: Float = 0.5f,
    val speed: Float = 0.5f,
    val color: ParticleColor = ParticleColor.WHITE,
    /** На басах частицы чуть ускоряются и подрастают. */
    val followBass: Boolean = true,
) {
    val count: Int get() = ParticleField.countFor(amount)
    val sizeScale: Float get() = ParticleField.scaleFor(size, 2.5f)
    val speedScale: Float get() = ParticleField.scaleFor(speed, 4f)
}

/** Все настройки видео. По умолчанию — размытая обложка и белые столбики. */
data class VideoStyle(
    val format: VideoFormat = VideoFormat.VERTICAL,
    val background: BackgroundKind = BackgroundKind.COVER,
    /** Размытие фона-картинки: 0 — чёткая, 1 — сильно размытая. */
    val blur: Float = 0.6f,
    /** Затемнение фона-картинки: 0 — как есть, 1 — почти чёрная. */
    val dim: Float = 0.5f,
    val bars: BarsStyle = BarsStyle.COLUMNS,
    val barsColor: BarsColor = BarsColor.WHITE,
    val cover: CoverShape = CoverShape.ROUNDED,
    val effects: Set<VideoEffect> = setOf(VideoEffect.VIGNETTE),
    val particles: ParticleSettings = ParticleSettings(),
    /** Сила полосок по частотам: бас, низкие, голос, высокие. */
    val gains: BandGains = BandGains(),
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
        val dp = d.particles
        val dg = d.gains
        // В прошлых версиях были фоны «Размытая обложка» (BLURRED) и «Обложка» без размытия,
        // а звёзды были эффектом.
        val storedBackground = prefs.getString("background", null)
        val oldSharpCover = storedBackground == "COVER" && !prefs.contains("blur")
        val storedEffects = prefs.getString("effects", null)?.split(',')
        val style = VideoStyle(
            format = enumOr(prefs.getString("format", null), d.format),
            background = enumOr(storedBackground, d.background),
            blur = if (oldSharpCover) 0f else prefs.float("blur", d.blur),
            dim = prefs.float("dim", d.dim),
            bars = enumOr(prefs.getString("bars", null), d.bars),
            barsColor = enumOr(prefs.getString("bars_color", null), d.barsColor),
            cover = enumOr(prefs.getString("cover", null), d.cover),
            effects = storedEffects
                ?.mapNotNull { name -> VideoEffect.entries.firstOrNull { it.name == name } }
                ?.toSet()
                ?: d.effects,
            particles = ParticleSettings(
                kind = if (!prefs.contains("particles") && storedEffects?.contains("STARS") == true) {
                    ParticleKind.STARS
                } else {
                    enumOr(prefs.getString("particles", null), dp.kind)
                },
                amount = prefs.float("particles_amount", dp.amount),
                size = prefs.float("particles_size", dp.size),
                speed = prefs.float("particles_speed", dp.speed),
                color = enumOr(prefs.getString("particles_color", null), dp.color),
                followBass = prefs.getBoolean("particles_bass", dp.followBass),
            ),
            gains = BandGains(
                bass = prefs.float("gain_bass", dg.bass),
                low = prefs.float("gain_low", dg.low),
                voice = prefs.float("gain_voice", dg.voice),
                high = prefs.float("gain_high", dg.high),
            ),
            showText = prefs.getBoolean("show_text", d.showText),
            showTime = prefs.getBoolean("show_time", d.showTime),
        )
        return if (style.background == BackgroundKind.CUSTOM && !customBackgroundFile.exists()) {
            style.copy(background = d.background)
        } else {
            style
        }
    }

    fun save(style: VideoStyle) {
        prefs.edit()
            .putString("format", style.format.name)
            .putString("background", style.background.name)
            .putFloat("blur", style.blur)
            .putFloat("dim", style.dim)
            .putString("bars", style.bars.name)
            .putString("bars_color", style.barsColor.name)
            .putString("cover", style.cover.name)
            .putString("effects", style.effects.joinToString(",") { it.name })
            .putString("particles", style.particles.kind.name)
            .putFloat("particles_amount", style.particles.amount)
            .putFloat("particles_size", style.particles.size)
            .putFloat("particles_speed", style.particles.speed)
            .putString("particles_color", style.particles.color.name)
            .putBoolean("particles_bass", style.particles.followBass)
            .putFloat("gain_bass", style.gains.bass)
            .putFloat("gain_low", style.gains.low)
            .putFloat("gain_voice", style.gains.voice)
            .putFloat("gain_high", style.gains.high)
            .putBoolean("show_text", style.showText)
            .putBoolean("show_time", style.showTime)
            .apply()
    }

    /** Сохранить картинку из Галереи как фон. */
    fun setCustomBackground(uri: Uri) {
        val bitmap = decodeImage(uri)
        customBackgroundFile.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) }
        bitmap.recycle()
    }

    fun loadCustomBackground(): Bitmap? =
        customBackgroundFile.takeIf { it.exists() }?.let { BitmapFactory.decodeFile(it.path) }

    /** Картинка из Галереи, уменьшенная до [MAX_SIDE] точек по большей стороне (для своей обложки и фона). */
    fun decodeImage(uri: Uri): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri)
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            val size = info.size
            val longest = max(size.width, size.height)
            if (longest > MAX_SIDE) {
                decoder.setTargetSize(size.width * MAX_SIDE / longest, size.height * MAX_SIDE / longest)
            }
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        }
    }

    private fun SharedPreferences.float(key: String, default: Float): Float = getFloat(key, default)

    private inline fun <reified T : Enum<T>> enumOr(name: String?, default: T): T =
        enumValues<T>().firstOrNull { it.name == name } ?: default

    private companion object {
        const val MAX_SIDE = 2048
    }
}
