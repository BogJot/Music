package dev.bogjot.music.video

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import dev.bogjot.music.domain.BandGains
import dev.bogjot.music.domain.BarBoost
import dev.bogjot.music.domain.CoverDance
import dev.bogjot.music.domain.ImageMath
import dev.bogjot.music.domain.ParticleField
import dev.bogjot.music.domain.ParticleKind
import dev.bogjot.music.domain.Karaoke
import dev.bogjot.music.domain.KaraokeLine
import dev.bogjot.music.domain.LineTiming
import kotlin.math.cos
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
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
 * [drawBackground] — фон, [particles] — частицы, [drawCard] — виньетка, свечение, обложка и подписи,
 * [raysLayer] — лучи, [coverLayer] — обложка, которая прыгает под музыку (тогда подписи — отдельно,
 * [textLayer], поверх неё), [vinyl] — крутящаяся пластинка, [ringLayer] — кольцо полосок,
 * [strip] — полоса длительности, [grain] — зерно плёнки.
 * Неподвижные слои рисуются один раз, остальные — для каждого кадра ([drawFrame] — всё вместе).
 *
 * Движется всё плавно: фон может медленно наезжать или «дышать» на басах, но карточка с
 * обложкой и полосками стоит на месте — без тряски и вспышек.
 */
class VideoCard(
    private val title: String,
    private val artist: String,
    private val artwork: Bitmap?,
    private val customBackground: Bitmap?,
    val style: VideoStyle,
    private val durationMs: Long,
    private val frames: List<FloatArray>,
    bass: FloatArray,
    /** Громкость частотных полос по кадрам (дБ) и их частоты — для «танца» обложки ([CoverDance]). */
    private val bands: List<FloatArray> = emptyList(),
    private val bandHz: FloatArray = FloatArray(0),
    private val fps: Int,
    /** Для превью: разбор звука короткий и повторяется по кругу. */
    private val loop: Boolean = false,
    /** Текст песни (показывается в раскладке «слева», только строки с привязкой ко времени). */
    lyrics: List<KaraokeLine> = emptyList(),
    /** С какого места песни начинается видео (мс) — чтобы текст шёл вовремя. */
    private val lyricsOffsetMs: Long = 0,
) {
    /** Карточка 16:9 в середине кадра ([VideoStyle.isFramed]). */
    val framed: Boolean = style.isFramed

    /** Размер готового видео. */
    val frameWidth = style.format.width
    val frameHeight = style.format.height

    /** Размер карточки (всё, кроме копии вокруг неё, рисуется в этих координатах). */
    val width = if (framed) VideoFormat.HORIZONTAL.width else frameWidth
    val height = if (framed) VideoFormat.HORIZONTAL.height else frameHeight
    private val vertical = height > width

    /** Где карточка в кадре: точка карточки (x, y) → (x·[cardScale], [cardTop] + y·[cardScale]). */
    val cardScale: Float = if (framed) frameWidth.toFloat() / width else 1f
    val cardTop: Float = if (framed) (frameHeight - height * cardScale) / 2f else 0f
    fun frameX(x: Float): Float = x * cardScale
    fun frameY(y: Float): Float = cardTop + y * cardScale

    /** Увеличенная копия карточки вокруг неё: заполняет кадр по высоте, середина — посередине. */
    private val copyScale: Float = frameHeight.toFloat() / height
    private val copyLeft: Float = (frameWidth - width * copyScale) / 2f

    /** Главный цвет обложки и второй цвет для градиентов. */
    private val accent = accentColor(artwork)
    private val secondary = shiftHue(accent, 48f)

    // ---------- Раскладка ----------

    private val hasCover = style.cover != CoverShape.NONE

    /** Полоски кольцом вокруг круглой обложки (вместо полосы внизу). */
    private val ringMode = style.ringBars

    /** Ползунок «Размер обложки»: 0 → ×0,5, середина → как раньше, 1 → ×1,5. */
    private val coverFactor = 0.5f + style.coverSize.coerceIn(0f, 1f)

    /** Обложка слева половинкой (её середина — на левом краю кадра), справа — подписи, текст песни и полоса. */
    private val sideMode = style.sideLayout

    /** Обложка слева целиком; под ней полоса, название и исполнитель (как в Apple Music). */
    private val leftMode = style.leftLayout

    /** Текст песни — колонкой справа от обложки. */
    private val columnMode = sideMode || leftMode

    /** Строки текста с привязкой ко времени: текст без времени в видео не показываем — он шёл бы невпопад. */
    private val lyricLines: List<KaraokeLine> =
        if (columnMode) lyrics.filter { it.timeMs != null }.sortedBy { it.timeMs } else emptyList()

    /** Есть ли текст песни в кадре. */
    val hasLyrics: Boolean = lyricLines.any { it.text.isNotBlank() }

    /** Сторона блока обложки (вместе с кольцом) в раскладке «слева». */
    private val sideBlock: Int = if (sideMode) {
        val normal = min(height * SIDE_COVER_HEIGHT, width * if (vertical) SIDE_COVER_VERTICAL else SIDE_COVER_WIDE)
        // Видимая половинка не шире 60 % кадра — справа остаётся место для текста.
        val biggest = min(height * 0.98f, 2f * (width * 0.6f - SIDE_GAP))
        (normal * coverFactor).coerceIn(MIN_COVER.toFloat(), biggest).roundToInt()
    } else {
        0
    }

    /** Отступ сверху и снизу для подписей и полосы в раскладке «слева». */
    private val sideMargin = if (vertical) 220 else 90

    /** Раскладка «слева целиком»: отступ от левого края и сторона обложки. */
    private val leftMargin: Int = if (leftMode) (width * LEFT_MARGIN).roundToInt() else 0
    private val leftCover: Int = if (leftMode) {
        val wide = width * if (vertical) LEFT_COVER_VERTICAL else LEFT_COVER_WIDE
        // Под обложкой — полоса, название и исполнитель: им нужно примерно 30 % её высоты.
        val tall = (height * (1f - 2f * LEFT_VERTICAL_MARGIN)) / 1.3f
        val biggest = min(width * 0.5f, tall * 1.4f)
        (min(wide, tall) * coverFactor).coerceIn(min(MIN_COVER.toFloat(), biggest), biggest).roundToInt()
    } else {
        0
    }

    private val contentLeft: Int = when {
        leftMode -> leftMargin + leftCover + (width * LEFT_GAP).roundToInt()
        sideMode -> sideBlock / 2 + SIDE_GAP
        else -> (width - min(width - 2 * SIDE, MAX_CONTENT)) / 2
    }
    private val contentWidth: Int = when {
        leftMode -> width - contentLeft - SIDE_RIGHT
        sideMode -> width - contentLeft - SIDE_RIGHT
        else -> min(width - 2 * SIDE, MAX_CONTENT)
    }

    /** Ширина подписей и полосы: в раскладке «слева целиком» — ширина обложки. */
    private val textWidth: Int = if (leftMode) leftCover else contentWidth
    private val stripWidth: Int = if (leftMode) leftCover else contentWidth

    /** Подписи по левому краю колонки (в раскладке «слева», если текст не по центру). */
    private val alignLeft = sideMode && !style.lyrics.center

    // В раскладке «слева целиком» подписи — по размеру обложки (мельче, как под обложкой в плеере).
    private val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = if (leftMode) (leftCover * 0.075f).coerceIn(28f, 64f) else 64f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    private val artistPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB3FFFFFF.toInt()
        textSize = if (leftMode) (leftCover * 0.056f).coerceIn(22f, 44f) else 44f
    }
    private val timePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xB3FFFFFF.toInt()
        textSize = if (leftMode) (leftCover * 0.045f).coerceIn(18f, 34f) else 34f
    }
    private val titleLayout = text(title.ifBlank { "—" }, titlePaint, maxLines = if (vertical) 2 else 1)
    private val artistLayout = text(artist.ifBlank { " " }, artistPaint, maxLines = 1)

    /** Тонкая линия, а время — по краям от неё в одной строке (раскладка «слева целиком»). */
    private val inlineTime = leftMode && style.bars == BarsStyle.LINE && !ringMode

    private val barsHeight = when {
        ringMode -> 0
        style.bars == BarsStyle.LINE -> if (leftMode) (timePaint.textSize * 1.4f).roundToInt() else 40
        leftMode -> (leftCover * 0.22f).roundToInt().coerceAtLeast(60)
        vertical -> 220
        else -> 150
    }
    private val stripHeight = when {
        ringMode -> if (style.showTime) TIME_ROW else 0
        inlineTime -> barsHeight
        else -> barsHeight + if (style.showTime) TIME_GAP + TIME_ROW else 0
    }

    /** Есть ли полоса внизу (в режиме кольца — только время, если оно включено). */
    val hasStrip: Boolean = stripHeight > 0
    private val textHeight = if (style.showText) titleLayout.height + GAP_TITLE + artistLayout.height else 0

    /** Сторона квадрата под обложку; в режиме кольца — обложка вместе с кольцом полосок. */
    private val blockSize: Int = if (!hasCover) {
        0
    } else if (sideMode) {
        sideBlock
    } else if (leftMode) {
        leftCover
    } else {
        val margin = if (vertical) 160 else 70
        var other = 0
        if (style.showText) other += textHeight + GAP_COVER
        if (hasStrip) other += stripHeight + if (style.showText) GAP_TEXT else GAP_COVER
        val biggest = if (ringMode) min(MAX_RING_BLOCK, contentWidth) else min(MAX_COVER, contentWidth)
        val normal = (height - 2 * margin - other).coerceIn(MIN_COVER, biggest)
        // Больше обычного — пока хватает места по ширине и по высоте (с отступом 40 сверху и снизу).
        val room = min(if (ringMode) width else contentWidth, height - 2 * MIN_MARGIN - other)
        (normal * coverFactor).roundToInt().coerceIn(min(MIN_COVER / 2, room), max(normal, room))
    }

    /** Размер самой обложки (или пластинки). */
    private val coverSize: Int =
        if (ringMode) (blockSize / (1f + 2f * (RING_GAP + RING_DEPTH))).roundToInt() else blockSize

    private val blockTop: Int
    private val titleTop: Int
    private val artistTop: Int

    /** Верх полосы длительности (в пикселях кадра). */
    val stripTop: Int

    init {
        if (leftMode) {
            // Сверху вниз: обложка, полоса, название, исполнитель — всё вместе по центру по высоте.
            val gap = (leftCover * LEFT_INFO_GAP).roundToInt()
            var total = blockSize
            if (hasStrip) total += gap + stripHeight
            if (style.showText) total += gap + textHeight
            blockTop = (height - total) / 2
            var y = blockTop + blockSize
            if (hasStrip) y += gap
            stripTop = y
            if (hasStrip) y += stripHeight
            titleTop = y + gap
            artistTop = titleTop + titleLayout.height + GAP_TITLE
        } else if (sideMode) {
            blockTop = (height - blockSize) / 2
            if (hasLyrics) {
                // Подписи — сверху, полоса — снизу, текст песни — между ними.
                titleTop = sideMargin
                stripTop = height - sideMargin - stripHeight
            } else {
                var total = if (style.showText) textHeight else 0
                if (hasStrip) total += (if (style.showText) GAP_TEXT else 0) + stripHeight
                titleTop = (height - total) / 2
                stripTop = titleTop + if (style.showText) textHeight + GAP_TEXT else 0
            }
            artistTop = titleTop + titleLayout.height + GAP_TITLE
        } else {
            val textGap = if (hasCover) GAP_COVER else 0
            val stripGap = if (style.showText) GAP_TEXT else textGap
            var total = blockSize
            if (style.showText) total += textGap + textHeight
            if (hasStrip) total += stripGap + stripHeight
            var y = (height - total) / 2
            blockTop = y
            y += blockSize
            if (style.showText) y += textGap
            titleTop = y
            artistTop = y + titleLayout.height + GAP_TITLE
            if (style.showText) y += textHeight
            if (hasStrip) y += stripGap
            stripTop = y
        }
    }

    /** Середина обложки по горизонтали: посередине кадра или на левом краю (видна половинка). */
    val coverCenterX: Float = when {
        sideMode -> 0f
        leftMode -> leftMargin + blockSize / 2f
        else -> width / 2f
    }

    private val coverRect = RectF(
        coverCenterX - coverSize / 2f, blockTop + (blockSize - coverSize) / 2f,
        coverCenterX + coverSize / 2f, blockTop + (blockSize + coverSize) / 2f,
    )

    /** Середина обложки по вертикали (для слоя с пластинкой). */
    val coverCenterY: Float get() = coverRect.centerY()

    // ---------- Бас и движение фона ----------

    private val particleSettings = style.particles
    private val hasParticles = particleSettings.kind != ParticleKind.NONE

    /** Сила баса, ещё сильнее сглаженная: фон «дышит», а частицы ускоряются плавно, без рывков. */
    private val slowBass: FloatArray =
        if (style.has(VideoEffect.BREATH) || (hasParticles && particleSettings.followBass)) slow(bass) else FloatArray(0)

    /** Сколько «лишнего» времени частицы набрали от баса к началу каждого кадра (секунды). */
    private val boostPrefix: FloatArray = if (hasParticles && particleSettings.followBass) {
        FloatArray(slowBass.size + 1).also { p ->
            for (i in slowBass.indices) p[i + 1] = p[i] + slowBass[i] * PARTICLE_BOOST / fps
        }
    } else {
        FloatArray(0)
    }

    /** Двигается ли фон вообще (если нет — эффект масштаба не нужен). */
    val backgroundMoves: Boolean = style.has(VideoEffect.DRIFT) || style.has(VideoEffect.BREATH)

    /** Во сколько раз увеличить фон в момент [timeUs] (не меньше 1 — без чёрных краёв). */
    fun backgroundScale(timeUs: Long): Float {
        var scale = 1f
        if (style.has(VideoEffect.DRIFT) && durationMs > 0) {
            val progress = (timeUs / 1000f / durationMs).coerceIn(0f, 1f)
            scale += DRIFT_ZOOM * progress
        }
        if (style.has(VideoEffect.BREATH)) scale += BREATH_ZOOM * valueAt(slowBass, timeUs)
        return scale
    }

    // ---------- Фон ----------

    fun drawBackground(): Bitmap {
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        if (style.has(VideoEffect.BLACK_WHITE)) {
            paint.colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
        }
        when (style.background) {
            BackgroundKind.COVER ->
                if (artwork != null) drawPicture(canvas, artwork, frameCrop(artwork, squareFirst = true), paint) else drawGradient(canvas, paint)
            BackgroundKind.GRADIENT -> drawGradient(canvas, paint)
            BackgroundKind.COLOR -> {
                paint.color = style.backgroundColor
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
            BackgroundKind.CUSTOM_GRADIENT -> drawUserGradient(canvas, paint)
            BackgroundKind.BLACK -> canvas.drawColor(BLACK)
            // Видео ляжет под этот слой; здесь только рисунок пальцем (если есть).
            BackgroundKind.VIDEO -> Unit
            // Переливы рисуются отдельным слоем на каждый кадр ([flowLayer]); здесь — тёмная основа.
            BackgroundKind.FLOW -> canvas.drawColor(darken(flowColors[0], FLOW_BASE))
            BackgroundKind.CUSTOM -> {
                val image = customBackground ?: artwork
                if (image != null) {
                    val own = image === customBackground
                    drawPicture(canvas, image, frameCrop(image, squareFirst = !own, edges = own), paint)
                } else {
                    drawGradient(canvas, paint)
                }
            }
        }
        if (!style.drawing.isEmpty) {
            val layer = drawingLayer()
            paint.color = Color.WHITE
            canvas.drawBitmap(layer, 0f, 0f, paint)
            layer.recycle()
        }
        return bitmap
    }

    // ---------- Переливы обложки (живой фон) ----------

    /** Цвета обложки для переливов: самые заметные оттенки. */
    private val flowColors: IntArray = paletteOf(artwork, accent, secondary)

    /** Фон «Переливы»: мягкие цветные пятна медленно плывут. Слой маленький — растягивается в [FLOW_SCALE] раз. */
    val flowLayer: Bitmap? = if (style.background == BackgroundKind.FLOW) {
        Bitmap.createBitmap(max(8, width / FLOW_SCALE), max(8, height / FLOW_SCALE), Bitmap.Config.ARGB_8888)
    } else {
        null
    }
    private val flowCanvas: Canvas? = flowLayer?.let { Canvas(it) }
    private val flowPaintBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        if (this@VideoCard.style.has(VideoEffect.BLACK_WHITE)) colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    }
    private var drawnFlowFrame = -1

    /** Во сколько раз растянуть слой переливов на кадр. */
    val flowScale: Float get() = width.toFloat() / (flowLayer?.width ?: width)

    fun drawFlowBackground(timeUs: Long) {
        val layer = flowLayer ?: return
        val canvas = flowCanvas ?: return
        val frame = frameAt(timeUs)
        if (frame == drawnFlowFrame) return
        drawnFlowFrame = frame
        val w = layer.width.toFloat()
        val h = layer.height.toFloat()
        val sec = timeUs / 1_000_000f
        val twoPi = 2f * PI.toFloat()
        flowPaintBg.shader = null
        flowPaintBg.color = darken(flowColors[0], FLOW_BASE)
        canvas.drawRect(0f, 0f, w, h, flowPaintBg)
        val big = max(w, h)
        for (k in 0 until FLOW_BLOBS) {
            val color = flowColors[k % flowColors.size]
            // У каждого пятна свой медленный путь (20–40 с на круг).
            val px = FLOW_PERIODS[k % FLOW_PERIODS.size]
            val py = FLOW_PERIODS[(k + 2) % FLOW_PERIODS.size] * 1.13f
            val cx = w * (0.5f + 0.42f * sin(sec * twoPi / px + k * 1.7f))
            val cy = h * (0.5f + 0.42f * cos(sec * twoPi / py + k * 2.3f))
            val r = big * (0.55f + 0.12f * sin(sec * twoPi / (px * 0.7f) + k))
            flowPaintBg.shader = RadialGradient(
                cx, cy, r,
                intArrayOf(color and 0x00FFFFFF or 0xE8000000.toInt(), color and 0x00FFFFFF or 0x80000000.toInt(), color and 0x00FFFFFF),
                floatArrayOf(0f, 0.5f, 1f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawRect(0f, 0f, w, h, flowPaintBg)
        }
        flowPaintBg.shader = null
        // Немного темнее — чтобы текст и обложка читались (ползунок «Затемнение»).
        val dim = (style.dim.coerceIn(0f, 1f) * 0.6f * 255).roundToInt()
        if (dim > 0) canvas.drawColor(Color.argb(dim, 0, 0, 0))
    }

    /** Фон — своё видео: оно лежит под остальными слоями, а [drawBackground] прозрачный. */
    val videoBackground: Boolean get() = style.background == BackgroundKind.VIDEO

    /** Размытие фона по Гауссу (сигма в точках кадра) — как у картинки. */
    val backgroundBlurSigma: Float
        get() {
            val amount = style.blur.coerceIn(0f, 1f)
            return amount * amount * MAX_BLUR * max(width, height)
        }

    /** Затемнение фона: 0 — нет, 1 — чёрный. */
    val backgroundDim: Float get() = style.dim.coerceIn(0f, 1f) * MAX_DIM

    /** Градиент из выбранных цветов. */
    private fun drawUserGradient(canvas: Canvas, paint: Paint) {
        val w = width.toFloat()
        val h = height.toFloat()
        val from = style.gradientFrom
        val to = style.gradientTo
        paint.shader = when (style.gradientDirection) {
            GradientDirection.VERTICAL -> LinearGradient(0f, 0f, 0f, h, from, to, Shader.TileMode.CLAMP)
            GradientDirection.HORIZONTAL -> LinearGradient(0f, 0f, w, 0f, from, to, Shader.TileMode.CLAMP)
            GradientDirection.DIAGONAL -> LinearGradient(0f, 0f, w, h, from, to, Shader.TileMode.CLAMP)
            GradientDirection.RADIAL -> RadialGradient(w / 2f, h / 2f, hypot(w, h) / 2f, from, to, Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, w, h, paint)
        paint.shader = null
    }

    /** Рисунок пальцем на прозрачном слое; размытие — ползунком «Размытие рисунка». */
    private fun drawingLayer(): Bitmap {
        val layer = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        DrawingPainter.draw(Canvas(layer), style.drawing, width.toFloat(), height.toFloat())
        val amount = style.drawingBlur.coerceIn(0f, 1f)
        val sigma = amount * amount * MAX_DRAWING_BLUR * min(width, height)
        if (sigma < 0.5f) return layer
        // Как и фон: размываем уменьшенную копию и плавно растягиваем обратно.
        val factor = max(1f, sigma / WORK_SIGMA)
        val w = max(8, (width / factor).roundToInt())
        val h = max(8, (height / factor).roundToInt())
        val small = resize(layer, Rect(0, 0, width, height), w, h)
        if (small !== layer) layer.recycle()
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        small.recycle()
        ImageMath.boxBlurWithAlpha(pixels, w, h, ImageMath.boxRadius(sigma / factor))
        var current = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        while (current.width * 2 < width && current.height * 2 < height) {
            val next = Bitmap.createScaledBitmap(current, current.width * 2, current.height * 2, true)
            if (next !== current) current.recycle()
            current = next
        }
        val result = Bitmap.createScaledBitmap(current, width, height, true)
        if (result !== current) current.recycle()
        return result
    }

    /** Картинка на весь кадр: размытая и затемнённая настолько, насколько выбрано. */
    private fun drawPicture(canvas: Canvas, image: Bitmap, crop: Rect, paint: Paint) {
        val picture = backgroundPicture(image, crop)
        canvas.drawBitmap(picture, null, Rect(0, 0, width, height), paint)
        if (picture !== image) picture.recycle()
        val dim = (style.dim.coerceIn(0f, 1f) * MAX_DIM * 255).roundToInt()
        canvas.drawColor(Color.argb(dim, 0, 0, 0))
    }

    /**
     * Часть картинки [crop] размером с кадр. Размытие — как по Гауссу: картинка уменьшается
     * (сильное размытие маленькой картинки — то же, что слабое большой, но в разы быстрее),
     * размывается и плавно растягивается обратно.
     */
    private fun backgroundPicture(image: Bitmap, crop: Rect): Bitmap {
        val amount = style.blur.coerceIn(0f, 1f)
        val sigma = amount * amount * MAX_BLUR * max(width, height)
        if (sigma < 0.5f) return resize(image, crop, width, height)
        val factor = max(1f, sigma / WORK_SIGMA)
        val w = max(8, (width / factor).roundToInt())
        val h = max(8, (height / factor).roundToInt())
        val small = resize(image, crop, w, h)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== image) small.recycle()
        ImageMath.boxBlur(pixels, w, h, ImageMath.boxRadius(sigma / factor))
        var current = Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
        while (current.width * 2 < width && current.height * 2 < height) {
            val next = Bitmap.createScaledBitmap(current, current.width * 2, current.height * 2, true)
            if (next !== current) current.recycle()
            current = next
        }
        val result = Bitmap.createScaledBitmap(current, width, height, true)
        if (result !== current) current.recycle()
        return result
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

        if (hasCover && !pulsing) drawCover(canvas, coverRect)

        if (style.showText && !pulsing) drawText(canvas, textLeft, titleTop.toFloat())
        return bitmap
    }

    /** Левый край подписей: под обложкой или в колонке. */
    private val textLeft: Float get() = if (leftMode) coverCenterX - textWidth / 2f else contentLeft.toFloat()

    /** Название и исполнитель; верх названия — в ([x], [y]). */
    private fun drawText(canvas: Canvas, x: Float, y: Float) {
        canvas.save()
        canvas.translate(x, y)
        titleLayout.draw(canvas)
        canvas.restore()
        canvas.save()
        canvas.translate(x, y + (artistTop - titleTop))
        artistLayout.draw(canvas)
        canvas.restore()
    }

    /** Свечение или тень и сама обложка (у пластинки — только свечение: она рисуется отдельно) в [rect]. */
    private fun drawCover(canvas: Canvas, rect: RectF) {
        val side = rect.width()
        val round = style.cover == CoverShape.CIRCLE || style.cover == CoverShape.VINYL
        val corner = when (style.cover) {
            CoverShape.ROUNDED -> side * 0.05f
            else -> 0f
        }
        if (style.has(VideoEffect.GLOW)) {
            val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = accent
                alpha = 170
                maskFilter = BlurMaskFilter(side * 0.16f, BlurMaskFilter.Blur.NORMAL)
            }
            val r = RectF(rect).apply { inset(-side * 0.03f, -side * 0.03f) }
            if (round) canvas.drawOval(r, glow) else canvas.drawRoundRect(r, corner, corner, glow)
        } else {
            val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.BLACK
                setShadowLayer(48f, 0f, 16f, 0x99000000.toInt())
            }
            if (round) canvas.drawOval(rect, shadow) else canvas.drawRoundRect(rect, corner, corner, shadow)
        }
        if (style.cover != CoverShape.VINYL) {
            canvas.save()
            canvas.clipPath(
                Path().apply {
                    if (round) addOval(rect, Path.Direction.CW) else addRoundRect(rect, corner, corner, Path.Direction.CW)
                },
            )
            drawArtwork(canvas, rect)
            canvas.restore()
        }
    }

    /** Обложка, заранее уменьшенная ровно до нужного размера (в несколько шагов — так она чёткая). */
    private val scaledArtwork = HashMap<Int, Bitmap>()

    private fun drawArtwork(canvas: Canvas, rect: RectF) {
        if (artwork != null) {
            val side = max(1, rect.width().roundToInt())
            val art = scaledArtwork.getOrPut(side) { resize(artwork, centerCrop(artwork), side, side) }
            canvas.drawBitmap(art, null, rect, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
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

    /**
     * Радиус обложки в середине пластинки (доля радиуса пластинки) по ползунку «Толщина пластинки»:
     * 0 — обложка почти во всю пластинку (узкий ободок), середина — как раньше, 1 — маленькая обложка.
     */
    private val vinylLabel: Float = style.vinylThickness.coerceIn(0f, 1f).let { t ->
        if (t <= 0.5f) 0.86f + (0.36f - 0.86f) * t * 2f else 0.36f + (0.14f - 0.36f) * (t - 0.5f) * 2f
    }

    /** Пластинка с обложкой в середине (только для [CoverShape.VINYL]); крутится целиком. */
    val vinyl: Bitmap? = if (style.cover == CoverShape.VINYL && coverSize > 0) drawVinyl() else null

    /** Угол поворота пластинки по часовой стрелке в момент [timeUs]. */
    fun vinylAngle(timeUs: Long): Float = (timeUs / 1_000_000f * 360f / vinylTurnSeconds) % 360f

    /** Секунд на оборот: ползунок «Скорость вращения» (середина — 8 с, края — в 4 раза медленнее/быстрее). */
    private val vinylTurnSeconds = VINYL_TURN_SECONDS / ParticleField.scaleFor(style.vinylSpeed, 4f)

    // ---------- Обложка танцует под музыку ----------

    /** Обложка (и подписи) не в общем слое, а отдельно — чтобы прыгать под музыку. */
    private val pulsing = hasCover && style.pulsing

    /** Прыжки под каждый выбранный инструмент ([CoverDance]) и их сила. */
    private val dances: List<Pair<Float, FloatArray>> = if (pulsing) {
        PulseSource.entries.mapNotNull { source ->
            val strength = style.pulses[source]?.takeIf { it > 0.01f } ?: return@mapNotNull null
            strength to CoverDance.track(bands, bandHz, source.fromHz, source.toHz, fps, loop, style.pulseSmooth)
        }
    } else {
        emptyList()
    }

    /** Во сколько раз увеличить обложку в момент [timeUs] (1 — обычный размер). */
    fun coverScale(timeUs: Long): Float {
        if (dances.isEmpty()) return 1f
        var extra = 0f
        // Энергичность: 0 → ×0,25, середина → ×1 (как раньше), 1 → ×1,75.
        val energy = 0.25f + 1.5f * style.pulseEnergy
        for ((strength, curve) in dances) extra += strength * energy * MAX_PULSE * curveAt(curve, timeUs)
        return (1f + extra).coerceIn(MIN_COVER_SCALE, MAX_COVER_SCALE)
    }

    /** Обложка со свечением/тенью отдельным слоем (только если она прыгает под музыку). */
    val coverLayer: Bitmap? = if (pulsing) {
        val side = (coverSize * COVER_LAYER).roundToInt()
        Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { bitmap ->
            val inset = (side - coverSize) / 2f
            drawCover(Canvas(bitmap), RectF(inset, inset, inset + coverSize, inset + coverSize))
        }
    } else {
        null
    }

    /** Название и исполнитель отдельным слоем — поверх прыгающей обложки (только если она прыгает). */
    val textLayer: Bitmap? = if (pulsing && style.showText) {
        Bitmap.createBitmap(textWidth, max(1, textHeight), Bitmap.Config.ARGB_8888).also { drawText(Canvas(it), 0f, 0f) }
    } else {
        null
    }

    /** Середина слоя с подписями (в пикселях кадра). */
    val textCenterY: Float get() = titleTop + textHeight / 2f
    val textCenterX: Float get() = textLeft + textWidth / 2f

    /**
     * Неподвижный «скелет» кадра — карточка [card] вместе с обложкой, пластинкой и подписями
     * (если они отдельными слоями): подсказка, где что, когда рисуешь пальцем.
     */
    fun drawGuide(card: Bitmap): Bitmap {
        if (coverLayer == null && vinyl == null && textLayer == null) return card
        val out = card.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        coverLayer?.let { canvas.drawBitmap(it, coverCenterX - it.width / 2f, coverCenterY - it.height / 2f, layerPaint) }
        vinyl?.let { canvas.drawBitmap(it, coverCenterX - it.width / 2f, coverCenterY - it.height / 2f, layerPaint) }
        textLayer?.let { canvas.drawBitmap(it, textLeft, titleTop.toFloat(), layerPaint) }
        return out
    }

    // ---------- Лучи вокруг круглой обложки ----------

    private val raysMode = style.showRays && hasCover

    /** Слой с лучами: квадрат во всю ширину (или высоту) кадра, середина — на обложке. */
    val raysLayer: Bitmap? = if (raysMode) min(width, height).let { Bitmap.createBitmap(it, it, Bitmap.Config.ARGB_8888) } else null
    private val raysCanvas: Canvas? = raysLayer?.let { Canvas(it) }
    private var drawnRaysFrame = -1
    private val raysJitter = Random(7).let { r -> FloatArray(RAYS) { 0.35f + 0.65f * r.nextFloat() } }
    private val raysPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 3.5f
        color = this@VideoCard.style.raysColor
    }
    private val raysLines = FloatArray(RAYS * 4)

    /** Лучи: от края обложки наружу, на громких местах — очень длинные, у каждого своя длина. */
    fun drawRays(timeUs: Long) {
        val canvas = raysCanvas ?: return
        val frame = frameAt(timeUs)
        if (frame == drawnRaysFrame) return
        drawnRaysFrame = frame
        val layer = raysLayer ?: return
        layer.eraseColor(Color.TRANSPARENT)
        val levels = levelsAt(frame)
        val c = layer.width / 2f
        val inner = coverSize / 2f * coverScale(timeUs) + coverSize * 0.02f
        val reach = (c - inner - 6f).coerceAtLeast(0f) * (0.2f + 0.8f * style.raysHeight)
        // Чем выше ползунок, тем сильнее разница между тихим и громким.
        val power = 1.3f + style.raysHeight
        for (k in 0 until RAYS) {
            val a = (k + 0.5f) / RAYS
            val theta = a * 2f * PI.toFloat()
            val dx = sin(theta)
            val dy = -cos(theta)
            val level = ringLevel(levels, a).coerceIn(0f, 1f)
            val length = 4f + reach * Math.pow(level.toDouble(), power.toDouble()).toFloat() * raysJitter[k]
            raysLines[k * 4] = c + dx * inner
            raysLines[k * 4 + 1] = c + dy * inner
            raysLines[k * 4 + 2] = c + dx * (inner + length)
            raysLines[k * 4 + 3] = c + dy * (inner + length)
        }
        canvas.drawLines(raysLines, raysPaint)
    }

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
        var r = c * (vinylLabel + 0.02f)
        var i = 0
        while (r < c * 0.97f) {
            paint.color = if (i % 3 == 0) 0x30FFFFFF else 0x14FFFFFF
            canvas.drawCircle(c, c, r, paint)
            r += 5f
            i++
        }
        paint.style = Paint.Style.FILL
        // Обложка — «яблоко» в середине.
        val label = RectF(c - c * vinylLabel, c - c * vinylLabel, c + c * vinylLabel, c + c * vinylLabel)
        canvas.save()
        canvas.clipPath(Path().apply { addOval(label, Path.Direction.CW) })
        drawArtwork(canvas, label)
        canvas.restore()
        paint.color = BLACK
        canvas.drawCircle(c, c, c * 0.035f, paint)
        return bitmap
    }

    // ---------- Полоса длительности ----------

    /**
     * Сколько места над полосой могут занять полоски, которые выпрыгивают выше обычного
     * («Сила» больше ×1 или сила частоты больше 100 %): до подписи над полосой (или до обложки).
     */
    private val stripLift: Int = if (ringMode || style.bars == BarsStyle.LINE || !hasStrip || leftMode) {
        0
    } else if (hasLyrics) {
        // Над полосой — текст песни: полоски выпрыгивают не так высоко.
        barsHeight / 2
    } else {
        val ceiling = when {
            style.showText -> artistTop + artistLayout.height + LIFT_GAP
            hasCover && !sideMode -> (coverRect.bottom + LIFT_GAP).roundToInt()
            else -> stripTop - barsHeight
        }
        (stripTop - ceiling).coerceAtLeast(0)
    }

    /** До какой высоты (в долях обычной) могут допрыгнуть полоски. */
    private val barsReach: Float = 1f + stripLift / max(1f, barsHeight - MIN_BAR)

    /** Общая «Сила» полосок (×0,25..×4, середина ползунка — ×1). */
    private val barsStrength: Float = ParticleField.scaleFor(style.barsStrength, 4f)

    /** Полоса с полосками и временем (сверху — запас для высоких полосок); перерисовывается каждый кадр. */
    val strip: Bitmap = Bitmap.createBitmap(stripWidth + 2 * STRIP_PAD, max(1, stripHeight + stripLift), Bitmap.Config.ARGB_8888)
    private val stripCanvas = Canvas(strip)
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val barRect = RectF()
    private val wavePath = Path()
    private var drawnStripFrame = -1

    /** Верх слоя полосы (с запасом для высоких полосок) и его середина — в пикселях кадра. */
    val stripLayerTop: Int get() = stripTop - stripLift
    val stripCenterY: Float get() = stripLayerTop + (stripHeight + stripLift) / 2f
    val stripCenterX: Float get() = if (leftMode) coverCenterX else contentLeft + contentWidth / 2f

    private val gradientShader: Shader? = if (style.barsColor == BarsColor.GRADIENT) {
        LinearGradient(
            STRIP_PAD.toFloat(), 0f, (STRIP_PAD + stripWidth).toFloat(), 0f,
            intArrayOf(accent, secondary, accent), null, Shader.TileMode.CLAMP,
        )
    } else {
        null
    }

    /** Сила каждой полоски (бас сильнее, голос слабее и т.п.); null — все как есть. */
    private val barGains: FloatArray? =
        if (style.gains == BandGains()) null else style.gains.forBars(frames.firstOrNull()?.size ?: DEFAULT_BARS, mirrored = true)

    /** Высота полоски [i] с учётом силы по частотам. */
    private fun levelOf(levels: FloatArray?, i: Int): Float {
        val raw = levels?.getOrNull(i) ?: return 0f
        val gain = barGains?.getOrNull(i) ?: return raw
        return BandGains.apply(raw, gain)
    }

    private fun levelsAt(frame: Int): FloatArray? = when {
        barFrames.isEmpty() -> null
        loop -> barFrames[frame % barFrames.size]
        else -> barFrames[frame.coerceIn(0, barFrames.size - 1)]
    }

    /** Полоски с учётом «Скорости»: на максимуме — как есть, ниже — плавнее (быстро растут, медленно опускаются). */
    private val barFrames: List<FloatArray> = if (style.barsSpeed >= 0.99f || frames.isEmpty()) {
        frames
    } else {
        val slowness = (1f - style.barsSpeed.coerceIn(0f, 1f))
        val releaseMs = 700f * slowness * slowness + 20f
        val attackMs = releaseMs / 4f
        val up = 1f - exp(-1000f / fps / attackMs)
        val down = 1f - exp(-1000f / fps / releaseMs)
        val v = FloatArray(frames[0].size)
        frames.map { f ->
            FloatArray(f.size) { i ->
                if (i < v.size) {
                    v[i] += (f[i] - v[i]) * if (f[i] > v[i]) up else down
                    v[i]
                } else {
                    f[i]
                }
            }
        }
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
                barPaint.shader = if (ringMode) ringShader else gradientShader
            }
            BarsColor.CUSTOM -> {
                barPaint.shader = null
                barPaint.color = style.barsCustomColor
            }
        }
        barPaint.alpha = alpha
    }

    fun drawStrip(timeUs: Long) {
        val frame = frameAt(timeUs)
        if (frame == drawnStripFrame) return
        drawnStripFrame = frame
        val levels = levelsAt(frame)
        val canvas = stripCanvas
        strip.eraseColor(Color.TRANSPARENT)
        if (ringMode) {
            // Полоски — вокруг обложки; здесь только время.
            if (style.showTime) {
                timePaint.textAlign = Paint.Align.CENTER
                val text = formatTime(timeUs / 1000) + "  /  " + formatTime(durationMs)
                canvas.drawText(text, strip.width / 2f, timePaint.textSize + 4f, timePaint)
            }
            return
        }

        // Над полосками — запас для тех, что выпрыгивают выше обычного.
        canvas.save()
        canvas.translate(0f, stripLift.toFloat())
        val heights = barHeights(levels)
        val progress = if (durationMs > 0) (timeUs / 1000f / durationMs).coerceIn(0f, 1f) else 0f
        val left = STRIP_PAD.toFloat()
        val right = left + stripWidth
        val playedX = left + stripWidth * progress
        val phase = (timeUs / 1_000_000f * 2f * PI.toFloat() * WAVE_SPEED)

        if (inlineTime) {
            // «0:17 ━━━━──── 3:20»: время по краям, между ними тонкая линия.
            val baseline = barsHeight / 2f + timePaint.textSize * 0.36f
            val total = formatTime(durationMs)
            val slot = timePaint.measureText(if (total.length > 4) total else "00:00") + timePaint.textSize * 0.6f
            if (style.showTime) {
                timePaint.textAlign = Paint.Align.LEFT
                canvas.drawText(formatTime(timeUs / 1000), left, baseline, timePaint)
                timePaint.textAlign = Paint.Align.RIGHT
                canvas.drawText(total, right, baseline, timePaint)
            }
            val l = if (style.showTime) left + slot else left
            val r = if (style.showTime) right - slot else right
            drawThinLine(canvas, l, r, l + (r - l) * progress)
            canvas.restore()
            return
        }

        if (style.bars == BarsStyle.LINE) {
            drawLine(canvas, left, right, playedX)
        } else {
            // Ещё не сыгранное — полупрозрачное, сыгранное — яркое (граница идёт плавно).
            val top = -stripLift.toFloat()
            canvas.save()
            canvas.clipRect(playedX, top, strip.width.toFloat(), barsHeight.toFloat())
            setBarPaint(played = false)
            drawLevels(canvas, heights, phase)
            canvas.restore()
            canvas.save()
            canvas.clipRect(0f, top, playedX, barsHeight.toFloat())
            setBarPaint(played = true)
            drawLevels(canvas, heights, phase)
            canvas.restore()
        }

        if (style.showTime) {
            val baseline = barsHeight + TIME_GAP + timePaint.textSize
            timePaint.textAlign = Paint.Align.LEFT
            canvas.drawText(formatTime(timeUs / 1000), left, baseline, timePaint)
            timePaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(formatTime(durationMs), right, baseline, timePaint)
        }
        canvas.restore()
    }

    private var heightBuffer = FloatArray(0)

    /** Высоты полосок в долях обычной (громкие при большой «Силе» — выше 1, до [barsReach]). */
    private fun barHeights(levels: FloatArray?): FloatArray {
        val count = levels?.size ?: DEFAULT_BARS
        if (heightBuffer.size != count) heightBuffer = FloatArray(count)
        if (levels == null) {
            heightBuffer.fill(0f)
            return heightBuffer
        }
        return BarBoost.heights(levels, barGains, barsStrength, barsReach, heightBuffer)
    }

    /**
     * Полоски по высотам [heights] (1 — обычная высота полосы). Выше 1 полоска растёт только
     * вверх — в запас над полосой.
     */
    private fun drawLevels(canvas: Canvas, heights: FloatArray, phase: Float) {
        val count = heights.size
        val step = stripWidth.toFloat() / count
        val center = barsHeight / 2f
        val range = barsHeight - MIN_BAR
        fun level(i: Int): Float = heights[i]
        fun x(i: Int) = STRIP_PAD + i * step

        barPaint.style = Paint.Style.FILL
        when (style.bars) {
            BarsStyle.COLUMNS, BarsStyle.THIN -> {
                val w = if (style.bars == BarsStyle.THIN) max(3f, step * 0.26f) else step * 0.62f
                for (i in 0 until count) {
                    val l = level(i)
                    val h = MIN_BAR + min(l, 1f) * range
                    val above = max(l - 1f, 0f) * range
                    val left = x(i) + (step - w) / 2
                    barRect.set(left, center - h / 2 - above, left + w, center + h / 2)
                    canvas.drawRoundRect(barRect, w / 2, w / 2, barPaint)
                }
            }
            BarsStyle.EQUALIZER -> {
                val w = step * 0.62f
                for (i in 0 until count) {
                    val h = MIN_BAR + level(i) * range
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
                    val normal = min(n, maxDots)
                    val cx = x(i) + step / 2
                    // Снизу вверх: обычная стопка по центру, лишние точки — выше неё.
                    for (k in 0 until n) {
                        canvas.drawCircle(cx, center + ((normal - 1) / 2f - k) * gap, r, barPaint)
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
                while (px <= stripWidth) {
                    val pos = (px / step - 0.5f).coerceIn(0f, count - 1f)
                    val i = pos.toInt()
                    val a = level(i) + (level(min(i + 1, count - 1)) - level(i)) * (pos - i)
                    val wave = sin(2f * PI.toFloat() * px / WAVELENGTH + phase)
                    // Вверх волна может уйти в запас над полосой, вниз — не дальше обычного.
                    val size = if (wave < 0f) max(a, 0.04f) else min(max(a, 0.04f), 1f)
                    val y = center + size * amplitude * wave
                    if (px == 0f) wavePath.moveTo(STRIP_PAD + px, y) else wavePath.lineTo(STRIP_PAD + px, y)
                    px += 3f
                }
                canvas.drawPath(wavePath, barPaint)
                barPaint.style = Paint.Style.FILL
            }
            BarsStyle.LINE -> Unit
        }
    }

    /** Тонкая линия прогресса без кружка: сыгранное — ярко, остальное — полупрозрачно. */
    private fun drawThinLine(canvas: Canvas, left: Float, right: Float, playedX: Float) {
        val center = barsHeight / 2f
        val thickness = (timePaint.textSize * 0.28f).coerceAtLeast(4f)
        setBarPaint(played = false)
        barRect.set(left, center - thickness / 2, right, center + thickness / 2)
        canvas.drawRoundRect(barRect, thickness / 2, thickness / 2, barPaint)
        setBarPaint(played = true)
        barRect.set(left, center - thickness / 2, max(playedX, left + thickness), center + thickness / 2)
        canvas.drawRoundRect(barRect, thickness / 2, thickness / 2, barPaint)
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

    // ---------- Кольцо полосок вокруг круглой обложки ----------

    /** Кольцо полосок (только в режиме [VideoStyle.ringBars]); перерисовывается каждый кадр. */
    /** Слой кольца больше самого блока — чтобы сильные полоски могли выходить далеко (раскладка та же). */
    private val ringSide: Int = if (ringMode && blockSize > 0) max(blockSize, min(width, height)) else 0
    val ringLayer: Bitmap? = if (ringSide > 0) Bitmap.createBitmap(ringSide, ringSide, Bitmap.Config.ARGB_8888) else null
    private val ringCanvas: Canvas? = ringLayer?.let { Canvas(it) }
    private var drawnRingFrame = -1
    private val ringPath = Path()
    private val sectorPath = Path()
    private val ringOval = RectF()

    /** Градиент по кругу (для цвета «Градиент»): начинается сверху. */
    private val ringShader: Shader? = if (ringMode && style.barsColor == BarsColor.GRADIENT) {
        val c = ringSide / 2f
        SweepGradient(c, c, intArrayOf(accent, secondary, accent, secondary, accent), null).apply {
            setLocalMatrix(android.graphics.Matrix().apply { setRotate(-90f, c, c) })
        }
    } else {
        null
    }

    /** Середина кольца по вертикали (то же, что середина обложки). */
    val ringCenterY: Float get() = coverRect.centerY()

    /**
     * Полоски кольцом: бас — сверху, высокие — снизу, слева и справа зеркально.
     * Сыгранная часть (по часовой стрелке от верха) — яркая, остальное — полупрозрачное.
     */
    fun drawRing(timeUs: Long) {
        val canvas = ringCanvas ?: return
        val frame = frameAt(timeUs)
        if (frame == drawnRingFrame) return
        drawnRingFrame = frame
        ringLayer?.eraseColor(Color.TRANSPARENT)
        val levels = levelsAt(frame)
        val c = ringSide / 2f
        // Кольцо отодвигается вместе с прыгающей обложкой.
        val inner = coverSize / 2f * coverScale(timeUs) + coverSize * RING_GAP
        val depth = min(coverSize * RING_DEPTH * ParticleField.scaleFor(style.barsStrength, 4f), c - inner - 4f).coerceAtLeast(MIN_BAR)
        val progress = if (durationMs > 0) (timeUs / 1000f / durationMs).coerceIn(0f, 1f) else 0f
        val playedDegrees = progress * 360f
        val phase = timeUs / 1_000_000f * 2f * PI.toFloat() * WAVE_SPEED

        when (style.bars) {
            BarsStyle.LINE -> {
                val radius = inner + 6f
                ringOval.set(c - radius, c - radius, c + radius, c + radius)
                barPaint.style = Paint.Style.STROKE
                barPaint.strokeWidth = 8f
                barPaint.strokeCap = Paint.Cap.ROUND
                setBarPaint(played = false)
                canvas.drawCircle(c, c, radius, barPaint)
                setBarPaint(played = true)
                canvas.drawArc(ringOval, -90f, playedDegrees, false, barPaint)
                barPaint.style = Paint.Style.FILL
                val angle = Math.toRadians(playedDegrees.toDouble())
                canvas.drawCircle(c + radius * sin(angle).toFloat(), c - radius * cos(angle).toFloat(), 14f, barPaint)
            }
            BarsStyle.WAVE -> {
                ringPath.reset()
                val steps = 720
                for (k in 0..steps) {
                    val a = k.toFloat() / steps
                    val theta = a * 2f * PI.toFloat()
                    val level = max(ringLevel(levels, a), 0.04f)
                    val r = inner + depth / 2f + level * (depth / 2f - 4f) * sin(theta * RING_WAVES + phase)
                    val x = c + r * sin(theta)
                    val y = c - r * cos(theta)
                    if (k == 0) ringPath.moveTo(x, y) else ringPath.lineTo(x, y)
                }
                ringPath.close()
                barPaint.style = Paint.Style.STROKE
                barPaint.strokeWidth = 4.5f
                barPaint.strokeJoin = Paint.Join.ROUND
                sectorPath.reset()
                if (playedDegrees > 0f) {
                    sectorPath.moveTo(c, c)
                    ringOval.set(0f, 0f, ringSide.toFloat(), ringSide.toFloat())
                    sectorPath.arcTo(ringOval, -90f, min(playedDegrees, 359.9f))
                    sectorPath.close()
                }
                canvas.save()
                canvas.clipOutPath(sectorPath)
                setBarPaint(played = false)
                canvas.drawPath(ringPath, barPaint)
                canvas.restore()
                canvas.save()
                canvas.clipPath(sectorPath)
                setBarPaint(played = true)
                canvas.drawPath(ringPath, barPaint)
                canvas.restore()
                barPaint.style = Paint.Style.FILL
            }
            else -> {
                val count = RING_BARS
                val step = 2f * PI.toFloat() * inner / count
                val thickness = when (style.bars) {
                    BarsStyle.THIN -> max(3f, step * 0.28f)
                    else -> step * 0.58f
                }
                for (j in 0 until count) {
                    val a = (j + 0.5f) / count
                    val theta = a * 2f * PI.toFloat()
                    val dx = sin(theta)
                    val dy = -cos(theta)
                    val level = ringLevel(levels, a)
                    setBarPaint(played = a * 360f <= playedDegrees)
                    if (style.bars == BarsStyle.DOTS) {
                        val r = min(thickness / 2f, 7f)
                        val gap = r * 2.7f
                        val maxDots = max(1, floor(depth / gap).toInt())
                        val n = max(1, (level * maxDots).roundToInt())
                        for (k in 0 until n) {
                            val d = inner + r + k * gap
                            canvas.drawCircle(c + dx * d, c + dy * d, r, barPaint)
                        }
                    } else {
                        val length = MIN_BAR + level * (depth - MIN_BAR)
                        barPaint.style = Paint.Style.STROKE
                        barPaint.strokeWidth = thickness
                        barPaint.strokeCap = Paint.Cap.ROUND
                        val from = inner + thickness / 2f
                        val to = inner + max(thickness / 2f, length - thickness / 2f)
                        canvas.drawLine(c + dx * from, c + dy * from, c + dx * to, c + dy * to, barPaint)
                        barPaint.style = Paint.Style.FILL
                    }
                }
            }
        }
    }

    /**
     * Высота полоски кольца в доле круга [a] (0 — верх, по часовой стрелке). Полоски видео
     * зеркальные (бас в середине), поэтому верх кольца — середина, низ — края; между — плавно.
     */
    private fun ringLevel(levels: FloatArray?, a: Float): Float {
        val n = levels?.size ?: return 0f
        if (n == 0) return 0f
        val position = ((a * n + n / 2f) % n) - 0.5f
        val i = floor(position).toInt()
        val t = position - i
        val first = levelOf(levels, Math.floorMod(i, n))
        val second = levelOf(levels, Math.floorMod(i + 1, n))
        return first + (second - first) * t
    }

    // ---------- Текст песни (раскладка «слева») ----------

    private val lyricsAreaTop: Int = if (leftMode) {
        (height * LEFT_LYRICS_MARGIN).roundToInt()
    } else {
        (if (style.showText) artistTop + artistLayout.height else sideMargin) + LYRICS_GAP
    }
    private val lyricsAreaBottom: Int = if (leftMode) {
        height - lyricsAreaTop
    } else {
        (if (hasStrip) stripLayerTop else height - sideMargin) - LYRICS_GAP
    }

    /** Текст песни — слой во всю колонку справа (с запасом по краям для покачивания); рисуется каждый кадр. */
    val lyricsLayer: Bitmap? = if (hasLyrics && lyricsAreaBottom - lyricsAreaTop > 40) {
        Bitmap.createBitmap(contentWidth + 2 * LYRICS_PAD, lyricsAreaBottom - lyricsAreaTop, Bitmap.Config.ARGB_8888)
    } else {
        null
    }
    private val lyricsCanvas: Canvas? = lyricsLayer?.let { Canvas(it) }
    val lyricsCenterX: Float get() = contentLeft + contentWidth / 2f
    val lyricsCenterY: Float get() = (lyricsAreaTop + lyricsAreaBottom) / 2f
    private var drawnLyricsFrame = -1

    private val lyricsLook = style.lyrics
    private val lyricsTypeface: Typeface = Typeface.create(
        lyricsLook.font.family,
        when {
            lyricsLook.bold && lyricsLook.italic -> Typeface.BOLD_ITALIC
            lyricsLook.bold -> Typeface.BOLD
            lyricsLook.italic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        },
    )

    /** Размер строки: ползунок 0 → ×0,55, середина → ×1, 1 → ×1,45. */
    private val lyricsSize = (if (vertical) LYRICS_SIZE_VERTICAL else LYRICS_SIZE_WIDE) * (0.55f + 0.9f * lyricsLook.size)
    private val lyricsAlpha = Color.alpha(lyricsLook.color)

    private fun lyricsPaint(main: Boolean) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = lyricsTypeface
        textSize = if (main) lyricsSize else lyricsSize * NEIGHBOUR_SIZE
        color = lyricsLook.color
        isUnderlineText = lyricsLook.underline
        // Если у шрифта нет своего курсива/жирного — подделываем.
        if (lyricsLook.italic && !lyricsTypeface.isItalic) textSkewX = -0.22f
        if (lyricsLook.bold && !lyricsTypeface.isBold) isFakeBoldText = true
        if (lyricsLook.shadow) setShadowLayer(textSize * 0.16f, 0f, textSize * 0.05f, 0xB0000000.toInt())
    }
    private val lyricsMainPaint = lyricsPaint(main = true)
    private val lyricsDimPaint = lyricsPaint(main = false)

    /** Краска поверх слов (свой цвет слова или закраска): тот же шрифт, без второй тени. */
    private fun paintPaint(main: Boolean) = lyricsPaint(main).apply { clearShadowLayer() }
    private val lyricsMainInk = paintPaint(main = true)
    private val lyricsDimInk = paintPaint(main = false)

    /** Слова строк (диапазоны символов в показываемом тексте) и когда до них доходит закраска. */
    private val lyricWordRanges = HashMap<Int, List<IntRange>>()
    private val lyricTimings = HashMap<Int, LineTiming>()

    private fun wordRanges(i: Int): List<IntRange> = lyricWordRanges.getOrPut(i) { Karaoke.words(lyricText(i)) }

    /** Закраска строки [i] во времени — до какой буквы она дошла (по слогам и отметкам). */
    private fun lineTiming(i: Int): LineTiming =
        lyricTimings.getOrPut(i) {
            val next = lyricLines.getOrNull(i + 1)?.timeMs
            Karaoke.lineTiming(lyricLines[i], next, songTempo)
                .adjusted(lyricsLook.fillSpeed, lyricsLook.fillShiftMs.toLong(), next)
        }

    /** Темп песни (мс на слог) — по нему оценивается время строк без разметки. */
    private val songTempo: Long by lazy { Karaoke.songTempo(lyricLines) }

    /** Какую строку рисуем: ещё не спетую, уже спетую или текущую. */
    private enum class Sung { NOT_YET, DONE, NOW }

    /** Строки, разбитые по ширине колонки: ключ — номер строки ×2 (+1 — крупная). */
    private val lyricsLayouts = HashMap<Int, StaticLayout>()

    private fun lyricText(i: Int): String = lyricLines[i].text.trim().let { if (lyricsLook.caps) it.uppercase() else it }

    private fun lyricLayout(i: Int, main: Boolean): StaticLayout = lyricsLayouts.getOrPut(i * 2 + if (main) 1 else 0) {
        val text = lyricText(i)
        StaticLayout.Builder.obtain(text, 0, text.length, if (main) lyricsMainPaint else lyricsDimPaint, contentWidth)
            .setAlignment(if (lyricsLook.center) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
            .setIncludePad(false)
            .build()
    }

    /** Басы для «Подпрыгивает на басах». */
    private val lyricsBass: FloatArray = if (hasLyrics && lyricsLook.beat) slow(bass) else FloatArray(0)

    /** Номер строки, которая звучит в момент [ms] (−1 — до первой строки). */
    private fun lyricIndexAt(ms: Long): Int {
        var lo = 0
        var hi = lyricLines.size - 1
        var found = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if ((lyricLines[mid].timeMs ?: 0L) <= ms) {
                found = mid
                lo = mid + 1
            } else {
                hi = mid - 1
            }
        }
        return found
    }

    /**
     * Текущая строка — крупно, по центру колонки, с выбранным появлением; соседние — мельче и бледнее.
     * Весь текст может плавно покачиваться и подпрыгивать на басах.
     */
    fun drawLyrics(timeUs: Long) {
        val layer = lyricsLayer ?: return
        val canvas = lyricsCanvas ?: return
        val frame = frameAt(timeUs)
        if (frame == drawnLyricsFrame) return
        drawnLyricsFrame = frame
        layer.eraseColor(Color.TRANSPARENT)
        val ms = timeUs / 1000 + lyricsOffsetMs
        val index = lyricIndexAt(ms)
        val cx = layer.width / 2f
        val cy = layer.height / 2f
        val sec = timeUs / 1_000_000f
        val twoPi = 2f * PI.toFloat()

        canvas.save()
        val sway = lyricsLook.sway.coerceIn(0f, 1f)
        if (sway > 0.01f) {
            canvas.rotate(sin(sec * twoPi / 4.4f) * MAX_SWAY_DEGREES * sway, cx, cy)
            canvas.translate(sin(sec * twoPi / 3.1f) * 12f * sway, sin(sec * twoPi / 3.7f + 1f) * 26f * sway)
        }
        if (lyricsBass.isNotEmpty()) {
            val bump = 1f + LYRICS_BEAT * valueAt(lyricsBass, timeUs)
            canvas.scale(bump, bump, cx, cy)
        }

        if (lyricsLook.flow) {
            drawFlow(canvas, layer, ms, index, sec)
            canvas.restore()
            fadeColumnEdges(canvas, layer)
            return
        }

        // Пауза без слов (пустая строка или вступление) — три точки посередине.
        val dotsPause = if (lyricsLook.dots) pauseAt(ms, index) else null
        dotsPause?.let { (from, to) -> drawDots(canvas, cy - dotsHeight / 2f, ms, from, to, sec, 1f) }

        val current = index.takeIf { it >= 0 && lyricLines[it].text.isNotBlank() }
        val main = current?.let { lyricLayout(it, main = true) }
        val mainHeight = main?.height?.toFloat() ?: 0f
        val mainTop = cy - mainHeight / 2f
        val gap = lyricsSize * 0.55f

        if (lyricsLook.neighbours) {
            // Соседние строки заполняют колонку: вверх — уже спетые, вниз — следующие; чем дальше, тем
            // бледнее. Строка, которой не хватает места, не показывается — чтобы не обрезалась.
            val dimGap = lyricsSize * NEIGHBOUR_GAP
            // Пауза (пустая строка): спетые строки — над серединой, следующие — под ней (между ними — точки).
            val pause = current == null && (index >= 0 || dotsPause != null)
            val pauseHalf = if (dotsPause != null) dotsHeight / 2f + dimGap else dimGap / 2f
            if (current != null || pause) {
                var bottom = if (current != null) mainTop - gap else cy - pauseHalf
                var k = 0
                var i = index - 1
                while (i >= 0) {
                    if (lyricLines[i].text.isNotBlank()) {
                        val l = lyricLayout(i, main = false)
                        val top = bottom - l.height
                        if (top < 0f) break
                        lyricsDimPaint.alpha = neighbourAlpha(k++)
                        drawLyricLines(canvas, l, lyricText(i), lyricsDimPaint, top, Int.MAX_VALUE)
                        drawWordInk(canvas, l, i, lyricsDimPaint, lyricsDimInk, top, Int.MAX_VALUE, Sung.DONE, ms)
                        bottom = top - dimGap
                    }
                    i--
                }
            }
            var y: Float? = when {
                main != null -> mainTop + mainHeight + gap
                pause -> cy + pauseHalf
                else -> null
            }
            var k = 0
            var i = index + 1
            while (i < lyricLines.size) {
                if (lyricLines[i].text.isNotBlank()) {
                    val l = lyricLayout(i, main = false)
                    val top = y ?: (cy - l.height / 2f)
                    if (top + l.height > layer.height) break
                    lyricsDimPaint.alpha = neighbourAlpha(k++)
                    drawLyricLines(canvas, l, lyricText(i), lyricsDimPaint, top, Int.MAX_VALUE)
                    drawWordInk(canvas, l, i, lyricsDimPaint, lyricsDimInk, top, Int.MAX_VALUE, Sung.NOT_YET, ms)
                    y = top + l.height + dimGap
                }
                i++
            }
        }

        if (current != null && main != null) {
            val since = (ms - (lyricLines[current].timeMs ?: 0L)).coerceAtLeast(0L).toFloat()
            val p = (since / APPEAR_MS).coerceIn(0f, 1f)
            val eased = 1f - (1f - p) * (1f - p) * (1f - p)
            val text = lyricText(current)
            var alpha = 1f
            var dy = 0f
            var scale = 1f
            var chars = text.length
            when (lyricsLook.appear) {
                LyricsAppear.NONE -> Unit
                LyricsAppear.FADE -> alpha = eased
                LyricsAppear.SLIDE -> {
                    alpha = eased
                    dy = (1f - eased) * lyricsSize * 1.2f
                }
                LyricsAppear.ZOOM -> {
                    alpha = eased
                    scale = 0.7f + 0.3f * eased
                }
                LyricsAppear.TYPE -> {
                    val nextMs = lyricLines.getOrNull(current + 1)?.timeMs
                    val lineMs = nextMs?.let { (it - (lyricLines[current].timeMs ?: 0L)).toFloat() } ?: Float.MAX_VALUE
                    val typeMs = min(text.length * TYPE_MS_PER_CHAR, lineMs * 0.7f).coerceAtLeast(1f)
                    chars = (text.length * (since / typeMs)).toInt().coerceIn(0, text.length)
                }
            }
            lyricsMainPaint.alpha = (lyricsAlpha * alpha).roundToInt().coerceIn(0, 255)
            canvas.save()
            canvas.scale(scale, scale, cx, cy)
            if (sungEffect) {
                drawSungLine(canvas, main, current, lyricsMainPaint, lyricsMainInk, mainTop + dy, chars, ms, lyricsMainPaint.alpha)
            } else {
                drawLyricLines(canvas, main, text, lyricsMainPaint, mainTop + dy, chars)
                drawWordInk(canvas, main, current, lyricsMainPaint, lyricsMainInk, mainTop + dy, chars, Sung.NOW, ms)
            }
            canvas.restore()
        }
        canvas.restore()
    }

    /**
     * Цвет поверх слов строки [line]: свой цвет слова и/или закраска. Закраска идёт по слову
     * слева направо: у текущей строки — по времени, спетые строки закрашены целиком.
     * Без закраски слова со своим цветом просто показаны этим цветом.
     */
    private fun drawWordInk(
        canvas: Canvas,
        layout: StaticLayout,
        line: Int,
        base: TextPaint,
        ink: TextPaint,
        top: Float,
        chars: Int,
        sung: Sung,
        ms: Long,
        inkAlpha: Int = base.alpha,
    ) {
        val karaoke = lyricsLook.fill
        val marks = lyricLines[line].marks
        if (!karaoke && marks.values.none { it.color != null }) return
        // Закраска: ещё не спетые строки — без краски (свой цвет слова — это цвет его закраски).
        if (karaoke && sung == Sung.NOT_YET) return
        val text = lyricText(line)
        val words = wordRanges(line)
        // Текущая строка: насколько закрашено каждое слово сейчас.
        val fractions = if (karaoke && sung == Sung.NOW) {
            Karaoke.wordFractions(lyricLines[line].text, lineTiming(line).positionAt(ms))
        } else {
            null
        }
        val baseAlpha = inkAlpha
        for ((w, range) in words.withIndex()) {
            val own = marks[w]?.color
            val color: Int
            val fraction: Float
            if (karaoke) {
                color = own ?: lyricsLook.fillColor
                fraction = when (sung) {
                    Sung.DONE -> 1f
                    Sung.NOT_YET -> 0f
                    Sung.NOW -> fractions?.getOrNull(w) ?: 1f
                }
            } else {
                color = own ?: continue
                fraction = 1f
            }
            if (fraction <= 0f) continue
            val first = range.first
            val last = minOf(range.last + 1, chars, text.length)
            if (last <= first) continue
            ink.color = color
            ink.alpha = (baseAlpha * Color.alpha(color) / 255f).roundToInt().coerceIn(0, 255)
            // До какого места (в символах, дробно) слово закрашено.
            val pos = first + (last - first) * fraction.coerceIn(0f, 1f)
            val pad = ink.textSize * 0.15f
            // Слово может оказаться на нескольких строках колонки — красим каждую часть.
            for (l in layout.getLineForOffset(first)..layout.getLineForOffset(last - 1)) {
                val lineStart = layout.getLineStart(l)
                val lineEnd = layout.getLineEnd(l)
                val segStart = maxOf(first, lineStart)
                val segEnd = minOf(last, lineEnd)
                if (segEnd <= segStart || pos <= segStart) continue
                val x0 = layout.getPrimaryHorizontal(segStart)
                val x1 = if (segEnd >= lineEnd) layout.getLineRight(l) else layout.getPrimaryHorizontal(segEnd)
                // Краска не выходит за слово: справа — не дальше конца слова (и чуть за ним).
                var right = x1 + pad
                var edgeShader: Shader? = null
                if (pos < segEnd) {
                    // До какой точки дошла закраска (между буквами — плавно).
                    val whole = pos.toInt()
                    val a = layout.getPrimaryHorizontal(whole)
                    val b = if (whole + 1 < segEnd) layout.getPrimaryHorizontal(whole + 1) else x1
                    val front = a + (b - a) * (pos - whole)
                    if (lyricsLook.softFill) {
                        // Мягкий край: полоса перехода шириной soft идёт от начала слова до его конца
                        // и чуть дальше — к концу слова оно закрашено целиком, без скачка.
                        val soft = ink.textSize * SOFT_EDGE
                        val part = ((pos - segStart) / (segEnd - segStart)).coerceIn(0f, 1f)
                        val edge = front + soft * part
                        edgeShader = LinearGradient(
                            LYRICS_PAD + edge - soft, 0f, LYRICS_PAD + edge, 0f,
                            color or 0xFF000000.toInt(), color and 0x00FFFFFF, Shader.TileMode.CLAMP,
                        )
                        right = minOf(right, edge)
                    } else {
                        right = front
                    }
                }
                if (right <= x0 - pad) continue
                ink.shader = edgeShader
                canvas.save()
                canvas.clipRect(
                    LYRICS_PAD + x0 - pad,
                    top + layout.getLineTop(l) - pad * 2f,
                    LYRICS_PAD + right,
                    top + layout.getLineBottom(l) + pad * 2f,
                )
                canvas.drawText(
                    text, lineStart, minOf(lineEnd, text.length),
                    LYRICS_PAD + layout.getLineLeft(l), top + layout.getLineBaseline(l), ink,
                )
                canvas.restore()
                ink.shader = null
            }
        }
    }

    // ---------- Поющееся слово (как в Apple Music) ----------

    /** Подъём и свечение поющегося слова включены (нужна закраска). */
    private val sungEffect: Boolean get() = lyricsLook.fill && lyricsLook.emphasis

    /** Когда начинается и кончается каждое слово строки [i] (пары подряд). */
    private val lyricWordWindows = HashMap<Int, LongArray>()

    private fun wordWindows(i: Int): LongArray = lyricWordWindows.getOrPut(i) {
        val timing = lineTiming(i)
        val words = Karaoke.words(lyricLines[i].text)
        LongArray(words.size * 2) { k ->
            val r = words[k / 2]
            if (k % 2 == 0) timing.timeAt(r.first.toFloat()) else timing.timeAt((r.last + 1).toFloat())
        }
    }

    /** До какого момента у строки [i] ещё виден эффект (гаснет свечение последнего слова). */
    private fun sungUntil(i: Int): Long {
        val w = wordWindows(i)
        return if (w.isEmpty()) 0L else w.last() + GLOW_FADE_MS.toLong()
    }

    private val glowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG)
    private val glowFilters = HashMap<Int, BlurMaskFilter>()

    /**
     * Строка, которую поют, — по буквам: слово чуть поднимается, пока его поют; если слово тянут
     * долго, его закрашенные буквы светятся и немного растут (свечение идёт вслед за закраской,
     * сильнее всего — к концу слова) и после конца слова плавно гаснут. Как в Apple Music.
     */
    private fun drawSungLine(
        canvas: Canvas,
        layout: StaticLayout,
        line: Int,
        base: TextPaint,
        ink: TextPaint,
        top: Float,
        chars: Int,
        ms: Long,
        inkAlpha: Int,
    ) {
        val text = lyricText(line)
        val words = wordRanges(line)
        val rawWords = Karaoke.words(lyricLines[line].text)
        if (words.size != rawWords.size) {
            drawLyricLines(canvas, layout, text, base, top, chars)
            drawWordInk(canvas, layout, line, base, ink, top, chars, Sung.NOW, ms, inkAlpha)
            return
        }
        val timing = lineTiming(line)
        val position = timing.positionAt(ms)
        val fractions = Karaoke.wordFractions(lyricLines[line].text, position)
        val windows = wordWindows(line)
        val marks = lyricLines[line].marks
        val size = base.textSize
        val pad = size * 0.15f
        val glowRadius = (size * GLOW_RADIUS).roundToInt().coerceAtLeast(1)
        val haloRadius = (size * HALO_RADIUS).roundToInt().coerceAtLeast(1)
        val soft = if (lyricsLook.softFill) size * SOFT_EDGE else 0f
        val t = ms.toFloat()
        for ((w, range) in words.withIndex()) {
            if (range.first >= chars) break
            val start = windows[2 * w].toFloat()
            val end = windows[2 * w + 1].toFloat()
            val duration = end - start
            // Подъём слова: пока поют — вверх, после конца — плавно на место.
            val up = smooth((t - (start - LIFT_LEAD_MS)) / LIFT_RISE_MS)
            val settle = 1f - smooth((t - end) / LIFT_SETTLE_MS)
            val lift = size * LIFT * up * settle
            // Долгое слово светится и растёт (сила — по длине слова).
            val strength = if (duration >= EMPHASIS_MIN_MS) smooth((duration - EMPHASIS_MIN_MS) / (EMPHASIS_FULL_MS - EMPHASIS_MIN_MS)) else 0f
            val fadeAfter = 1f - smooth((t - end) / GLOW_FADE_MS)
            // Закраска слова и её край (мягкий край идёт вслед за местом закраски).
            val own = marks[w]?.color
            val color = own ?: lyricsLook.fillColor
            val fraction = fractions.getOrElse(w) { 0f }
            val first = range.first
            val last = minOf(range.last + 1, chars, text.length)
            val pos = first + (last - first) * fraction
            for (l in layout.getLineForOffset(first)..layout.getLineForOffset(maxOf(first, last - 1))) {
                val lineStart = layout.getLineStart(l)
                val lineEnd = layout.getLineEnd(l)
                val segStart = maxOf(first, lineStart)
                val segEnd = minOf(last, lineEnd)
                if (segEnd <= segStart) continue
                val baseline = top + layout.getLineBaseline(l)
                val lineTop = top + layout.getLineTop(l)
                val lineBottom = top + layout.getLineBottom(l)
                fun xAt(i: Int): Float = if (i >= lineEnd) layout.getLineRight(l) else layout.getPrimaryHorizontal(i)
                // Край закраски в этой части слова.
                val partial = pos > segStart && pos < segEnd
                var edge = Float.MAX_VALUE
                if (partial) {
                    val whole = pos.toInt()
                    val front = xAt(whole) + (xAt(whole + 1) - xAt(whole)) * (pos - whole)
                    edge = front + soft * ((pos - segStart) / (segEnd - segStart))
                }
                for (i in segStart until segEnd) {
                    if (text[i].isWhitespace()) continue
                    val x0 = xAt(i)
                    val x1 = xAt(i + 1)
                    // Буква «загорается», когда до неё доходит закраска, и разгорается, пока слово тянут.
                    var glow = 0f
                    if (strength > 0f) {
                        val lit = timing.timeAt(rawWords[w].first + (i - first) + 0.5f).toFloat()
                        val grow = smooth((t - lit) / maxOf(GLOW_RISE_MS, duration * 0.6f))
                        glow = strength * grow * fadeAfter
                    }
                    val dy = -(lift + size * EMPHASIS_LIFT * glow)
                    val scale = 1f + EMPHASIS_SCALE * glow
                    canvas.save()
                    canvas.translate(0f, dy)
                    if (scale != 1f) canvas.scale(scale, scale, LYRICS_PAD + (x0 + x1) / 2f, baseline)
                    canvas.drawText(text, i, i + 1, LYRICS_PAD + x0, baseline, base)
                    val filled = pos > i
                    if (filled) {
                        val right = if (partial) minOf(x1 + pad, edge) else x1 + pad
                        if (right > x0 - pad) {
                            val alpha = (inkAlpha * Color.alpha(color) / 255f).roundToInt().coerceIn(0, 255)
                            if (glow > 0.01f) {
                                // Свечение в два слоя: плотное у самих букв и широкое мягкое вокруг.
                                glowPaint.set(ink)
                                glowPaint.shader = null
                                canvas.save()
                                canvas.clipRect(
                                    LYRICS_PAD + x0 - haloRadius * 2f, lineTop - haloRadius * 2f,
                                    LYRICS_PAD + if (partial) minOf(x1 + haloRadius * 2f, edge) else x1 + haloRadius * 2f,
                                    lineBottom + haloRadius * 2f,
                                )
                                for ((radius, strength) in listOf(haloRadius to HALO_ALPHA, glowRadius to GLOW_ALPHA)) {
                                    glowPaint.color = color
                                    glowPaint.alpha = (alpha * strength * glow).roundToInt().coerceIn(0, 255)
                                    glowPaint.maskFilter = glowFilters.getOrPut(radius) {
                                        BlurMaskFilter(radius.toFloat(), BlurMaskFilter.Blur.NORMAL)
                                    }
                                    canvas.drawText(text, i, i + 1, LYRICS_PAD + x0, baseline, glowPaint)
                                }
                                canvas.restore()
                            }
                            ink.color = color
                            ink.alpha = alpha
                            ink.shader = if (partial && soft > 0f) {
                                LinearGradient(
                                    LYRICS_PAD + edge - soft, 0f, LYRICS_PAD + edge, 0f,
                                    color or 0xFF000000.toInt(), color and 0x00FFFFFF, Shader.TileMode.CLAMP,
                                )
                            } else {
                                null
                            }
                            canvas.save()
                            canvas.clipRect(LYRICS_PAD + x0 - pad, lineTop - pad * 2f, LYRICS_PAD + right, lineBottom + pad * 2f)
                            canvas.drawText(text, i, i + 1, LYRICS_PAD + x0, baseline, ink)
                            canvas.restore()
                            ink.shader = null
                        }
                    }
                    canvas.restore()
                }
            }
        }
    }

    /** Плавный шаг: 0 до нуля, 1 после единицы, между ними — мягко. */
    private fun smooth(x: Float): Float {
        val c = x.coerceIn(0f, 1f)
        return c * c * (3f - 2f * c)
    }

    // ---------- Точки в паузах ----------

    private val dotsHeight: Float get() = lyricsSize * DOTS_HEIGHT
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Пауза без слов в момент [ms]: (начало, конец) — пустая строка или вступление; null — поют. */
    private fun pauseAt(ms: Long, index: Int): Pair<Long, Long>? {
        if (lyricLines.isEmpty()) return null
        val first = lyricLines.first().timeMs ?: return null
        if (index < 0) return if (first >= MIN_PAUSE_MS) 0L to first else null
        if (lyricLines[index].text.isNotBlank()) return null
        val from = lyricLines[index].timeMs ?: return null
        val to = lyricLines.getOrNull(index + 1)?.timeMs ?: return null
        return if (to - from >= MIN_PAUSE_MS) from to to else null
    }

    /**
     * Три точки: за паузу загораются по очереди, слегка «дышат», а к концу паузы сжимаются.
     * [top] — верх строки с точками, [alpha] — общая прозрачность (0..1).
     */
    private fun drawDots(canvas: Canvas, top: Float, ms: Long, from: Long, to: Long, sec: Float, alpha: Float) {
        val r = lyricsSize * DOT_RADIUS
        val step = r * 3f
        val total = (to - from).toFloat().coerceAtLeast(1f)
        val progress = ((ms - from) / (total - DOTS_OUT_MS).coerceAtLeast(1f)).coerceIn(0f, 1f)
        val out = ((to - ms) / DOTS_OUT_MS).coerceIn(0f, 1f)
        val appear = ((ms - from) / DOTS_IN_MS).coerceIn(0f, 1f)
        val breath = 1f + 0.12f * sin(sec * 2f * PI.toFloat() / 1.6f)
        val scale = breath * out * appear
        if (scale <= 0.01f) return
        val cy = top + dotsHeight / 2f
        val width = step * 2f + 2f * r
        val startX = if (lyricsLook.center) LYRICS_PAD + (contentWidth - width) / 2f + r else LYRICS_PAD + r
        for (j in 0 until 3) {
            val lit = (progress * 3f - j).coerceIn(0f, 1f)
            dotPaint.color = lyricsLook.color
            dotPaint.alpha = (lyricsAlpha * alpha * (0.35f + 0.65f * lit)).roundToInt().coerceIn(0, 255)
            canvas.drawCircle(startX + j * step, cy, r * scale * (0.85f + 0.15f * lit), dotPaint)
        }
    }

    // ---------- Строки «потоком» (как в Apple Music) ----------

    /** Строка или пауза в колонке «потоком»: [line] — номер строки (−1 — вступление). */
    private class FlowSlot(val line: Int, val from: Long, val to: Long, val dots: Boolean)

    /** Строки и паузы по порядку (пустые строки без точек места не занимают). */
    private val flowSlots: List<FlowSlot> = if (!style.lyrics.flow || lyricLines.isEmpty()) {
        emptyList()
    } else {
        buildList {
            val first = lyricLines.first().timeMs ?: 0L
            add(FlowSlot(-1, 0L, first, style.lyrics.dots && first >= MIN_PAUSE_MS))
            lyricLines.forEachIndexed { i, line ->
                val from = line.timeMs ?: 0L
                val to = lyricLines.getOrNull(i + 1)?.timeMs ?: (from + 5_000L)
                add(FlowSlot(i, from, to, line.text.isBlank() && style.lyrics.dots && to - from >= MIN_PAUSE_MS))
            }
        }
    }
    private var flowHeights = FloatArray(0)
    private val blurFilters = HashMap<Int, BlurMaskFilter>()
    private val flowPaint: TextPaint by lazy { lyricsPaint(main = true) }

    /** Высота места под строку [s] в колонке (без промежутка). */
    private fun slotHeight(s: FlowSlot): Float = when {
        s.dots -> dotsHeight
        s.line < 0 || lyricLines[s.line].text.isBlank() -> 0f
        else -> lyricLayout(s.line, main = true).height.toFloat()
    }

    private fun drawFlow(canvas: Canvas, layer: Bitmap, ms: Long, index: Int, sec: Float) {
        val slots = flowSlots
        if (slots.isEmpty()) return
        val cur = index + 1 // слот 0 — вступление
        val gap = lyricsSize * FLOW_GAP
        // Прокрутка: за [SCROLL_MS] после начала строки колонка плавно доезжает до неё.
        val since = (ms - slots[cur].from).toFloat()
        val t = (since / SCROLL_MS).coerceIn(0f, 1f)
        val ease = 1f - (1f - t) * (1f - t) * (1f - t)
        val prev = (cur - 1).coerceAtLeast(0)

        // Точки занимают место, только пока идёт их пауза (въезжают и уезжают плавно).
        if (flowHeights.size != slots.size) flowHeights = FloatArray(slots.size)
        for ((k, s) in slots.withIndex()) {
            val h = slotHeight(s)
            flowHeights[k] = if (!s.dots) h else when (k) {
                cur -> h * ease
                prev -> h * (1f - ease)
                else -> 0f
            }
        }
        // Верх каждого места (нулевые места промежутка не добавляют).
        fun top(k: Int): Float {
            var y = 0f
            for (j in 0 until k) if (flowHeights[j] > 0.5f) y += flowHeights[j] + gap
            return y
        }
        val scroll = top(prev) + (top(cur) - top(prev)) * ease
        val anchor = layer.height * FLOW_ANCHOR
        // Положение относительно текущей строки (дробное — во время прокрутки).
        val focus = prev + (cur - prev) * ease

        val fill = lyricsLook.fill
        val currentAlpha = if (fill) FLOW_UNSUNG else 1f
        var y = anchor - scroll
        for ((k, s) in slots.withIndex()) {
            val h = flowHeights[k]
            if (h <= 0.5f) continue
            val top = y
            y += h + gap
            if (top + h < 0f) continue
            if (top > layer.height) break
            val d = k - focus
            val a = when {
                d <= -1f -> FLOW_SUNG * FLOW_FADE.pow(-d - 1f)
                d < 0f -> FLOW_SUNG + (currentAlpha - FLOW_SUNG) * (1f + d)
                d < 1f -> currentAlpha + (FLOW_AHEAD - currentAlpha) * d
                else -> FLOW_AHEAD * FLOW_FADE.pow(d - 1f)
            }
            if (s.dots) {
                if (k == cur || k == prev) drawDots(canvas, top, ms, s.from, s.to, sec, 1f)
                continue
            }
            val i = s.line
            val layout = lyricLayout(i, main = true)
            val paint = flowPaint
            // Спетая строка с закраской — это текст и краска поверх него: обе вполсилы, чтобы вместе
            // получилась нужная яркость (иначе спетые строки ярче, чем надо).
            val doneLayer = if (fill && k < cur) 1f - sqrt(1f - a.coerceIn(0f, 0.99f)) else a
            val baseA = if (fill && k == prev && k < cur) FLOW_UNSUNG + (doneLayer - FLOW_UNSUNG) * ease else doneLayer
            paint.alpha = (lyricsAlpha * baseA).roundToInt().coerceIn(0, 255)
            // Следующие строки чуть размыты — тем сильнее, чем дальше.
            val blur = if (d > 0.3f) (lyricsSize * FLOW_BLUR * min(d, 3f)).roundToInt() else 0
            val sung = when {
                k < cur -> Sung.DONE
                k == cur -> Sung.NOW
                else -> Sung.NOT_YET
            }
            // Закраска текущей строки — ярко, независимо от бледности неспетых слов; спетая строка
            // плавно становится такой же, как остальные спетые.
            val inkAlpha = when {
                k == cur -> lyricsAlpha
                k == prev && fill -> (lyricsAlpha * (1f + (doneLayer - 1f) * ease)).roundToInt()
                fill && k < cur -> (lyricsAlpha * doneLayer).roundToInt()
                else -> paint.alpha
            }
            // Поющаяся строка (и только что спетая, пока гаснет свечение её последнего слова) — по буквам.
            if (sungEffect && i >= 0 && (k == cur || (k == prev && ms < sungUntil(i)))) {
                drawSungLine(canvas, layout, i, paint, lyricsMainInk, top, Int.MAX_VALUE, ms, inkAlpha)
                continue
            }
            if (blur > 0) {
                drawBlurredLine(canvas, layout, i, paint, top, blur)
            } else {
                drawLyricLines(canvas, layout, lyricText(i), paint, top, Int.MAX_VALUE)
            }
            drawWordInk(canvas, layout, i, paint, lyricsMainInk, top, Int.MAX_VALUE, sung, ms, inkAlpha)
        }
    }

    /**
     * Размытые строки — готовыми картинками: размывать текст заново на каждом кадре очень медленно
     * (из-за этого тормозили и превью, и запись видео). Ключ — строка и сила размытия (шаг [BLUR_STEP]).
     */
    private val blurredLines = object : LinkedHashMap<Long, Bitmap>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, Bitmap>): Boolean {
            if (size <= MAX_BLURRED_LINES) return false
            eldest.value.recycle()
            return true
        }
    }
    private val blurredPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    private fun drawBlurredLine(canvas: Canvas, layout: StaticLayout, i: Int, paint: TextPaint, top: Float, blur: Int) {
        val radius = ((blur + BLUR_STEP / 2) / BLUR_STEP * BLUR_STEP).coerceAtLeast(BLUR_STEP)
        val pad = radius * 3
        val key = i.toLong() * 4096 + radius
        val bitmap = blurredLines.getOrPut(key) {
            val text = lyricText(i)
            val b = Bitmap.createBitmap(max(1, layout.width + 2 * pad), max(1, layout.height + 2 * pad), Bitmap.Config.ARGB_8888)
            val c = Canvas(b)
            val alpha = paint.alpha
            paint.alpha = 255
            paint.maskFilter = blurFilters.getOrPut(radius) { BlurMaskFilter(radius.toFloat(), BlurMaskFilter.Blur.NORMAL) }
            for (k in 0 until layout.lineCount) {
                val start = layout.getLineStart(k)
                val end = minOf(layout.getLineEnd(k), text.length)
                if (end <= start) continue
                c.drawText(text, start, end, pad + layout.getLineLeft(k), pad + layout.getLineBaseline(k).toFloat(), paint)
            }
            paint.maskFilter = null
            paint.alpha = alpha
            b
        }
        blurredPaint.alpha = paint.alpha
        canvas.drawBitmap(bitmap, (LYRICS_PAD - pad).toFloat(), top - pad, blurredPaint)
    }

    private val edgeFade = Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }

    /** Верх и низ колонки плавно тают (строки уходят в прозрачность, а не обрезаются). */
    private fun fadeColumnEdges(canvas: Canvas, layer: Bitmap) {
        val h = layer.height.toFloat()
        edgeFade.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0x00000000, 0xFF000000.toInt(), 0xFF000000.toInt(), 0x00000000),
            floatArrayOf(0f, EDGE_FADE_TOP, 1f - EDGE_FADE_BOTTOM, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, layer.width.toFloat(), h, edgeFade)
    }

    /** Прозрачность [k]-й соседней строки (0 — ближайшая). */
    private fun neighbourAlpha(k: Int): Int =
        (lyricsAlpha * NEIGHBOUR_ALPHA * Math.pow(NEIGHBOUR_FADE.toDouble(), k.toDouble()).toFloat()).roundToInt().coerceIn(0, 255)

    /** Строки [layout] (верх — [top]); показываем только первые [chars] букв — для «По буквам». */
    private fun drawLyricLines(canvas: Canvas, layout: StaticLayout, text: String, paint: TextPaint, top: Float, chars: Int) {
        for (k in 0 until layout.lineCount) {
            val start = layout.getLineStart(k)
            if (start >= chars) break
            val end = minOf(layout.getLineEnd(k), chars, text.length)
            if (end <= start) continue
            canvas.drawText(text, start, end, LYRICS_PAD + layout.getLineLeft(k), top + layout.getLineBaseline(k), paint)
        }
    }

    // ---------- Частицы и плёнка (слои в половину размера, растягиваются на кадр) ----------

    private val fxWidth = width / 2
    private val fxHeight = height / 2

    /** Частицы (звёзды, снег, пузыри…) — за обложкой, поверх фона. */
    val particles: Bitmap? = if (hasParticles) Bitmap.createBitmap(fxWidth, fxHeight, Bitmap.Config.ARGB_8888) else null
    private val particleCanvas: Canvas? = particles?.let { Canvas(it) }
    /** Свечение частиц: ореол радиусом в столько радиусов частицы (0 — без ореола). */
    private val haloRadius: Float = if (particleSettings.glow > 0.01f) 2.5f + 6f * particleSettings.glow else 0f
    private val haloAlpha: Float = 0.25f + 0.6f * particleSettings.glow

    private val field: ParticleField? = if (hasParticles) {
        ParticleField(
            kind = particleSettings.kind,
            width = fxWidth.toFloat(),
            height = fxHeight.toFloat(),
            count = particleSettings.count,
            size = particleSettings.sizeScale,
            speed = particleSettings.speedScale,
            variety = particleSettings.varietyPower,
            extent = haloRadius,
        )
    } else {
        null
    }
    private val particleColors: IntArray = field?.let { f -> IntArray(f.count) { particleColor(f.tone[it]) } } ?: IntArray(0)
    private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var drawnParticlesStep = -1L

    /** Мягкое белое пятно (к краям прозрачное): из него, перекрашенного в цвет частицы, — ореол. */
    private val haloSprite: Bitmap? = if (hasParticles && haloRadius > 0f) {
        val side = HALO_SPRITE
        Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888).also { sprite ->
            val c = side / 2f
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    c, c, c,
                    intArrayOf(0xFFFFFFFF.toInt(), 0x8CFFFFFF.toInt(), 0x30FFFFFF, 0x0CFFFFFF, 0x00FFFFFF),
                    floatArrayOf(0f, 0.18f, 0.45f, 0.75f, 1f),
                    Shader.TileMode.CLAMP,
                )
            }
            Canvas(sprite).drawCircle(c, c, c, paint)
        }
    } else {
        null
    }
    private val haloPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val haloRect = RectF()

    /** Перекраска ореола — своя на каждый цвет частиц (их немного, кроме «Разноцветных»). */
    private val haloFilters = HashMap<Int, ColorFilter>()

    /** Сердечко размером примерно 2×2 с серединой в (0, 0). */
    private val heart = Path().apply {
        moveTo(0f, 0.95f)
        cubicTo(-1.7f, -0.15f, -0.95f, -1.55f, 0f, -0.55f)
        cubicTo(0.95f, -1.55f, 1.7f, -0.15f, 0f, 0.95f)
        close()
    }

    fun drawParticles(timeUs: Long) {
        val canvas = particleCanvas ?: return
        val f = field ?: return
        val step = timeUs * PARTICLE_FPS / 1_000_000
        if (step == drawnParticlesStep) return
        drawnParticlesStep = step
        particles?.eraseColor(Color.TRANSPARENT)
        val follow = particleSettings.followBass
        f.update(
            timeSec = timeUs / 1_000_000f,
            extraSec = if (follow) boostAt(timeUs) else 0f,
            pulse = if (follow) valueAt(slowBass, timeUs) else 0f,
        )
        for (i in 0 until f.count) {
            val a = f.alpha[i]
            val r = f.radius[i]
            val x = f.x[i]
            val y = f.y[i]
            val reach = r * max(4f, haloRadius)
            if (a < 0.01f || y < -reach || y > fxHeight + reach) continue
            if (haloSprite != null) halo(canvas, haloSprite, x, y, r, a, particleColors[i])
            particlePaint.color = particleColors[i]
            when (f.kind) {
                ParticleKind.NONE -> Unit
                ParticleKind.STARS -> dot(canvas, x, y, r, a)
                ParticleKind.SNOW -> {
                    dot(canvas, x, y, r * 2.2f, a * 0.22f)
                    dot(canvas, x, y, r, a)
                }
                ParticleKind.BUBBLES -> {
                    particlePaint.style = Paint.Style.STROKE
                    particlePaint.strokeWidth = max(1f, r * 0.16f)
                    dot(canvas, x, y, r, a)
                    particlePaint.style = Paint.Style.FILL
                    dot(canvas, x - r * 0.35f, y - r * 0.35f, r * 0.18f, min(1f, a * 1.3f))
                }
                ParticleKind.SPARKS -> {
                    dot(canvas, x, y, r * 3f, a * 0.18f)
                    dot(canvas, x, y, r, a)
                }
                ParticleKind.HEARTS -> {
                    particlePaint.alpha = (a * 255).roundToInt().coerceIn(0, 255)
                    canvas.save()
                    canvas.translate(x, y)
                    canvas.rotate(f.angle[i])
                    canvas.scale(r, r)
                    canvas.drawPath(heart, particlePaint)
                    canvas.restore()
                }
                ParticleKind.FIREFLIES -> {
                    dot(canvas, x, y, r * 4f, a * 0.12f)
                    dot(canvas, x, y, r * 2f, a * 0.28f)
                    dot(canvas, x, y, r, a)
                }
            }
        }
    }

    /** Ореол вокруг частицы: мягкое пятно её цвета, в [haloRadius] раз больше неё. */
    private fun halo(canvas: Canvas, sprite: Bitmap, x: Float, y: Float, r: Float, a: Float, color: Int) {
        val size = r * haloRadius
        haloRect.set(x - size, y - size, x + size, y + size)
        haloPaint.colorFilter = haloFilters.getOrPut(color) { PorterDuffColorFilter(color, PorterDuff.Mode.SRC_IN) }
        haloPaint.alpha = (a * haloAlpha * 255).roundToInt().coerceIn(0, 255)
        canvas.drawBitmap(sprite, null, haloRect, haloPaint)
    }

    private fun dot(canvas: Canvas, x: Float, y: Float, r: Float, a: Float) {
        particlePaint.alpha = (a * 255).roundToInt().coerceIn(0, 255)
        canvas.drawCircle(x, y, r, particlePaint)
    }

    private fun particleColor(tone: Float): Int = when (particleSettings.color) {
        ParticleColor.WHITE -> Color.WHITE
        ParticleColor.COVER -> if (tone < 0.5f) accent else secondary
        ParticleColor.GOLD -> blend(0xFFFFC966.toInt(), 0xFFFFF0C8.toInt(), tone)
        ParticleColor.RAINBOW -> Color.HSVToColor(floatArrayOf(tone * 360f, 0.55f, 1f))
        ParticleColor.CUSTOM -> particleSettings.customColor
    }

    /** «Лишнее время» частиц от баса к моменту [timeUs] (секунды). */
    private fun boostAt(timeUs: Long): Float {
        val n = boostPrefix.size - 1
        if (n <= 0) return 0f
        val position = timeUs * fps / 1_000_000f
        val laps = if (loop) floor(position / n) else 0f
        val inLap = if (loop) position - laps * n else position.coerceIn(0f, n.toFloat())
        val i = inLap.toInt().coerceIn(0, n - 1)
        val value = boostPrefix[i] + (boostPrefix[i + 1] - boostPrefix[i]) * (inLap - i)
        return laps * boostPrefix[n] + value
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

    // ---------- Кадр целиком (для превью в настройках) ----------

    private val layerPaint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private val fullRect = Rect(0, 0, width, height)

    /**
     * Нарисовать кадр [timeUs] на [canvas] размером с кадр. [background] и [card] — готовые
     * неподвижные слои ([drawBackground] и [drawCard]); остальное рисуется здесь.
     */
    /**
     * Весь кадр размером [frameWidth]×[frameHeight]: [background] — из [drawFrameBackground],
     * [card] — из [drawCard]. При «карточке в середине» — копия вокруг и карточка посередине.
     */
    fun drawFrame(canvas: Canvas, timeUs: Long, background: Bitmap, card: Bitmap) {
        val scale = backgroundScale(timeUs)
        canvas.save()
        canvas.scale(scale, scale, frameWidth / 2f, frameHeight / 2f)
        canvas.drawBitmap(background, null, frameRect, layerPaint)
        canvas.restore()
        if (!framed) {
            drawCardFrame(canvas, timeUs, card)
            grain?.let {
                drawGrain(timeUs)
                canvas.drawBitmap(it, null, frameRect, layerPaint)
            }
            return
        }
        // Копия вокруг карточки: переливы, размытая неподвижная часть и размытый текст песни.
        flowLayer?.let {
            drawFlowBackground(timeUs)
            canvas.drawBitmap(it, null, copyRect(0f, 0f, width.toFloat(), height.toFloat()), layerPaint)
        }
        outerContent?.let { canvas.drawBitmap(it, null, frameRect, layerPaint) }
        outerLyrics?.let { small ->
            drawOuterLyrics(timeUs)
            val layer = lyricsLayer ?: return@let
            val l = lyricsCenterX - layer.width / 2f
            val t = lyricsCenterY - layer.height / 2f
            canvas.drawBitmap(small, null, copyRect(l, t, l + layer.width, t + layer.height), layerPaint)
        }
        canvas.save()
        canvas.translate(0f, cardTop)
        canvas.scale(cardScale, cardScale)
        canvas.clipRect(0, 0, width, height)
        // Фон карточки уже есть в [background]; переливы двигаются — их рисуем поверх.
        flowLayer?.let { canvas.drawBitmap(it, null, fullRect, layerPaint) }
        drawCardFrame(canvas, timeUs, card)
        canvas.restore()
        grain?.let {
            drawGrain(timeUs)
            canvas.drawBitmap(it, null, frameRect, layerPaint)
        }
    }

    /** Где на кадре окажется прямоугольник карточки в увеличенной копии. */
    private fun copyRect(l: Float, t: Float, r: Float, b: Float) =
        RectF(copyLeft + l * copyScale, t * copyScale, copyLeft + r * copyScale, b * copyScale)

    private val frameRect = Rect(0, 0, frameWidth, frameHeight)

    /** Всё содержимое карточки (без её фона) в координатах карточки. */
    private fun drawCardFrame(canvas: Canvas, timeUs: Long, card: Bitmap) {
        flowLayer?.takeIf { !framed }?.let {
            drawFlowBackground(timeUs)
            canvas.drawBitmap(it, null, fullRect, layerPaint)
        }
        particles?.let {
            drawParticles(timeUs)
            canvas.drawBitmap(it, null, fullRect, layerPaint)
        }
        canvas.drawBitmap(card, null, fullRect, layerPaint)
        raysLayer?.let {
            drawRays(timeUs)
            canvas.drawBitmap(it, coverCenterX - it.width / 2f, coverCenterY - it.height / 2f, layerPaint)
        }
        val pulse = coverScale(timeUs)
        coverLayer?.let {
            canvas.save()
            canvas.scale(pulse, pulse, coverCenterX, coverCenterY)
            canvas.drawBitmap(it, coverCenterX - it.width / 2f, coverCenterY - it.height / 2f, layerPaint)
            canvas.restore()
        }
        vinyl?.let {
            canvas.save()
            canvas.scale(pulse, pulse, coverCenterX, coverCenterY)
            canvas.rotate(vinylAngle(timeUs), coverCenterX, coverCenterY)
            canvas.drawBitmap(it, coverCenterX - it.width / 2f, coverCenterY - it.height / 2f, layerPaint)
            canvas.restore()
        }
        ringLayer?.let {
            drawRing(timeUs)
            canvas.drawBitmap(it, coverCenterX - it.width / 2f, ringCenterY - it.height / 2f, layerPaint)
        }
        textLayer?.let { canvas.drawBitmap(it, textLeft, titleTop.toFloat(), layerPaint) }
        lyricsLayer?.let {
            drawLyrics(timeUs)
            canvas.drawBitmap(it, lyricsCenterX - it.width / 2f, lyricsCenterY - it.height / 2f, layerPaint)
        }
        if (hasStrip) {
            drawStrip(timeUs)
            canvas.drawBitmap(strip, stripCenterX - strip.width / 2f, stripLayerTop.toFloat(), layerPaint)
        }
    }

    // ---------- Карточка в середине: копия вокруг ----------

    /**
     * Неподвижный фон всего кадра. Обычно — [drawBackground]. При «карточке в середине» — увеличенная
     * размытая копия карточки (фон, обложка, подписи) на весь кадр, чуть темнее, и посередине — фон карточки.
     */
    fun drawFrameBackground(): Bitmap {
        val inner = drawBackground()
        if (!framed) return inner
        val out = Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        if (flowLayer != null) {
            // Переливы двигаются — копия рисуется на каждом кадре; здесь только тёмная основа.
            canvas.drawColor(darken(flowColors[0], FLOW_BASE))
        } else {
            val snapshot = inner.copy(Bitmap.Config.ARGB_8888, true)
            Canvas(snapshot).drawBitmap(staticCard(), 0f, 0f, layerPaint)
            canvas.drawBitmap(blurredCopy(snapshot), null, copyRect(0f, 0f, width.toFloat(), height.toFloat()), layerPaint)
            snapshot.recycle()
            canvas.drawColor(Color.argb((COPY_DIM * 255).roundToInt(), 0, 0, 0))
        }
        val band = RectF(0f, cardTop, frameWidth.toFloat(), cardTop + height * cardScale)
        canvas.drawBitmap(inner, null, band, layerPaint)
        return out
    }

    /** Карточка без фона: обложка, подписи (и пластинка, если она отдельным слоем). */
    private fun staticCard(): Bitmap {
        val card = drawCard()
        val canvas = Canvas(card)
        coverLayer?.let { canvas.drawBitmap(it, coverCenterX - it.width / 2f, coverCenterY - it.height / 2f, layerPaint) }
        vinyl?.let { canvas.drawBitmap(it, coverCenterX - it.width / 2f, coverCenterY - it.height / 2f, layerPaint) }
        textLayer?.let { canvas.drawBitmap(it, textLeft, titleTop.toFloat(), layerPaint) }
        return card
    }

    /** Сильно размытая уменьшенная копия (растягивается — размытие от этого только мягче). */
    private fun blurredCopy(source: Bitmap): Bitmap {
        val w = max(8, source.width / COPY_SHRINK)
        val h = max(8, source.height / COPY_SHRINK)
        val small = resize(source, Rect(0, 0, source.width, source.height), w, h)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== source) small.recycle()
        ImageMath.boxBlurWithAlpha(pixels, w, h, COPY_BLUR)
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /** С переливами — размытая обложка и подписи поверх движущейся копии фона (полупрозрачные). */
    val outerContent: Bitmap? = if (framed && flowLayer != null) {
        Bitmap.createBitmap(frameWidth, frameHeight, Bitmap.Config.ARGB_8888).also { out ->
            val content = staticCard()
            val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = (OUTER_CONTENT_ALPHA * 255).roundToInt() }
            Canvas(out).drawBitmap(blurredCopy(content), null, copyRect(0f, 0f, width.toFloat(), height.toFloat()), paint)
            content.recycle()
        }
    } else {
        null
    }

    /** Размытая маленькая копия текста песни для копии вокруг карточки; обновляется каждый кадр. */
    val outerLyrics: Bitmap? = lyricsLayer?.takeIf { framed }?.let {
        Bitmap.createBitmap(max(4, it.width / COPY_SHRINK), max(4, it.height / COPY_SHRINK), Bitmap.Config.ARGB_8888)
    }
    private val outerLyricsCanvas: Canvas? = outerLyrics?.let { Canvas(it) }
    private var outerLyricsPixels = IntArray(0)
    private var drawnOuterLyricsFrame = -1
    private val shrinkPaint = Paint(Paint.FILTER_BITMAP_FLAG)

    fun drawOuterLyrics(timeUs: Long) {
        val small = outerLyrics ?: return
        val canvas = outerLyricsCanvas ?: return
        val layer = lyricsLayer ?: return
        val frame = frameAt(timeUs)
        if (frame == drawnOuterLyricsFrame) return
        drawnOuterLyricsFrame = frame
        drawLyrics(timeUs)
        small.eraseColor(Color.TRANSPARENT)
        canvas.drawBitmap(layer, null, Rect(0, 0, small.width, small.height), shrinkPaint)
        val n = small.width * small.height
        if (outerLyricsPixels.size != n) outerLyricsPixels = IntArray(n)
        small.getPixels(outerLyricsPixels, 0, small.width, 0, 0, small.width, small.height)
        ImageMath.boxBlurWithAlpha(outerLyricsPixels, small.width, small.height, 2)
        // Копия текста бледнее настоящего.
        for (i in 0 until n) {
            val p = outerLyricsPixels[i]
            val a = ((p ushr 24) * OUTER_LYRICS_ALPHA).toInt()
            outerLyricsPixels[i] = (a shl 24) or (p and 0x00FFFFFF)
        }
        small.setPixels(outerLyricsPixels, 0, small.width, 0, 0, small.width, small.height)
    }

    /** Положение и масштаб копии текста песни на кадре (для сборки видео). */
    val outerLyricsCenterX: Float get() = copyLeft + lyricsCenterX * copyScale
    val outerLyricsCenterY: Float get() = lyricsCenterY * copyScale
    val outerLyricsScale: Float get() = (lyricsLayer?.width ?: 1).toFloat() / (outerLyrics?.width ?: 1) * copyScale
    val outerLyricsScaleY: Float get() = (lyricsLayer?.height ?: 1).toFloat() / (outerLyrics?.height ?: 1) * copyScale
    val outerFlowScaleX: Float get() = width * copyScale / (flowLayer?.width ?: 1)
    val outerFlowScaleY: Float get() = height * copyScale / (flowLayer?.height ?: 1)

    // ---------- Вспомогательное ----------

    private fun frameAt(timeUs: Long): Int = (timeUs * fps / 1_000_000).toInt().coerceAtLeast(0)

    /** Значение массива по кадрам в момент [timeUs] (между кадрами — плавно, со сглаженными краями). */
    private fun valueAt(values: FloatArray, timeUs: Long): Float {
        if (values.isEmpty()) return 0f
        val n = values.size
        var position = timeUs * fps / 1_000_000f
        position = if (loop) position % n else position.coerceIn(0f, n - 1f)
        val i = position.toInt().coerceIn(0, n - 1)
        val next = if (loop) (i + 1) % n else min(i + 1, n - 1)
        val value = (values[i] + (values[next] - values[i]) * (position - i)).coerceIn(0f, 1f)
        return value * value * (3f - 2f * value)
    }

    /** Значение кривой по кадрам в момент [timeUs]: между кадрами — по прямой, без сглаживания. */
    private fun curveAt(values: FloatArray, timeUs: Long): Float {
        if (values.isEmpty()) return 0f
        val n = values.size
        var position = timeUs * fps / 1_000_000f
        position = if (loop) position % n else position.coerceIn(0f, n - 1f)
        val i = position.toInt().coerceIn(0, n - 1)
        val next = if (loop) (i + 1) % n else min(i + 1, n - 1)
        return values[i] + (values[next] - values[i]) * (position - i)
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
        StaticLayout.Builder.obtain(value, 0, value.length, paint, textWidth)
            .setAlignment(if (alignLeft) Layout.Alignment.ALIGN_NORMAL else Layout.Alignment.ALIGN_CENTER)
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

    /** Своя картинка без срезанных краёв ([VideoStyle.crop]). */
    private fun edgeRect(w: Int, h: Int): Rect {
        val c = style.crop.safe()
        val left = (w * c.left).roundToInt()
        val top = (h * c.top).roundToInt()
        val right = (w * (1f - c.right)).roundToInt().coerceAtLeast(left + 1)
        val bottom = (h * (1f - c.bottom)).roundToInt().coerceAtLeast(top + 1)
        return Rect(left, top, right, bottom)
    }

    /** Часть картинки с пропорциями кадра (из середины; [squareFirst] — сначала квадрат, как у обложки). */
    private fun frameCrop(image: Bitmap, squareFirst: Boolean, edges: Boolean = false): Rect {
        val base = when {
            squareFirst -> centerCrop(image)
            edges -> edgeRect(image.width, image.height)
            else -> Rect(0, 0, image.width, image.height)
        }
        val frameRatio = width.toFloat() / height
        val ratio = base.width().toFloat() / base.height()
        return if (ratio > frameRatio) {
            val w = (base.height() * frameRatio).roundToInt().coerceIn(1, base.width())
            val x = base.left + (base.width() - w) / 2
            Rect(x, base.top, x + w, base.bottom)
        } else {
            val h = (base.width() / frameRatio).roundToInt().coerceIn(1, base.height())
            val y = base.top + (base.height() - h) / 2
            Rect(base.left, y, base.right, y + h)
        }
    }

    /**
     * Часть [rect] картинки размером [w]×[h]. Сильно уменьшаем по шагам вдвое: за один раз
     * картинка вышла бы «рваной» и мутной.
     */
    private fun resize(source: Bitmap, rect: Rect, w: Int, h: Int): Bitmap {
        var current = Bitmap.createBitmap(source, rect.left, rect.top, rect.width(), rect.height())
        while (current.width >= w * 2 && current.height >= h * 2) {
            val next = Bitmap.createScaledBitmap(current, current.width / 2, current.height / 2, true)
            if (current !== source && current !== next) current.recycle()
            current = next
        }
        val result = Bitmap.createScaledBitmap(current, w, h, true)
        if (current !== source && current !== result) current.recycle()
        return result
    }

    companion object {
        private const val BLACK = 0xFF0B0B0F.toInt()
        private const val DEFAULT_ACCENT = 0xFFB388FF.toInt()

        private const val SIDE = 80

        /** Раскладка «слева»: блок обложки — доля высоты и ширины кадра, отступы колонки справа. */
        private const val SIDE_COVER_HEIGHT = 0.85f
        private const val SIDE_COVER_VERTICAL = 0.8f
        private const val SIDE_COVER_WIDE = 0.6f
        private const val SIDE_GAP = 56
        private const val SIDE_RIGHT = 60

        /** Раскладка «слева целиком»: отступ слева, обложка (доля ширины), промежуток до текста. */
        private const val LEFT_MARGIN = 0.065f
        private const val LEFT_COVER_WIDE = 0.34f
        private const val LEFT_COVER_VERTICAL = 0.40f
        private const val LEFT_GAP = 0.055f
        private const val LEFT_VERTICAL_MARGIN = 0.1f
        private const val LEFT_INFO_GAP = 0.045f
        private const val LEFT_LYRICS_MARGIN = 0.04f

        /** Копия вокруг карточки: во сколько раз уменьшается перед размытием, размытие, затемнение. */
        private const val COPY_SHRINK = 6
        private const val COPY_BLUR = 2
        private const val COPY_DIM = 0.15f
        private const val OUTER_CONTENT_ALPHA = 0.85f
        private const val OUTER_LYRICS_ALPHA = 0.85f

        /** Переливы: слой в [FLOW_SCALE] раз меньше кадра, сколько пятен и их периоды (с). */
        private const val FLOW_SCALE = 8
        /** Основа под пятнами — цвет обложки, затемнённый до этой доли. */
        private const val FLOW_BASE = 0.45f
        private const val FLOW_BLOBS = 5
        private val FLOW_PERIODS = floatArrayOf(23f, 31f, 19f, 37f, 27f)

        /** Строки «потоком»: где текущая строка (доля высоты колонки), промежуток (доля размера), прокрутка. */
        private const val FLOW_ANCHOR = 0.36f
        private const val FLOW_GAP = 0.5f
        private const val SCROLL_MS = 520f
        /** Прозрачность: спетые строки, неспетые слова текущей строки (с закраской), следующие строки. */
        private const val FLOW_SUNG = 0.62f
        private const val FLOW_UNSUNG = 0.5f
        private const val FLOW_AHEAD = 0.4f
        private const val FLOW_FADE = 0.88f
        /** Размытие следующих строк (доля размера шрифта на каждую строку вперёд, до трёх). */
        private const val FLOW_BLUR = 0.022f

        /** Размытые строки-картинки: шаг силы размытия (px) и сколько держать. */
        private const val BLUR_STEP = 2
        private const val MAX_BLURRED_LINES = 24
        private const val EDGE_FADE_TOP = 0.1f
        private const val EDGE_FADE_BOTTOM = 0.16f

        /** Мягкий край закраски (доля размера шрифта). */
        private const val SOFT_EDGE = 0.45f

        // Поющееся слово (замерено по видео Apple Music: «fates» тянут ~1 с — свечение почти вдвое ярче
        // спетого слова, пик — к концу слова, гаснет за ~0,4 с; слово приподнимается на ~0,05 строки).
        /** Подъём слова, пока его поют (доля размера шрифта). */
        private const val LIFT = 0.025f
        private const val LIFT_LEAD_MS = 60f
        private const val LIFT_RISE_MS = 220f
        private const val LIFT_SETTLE_MS = 380f
        /** Слово длиннее этого начинает светиться; к EMPHASIS_FULL_MS — в полную силу. */
        private const val EMPHASIS_MIN_MS = 600f
        private const val EMPHASIS_FULL_MS = 1400f
        private const val EMPHASIS_SCALE = 0.035f
        private const val EMPHASIS_LIFT = 0.02f
        /** Свечение: плотное у букв (GLOW) и широкое мягкое (HALO), в долях размера шрифта. */
        private const val GLOW_RADIUS = 0.07f
        private const val GLOW_ALPHA = 1f
        private const val HALO_RADIUS = 0.24f
        private const val HALO_ALPHA = 0.8f
        private const val GLOW_RISE_MS = 300f
        private const val GLOW_FADE_MS = 450f

        /** Точки в паузах: высота строки и радиус точки (доли размера шрифта), появление и исчезание. */
        private const val DOTS_HEIGHT = 0.9f
        private const val DOT_RADIUS = 0.13f
        private const val DOTS_IN_MS = 300f
        private const val DOTS_OUT_MS = 450f
        private const val MIN_PAUSE_MS = 2_500L

        /** Текст песни. */
        private const val LYRICS_GAP = 40
        private const val LYRICS_PAD = 48
        private const val LYRICS_SIZE_VERTICAL = 64f
        private const val LYRICS_SIZE_WIDE = 76f
        private const val NEIGHBOUR_SIZE = 0.62f
        private const val NEIGHBOUR_ALPHA = 0.5f
        /** Каждая следующая соседняя строка бледнее предыдущей во столько раз. */
        private const val NEIGHBOUR_FADE = 0.72f
        /** Промежуток между соседними строками — доля размера текста. */
        private const val NEIGHBOUR_GAP = 0.3f
        private const val APPEAR_MS = 450f
        private const val TYPE_MS_PER_CHAR = 45f
        private const val MAX_SWAY_DEGREES = 3.5f
        /** На сильном басе текст больше на 7 %. */
        private const val LYRICS_BEAT = 0.07f
        private const val MAX_CONTENT = 1000
        private const val MAX_COVER = 720
        private const val MIN_COVER = 240
        private const val MIN_MARGIN = 40
        private const val GAP_COVER = 64
        private const val GAP_TITLE = 16
        private const val GAP_TEXT = 72

        private const val STRIP_PAD = 20
        private const val TIME_ROW = 48

        /** Кольцо полосок: обложка + промежуток + полоски; доли размера обложки. */
        private const val MAX_RING_BLOCK = 960
        private const val RING_GAP = 0.05f
        private const val RING_DEPTH = 0.2f
        private const val RING_BARS = 96
        /** Сколько «волн» по кругу у стиля «Волна». */
        private const val RING_WAVES = 48

        /** Самое сильное размытие рисунка (сигма) — доля меньшей стороны кадра. */
        private const val MAX_DRAWING_BLUR = 0.04f
        private const val MIN_BAR = 10f
        private const val TIME_GAP = 26

        private const val WAVELENGTH = 26f
        private const val WAVE_SPEED = 0.8f

        /** Медленный наезд: за всю песню фон увеличивается на 12 %. */
        private const val DRIFT_ZOOM = 0.12f
        /** «Дыхание»: удар баса увеличивает фон не больше чем на 3 %. */
        private const val BREATH_ZOOM = 0.03f
        private const val VINYL_TURN_SECONDS = 8f
        /** На сильном ударе при силе 100 % обложка больше на 30 % (несколько инструментов — складываются). */
        private const val MAX_PULSE = 0.3f
        private const val MIN_COVER_SCALE = 0.85f
        private const val MAX_COVER_SCALE = 1.6f
        /** Высокие полоски не доходят до подписи на столько пикселей. */
        private const val LIFT_GAP = 14
        /** Слой обложки больше её самой — чтобы влезли свечение и тень. */
        private const val COVER_LAYER = 1.5f
        private const val RAYS = 220

        /** Сторона картинки-ореола частиц (точек). */
        private const val HALO_SPRITE = 64
        private const val GRAIN_POINTS = 2200
        private const val GRAIN_FPS = 30
        private const val PARTICLE_FPS = 60
        /** На полном басе частицы летят в 2,5 раза быстрее (плавно разгоняются и тормозят). */
        private const val PARTICLE_BOOST = 1.5f
        private const val DEFAULT_BARS = 48

        /** Самое сильное размытие фона (сигма) — доля длинной стороны кадра. */
        private const val MAX_BLUR = 0.05f
        /** Размываем уменьшенную картинку с такой сигмой (в её точках). */
        private const val WORK_SIGMA = 4f
        /** Затемнение фона на «100 %» — почти чёрный, но картинка ещё угадывается. */
        private const val MAX_DIM = 0.9f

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

        /**
         * Самые заметные цвета обложки (до 4): оттенки, которых на ней больше всего, с поправкой на
         * яркость — для «Переливов». Если обложки нет или она серая — [accent] и соседние оттенки.
         */
        fun paletteOf(bitmap: Bitmap?, accent: Int, secondary: Int): IntArray {
            val fallback = intArrayOf(accent, secondary, shiftHue(accent, -50f), shiftHue(accent, 100f))
            if (bitmap == null) return fallback
            val small = Bitmap.createScaledBitmap(bitmap, 32, 32, true)
            val bins = 12
            val weight = FloatArray(bins)
            val sums = Array(bins) { FloatArray(3) }
            val hsv = FloatArray(3)
            for (y in 0 until small.height) {
                for (x in 0 until small.width) {
                    Color.colorToHSV(small.getPixel(x, y), hsv)
                    if (hsv[1] < 0.2f || hsv[2] < 0.15f) continue
                    val b = ((hsv[0] / 360f) * bins).toInt().coerceIn(0, bins - 1)
                    val wgt = hsv[1] * hsv[2]
                    weight[b] += wgt
                    sums[b][0] += hsv[0] * wgt
                    sums[b][1] += hsv[1] * wgt
                    sums[b][2] += hsv[2] * wgt
                }
            }
            if (small !== bitmap) small.recycle()
            val order = (0 until bins).filter { weight[it] > 0.5f }.sortedByDescending { weight[it] }.take(4)
            if (order.isEmpty()) return fallback
            val colors = order.map { b ->
                val wgt = weight[b]
                Color.HSVToColor(
                    floatArrayOf(
                        sums[b][0] / wgt,
                        (sums[b][1] / wgt).coerceIn(0.6f, 1f),
                        (sums[b][2] / wgt).coerceIn(0.65f, 0.95f),
                    ),
                )
            }
            // Меньше трёх оттенков — добавляем соседние, чтобы переливы не были одноцветными.
            val result = colors.toMutableList()
            var shift = 35f
            while (result.size < 3) {
                result += shiftHue(colors[0], shift)
                shift = -shift * 1.5f
            }
            return result.toIntArray()
        }

        fun shiftHue(color: Int, degrees: Float): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            if (hsv[1] < 0.1f) return color
            hsv[0] = (hsv[0] + degrees + 360f) % 360f
            return Color.HSVToColor(hsv)
        }

        private fun blend(from: Int, to: Int, t: Float): Int {
            fun mix(shift: Int) = (((from shr shift) and 0xFF) + (((to shr shift) and 0xFF) - ((from shr shift) and 0xFF)) * t).roundToInt()
            return Color.argb(255, mix(16), mix(8), mix(0))
        }

        private fun darken(color: Int, factor: Float): Int {
            val hsv = FloatArray(3)
            Color.colorToHSV(color, hsv)
            hsv[2] *= factor
            return Color.HSVToColor(hsv)
        }
    }
}
