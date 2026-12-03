package dev.bogjot.music.video

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import dev.bogjot.music.domain.BandGains
import dev.bogjot.music.domain.Drawing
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

/**
 * Что за картинкой. Размытие и затемнение картинки — ползунками ([VideoStyle.blur], [VideoStyle.dim]).
 * Поверх любого фона можно нарисовать пальцем ([VideoStyle.drawing]).
 */
enum class BackgroundKind(val title: String) {
    COVER("Обложка"),
    CUSTOM("Своя картинка"),
    VIDEO("Своё видео"),
    COLOR("Цвет"),
    CUSTOM_GRADIENT("Градиент"),
    GRADIENT("Цвета обложки"),
    FLOW("Переливы обложки"),
    BLACK("Без фона"),
    ;

    /** Фон — картинка (его можно размыть и затемнить). */
    val isImage: Boolean get() = this == COVER || this == CUSTOM || this == VIDEO
}

/**
 * Размер файла: сжатие видео. Обложка и полоски почти не двигаются, поэтому даже сильное сжатие
 * выглядит прилично. [shortSide] — меньшая сторона кадра, [fps] — кадров в секунду,
 * битрейты — бит в секунду.
 */
enum class VideoQuality(
    val title: String,
    val hint: String,
    val shortSide: Int,
    val fps: Int,
    val videoBitrate: Int,
    val audioBitrate: Int,
) {
    SMALL("Маленький", "720p, 30 кадров/с — удобно отправлять в мессенджерах", 720, 30, 1_200_000, 128_000),
    MEDIUM("Обычный", "1080p, 30 кадров/с — хорошее качество", 1080, 30, 2_500_000, 160_000),
    HIGH("Высокое качество", "1080p, 60 кадров/с — самое плавное, но файл большой", 1080, 60, 8_000_000, 192_000),
    ;

    /** Примерный размер файла в мегабайтах для песни длиной [durationMs]. */
    fun estimateMb(durationMs: Long): Int =
        ((videoBitrate + audioBitrate).toLong() * durationMs / 8 / 1000 / 1_000_000).toInt().coerceAtLeast(1)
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

/**
 * Подо что «танцует» обложка — можно выбрать несколько сразу, у каждого своя сила.
 * Разделение по частотам: голос и гитара звучат в похожих частотах, поэтому они немного
 * «слышат» друг друга.
 */
enum class PulseSource(val title: String, val hint: String, val fromHz: Float, val toHz: Float) {
    BEAT("Бит", "Бочка и бас — главные удары", 0f, 150f),
    DRUMS("Барабаны", "Малый барабан и том-томы", 150f, 400f),
    GUITAR("Гитара", "Гитары и клавишные", 300f, 2000f),
    VOICE("Вокал", "Голос певца", 700f, 3500f),
    HIGH("Тарелки", "Хай-хэты, тарелки, «тс»", 5000f, 16000f),
    ALL("Вся песня", "Любой удар в песне", 0f, 20000f),
    ;

    companion object {
        /** Сила, с которой включается новый источник. */
        const val DEFAULT_STRENGTH = 0.6f

        /** «BEAT:0.60;HIGH:0.40» → карта (для настроек). */
        fun parse(text: String?): Map<PulseSource, Float> = text.orEmpty().split(';').mapNotNull { part ->
            val (name, value) = part.split(':').takeIf { it.size == 2 } ?: return@mapNotNull null
            val source = entries.firstOrNull { it.name == name } ?: return@mapNotNull null
            val strength = value.toFloatOrNull()?.coerceIn(0f, 1f) ?: return@mapNotNull null
            source to strength
        }.toMap()

        fun format(pulses: Map<PulseSource, Float>): String =
            pulses.entries.joinToString(";") { (source, strength) -> "${source.name}:$strength" }
    }
}

/** Куда идёт градиент фона. */
enum class GradientDirection(val title: String) {
    VERTICAL("Сверху вниз"),
    DIAGONAL("Наискосок"),
    HORIZONTAL("Слева направо"),
    RADIAL("Из центра"),
}

enum class BarsColor(val title: String) {
    WHITE("Белые"),
    COVER("Цвет обложки"),
    GRADIENT("Градиент"),
    CUSTOM("Свой цвет"),
}

enum class CoverShape(val title: String) {
    ROUNDED("Скруглённая"),
    SQUARE("Квадрат"),
    CIRCLE("Круг"),
    VINYL("Пластинка"),
    NONE("Без обложки"),
}

/** Где обложка: по центру или слева половинкой (справа — текст песни). */
enum class CoverLayout(val title: String) {
    CENTER("По центру"),
    SIDE("Слева, половинка"),
    LEFT("Слева целиком"),
}

/** Шрифт текста песни (шрифты, которые есть в любом Android). */
enum class LyricsFont(val title: String, val family: String) {
    SANS("Обычный", "sans-serif"),
    LIGHT("Тонкий", "sans-serif-light"),
    CONDENSED("Узкий", "sans-serif-condensed"),
    BLACK("Толстый", "sans-serif-black"),
    SERIF("С засечками", "serif"),
    MONO("Машинка", "monospace"),
    CURSIVE("Рукописный", "cursive"),
    CASUAL("Весёлый", "casual"),
}

/** Как появляется новая строка текста. */
enum class LyricsAppear(val title: String) {
    NONE("Сразу"),
    FADE("Проявление"),
    SLIDE("Снизу"),
    TYPE("По буквам"),
    ZOOM("Увеличение"),
}

/** Текст песни справа от обложки (раскладка [CoverLayout.SIDE]). */
data class LyricsSettings(
    val font: LyricsFont = LyricsFont.SANS,
    val bold: Boolean = true,
    val italic: Boolean = false,
    val caps: Boolean = false,
    val underline: Boolean = false,
    val shadow: Boolean = true,
    /** По центру колонки (иначе — по левому краю). */
    val center: Boolean = false,
    /** Размер: 0 — мелко, 0,5 — обычный, 1 — крупно. */
    val size: Float = 0.5f,
    val color: Int = 0xFFFFFFFF.toInt(),
    val appear: LyricsAppear = LyricsAppear.FADE,
    /** Покачивание: 0 — стоит, 1 — сильно качается. */
    val sway: Float = 0.3f,
    /** Текст подпрыгивает на басах. */
    val beat: Boolean = false,
    /** Показывать соседние строки (предыдущую и следующую) бледнее. */
    val neighbours: Boolean = true,
    /** Закраска: слова по очереди закрашиваются, пока их поют (как в караоке). */
    val fill: Boolean = false,
    /** Цвет закраски (у слова может быть свой). */
    val fillColor: Int = 0xFFFACC15.toInt(),
    /**
     * Строки «потоком» (как в Apple Music): все одного размера, текущая — выше середины, спетые —
     * светлее, следующие — бледнее и чуть размыты, строки плавно прокручиваются, края колонки тают.
     */
    val flow: Boolean = false,
    /** Мягкий край закраски (слово заливается с размытой границей). */
    val softFill: Boolean = false,
    /** Три точки в паузах без слов (загораются по очереди). */
    val dots: Boolean = false,
    /**
     * Поющееся слово «как в Apple Music»: чуть поднимается, пока его поют; долгие слова ещё и
     * светятся и немного растут — по буквам, вслед за закраской, а потом свечение гаснет.
     */
    val emphasis: Boolean = false,
    /** Скорость закраски: 1 — как поют, меньше — медленнее (но строка успевает закраситься до следующей). */
    val fillSpeed: Float = 1f,
    /** Сдвиг закраски, мс: больше нуля — позже голоса, меньше — раньше. */
    val fillShiftMs: Int = 0,
)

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
    CUSTOM("Свой цвет"),
}

/**
 * Частицы поверх фона: какие, сколько, какого размера, насколько разного размера, со свечением
 * или без, как быстро летят. Ползунки — 0..1, середина — обычные.
 */
data class ParticleSettings(
    val kind: ParticleKind = ParticleKind.NONE,
    val amount: Float = 0.5f,
    val size: Float = 0.5f,
    val speed: Float = 0.5f,
    val color: ParticleColor = ParticleColor.WHITE,
    /** Цвет для «Свой цвет». */
    val customColor: Int = 0xFFFF7AD9.toInt(),
    /** Разброс размера: 0 — все одинаковые, 0,5 — как задумано, 1 — очень разные. */
    val variety: Float = 0.5f,
    /** Мягкий ореол вокруг каждой частицы: 0 — нет, 1 — сильный. */
    val glow: Float = 0f,
    /** На басах частицы чуть ускоряются и подрастают. */
    val followBass: Boolean = true,
) {
    val count: Int get() = ParticleField.countFor(amount)
    val sizeScale: Float get() = ParticleField.scaleFor(size, MAX_SIZE)
    val speedScale: Float get() = ParticleField.scaleFor(speed, 4f)
    val varietyPower: Float get() = ParticleField.varietyFor(variety)

    companion object {
        /** «Размер»: от 1/5 до 5 обычного. */
        const val MAX_SIZE = 5f
    }
}

/** Все настройки видео. По умолчанию — размытая обложка и белые столбики. */
/**
 * Сколько срезать с каждого края своего видео или картинки (доля стороны, 0 — ничего, до [MAX]).
 * Оставшаяся часть растягивается на весь кадр.
 */
data class EdgeCrop(
    val left: Float = 0f,
    val top: Float = 0f,
    val right: Float = 0f,
    val bottom: Float = 0f,
) {
    val isEmpty: Boolean get() = left <= 0f && top <= 0f && right <= 0f && bottom <= 0f

    /** Доли с проверкой: с двух противоположных краёв вместе — не больше [MAX_TOTAL]. */
    fun safe(): EdgeCrop {
        fun c(v: Float) = v.coerceIn(0f, MAX)
        var l = c(left)
        var r = c(right)
        var t = c(top)
        var b = c(bottom)
        if (l + r > MAX_TOTAL) { val k = MAX_TOTAL / (l + r); l *= k; r *= k }
        if (t + b > MAX_TOTAL) { val k = MAX_TOTAL / (t + b); t *= k; b *= k }
        return EdgeCrop(l, t, r, b)
    }

    companion object {
        const val MAX = 0.45f
        const val MAX_TOTAL = 0.8f
    }
}

data class VideoStyle(
    val format: VideoFormat = VideoFormat.VERTICAL,
    val background: BackgroundKind = BackgroundKind.COVER,
    /** Размытие фона-картинки: 0 — чёткая, 1 — сильно размытая. */
    val blur: Float = 0.6f,
    /** Затемнение фона-картинки: 0 — как есть, 1 — почти чёрная. */
    val dim: Float = 0.5f,
    /** Обрезка краёв своего видео или своей картинки на фоне. */
    val crop: EdgeCrop = EdgeCrop(),
    /**
     * «Карточка в середине» (для 9:16 и 1:1): кадр собирается как горизонтальная карточка 16:9 посередине,
     * а сверху и снизу — её же увеличенная размытая копия.
     */
    val framed: Boolean = false,
    /** Цвет фона «Цвет». */
    val backgroundColor: Int = 0xFF1E1B4B.toInt(),
    /** Цвета и направление фона «Градиент». */
    val gradientFrom: Int = 0xFF7C3AED.toInt(),
    val gradientTo: Int = 0xFFDB2777.toInt(),
    val gradientDirection: GradientDirection = GradientDirection.DIAGONAL,
    /** Рисунок пальцем поверх фона и насколько он размыт (0 — чёткий, 1 — мягкое свечение). */
    val drawing: Drawing = Drawing(),
    val drawingBlur: Float = 0f,
    val bars: BarsStyle = BarsStyle.COLUMNS,
    val barsColor: BarsColor = BarsColor.WHITE,
    /** Цвет полосок для «Свой цвет». */
    val barsCustomColor: Int = 0xFFFF4D8D.toInt(),
    val cover: CoverShape = CoverShape.ROUNDED,
    /** Полоски кольцом вокруг обложки (только для круглой обложки и пластинки). */
    val barsAroundCover: Boolean = false,
    /** Плавное появление и затухание в начале и в конце видео (секунды; 0 — нет). */
    val fadeIn: Float = 0f,
    val fadeOut: Float = 0f,
    /** Насколько далеко полоски кольца выходят из круга: 0,5 — как раньше, 1 — в 4 раза дальше. */
    val barsStrength: Float = 0.5f,
    /** Как быстро полоски реагируют: 1 — сразу (как раньше), меньше — плавнее и медленнее. */
    val barsSpeed: Float = 1f,
    /** Тонкие лучи от края круглой обложки: длина — по громкости. */
    val rays: Boolean = false,
    /** Как далеко бьют лучи на громких местах: 0 — коротко, 1 — почти до края кадра. */
    val raysHeight: Float = 0.5f,
    val raysColor: Int = 0xFFFFFFFF.toInt(),
    /** Скорость вращения пластинки: 0 — еле крутится, 0,5 — обычная, 1 — быстро. */
    val vinylSpeed: Float = 0.5f,
    /** Толщина пластинки вокруг обложки: 0 — узкий ободок, 0,5 — обычно, 1 — обложка маленькая, пластинка широкая. */
    val vinylThickness: Float = 0.5f,
    /** Размер обложки: 0 — вдвое меньше обычного, 0,5 — обычный, 1 — в полтора раза больше (сколько влезет). */
    val coverSize: Float = 0.5f,
    /** Где обложка: по центру или слева половинкой с текстом песни справа. */
    val layout: CoverLayout = CoverLayout.CENTER,
    val lyrics: LyricsSettings = LyricsSettings(),
    /** «Танец» обложки: подо что она прыгает и как сильно (0..1). Пусто — стоит на месте. */
    val pulses: Map<PulseSource, Float> = emptyMap(),
    /** Энергичность танца: 0 — еле заметно, 0,5 — обычно, 1 — очень сильно. */
    val pulseEnergy: Float = 0.5f,
    /** Плавность танца: 0 — резкие удары с отскоком, 1 — мягкое «дыхание». */
    val pulseSmooth: Float = 0.5f,
    val effects: Set<VideoEffect> = setOf(VideoEffect.VIGNETTE),
    val particles: ParticleSettings = ParticleSettings(),
    /** Сила полосок по частотам: бас, низкие, голос, высокие. */
    val gains: BandGains = BandGains(),
    val showText: Boolean = true,
    val showTime: Boolean = true,
    /** Размер файла (сжатие). */
    val quality: VideoQuality = VideoQuality.MEDIUM,
) {
    fun has(effect: VideoEffect) = effect in effects

    /** Обложка круглая — вокруг неё можно пустить полоски. */
    val roundCover: Boolean get() = cover == CoverShape.CIRCLE || cover == CoverShape.VINYL

    /** Полоски на самом деле идут кольцом вокруг обложки. */
    val ringBars: Boolean get() = barsAroundCover && roundCover

    /** Лучи на самом деле рисуются (только у круглой обложки). */
    val showRays: Boolean get() = rays && roundCover

    /** Обложка на самом деле слева половинкой (без обложки — всё по центру). */
    val sideLayout: Boolean get() = layout == CoverLayout.SIDE && cover != CoverShape.NONE

    /**
     * Вид «как в Apple Music» (как в присланном примере): обложка слева целиком, под ней тонкая полоса
     * с временем, название и исполнитель; справа текст потоком с мягкой закраской и точками в паузах;
     * фон — переливы цветов обложки; в вертикальном и квадратном видео — карточка 16:9 в середине.
     * Формат, качество, отрезок и прочее не меняются.
     */
    fun appleMusicLook(): VideoStyle = copy(
        layout = CoverLayout.LEFT,
        cover = CoverShape.ROUNDED,
        background = BackgroundKind.FLOW,
        dim = 0.15f,
        framed = format != VideoFormat.HORIZONTAL,
        bars = BarsStyle.LINE,
        barsColor = BarsColor.WHITE,
        barsAroundCover = false,
        rays = false,
        showText = true,
        showTime = true,
        pulses = emptyMap(),
        effects = emptySet(),
        particles = particles.copy(kind = dev.bogjot.music.domain.ParticleKind.NONE),
        lyrics = lyrics.copy(
            font = LyricsFont.SANS,
            bold = true,
            italic = false,
            caps = false,
            underline = false,
            shadow = false,
            center = false,
            size = 0.25f,
            color = 0xFFFFFFFF.toInt(),
            sway = 0f,
            beat = false,
            neighbours = true,
            fill = true,
            fillColor = 0xFFFFFFFF.toInt(),
            flow = true,
            softFill = true,
            dots = true,
            emphasis = true,
        ),
    )

    /** Карточка в середине действует: не для горизонтального формата и не со своим видео на фоне. */
    val isFramed: Boolean get() = framed && format != VideoFormat.HORIZONTAL && background != BackgroundKind.VIDEO

    /** Обложка слева целиком, под ней полоса, название и исполнитель; справа — текст песни. */
    val leftLayout: Boolean get() = layout == CoverLayout.LEFT && cover != CoverShape.NONE

    /** Текст песни показывается колонкой справа от обложки. */
    val lyricsColumn: Boolean get() = sideLayout || leftLayout

    /** Обложка на самом деле прыгает под музыку. */
    val pulsing: Boolean get() = cover != CoverShape.NONE && pulses.values.any { it > 0.01f }

    /** Включить или выключить «танец» под [source]. */
    fun togglePulse(source: PulseSource): VideoStyle =
        copy(pulses = if (source in pulses) pulses - source else pulses + (source to PulseSource.DEFAULT_STRENGTH))

    fun toggle(effect: VideoEffect) = copy(effects = if (effect in effects) effects - effect else effects + effect)
}

/** Запоминает последние настройки видео и свою картинку для фона. */
class VideoStyleStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("video_style", Context.MODE_PRIVATE)

    /** Своя картинка для фона (уменьшенная копия выбранной из Галереи). */
    val customBackgroundFile: File get() = File(context.filesDir, "video_background.jpg")

    /** Своё видео для фона (копия выбранного в Галерее). */
    val backgroundVideoFile: File get() = File(context.filesDir, "video_background.mp4")

    /** Скопировать видео из Галереи. Бросает исключение, если файл не читается или это не видео. */
    fun setBackgroundVideo(uri: Uri) {
        val temp = File(context.filesDir, "video_background.mp4.part")
        context.contentResolver.openInputStream(uri)?.use { input ->
            temp.outputStream().use { input.copyTo(it, 1 shl 16) }
        } ?: throw java.io.IOException("не удалось открыть видео")
        val ok = runCatching {
            android.media.MediaMetadataRetriever().use { r ->
                r.setDataSource(temp.path)
                r.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == "yes"
            }
        }.getOrDefault(false)
        if (!ok) {
            temp.delete()
            throw java.io.IOException("это не видео")
        }
        backgroundVideoFile.delete()
        if (!temp.renameTo(backgroundVideoFile)) throw java.io.IOException("не удалось сохранить видео")
    }

    /** Рисунок на фоне. */
    private val drawingFile: File get() = File(context.filesDir, "video_drawing.txt")

    fun load(): VideoStyle {
        val d = VideoStyle()
        val dp = d.particles
        val dg = d.gains
        val dl = d.lyrics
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
            crop = EdgeCrop(
                left = prefs.float("crop_left", 0f),
                top = prefs.float("crop_top", 0f),
                right = prefs.float("crop_right", 0f),
                bottom = prefs.float("crop_bottom", 0f),
            ),
            backgroundColor = prefs.getInt("background_color", d.backgroundColor),
            gradientFrom = prefs.getInt("gradient_from", d.gradientFrom),
            gradientTo = prefs.getInt("gradient_to", d.gradientTo),
            gradientDirection = enumOr(prefs.getString("gradient_direction", null), d.gradientDirection),
            drawing = runCatching { drawingFile.takeIf { it.exists() }?.readText()?.let(Drawing::parse) }.getOrNull() ?: d.drawing,
            drawingBlur = prefs.float("drawing_blur", d.drawingBlur),
            bars = enumOr(prefs.getString("bars", null), d.bars),
            barsColor = enumOr(prefs.getString("bars_color", null), d.barsColor),
            barsCustomColor = prefs.getInt("bars_custom_color", d.barsCustomColor),
            cover = enumOr(prefs.getString("cover", null), d.cover),
            barsAroundCover = prefs.getBoolean("bars_ring", d.barsAroundCover),
            fadeIn = prefs.float("fade_in", d.fadeIn),
            fadeOut = prefs.float("fade_out", d.fadeOut),
            barsStrength = prefs.float("bars_strength", d.barsStrength),
            barsSpeed = prefs.float("bars_speed", d.barsSpeed),
            pulseEnergy = prefs.float("pulse_energy", d.pulseEnergy),
            pulseSmooth = prefs.float("pulse_smooth", d.pulseSmooth),
            rays = prefs.getBoolean("rays", d.rays),
            raysHeight = prefs.float("rays_height", d.raysHeight),
            raysColor = prefs.getInt("rays_color", d.raysColor),
            vinylSpeed = prefs.float("vinyl_speed", d.vinylSpeed),
            vinylThickness = prefs.float("vinyl_thickness", d.vinylThickness),
            layout = enumOr(prefs.getString("layout", null), d.layout),
            framed = prefs.getBoolean("framed", d.framed),
            coverSize = prefs.float("cover_size", d.coverSize),
            lyrics = LyricsSettings(
                font = enumOr(prefs.getString("lyrics_font", null), dl.font),
                bold = prefs.getBoolean("lyrics_bold", dl.bold),
                italic = prefs.getBoolean("lyrics_italic", dl.italic),
                caps = prefs.getBoolean("lyrics_caps", dl.caps),
                underline = prefs.getBoolean("lyrics_underline", dl.underline),
                shadow = prefs.getBoolean("lyrics_shadow", dl.shadow),
                center = prefs.getBoolean("lyrics_center", dl.center),
                size = prefs.float("lyrics_size", dl.size),
                color = prefs.getInt("lyrics_color", dl.color),
                appear = enumOr(prefs.getString("lyrics_appear", null), dl.appear),
                sway = prefs.float("lyrics_sway", dl.sway),
                beat = prefs.getBoolean("lyrics_beat", dl.beat),
                neighbours = prefs.getBoolean("lyrics_neighbours", dl.neighbours),
                fill = prefs.getBoolean("lyrics_fill", dl.fill),
                fillColor = prefs.getInt("lyrics_fill_color", dl.fillColor),
                flow = prefs.getBoolean("lyrics_flow", dl.flow),
                softFill = prefs.getBoolean("lyrics_soft_fill", dl.softFill),
                dots = prefs.getBoolean("lyrics_dots", dl.dots),
                emphasis = prefs.getBoolean("lyrics_emphasis", dl.emphasis),
                fillSpeed = prefs.getFloat("lyrics_fill_speed", dl.fillSpeed),
                fillShiftMs = prefs.getInt("lyrics_fill_shift", dl.fillShiftMs),
            ),
            pulses = if (prefs.contains("pulses")) {
                PulseSource.parse(prefs.getString("pulses", null))
            } else {
                // Прошлая версия: одна сила и один источник.
                val old = prefs.float("cover_pulse", 0f)
                if (old > 0.01f) mapOf(enumOr(prefs.getString("pulse_source", null), PulseSource.BEAT) to old) else d.pulses
            },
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
                customColor = prefs.getInt("particles_custom_color", dp.customColor),
                variety = prefs.float("particles_variety", dp.variety),
                glow = prefs.float("particles_glow", dp.glow),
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
            quality = enumOr(prefs.getString("quality", null), d.quality),
        )
        val missing = (style.background == BackgroundKind.CUSTOM && !customBackgroundFile.exists()) ||
            (style.background == BackgroundKind.VIDEO && !backgroundVideoFile.exists())
        return if (missing) {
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
            .putFloat("crop_left", style.crop.left)
            .putFloat("crop_top", style.crop.top)
            .putFloat("crop_right", style.crop.right)
            .putFloat("crop_bottom", style.crop.bottom)
            .putInt("background_color", style.backgroundColor)
            .putInt("gradient_from", style.gradientFrom)
            .putInt("gradient_to", style.gradientTo)
            .putString("gradient_direction", style.gradientDirection.name)
            .putFloat("drawing_blur", style.drawingBlur)
            .putBoolean("bars_ring", style.barsAroundCover)
            .putFloat("fade_in", style.fadeIn)
            .putFloat("fade_out", style.fadeOut)
            .putFloat("bars_strength", style.barsStrength)
            .putFloat("bars_speed", style.barsSpeed)
            .putFloat("pulse_energy", style.pulseEnergy)
            .putFloat("pulse_smooth", style.pulseSmooth)
            .putBoolean("rays", style.rays)
            .putFloat("rays_height", style.raysHeight)
            .putInt("rays_color", style.raysColor)
            .putFloat("vinyl_speed", style.vinylSpeed)
            .putFloat("vinyl_thickness", style.vinylThickness)
            .putString("layout", style.layout.name)
            .putBoolean("framed", style.framed)
            .putFloat("cover_size", style.coverSize)
            .putString("lyrics_font", style.lyrics.font.name)
            .putBoolean("lyrics_bold", style.lyrics.bold)
            .putBoolean("lyrics_italic", style.lyrics.italic)
            .putBoolean("lyrics_caps", style.lyrics.caps)
            .putBoolean("lyrics_underline", style.lyrics.underline)
            .putBoolean("lyrics_shadow", style.lyrics.shadow)
            .putBoolean("lyrics_center", style.lyrics.center)
            .putFloat("lyrics_size", style.lyrics.size)
            .putInt("lyrics_color", style.lyrics.color)
            .putString("lyrics_appear", style.lyrics.appear.name)
            .putFloat("lyrics_sway", style.lyrics.sway)
            .putBoolean("lyrics_beat", style.lyrics.beat)
            .putBoolean("lyrics_neighbours", style.lyrics.neighbours)
            .putBoolean("lyrics_fill", style.lyrics.fill)
            .putInt("lyrics_fill_color", style.lyrics.fillColor)
            .putBoolean("lyrics_flow", style.lyrics.flow)
            .putBoolean("lyrics_soft_fill", style.lyrics.softFill)
            .putBoolean("lyrics_dots", style.lyrics.dots)
            .putBoolean("lyrics_emphasis", style.lyrics.emphasis)
            .putFloat("lyrics_fill_speed", style.lyrics.fillSpeed)
            .putInt("lyrics_fill_shift", style.lyrics.fillShiftMs)
            .putString("pulses", PulseSource.format(style.pulses))
            .putString("bars", style.bars.name)
            .putString("bars_color", style.barsColor.name)
            .putInt("bars_custom_color", style.barsCustomColor)
            .putString("cover", style.cover.name)
            .putString("effects", style.effects.joinToString(",") { it.name })
            .putString("particles", style.particles.kind.name)
            .putFloat("particles_amount", style.particles.amount)
            .putFloat("particles_size", style.particles.size)
            .putFloat("particles_speed", style.particles.speed)
            .putString("particles_color", style.particles.color.name)
            .putInt("particles_custom_color", style.particles.customColor)
            .putFloat("particles_variety", style.particles.variety)
            .putFloat("particles_glow", style.particles.glow)
            .putBoolean("particles_bass", style.particles.followBass)
            .putFloat("gain_bass", style.gains.bass)
            .putFloat("gain_low", style.gains.low)
            .putFloat("gain_voice", style.gains.voice)
            .putFloat("gain_high", style.gains.high)
            .putBoolean("show_text", style.showText)
            .putBoolean("show_time", style.showTime)
            .putString("quality", style.quality.name)
            .apply()
        runCatching {
            if (style.drawing.isEmpty) drawingFile.delete() else drawingFile.writeText(style.drawing.serialize())
        }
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

/** Какой кусок песни взять в видео (миллисекунды от начала песни). */
data class VideoTrim(val startMs: Long = 0, val endMs: Long? = null)
