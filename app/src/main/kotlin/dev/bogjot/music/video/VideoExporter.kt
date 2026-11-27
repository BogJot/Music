@file:OptIn(UnstableApi::class)

package dev.bogjot.music.video

import dev.bogjot.music.domain.KaraokeLine
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.Presentation
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.RgbAdjustment
import androidx.media3.effect.RgbFilter
import androidx.media3.effect.GaussianBlur
import androidx.media3.effect.Crop
import androidx.media3.common.Effect
import androidx.media3.common.OverlaySettings
import androidx.media3.effect.StaticOverlaySettings
import androidx.media3.effect.TextureOverlay
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import dev.bogjot.music.data.LibraryRepository
import dev.bogjot.music.library.Downloads
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.io.File
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Песня, из которой делаем видео. */
data class VideoSource(
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val playbackUrl: String,
    val durationMs: Long?,
    /** Песня обрезана для прослушивания — видео по умолчанию из этого же куска. */
    val trimStartMs: Long? = null,
    val trimEndMs: Long? = null,
)

/**
 * «Сохранить как видео»: видео со звуком песни, обложкой, названием, исполнителем и полосой
 * длительности, которая прыгает в такт музыке. Внешний вид — [VideoStyle] (формат, фон, полоски,
 * обложка, эффекты). Готовое видео попадает в Галерею (папка Movies/Music).
 *
 * Шаги: звук (скачанный файл или временная загрузка) → разбор громкости по кадрам →
 * сборка видео через Media3 Transformer (фон-картинка + слои поверх + звук) → в Галерею.
 */
class VideoExporter(
    private val context: Context,
    private val scope: CoroutineScope,
    private val library: LibraryRepository,
    private val downloads: Downloads,
    private val client: OkHttpClient,
    private val styles: VideoStyleStore,
) {
    sealed interface State {
        val title: String

        data class Working(override val title: String, val stage: String, val fraction: Float) : State
        /** [sizeBytes] — сколько весит готовое видео. */
        data class Done(override val title: String, val uri: Uri, val sizeBytes: Long) : State
        data class Failed(override val title: String, val message: String) : State
    }

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state.asStateFlow()

    private var job: Job? = null
    private val workDir get() = File(context.cacheDir, "video")
    private val artworks = ArtworkLoader(client)

    /**
     * Начать делать видео (если уже делается другое — не начинаем). Возвращает false, если занято.
     * [cover] — своя обложка вместо обложки песни.
     */
    fun start(
        source: VideoSource,
        style: VideoStyle,
        cover: Bitmap? = null,
        trim: VideoTrim = VideoTrim(),
        lyrics: List<KaraokeLine> = emptyList(),
    ): Boolean {
        if (job?.isActive == true) return false
        val name = "${source.artist} — ${source.title}"
        _state.value = State.Working(name, "Готовлюсь…", 0f)
        job = scope.launch {
            try {
                val (uri, size) = export(source, style, cover, trim, lyrics) { stage, fraction ->
                    _state.value = State.Working(name, stage, fraction)
                }
                _state.value = State.Done(name, uri, size)
            } catch (e: CancellationException) {
                _state.value = null
                throw e
            } catch (e: Throwable) {
                _state.value = State.Failed(name, friendly(e))
            } finally {
                withContext(Dispatchers.IO + kotlinx.coroutines.NonCancellable) { workDir.deleteRecursively() }
            }
        }
        return true
    }

    fun cancel() {
        job?.cancel()
        _state.value = null
    }

    /** Закрыть сообщение о готовом видео или ошибке. */
    fun dismiss() {
        if (job?.isActive != true) _state.value = null
    }

    private suspend fun export(
        source: VideoSource,
        style: VideoStyle,
        cover: Bitmap?,
        trim: VideoTrim,
        lyrics: List<KaraokeLine>,
        report: (String, Float) -> Unit,
    ): Pair<Uri, Long> {
        val dir = workDir.apply { deleteRecursively(); mkdirs() }

        // 1. Звук: скачанный файл или временная загрузка.
        val local = library.localPathFor(source.playbackUrl)?.let(::File)?.takeIf { it.exists() }
        val download = if (local == null) DOWNLOAD_SHARE else 0f
        val audio = local ?: run {
            report("Скачиваю песню…", 0f)
            downloads.fetchToFile(
                url = source.playbackUrl,
                title = source.title,
                artist = source.artist,
                durationMs = source.durationMs,
                target = File(dir, "audio.tmp"),
            ) { f -> report("Скачиваю песню…", f * download) }
        }

        // 2. Громкость по кадрам и обложка.
        val analysis = withContext(Dispatchers.Default) {
            AudioAnalyzer.analyze(audio, FPS, BARS) { f ->
                report("Слушаю песню…", download + f * ANALYSIS_SHARE)
            }
        }
        if (analysis.durationMs <= 0 || analysis.frames.isEmpty()) throw IOException("в файле нет звука")
        // Отрезок песни: громкость берём только для него, видео начинается с его начала.
        val startMs = trim.startMs.coerceIn(0, analysis.durationMs - 1000)
        val endMs = (trim.endMs ?: analysis.durationMs).coerceIn(startMs + 1000, analysis.durationMs)
        val firstFrame = (startMs * FPS / 1000).toInt().coerceIn(0, analysis.frames.size - 1)
        val lastFrame = (endMs * FPS / 1000).toInt().coerceIn(firstFrame + 1, analysis.frames.size)
        val clipMs = endMs - startMs
        val clipFrames = analysis.frames.subList(firstFrame, lastFrame)
        val clipBass = analysis.bass.copyOfRange(
            firstFrame.coerceAtMost(analysis.bass.size),
            lastFrame.coerceAtMost(analysis.bass.size),
        )
        val clipBands = analysis.bands.subList(
            firstFrame.coerceAtMost(analysis.bands.size),
            lastFrame.coerceAtMost(analysis.bands.size),
        )
        val artwork = cover ?: artwork(source.artworkUrl)
        val custom = if (style.background == BackgroundKind.CUSTOM) {
            withContext(Dispatchers.IO) { styles.loadCustomBackground() }
        } else {
            null
        }

        // 3. Фон — картинкой; остальное ляжет поверх отдельными слоями.
        val card = VideoCard(
            title = source.title,
            artist = source.artist,
            artwork = artwork,
            customBackground = custom,
            style = style,
            durationMs = clipMs,
            frames = clipFrames,
            bass = clipBass,
            bands = clipBands,
            bandHz = analysis.bandHz,
            fps = FPS,
            lyrics = lyrics,
            lyricsOffsetMs = startMs,
        )
        val background = File(dir, "background.png")
        withContext(Dispatchers.Default) {
            val bitmap = card.drawFrameBackground()
            background.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
        }

        // Своё видео на фоне.
        val backgroundVideo = if (card.videoBackground) {
            styles.backgroundVideoFile.takeIf { it.exists() } ?: throw IOException("видео для фона не найдено — выберите его заново")
        } else {
            null
        }

        // 4. Сборка видео.
        val output = File(dir, "video.mp4")
        val start = download + ANALYSIS_SHARE
        transform(card, background, backgroundVideo, audio, startMs, endMs, style, output) { f ->
            report("Собираю видео…", start + f * (1f - start))
        }

        // 5. В Галерею.
        report("Сохраняю…", 1f)
        val size = output.length()
        val uri = withContext(Dispatchers.IO) { saveToGallery(output, "${source.artist} - ${source.title}") }
        return uri to size
    }

    private suspend fun transform(
        card: VideoCard,
        background: File,
        backgroundVideo: File?,
        audio: File,
        startMs: Long,
        endMs: Long,
        style: VideoStyle,
        output: File,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.Main) {
        val quality = style.quality
        val durationMs = endMs - startMs
        val fadeInMs = (style.fadeIn * 1000).toLong().coerceAtMost(durationMs / 2)
        val fadeOutMs = (style.fadeOut * 1000).toLong().coerceAtMost(durationMs / 2)
        val videoEffects = ArrayList<Effect>()

        // Фон может медленно наезжать или «дышать» на басах. Остальное стоит на месте.
        val backgroundMotion: Effect? = if (card.backgroundMoves) {
            MatrixTransformation { timeUs ->
                val scale = card.backgroundScale(timeUs)
                Matrix().apply { setScale(scale, scale) }
            }
        } else {
            null
        }
        if (backgroundVideo == null) backgroundMotion?.let { videoEffects += it }

        // Положение слоя на кадре: середина — ([x], [y]) в пикселях кадра, размер — [scaleX]×[scaleY].
        fun onFrame(bitmap: Bitmap, x: Float, y: Float, scaleX: Float = 1f, scaleY: Float = scaleX): StaticOverlaySettings.Builder =
            overlayPlacement(card.frameWidth, card.frameHeight, bitmap.width, bitmap.height, x, y, scaleX, scaleY)

        // Слой карточки: середина — ([centerX], [centerY]) в пикселях карточки, размер — [scale] (при
        // «карточке в середине» карточка уменьшена и сдвинута, см. VideoCard.frameX/frameY).
        val k = card.cardScale
        fun at(bitmap: Bitmap, centerX: Float, centerY: Float, scaleX: Float = 1f, scaleY: Float = scaleX): StaticOverlaySettings.Builder =
            onFrame(bitmap, card.frameX(centerX), card.frameY(centerY), scaleX * k, scaleY * k)

        val overlays = ArrayList<TextureOverlay>()

        // Карточка в середине: вокруг неё — увеличенная размытая копия (переливы, обложка, текст песни).
        if (card.framed) {
            card.flowLayer?.let { flow ->
                val settings = onFrame(flow, card.frameWidth / 2f, card.frameHeight / 2f, card.outerFlowScaleX, card.outerFlowScaleY).build()
                overlays += layer(flow, { settings }) { card.drawFlowBackground(it) }
            }
            card.outerContent?.let { overlays += BitmapOverlay.createStaticBitmapOverlay(StraightAlpha.copyOf(it)) }
            card.outerLyrics?.let { small ->
                val settings = onFrame(small, card.outerLyricsCenterX, card.outerLyricsCenterY, card.outerLyricsScale, card.outerLyricsScaleY).build()
                overlays += layer(small, { settings }) { card.drawOuterLyrics(it) }
            }
        }

        // Под видео-фоном картинка фона прозрачная; в ней только рисунок пальцем — кладём его поверх видео.
        if (backgroundVideo != null && !card.style.drawing.isEmpty) {
            val drawing = withContext(Dispatchers.Default) {
                StraightAlpha.copyOf(android.graphics.BitmapFactory.decodeFile(background.path))
            }
            overlays += BitmapOverlay.createStaticBitmapOverlay(drawing)
        }

        // Переливы обложки: маленький слой, растянутый на весь кадр (пятна мягкие — растяжение не видно).
        val middleX = card.width / 2f
        val middleY = card.height / 2f
        card.flowLayer?.let { flow ->
            val s = card.flowScale
            val settings = at(flow, middleX, middleY, s).build()
            overlays += layer(flow, { settings }) { card.drawFlowBackground(it) }
        }

        // Частицы: слой в половину размера карточки, растянутый вдвое.
        card.particles?.let { particles ->
            val settings = at(particles, middleX, middleY, 2f).build()
            overlays += layer(particles, { settings }) { card.drawParticles(it) }
        }

        // Виньетка, свечение, обложка и подписи — один неподвижный слой размером с карточку.
        val cardBitmap = withContext(Dispatchers.Default) { StraightAlpha.copyOf(card.drawCard()) }
        if (card.framed) {
            val settings = at(cardBitmap, middleX, middleY).build()
            overlays += layer(cardBitmap, { settings })
        } else {
            overlays += BitmapOverlay.createStaticBitmapOverlay(cardBitmap)
        }

        // Лучи от обложки — длина по громкости.
        card.raysLayer?.let { rays ->
            val settings = at(rays, card.coverCenterX, card.coverCenterY).build()
            overlays += layer(rays, { settings }) { card.drawRays(it) }
        }

        // Обложка, которая прыгает под музыку.
        card.coverLayer?.let { cover ->
            overlays += layer(cover, { t ->
                val s = card.coverScale(t)
                at(cover, card.coverCenterX, card.coverCenterY, s).build()
            })
        }

        // Пластинка крутится (и прыгает под музыку, если включено).
        card.vinyl?.let { vinyl ->
            overlays += layer(vinyl, { t ->
                val s = card.coverScale(t)
                at(vinyl, card.coverCenterX, card.coverCenterY, s).setRotationDegrees(-card.vinylAngle(t)).build()
            })
        }

        // Кольцо полосок вокруг круглой обложки.
        card.ringLayer?.let { ring ->
            val settings = at(ring, card.coverCenterX, card.ringCenterY).build()
            overlays += layer(ring, { settings }) { card.drawRing(it) }
        }

        // Подписи поверх прыгающей обложки.
        card.textLayer?.let { text ->
            val settings = at(text, card.textCenterX, card.textCenterY).build()
            overlays += layer(text, { settings })
        }

        // Текст песни справа от обложки — свой для каждого кадра.
        card.lyricsLayer?.let { lyrics ->
            val settings = at(lyrics, card.lyricsCenterX, card.lyricsCenterY).build()
            overlays += layer(lyrics, { settings }) { card.drawLyrics(it) }
        }

        // Полоса длительности (в режиме кольца — только время) — своя для каждого кадра.
        if (card.hasStrip) {
            val settings = at(card.strip, card.stripCenterX, card.stripCenterY).build()
            overlays += layer(card.strip, { settings }) { card.drawStrip(it) }
        }

        // Зерно плёнки — поверх всего кадра.
        card.grain?.let { grain ->
            val settings = StaticOverlaySettings.Builder()
                .setScale(card.frameWidth.toFloat() / grain.width, card.frameHeight.toFloat() / grain.height).build()
            overlays += layer(grain, { settings }) { card.drawGrain(it) }
        }
        // Затухание: чёрный слой поверх всего, прозрачность — по времени.
        if (fadeInMs > 0 || fadeOutMs > 0) {
            val black = Bitmap.createBitmap(card.frameWidth, card.frameHeight, Bitmap.Config.ARGB_8888).apply { eraseColor(android.graphics.Color.BLACK) }
            overlays += object : BitmapOverlay() {
                override fun getBitmap(presentationTimeUs: Long): Bitmap = black

                override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
                    val ms = presentationTimeUs / 1000f
                    var visible = 1f
                    if (fadeInMs > 0) visible = minOf(visible, ms / fadeInMs)
                    if (fadeOutMs > 0) visible = minOf(visible, (durationMs - ms) / fadeOutMs)
                    return StaticOverlaySettings.Builder().setAlphaScale(1f - visible.coerceIn(0f, 1f)).build()
                }
            }
        }
        // Сжатие: кадр собирается в полном размере, а для маленького файла уменьшается в конце.
        val frameShortSide = minOf(card.frameWidth, card.frameHeight)
        val shrink: Effect? = if (quality.shortSide < frameShortSide) Presentation.createForShortSide(quality.shortSide) else null

        val videoSequence: EditedMediaItemSequence
        val compositionEffects = ArrayList<Effect>()
        if (backgroundVideo == null) {
            videoEffects += overlayPasses(overlays)
            shrink?.let { videoEffects += it }
            val picture = MediaItem.Builder()
                .setUri(Uri.fromFile(background))
                .setMimeType(MimeTypes.IMAGE_PNG)
                .setImageDurationMs(durationMs)
                .build()
            val video = EditedMediaItem.Builder(picture)
                .setFrameRate(quality.fps)
                .setEffects(Effects(listOf(), videoEffects))
                .build()
            videoSequence = EditedMediaItemSequence.withVideoFrom(listOf(video))
        } else {
            // Своё видео по кругу; слои — поверх всего кадра (эффекты всей сборки).
            val clip = EditedMediaItem.Builder(MediaItem.fromUri(Uri.fromFile(backgroundVideo)))
                .setRemoveAudio(true)
                .setEffects(Effects(listOf(), backgroundVideoEffects(card, quality.fps, backgroundMotion)))
                .build()
            videoSequence = EditedMediaItemSequence.Builder(listOf(clip)).setIsLooping(true).build()
            compositionEffects += overlayPasses(overlays)
            shrink?.let { compositionEffects += it }
        }
        val soundItem = MediaItem.Builder()
            .setUri(Uri.fromFile(audio))
            .setClippingConfiguration(
                MediaItem.ClippingConfiguration.Builder().setStartPositionMs(startMs).setEndPositionMs(endMs).build(),
            )
            .build()
        val audioEffects = if (fadeInMs > 0 || fadeOutMs > 0) listOf(FadeAudioProcessor(durationMs, fadeInMs, fadeOutMs)) else emptyList()
        val sound = EditedMediaItem.Builder(soundItem)
            .setRemoveVideo(true)
            .setEffects(Effects(audioEffects, listOf()))
            .build()
        val composition = Composition.Builder(
            videoSequence,
            EditedMediaItemSequence.withAudioFrom(listOf(sound)),
        )
            .setEffects(Effects(listOf(), compositionEffects))
            // Видео с телефона бывает HDR — переводим в обычные цвета, как у остального кадра.
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()

        coroutineScope {
            var transformer: Transformer? = null
            val poller = launch {
                val holder = ProgressHolder()
                while (isActive) {
                    val t = transformer
                    if (t != null && t.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                        onProgress(holder.progress / 100f)
                    }
                    delay(300)
                }
            }
            try {
                suspendCancellableCoroutine { cont ->
                    val encoders = DefaultEncoderFactory.Builder(context)
                        .setRequestedVideoEncoderSettings(
                            VideoEncoderSettings.Builder().setBitrate(quality.videoBitrate).build(),
                        )
                        .setRequestedAudioEncoderSettings(
                            AudioEncoderSettings.Builder().setBitrate(quality.audioBitrate).build(),
                        )
                        .build()
                    val t = Transformer.Builder(context)
                        .setEncoderFactory(encoders)
                        .setVideoMimeType(MimeTypes.VIDEO_H264)
                        .setAudioMimeType(MimeTypes.AUDIO_AAC)
                        .addListener(object : Transformer.Listener {
                            override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                                if (cont.isActive) cont.resume(Unit)
                            }

                            override fun onError(
                                composition: Composition,
                                exportResult: ExportResult,
                                exportException: ExportException,
                            ) {
                                if (cont.isActive) cont.resumeWithException(exportException)
                            }
                        })
                        .build()
                    transformer = t
                    cont.invokeOnCancellation { scope.launch(Dispatchers.Main) { t.cancel() } }
                    t.start(composition, output.path)
                }
            } finally {
                poller.cancel()
            }
        }
    }

    /**
     * Своё видео на фоне: обрезать по кадру, размыть, обесцветить и затемнить — как картинку.
     * Сильное размытие делается на уменьшенном кадре (так в разы быстрее), потом кадр растягивается.
     */
    private fun backgroundVideoEffects(card: VideoCard, fps: Int, motion: Effect?): List<Effect> {
        val effects = ArrayList<Effect>()
        val w = card.frameWidth
        val h = card.frameHeight
        // Срезанные края: остаётся середина, она и заполняет кадр.
        val c = card.style.crop.safe()
        if (!c.isEmpty) {
            effects += Crop(-1f + 2f * c.left, 1f - 2f * c.right, -1f + 2f * c.bottom, 1f - 2f * c.top)
        }
        val sigma = card.backgroundBlurSigma
        if (sigma >= 0.5f) {
            val factor = maxOf(1f, sigma / BLUR_WORK_SIGMA)
            val sw = maxOf(16, (w / factor).toInt() / 2 * 2)
            val sh = maxOf(16, (h / factor).toInt() / 2 * 2)
            effects += Presentation.createForWidthAndHeight(sw, sh, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
            effects += GaussianBlur(sigma / factor)
            effects += Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_STRETCH_TO_FIT)
        } else {
            effects += Presentation.createForWidthAndHeight(w, h, Presentation.LAYOUT_SCALE_TO_FIT_WITH_CROP)
        }
        if (card.style.has(VideoEffect.BLACK_WHITE)) effects += RgbFilter.createGrayscaleFilter()
        val keep = 1f - card.backgroundDim
        if (keep < 0.999f) {
            effects += RgbAdjustment.Builder().setRedScale(keep).setGreenScale(keep).setBlueScale(keep).build()
        }
        motion?.let { effects += it }
        effects += FrameDropEffect.createDefaultFrameDropEffect(fps.toFloat())
        return effects
    }

    /**
     * Слои — несколькими проходами по [LAYERS_PER_PASS]: в одном проходе Media3 берёт не больше
     * 15 слоёв, а видеочипу телефона легче с немногими слоями за раз. Порядок слоёв сохраняется.
     */
    private fun overlayPasses(overlays: List<TextureOverlay>): List<Effect> =
        overlays.chunked(LAYERS_PER_PASS).map { OverlayEffect(it) }

    /**
     * Слой для Media3. [draw] перерисовывает картинку к кадру (null — картинка не меняется),
     * [settings] — где и как её положить. Картинка передаётся с «обычными» цветами ([StraightAlpha]).
     */
    private fun layer(
        bitmap: Bitmap,
        settings: (Long) -> OverlaySettings,
        draw: ((Long) -> Unit)? = null,
    ): BitmapOverlay {
        val straight = StraightAlpha(bitmap)
        return object : BitmapOverlay() {
            override fun getBitmap(presentationTimeUs: Long): Bitmap {
                draw?.invoke(presentationTimeUs)
                return straight.get()
            }

            override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings = settings(presentationTimeUs)
        }
    }

    /** Обложка в самом лучшем качестве, какое есть (null — нет или не загрузилась). */
    suspend fun artwork(url: String?): Bitmap? = withContext(Dispatchers.IO) { artworks.load(url) }

    private fun saveToGallery(file: File, name: String): Uri {
        val resolver = context.contentResolver
        val safeName = name.replace(Regex("""[\\/:*?"<>|\n\r]"""), "_").take(120)
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "$safeName.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/Music")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("не удалось сохранить в Галерею")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: throw IOException("не удалось сохранить в Галерею")
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return uri
    }

    private fun friendly(e: Throwable): String = when (e) {
        // Самая глубокая причина — чтобы по сообщению было видно, что именно не получилось.
        is ExportException -> "Телефон не смог собрать видео (${e.errorCodeName})" +
            (rootCause(e).takeIf { it !== e }?.let { "\n${it.javaClass.simpleName}: ${it.message.orEmpty()}" } ?: "")
        else -> e.message ?: e.javaClass.simpleName
    }

    private fun rootCause(e: Throwable): Throwable {
        var current = e
        repeat(10) { current = current.cause ?: return current }
        return current
    }

    private companion object {
        /** Звук разбирается 60 раз в секунду (а кадров в видео — 30 или 60, см. [VideoQuality]). */
        const val FPS = 60
        const val BARS = 48

        /** Доли общей полоски прогресса: загрузка звука и разбор громкости. */
        const val DOWNLOAD_SHARE = 0.2f
        const val ANALYSIS_SHARE = 0.15f

        /** Размытие видео-фона делается на кадре, уменьшенном до такой сигмы. */
        const val BLUR_WORK_SIGMA = 6f

        /** Сколько слоёв кладётся на кадр за один проход (см. [overlayPasses]). */
        const val LAYERS_PER_PASS = 6
    }
}
