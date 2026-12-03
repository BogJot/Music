@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.bogjot.music.ui

import android.graphics.Bitmap
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.R
import dev.bogjot.music.domain.BandGains
import dev.bogjot.music.domain.Drawing
import dev.bogjot.music.domain.ParticleKind
import dev.bogjot.music.domain.PreviewMusic
import dev.bogjot.music.domain.Spectrum
import dev.bogjot.music.domain.Stroke
import dev.bogjot.music.video.VideoTrim
import dev.bogjot.music.video.PulseSource
import dev.bogjot.music.video.DrawingPainter
import dev.bogjot.music.video.BackgroundKind
import dev.bogjot.music.video.EdgeCrop
import dev.bogjot.music.video.BarsColor
import dev.bogjot.music.video.BarsStyle
import dev.bogjot.music.video.CoverShape
import dev.bogjot.music.video.CoverLayout
import dev.bogjot.music.video.LyricsAppear
import dev.bogjot.music.video.LyricsFont
import dev.bogjot.music.domain.KaraokeLine
import dev.bogjot.music.video.GradientDirection
import dev.bogjot.music.video.ParticleColor
import dev.bogjot.music.video.ParticleSettings
import dev.bogjot.music.video.VideoCard
import dev.bogjot.music.video.VideoEffect
import dev.bogjot.music.video.VideoFormat
import dev.bogjot.music.video.VideoQuality
import dev.bogjot.music.video.VideoSource
import dev.bogjot.music.video.VideoStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

/** Экран настроек видео: открывается кнопкой «Сохранить как видео». */
@Composable
fun VideoEditorHost(main: MainViewModel) {
    val source by main.videoEditor.collectAsStateWithLifecycle()
    val current = source ?: return
    Dialog(
        onDismissRequest = { main.videoEditor.value = null },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        VideoEditorScreen(current, main, onClose = { main.videoEditor.value = null })
    }
}

private enum class EditorTab(val title: String) {
    BACKGROUND("Фон"),
    COVER("Обложка"),
    LYRICS("Текст"),
    BARS("Полоски"),
    PARTICLES("Частицы"),
    EFFECTS("Эффекты"),
    TRIM("Отрезок"),
}

@Composable
private fun VideoEditorScreen(source: VideoSource, main: MainViewModel, onClose: () -> Unit) {
    val context = LocalContext.current
    var style by remember { mutableStateOf(main.videoStyle()) }
    var songArtwork by remember { mutableStateOf<Bitmap?>(null) }
    var artworkLoaded by remember { mutableStateOf(false) }
    /** Своя обложка из Галереи (только для этого видео). */
    var customCover by remember { mutableStateOf<Bitmap?>(null) }
    var customBackground by remember { mutableStateOf<Bitmap?>(null) }
    var backgroundVersion by remember { mutableIntStateOf(0) }
    /** Своё видео для фона: номер версии (меняется, когда выбрали другое) и идёт ли копирование. */
    var videoVersion by remember { mutableIntStateOf(0) }
    var videoLoading by remember { mutableStateOf(false) }
    var tab by remember { mutableStateOf(EditorTab.BACKGROUND) }
    /** Последним двигали правый кружок отрезка. */
    var movedEnd by remember { mutableStateOf(false) }
    val songMs = source.durationMs ?: 0L
    /** Отрезок песни для видео — доли длительности (0..1). Если песня обрезана — тот же кусок. */
    var trim by remember {
        mutableStateOf(
            if (songMs > 0 && (source.trimStartMs != null || source.trimEndMs != null)) {
                val a = ((source.trimStartMs ?: 0L).toFloat() / songMs).coerceIn(0f, 1f)
                val b = ((source.trimEndMs ?: songMs).toFloat() / songMs).coerceIn(a, 1f)
                a..b
            } else {
                0f..1f
            },
        )
    }
    val trimFromMs = if (songMs > 0) (trim.start * songMs).toLong() else 0L
    val trimToMs = if (songMs > 0) (trim.endInclusive * songMs).toLong() else 0L
    /** Звук отрезка: слушать «от и до» прямо в редакторе. */
    val preview = rememberSegmentPreview()

    fun listen(fromEnd: Boolean = false) {
        if (songMs <= 0) return
        preview.play(
            source.playbackUrl, trimFromMs, trimToMs,
            if (fromEnd) trimToMs - trimFromMs - END_PREVIEW_MS else 0L,
        )
    }
    var confirmReset by remember { mutableStateOf(false) }
    var drawingOpen by remember { mutableStateOf(false) }
    var scene by remember { mutableStateOf<PreviewScene?>(null) }
    val music = remember { PreviewMusic.generate(PREVIEW_FPS, PREVIEW_BARS) }
    val scope = rememberCoroutineScope()
    val artwork = customCover ?: songArtwork
    val defaults = remember { VideoStyle() }
    /** Текст песни: null — ещё ищем, пустой список — не нашли. */
    var lyricsFound by remember { mutableStateOf<dev.bogjot.music.sources.ytm.Lyrics?>(null) }
    var lyricsSearched by remember { mutableStateOf(false) }
    /** Текст для видео: свой (исправленный) или найденный. null — ещё загружается. */
    var karaoke by remember { mutableStateOf<List<KaraokeLine>?>(null) }
    /** Текст исправляли — он сохранён для этой песни. */
    var karaokeEdited by remember { mutableStateOf(false) }
    /** Нашлась разметка в открытой базе (текст и время каждого слога) и взята ли она в видео. */
    var openFound by remember { mutableStateOf<dev.bogjot.music.sources.ytm.AmllTtmlDb.Found?>(null) }
    var openApplied by remember { mutableStateOf(false) }
    val lyricLines: List<KaraokeLine> = karaoke.orEmpty()
    val timedLines = lyricLines.count { it.timeMs != null && it.text.isNotBlank() }
    /** Цвета для фона и рисунка: сначала два цвета обложки, потом обычные. */
    val swatches = remember(artwork) {
        val accent = VideoCard.accentColor(artwork)
        listOf(accent, VideoCard.shiftHue(accent, 48f)) + PALETTE
    }

    LaunchedEffect(source.artworkUrl) {
        songArtwork = main.videoArtwork(source.artworkUrl)
        artworkLoaded = true
    }
    LaunchedEffect(source.playbackUrl) {
        val found = main.videoLyrics(source)
        lyricsFound = found
        lyricsSearched = true
        val saved = withContext(Dispatchers.IO) { main.lyricsEdits.load(source.playbackUrl) }
        karaokeEdited = saved != null
        karaoke = saved ?: fromFound(found)
        // Открытая база ищется отдельно (нужна сеть) и подставляется, если свой текст не сохранён.
        val open = main.openTimedLyrics(source)
        openFound = open
        if (open != null && !karaokeEdited) {
            karaoke = open.result.lines
            openApplied = true
        }
    }
    // Исправленный текст сохраняется для этой песни (не на каждую букву — с небольшой паузой).
    LaunchedEffect(karaoke, karaokeEdited) {
        val lines = karaoke ?: return@LaunchedEffect
        if (!karaokeEdited) return@LaunchedEffect
        delay(500)
        withContext(Dispatchers.IO) { runCatching { main.lyricsEdits.save(source.playbackUrl, lines) } }
    }
    LaunchedEffect(backgroundVersion) {
        customBackground = withContext(Dispatchers.IO) { runCatching { main.videoStyles.loadCustomBackground() }.getOrNull() }
    }
    LaunchedEffect(style, artwork, customBackground, artworkLoaded, lyricLines) {
        if (!artworkLoaded) return@LaunchedEffect
        delay(90) // пока двигают ползунок, не пересобираем на каждый шаг
        val previous = scene
        val built = withContext(Dispatchers.Default) {
            runCatching { buildScene(previous, source, style, artwork, customBackground, music, lyricLines) }.getOrNull()
        }
        if (built != null) scene = built
    }

    fun failed() = Toast.makeText(context, "Не удалось открыть картинку", Toast.LENGTH_SHORT).show()

    val backgroundPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) { runCatching { main.videoStyles.setCustomBackground(uri) }.isSuccess }
                if (ok) {
                    backgroundVersion++
                    style = style.copy(background = BackgroundKind.CUSTOM)
                } else {
                    failed()
                }
            }
        }
    }
    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                videoLoading = true
                val result = withContext(Dispatchers.IO) { runCatching { main.videoStyles.setBackgroundVideo(uri) } }
                videoLoading = false
                if (result.isSuccess) {
                    videoVersion++
                    style = style.copy(background = BackgroundKind.VIDEO)
                } else {
                    Toast.makeText(context, "Не удалось открыть видео: ${result.exceptionOrNull()?.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }
    val videoOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
    val coverPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val image = withContext(Dispatchers.IO) { runCatching { main.videoStyles.decodeImage(uri) }.getOrNull() }
                if (image != null) {
                    customCover = image
                    if (style.cover == CoverShape.NONE) style = style.copy(cover = defaults.cover)
                } else {
                    failed()
                }
            }
        }
    }
    val imageOnly = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)

    // В отдельном окне нет цвета текста по умолчанию — без Surface подписи были чёрными на чёрном.
    Surface(color = AppColors.Background, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { AppIcon(R.drawable.ic_back, "Назад") }
                Column(Modifier.weight(1f)) {
                    Text("Видео из песни", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "${source.artist} — ${source.title}",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                TextButton(onClick = { confirmReset = true }) { Text("Сбросить всё", color = Color.White) }
            }

            LivePreview(
                scene = scene,
                durationMs = source.durationMs ?: DEFAULT_DURATION_MS,
                songTimeMs = { preview.songPositionMs() },
                backgroundVideo = main.videoStyles.backgroundVideoFile.takeIf { style.background == BackgroundKind.VIDEO },
                videoVersion = videoVersion,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )

            if (songMs > 0) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (preview.playing) {
                        Pill("⏸ Пауза", selected = true) { preview.pause() }
                    } else {
                        Pill("▶ Послушать отрезок") { listen() }
                    }
                    if (preview.loading) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                    }
                    Text(
                        preview.error ?: "${VideoCard.formatTime(trimFromMs)} – ${VideoCard.formatTime(trimToMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // Одним нажатием — вид как в присланном видео; дальше всё можно менять как обычно.
                Pill("✨ Как в Apple Music", selected = style == style.appleMusicLook()) {
                    style = style.appleMusicLook()
                    Toast.makeText(
                        context,
                        "Включён вид «как в Apple Music». Всё можно поменять во вкладках.",
                        Toast.LENGTH_SHORT,
                    ).show()
                }
                EditorTab.entries.forEach { t -> Pill(t.title, selected = tab == t) { tab = t } }
            }

            Column(
                Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 8.dp),
            ) {
                when (tab) {
                    EditorTab.BACKGROUND -> {
                        Section("Формат") {
                            VideoFormat.entries.forEach { f ->
                                val label = when (f) {
                                    VideoFormat.VERTICAL -> "9:16 — для сторис"
                                    VideoFormat.SQUARE -> "1:1 — квадрат"
                                    VideoFormat.HORIZONTAL -> "16:9 — для YouTube"
                                }
                                Pill(label, selected = style.format == f) { style = style.copy(format = f) }
                            }
                        }
                        if (style.format != VideoFormat.HORIZONTAL && style.background != BackgroundKind.VIDEO) {
                            Section(
                                "Карточка в середине",
                                hint = "Кадр собирается горизонтальной карточкой посередине, а сверху и снизу — её же " +
                                    "увеличенная размытая копия.",
                            ) {
                                Pill("Обычный кадр", selected = !style.framed) { style = style.copy(framed = false) }
                                Pill("Карточка 16:9 в середине", selected = style.framed) { style = style.copy(framed = true) }
                            }
                        }
                        Section("Фон") {
                            BackgroundKind.entries.forEach { b ->
                                Pill(b.title, selected = style.background == b) {
                                    if (b == BackgroundKind.CUSTOM && customBackground == null) {
                                        backgroundPicker.launch(imageOnly)
                                    } else if (b == BackgroundKind.VIDEO && !main.videoStyles.backgroundVideoFile.exists()) {
                                        videoPicker.launch(videoOnly)
                                    } else {
                                        style = style.copy(background = b)
                                    }
                                }
                            }
                            if (style.background == BackgroundKind.CUSTOM) {
                                Pill("Другая картинка…") { backgroundPicker.launch(imageOnly) }
                            }
                            if (style.background == BackgroundKind.VIDEO) {
                                Pill("Другое видео…") { videoPicker.launch(videoOnly) }
                            }
                        }
                        if (videoLoading) {
                            Group("Загружаю видео…", hint = "Большое видео копируется несколько секунд.")
                        } else if (style.background == BackgroundKind.VIDEO) {
                            Group(
                                "Видео на фоне",
                                hint = "Видео из Галереи повторяется по кругу всё время ролика. Его звук выключен — играет песня. " +
                                    "Ниже можно размыть и затемнить его.",
                            )
                        }
                        when (style.background) {
                            BackgroundKind.COLOR -> {
                                Group("Цвет фона", hint = "Первые два — цвета обложки.")
                                ColorRow(style.backgroundColor, swatches) { style = style.copy(backgroundColor = it) }
                            }
                            BackgroundKind.CUSTOM_GRADIENT -> {
                                Group("Первый цвет", hint = "Первые два — цвета обложки.")
                                ColorRow(style.gradientFrom, swatches) { style = style.copy(gradientFrom = it) }
                                Group("Второй цвет")
                                ColorRow(style.gradientTo, swatches) { style = style.copy(gradientTo = it) }
                                Section("Направление") {
                                    GradientDirection.entries.forEach { d ->
                                        Pill(d.title, selected = style.gradientDirection == d) { style = style.copy(gradientDirection = d) }
                                    }
                                }
                            }
                            else -> Unit
                        }
                        if (style.background == BackgroundKind.VIDEO || style.background == BackgroundKind.CUSTOM) {
                            val crop = style.crop
                            val what = if (style.background == BackgroundKind.VIDEO) "видео" else "картинки"
                            Group(
                                "Обрезать края",
                                hint = "Срежьте лишнее с краёв $what (чёрные полосы, надписи) — оставшаяся часть растянется на весь кадр.",
                            )
                            fun edge(v: Float) = if (v < 0.005f) "нет" else percent(v)
                            SliderRow("Сверху", crop.top, edge(crop.top), range = 0f..EdgeCrop.MAX) {
                                style = style.copy(crop = crop.copy(top = it).safe())
                            }
                            SliderRow("Снизу", crop.bottom, edge(crop.bottom), range = 0f..EdgeCrop.MAX) {
                                style = style.copy(crop = crop.copy(bottom = it).safe())
                            }
                            SliderRow("Слева", crop.left, edge(crop.left), range = 0f..EdgeCrop.MAX) {
                                style = style.copy(crop = crop.copy(left = it).safe())
                            }
                            SliderRow("Справа", crop.right, edge(crop.right), range = 0f..EdgeCrop.MAX) {
                                style = style.copy(crop = crop.copy(right = it).safe())
                            }
                            if (!crop.isEmpty) ResetButton("Не обрезать") { style = style.copy(crop = EdgeCrop()) }
                        }
                        if (style.background.isImage) {
                            SliderRow(
                                "Размытие",
                                style.blur,
                                percent(style.blur),
                                description = "Насколько размыта картинка фона: 0 % — чёткая.",
                            ) { style = style.copy(blur = it) }
                            SliderRow(
                                "Затемнение",
                                style.dim,
                                percent(style.dim),
                                description = "Чем темнее фон, тем лучше видно обложку, текст и полоски.",
                            ) { style = style.copy(dim = it) }
                        }
                        if (style.background == BackgroundKind.FLOW) {
                            Group("Переливы обложки", hint = "Мягкие пятна цветов обложки медленно плывут по фону.")
                            SliderRow(
                                "Затемнение",
                                style.dim,
                                percent(style.dim),
                                description = "Чем темнее переливы, тем лучше видно обложку и текст.",
                            ) { style = style.copy(dim = it) }
                        }
                        Section("Рисунок", hint = "Нарисуйте пальцем поверх фона — потом рисунок можно размыть.") {
                            Pill(if (style.drawing.isEmpty) "Нарисовать…" else "Дорисовать…") { drawingOpen = true }
                            if (!style.drawing.isEmpty) {
                                Pill("Стереть рисунок") { style = style.copy(drawing = Drawing()) }
                            }
                        }
                        if (!style.drawing.isEmpty) {
                            SliderRow(
                                "Размытие рисунка",
                                style.drawingBlur,
                                percent(style.drawingBlur),
                                description = "0 % — чёткие линии, больше — мягкое свечение.",
                            ) { style = style.copy(drawingBlur = it) }
                        }
                        Section("Ещё") {
                            Pill("Чёрно-белый фон", selected = style.has(VideoEffect.BLACK_WHITE)) {
                                style = style.toggle(VideoEffect.BLACK_WHITE)
                            }
                        }
                        ResetButton("Сбросить фон") {
                            style = style.copy(
                                format = defaults.format,
                                background = defaults.background,
                                blur = defaults.blur,
                                dim = defaults.dim,
                                crop = defaults.crop,
                                backgroundColor = defaults.backgroundColor,
                                gradientFrom = defaults.gradientFrom,
                                gradientTo = defaults.gradientTo,
                                gradientDirection = defaults.gradientDirection,
                                drawing = defaults.drawing,
                                drawingBlur = defaults.drawingBlur,
                                effects = style.effects.resetTo(defaults.effects, VideoEffect.BLACK_WHITE),
                            )
                        }
                    }

                    EditorTab.COVER -> {
                        Section("Форма") {
                            CoverShape.entries.forEach { c ->
                                Pill(c.title, selected = style.cover == c) { style = style.copy(cover = c) }
                            }
                        }
                        if (style.cover != CoverShape.NONE) {
                            Section(
                                "Где обложка",
                                hint = "«Слева, половинка» — видна половина обложки у левого края. «Слева целиком» — обложка " +
                                    "слева, под ней полоса, название и исполнитель. В обоих справа идёт текст песни " +
                                    "(настройки — во вкладке «Текст»).",
                            ) {
                                CoverLayout.entries.forEach { l ->
                                    Pill(l.title, selected = style.layout == l) { style = style.copy(layout = l) }
                                }
                            }
                            SliderRow(
                                "Размер обложки",
                                style.coverSize,
                                percent(0.5f + style.coverSize),
                                description = "Влево — меньше, вправо — больше (насколько хватает места). Середина — как раньше. " +
                                    "Когда обложка слева, меньшая обложка оставляет тексту больше места",
                            ) { style = style.copy(coverSize = snapMiddle(it)) }
                        }
                        Section(
                            "Картинка",
                            hint = "Своя обложка — только для видео. В приложении у песни останется прежняя.",
                        ) {
                            Pill("Обложка песни", selected = customCover == null) { customCover = null }
                            Pill(if (customCover == null) "Своя из Галереи…" else "Другая из Галереи…", selected = customCover != null) {
                                coverPicker.launch(imageOnly)
                            }
                        }
                        if (style.roundCover) {
                            Section("Вокруг обложки") {
                                Pill("Полоски вокруг обложки", selected = style.barsAroundCover) {
                                    style = style.copy(barsAroundCover = !style.barsAroundCover)
                                }
                                Pill("Лучи", selected = style.rays) { style = style.copy(rays = !style.rays) }
                                Pill("Свечение", selected = style.has(VideoEffect.GLOW)) { style = style.toggle(VideoEffect.GLOW) }
                            }
                            if (style.rays) {
                                SliderRow(
                                    "Высота лучей",
                                    style.raysHeight,
                                    percent(style.raysHeight),
                                    description = "Тонкие линии от края обложки. Чем больше — тем дальше они бьют на громких местах, на тихих остаются короткими",
                                ) { style = style.copy(raysHeight = it) }
                                Group("Цвет лучей")
                                ColorRow(style.raysColor, swatches) { style = style.copy(raysColor = it) }
                            }
                        } else {
                            Section("Вокруг обложки", hint = "Полоски и лучи вокруг обложки — для формы «Круг» или «Пластинка».") {
                                Pill("Свечение", selected = style.has(VideoEffect.GLOW)) { style = style.toggle(VideoEffect.GLOW) }
                            }
                        }
                        if (style.cover != CoverShape.NONE) {
                            Section(
                                "Танец обложки",
                                hint = "Подо что обложка прыгает. Можно выбрать несколько — например, барабаны и тарелки. " +
                                    "У каждого своя сила.",
                            ) {
                                PulseSource.entries.forEach { p ->
                                    Pill(p.title, selected = p in style.pulses) { style = style.togglePulse(p) }
                                }
                            }
                            PulseSource.entries.filter { it in style.pulses }.forEach { p ->
                                val strength = style.pulses.getValue(p)
                                SliderRow(
                                    "Сила: ${p.title}",
                                    strength,
                                    percent(strength),
                                    description = p.hint,
                                ) { style = style.copy(pulses = style.pulses + (p to it)) }
                            }
                            if (style.pulses.isNotEmpty()) {
                                SliderRow(
                                    "Энергичность",
                                    style.pulseEnergy,
                                    percent(style.pulseEnergy),
                                    description = "Насколько сильно обложка прыгает. Влево — еле заметно, вправо — очень мощно",
                                ) { style = style.copy(pulseEnergy = it) }
                                SliderRow(
                                    "Плавность",
                                    style.pulseSmooth,
                                    percent(style.pulseSmooth),
                                    description = "Влево — резкие короткие удары с отскоком, вправо — мягко, как дыхание, без дёрганья",
                                ) { style = style.copy(pulseSmooth = it) }
                            }
                        }
                        if (style.cover == CoverShape.VINYL) {
                            SliderRow(
                                "Скорость вращения пластинки",
                                style.vinylSpeed,
                                "%.1f об/с".format(java.util.Locale.US, 1f / (8f / dev.bogjot.music.domain.ParticleField.scaleFor(style.vinylSpeed, 4f))).replace('.', ','),
                                description = "Влево — медленнее, вправо — быстрее. Середина — обычная скорость",
                            ) { style = style.copy(vinylSpeed = it) }
                            SliderRow(
                                "Толщина пластинки",
                                style.vinylThickness,
                                percent(style.vinylThickness),
                                description = "Насколько широкая чёрная пластинка вокруг обложки. Влево — узкий ободок и большая " +
                                    "обложка, вправо — широкая пластинка и маленькая обложка в середине",
                            ) { style = style.copy(vinylThickness = it) }
                        }
                        Section("Показывать") {
                            Pill("Название и исполнитель", selected = style.showText) { style = style.copy(showText = !style.showText) }
                            Pill("Время", selected = style.showTime) { style = style.copy(showTime = !style.showTime) }
                        }
                        ResetButton("Сбросить обложку") {
                            customCover = null
                            style = style.copy(
                                cover = defaults.cover,
                                barsAroundCover = defaults.barsAroundCover,
                                rays = defaults.rays,
                                raysHeight = defaults.raysHeight,
                                raysColor = defaults.raysColor,
                                vinylSpeed = defaults.vinylSpeed,
                                vinylThickness = defaults.vinylThickness,
                                layout = defaults.layout,
                                coverSize = defaults.coverSize,
                                pulses = defaults.pulses,
                                pulseEnergy = defaults.pulseEnergy,
                                pulseSmooth = defaults.pulseSmooth,
                                showText = defaults.showText,
                                showTime = defaults.showTime,
                                effects = style.effects.resetTo(defaults.effects, VideoEffect.GLOW),
                            )
                        }
                    }

                    EditorTab.BARS -> {
                        Section(
                            "Где",
                            hint = if (style.roundCover) null else "«Вокруг обложки» — для формы обложки «Круг» или «Пластинка» (вкладка «Обложка»).",
                        ) {
                            Pill("Внизу", selected = !style.ringBars) { style = style.copy(barsAroundCover = false) }
                            if (style.roundCover) {
                                Pill("Вокруг обложки", selected = style.ringBars) { style = style.copy(barsAroundCover = true) }
                            }
                        }
                        Section("Вид") {
                            BarsStyle.entries.forEach { b ->
                                Pill(b.title, selected = style.bars == b) { style = style.copy(bars = b) }
                            }
                        }
                        Section("Цвет") {
                            BarsColor.entries.forEach { c ->
                                Pill(c.title, selected = style.barsColor == c) { style = style.copy(barsColor = c) }
                            }
                        }
                        if (style.barsColor == BarsColor.CUSTOM) {
                            ColorRow(style.barsCustomColor, swatches) { style = style.copy(barsCustomColor = it) }
                        }
                        if (style.bars != BarsStyle.LINE) {
                            SliderRow(
                                "Сила",
                                style.barsStrength,
                                "×%.1f".format(java.util.Locale.US, dev.bogjot.music.domain.ParticleField.scaleFor(style.barsStrength, 4f)).replace('.', ','),
                                description = if (style.ringBars) {
                                    "Как далеко полоски выходят из круга на громких местах. Середина — как раньше"
                                } else {
                                    "Больше середины — полоски той частоты, что сейчас громче остальных, выпрыгивают выше " +
                                        "обычного, до самой подписи. Середина — как раньше"
                                },
                            ) { style = style.copy(barsStrength = it) }
                        }
                        SliderRow(
                            "Скорость",
                            style.barsSpeed,
                            if (style.barsSpeed >= 0.99f) "мгновенно" else percent(style.barsSpeed),
                            description = "Как быстро полоски отвечают на музыку. Вправо до конца — сразу, резкими ударами; влево — плавно и медленно",
                        ) { style = style.copy(barsSpeed = it) }
                        Group(
                            "Сила по частотам",
                            hint = "Например, бас посильнее, а голос послабее. 100 % — как в песне, 0 % — эти полоски почти стоят." +
                                if (style.ringBars) "" else " Больше 100 % — когда эта частота громче остальных, её полоски допрыгивают до подписи.",
                        )
                        val g = style.gains
                        val where = if (style.ringBars) "сверху кольца" else "в середине"
                        val edges = if (style.ringBars) "снизу кольца" else "по краям"
                        GainRow("Бас", g.bass, "Бочка и низкий гул — полоски $where.") { style = style.copy(gains = g.copy(bass = it)) }
                        GainRow("Низкие", g.low, "Барабаны, бас-гитара.") { style = style.copy(gains = g.copy(low = it)) }
                        GainRow("Голос", g.voice, "Голос и основная мелодия.") { style = style.copy(gains = g.copy(voice = it)) }
                        GainRow("Высокие", g.high, "Тарелки, «тс» и шипящие — полоски $edges.") { style = style.copy(gains = g.copy(high = it)) }
                        ResetButton("Сбросить полоски") {
                            style = style.copy(
                                bars = defaults.bars,
                                barsColor = defaults.barsColor,
                                barsCustomColor = defaults.barsCustomColor,
                                gains = defaults.gains,
                                barsAroundCover = defaults.barsAroundCover,
                                barsStrength = defaults.barsStrength,
                                barsSpeed = defaults.barsSpeed,
                            )
                        }
                    }

                    EditorTab.PARTICLES -> {
                        val p = style.particles
                        fun update(change: ParticleSettings) {
                            style = style.copy(particles = change)
                        }
                        Section("Какие", hint = "Летают за обложкой, плавно, без вспышек.") {
                            ParticleKind.entries.forEach { k ->
                                Pill(k.title, selected = p.kind == k) { update(p.copy(kind = k)) }
                            }
                        }
                        if (p.kind != ParticleKind.NONE) {
                            SliderRow("Количество", p.amount, "${p.count} шт.", description = "Сколько частиц на экране.") {
                                update(p.copy(amount = it))
                            }
                            SliderRow(
                                "Размер",
                                p.size,
                                percent(p.sizeScale),
                                description = "Насколько крупные частицы: от 20 % до 500 %. 100 % — обычные.",
                            ) {
                                update(p.copy(size = snapMiddle(it)))
                            }
                            SliderRow(
                                "Разброс размера",
                                p.variety,
                                when {
                                    p.variety < 0.02f -> "одинаковые"
                                    p.variety == 0.5f -> "обычный"
                                    else -> percent(p.variety)
                                },
                                description = "Влево — все частицы одного размера, вправо — очень разные: и крошечные, и крупные. " +
                                    "Середина — как обычно.",
                            ) {
                                update(p.copy(variety = snapMiddle(it)))
                            }
                            SliderRow(
                                "Свечение",
                                p.glow,
                                if (p.glow < 0.01f) "нет" else percent(p.glow),
                                description = "Мягкий ореол вокруг каждой частицы её цвета.",
                            ) {
                                update(p.copy(glow = it))
                            }
                            SliderRow("Скорость", p.speed, percent(p.speedScale), description = "Как быстро летят. 100 % — обычная.") {
                                update(p.copy(speed = snapMiddle(it)))
                            }
                            Section("Цвет") {
                                ParticleColor.entries.forEach { c ->
                                    Pill(c.title, selected = p.color == c) { update(p.copy(color = c)) }
                                }
                            }
                            if (p.color == ParticleColor.CUSTOM) {
                                ColorRow(p.customColor, swatches) { update(p.copy(customColor = it)) }
                            }
                            Section("Бас") {
                                Pill("Ускоряются на басах", selected = p.followBass) { update(p.copy(followBass = !p.followBass)) }
                            }
                        }
                        ResetButton("Сбросить частицы") { update(defaults.particles) }
                    }

                    EditorTab.LYRICS -> {
                        val look = style.lyrics
                        val status = when {
                            !lyricsSearched -> "Ищу текст песни…"
                            openApplied && !karaokeEdited && timedLines > 0 ->
                                "Текст и время каждого слога — из открытой базы AMLL TTML DB: закраска идёт точно как поют."
                            karaokeEdited && timedLines > 0 -> "Ваш текст песни — строки появляются в заданное время."
                            lyricLines.isEmpty() -> "Текст этой песни не нашёлся. Можно вставить свой текст внизу этой вкладки " +
                                "и расставить время под музыку."
                            timedLines == 0 -> "Нашёлся текст без привязки ко времени. Внизу этой вкладки можно расставить время " +
                                "под музыку — тогда он появится в видео."
                            else -> "Текст найден (${lyricsFound?.source}) — строки появляются точно под музыку."
                        }
                        Group("Текст песни", hint = status)
                        openFound?.let { open ->
                            Section(
                                "Время слогов",
                                hint = "В открытой базе AMLL TTML DB (общественное достояние, CC0) нашлась эта песня — " +
                                    "«${open.title}»: точное время каждого слога, как в Apple Music. Выбор заменит текст ниже.",
                            ) {
                                Pill("Из открытой базы", selected = openApplied && !karaokeEdited) {
                                    main.lyricsEdits.clear(source.playbackUrl)
                                    karaokeEdited = false
                                    karaoke = open.result.lines
                                    openApplied = true
                                }
                                Pill("Только по строкам", selected = !openApplied && !karaokeEdited) {
                                    main.lyricsEdits.clear(source.playbackUrl)
                                    karaokeEdited = false
                                    karaoke = fromFound(lyricsFound)
                                    openApplied = false
                                }
                            }
                        }
                        if (!style.lyricsColumn) {
                            Section(
                                "Где показывать",
                                hint = "Текст песни показывается справа от обложки, когда она слева (целиком или половинкой).",
                            ) {
                                Pill("Обложка слева целиком", selected = false) {
                                    style = style.copy(
                                        layout = CoverLayout.LEFT,
                                        cover = if (style.cover == CoverShape.NONE) defaults.cover else style.cover,
                                    )
                                }
                                Pill("Обложка слева половинкой", selected = false) {
                                    style = style.copy(
                                        layout = CoverLayout.SIDE,
                                        cover = if (style.cover == CoverShape.NONE) defaults.cover else style.cover,
                                    )
                                }
                            }
                        }
                        Section(
                            "Строки",
                            hint = if (look.flow) {
                                "Потоком: все строки одного размера, спетые — светлее, следующие — бледнее и чуть размыты, " +
                                    "колонка плавно прокручивается (как в Apple Music). «Появление строки» тут не действует."
                            } else {
                                "Обычно: текущая строка крупно посередине, соседние — мельче."
                            },
                        ) {
                            Pill("Обычно", selected = !look.flow) { style = style.copy(lyrics = look.copy(flow = false)) }
                            Pill("Потоком", selected = look.flow) { style = style.copy(lyrics = look.copy(flow = true)) }
                        }
                        Section("Шрифт") {
                            LyricsFont.entries.forEach { f ->
                                Pill(f.title, selected = look.font == f) { style = style.copy(lyrics = look.copy(font = f)) }
                            }
                        }
                        Section("Начертание", hint = "Можно выбрать несколько.") {
                            Pill("Жирный", selected = look.bold) { style = style.copy(lyrics = look.copy(bold = !look.bold)) }
                            Pill("Курсив", selected = look.italic) { style = style.copy(lyrics = look.copy(italic = !look.italic)) }
                            Pill("ЗАГЛАВНЫЕ", selected = look.caps) { style = style.copy(lyrics = look.copy(caps = !look.caps)) }
                            Pill("Подчёркнутый", selected = look.underline) {
                                style = style.copy(lyrics = look.copy(underline = !look.underline))
                            }
                            Pill("Тень", selected = look.shadow) { style = style.copy(lyrics = look.copy(shadow = !look.shadow)) }
                        }
                        Section("Выравнивание") {
                            Pill("По левому краю", selected = !look.center) { style = style.copy(lyrics = look.copy(center = false)) }
                            Pill("По центру", selected = look.center) { style = style.copy(lyrics = look.copy(center = true)) }
                        }
                        SliderRow(
                            "Размер",
                            look.size,
                            percent(0.55f + 0.9f * look.size),
                            description = "Размер текущей строки. Соседние строки — мельче",
                        ) { style = style.copy(lyrics = look.copy(size = snapMiddle(it))) }
                        Group("Цвет текста")
                        ColorRow(look.color, swatches) { style = style.copy(lyrics = look.copy(color = it)) }
                        Section("Появление строки", hint = "Как появляется каждая новая строка.") {
                            LyricsAppear.entries.forEach { a ->
                                Pill(a.title, selected = look.appear == a) { style = style.copy(lyrics = look.copy(appear = a)) }
                            }
                        }
                        SliderRow(
                            "Покачивание",
                            look.sway,
                            if (look.sway < 0.01f) "нет" else percent(look.sway),
                            description = "Текст плавно качается и чуть плывёт. Влево до конца — стоит на месте",
                        ) { style = style.copy(lyrics = look.copy(sway = it)) }
                        Section("Ещё") {
                            Pill("Подпрыгивает на басах", selected = look.beat) { style = style.copy(lyrics = look.copy(beat = !look.beat)) }
                            Pill("Точки в паузах", selected = look.dots) { style = style.copy(lyrics = look.copy(dots = !look.dots)) }
                            Pill("Соседние строки", selected = look.neighbours) {
                                style = style.copy(lyrics = look.copy(neighbours = !look.neighbours))
                            }
                        }
                        Section(
                            "Закраска слов",
                            hint = "Пока строку поют, слова по очереди закрашиваются другим цветом — как в караоке. " +
                                "У каждого слова можно выбрать свой цвет и время (внизу, в словах песни).",
                        ) {
                            Pill("Без закраски", selected = !look.fill) { style = style.copy(lyrics = look.copy(fill = false)) }
                            Pill("Закрашивать слова", selected = look.fill) { style = style.copy(lyrics = look.copy(fill = true)) }
                        }
                        if (look.fill) {
                            SliderRow(
                                "Скорость закраски",
                                look.fillSpeed,
                                when {
                                    abs(look.fillSpeed - 1f) < 0.01f -> "как поют"
                                    look.fillSpeed < 1f -> "медленнее, ${percent(look.fillSpeed)}"
                                    else -> "быстрее, ${percent(look.fillSpeed)}"
                                },
                                range = 0.4f..1.6f,
                                description = "Влево — слова закрашиваются медленнее (но строка всё равно успевает " +
                                    "закраситься до следующей), вправо — быстрее. Посередине — точно как поют",
                            ) { v -> style = style.copy(lyrics = look.copy(fillSpeed = if (abs(v - 1f) < 0.04f) 1f else v)) }
                            SliderRow(
                                "Сдвиг закраски",
                                look.fillShiftMs / 1000f,
                                when {
                                    look.fillShiftMs == 0 -> "вместе с голосом"
                                    look.fillShiftMs > 0 -> "позже на ${"%.1f".format(look.fillShiftMs / 1000f)} с"
                                    else -> "раньше на ${"%.1f".format(-look.fillShiftMs / 1000f)} с"
                                },
                                range = -0.6f..1f,
                                description = "Если закраска обгоняет голос — сдвиньте вправо (позже), если отстаёт — влево",
                            ) { v ->
                                val ms = (v * 10).roundToInt() * 100
                                style = style.copy(lyrics = look.copy(fillShiftMs = ms))
                            }
                            Section("Край закраски", hint = "Мягкий — слово заливается с размытой границей, как в Apple Music.") {
                                Pill("Чёткий", selected = !look.softFill) { style = style.copy(lyrics = look.copy(softFill = false)) }
                                Pill("Мягкий", selected = look.softFill) { style = style.copy(lyrics = look.copy(softFill = true)) }
                            }
                            Section(
                                "Поющееся слово",
                                hint = "Как в Apple Music: слово чуть поднимается, пока его поют, а долгие слова ещё и " +
                                    "светятся и немного растут — по буквам, вслед за закраской.",
                            ) {
                                Pill("Обычно", selected = !look.emphasis) { style = style.copy(lyrics = look.copy(emphasis = false)) }
                                Pill("Поднимается и светится", selected = look.emphasis) {
                                    style = style.copy(lyrics = look.copy(emphasis = true))
                                }
                            }
                            Group("Цвет закраски")
                            ColorRow(look.fillColor, swatches) { style = style.copy(lyrics = look.copy(fillColor = it)) }
                        }
                        ResetButton("Сбросить вид текста") { style = style.copy(lyrics = defaults.lyrics) }
                        if (karaoke != null) {
                            LyricsEditor(
                                lines = lyricLines,
                                onChange = {
                                    karaoke = it
                                    karaokeEdited = true
                                },
                                edited = karaokeEdited,
                                onRestore = {
                                    main.lyricsEdits.clear(source.playbackUrl)
                                    karaokeEdited = false
                                    val open = openFound
                                    openApplied = open != null
                                    karaoke = open?.result?.lines ?: fromFound(lyricsFound)
                                },
                                preview = preview,
                                songUrl = source.playbackUrl,
                                songMs = songMs,
                                fill = look.fill,
                                fillColor = look.fillColor,
                                swatches = swatches,
                                aligner = main.speechAligner,
                                song = dev.bogjot.music.video.SpeechAligner.Song(
                                    source.playbackUrl, source.title, source.artist, source.durationMs,
                                ),
                                segment = if (songMs > 0) trimFromMs..trimToMs else 0L..Long.MAX_VALUE,
                            )
                        }
                    }

                    EditorTab.EFFECTS -> {
                        val own = listOf(VideoEffect.VIGNETTE, VideoEffect.GRAIN, VideoEffect.DRIFT, VideoEffect.BREATH)
                        Section("Эффекты", hint = "Можно выбрать несколько. Всё движется плавно, без тряски и вспышек.") {
                            own.forEach { e ->
                                Pill(e.title, selected = style.has(e)) { style = style.toggle(e) }
                            }
                        }
                        ResetButton("Сбросить эффекты") {
                            style = style.copy(effects = style.effects.resetTo(defaults.effects, *own.toTypedArray()))
                        }
                    }

                    EditorTab.TRIM -> {
                        if (songMs > 0) {
                            val from = trimFromMs
                            val to = trimToMs
                            Group(
                                "Откуда и докуда",
                                hint = "Двигайте два кружка: левый — начало видео, правый — конец. " +
                                    "«▶ Послушать отрезок» играет музыку от начала до конца отрезка по кругу.",
                            )
                            Row(Modifier.padding(horizontal = 16.dp)) {
                                Text("Начало ${VideoCard.formatTime(from)}", color = Color.White, modifier = Modifier.weight(1f))
                                Text("Длина ${VideoCard.formatTime(to - from)}", color = AppColors.TextSecondary, modifier = Modifier.weight(1f))
                                Text("Конец ${VideoCard.formatTime(to)}", color = Color.White)
                            }
                            RangeSlider(
                                value = trim,
                                onValueChange = { r ->
                                    // Не короче 5 секунд.
                                    val min = (5000f / songMs).coerceAtMost(1f)
                                    if (r.endInclusive - r.start >= min) {
                                        movedEnd = r.endInclusive != trim.endInclusive
                                        trim = r
                                    }
                                },
                                // Отпустили кружок — слушаем с того места, которое двигали.
                                onValueChangeFinished = { if (preview.playing) listen(fromEnd = movedEnd) },
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = Color.White,
                                    inactiveTrackColor = AppColors.Chip,
                                ),
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                            Column(Modifier.padding(horizontal = 16.dp)) {
                                val min = 5000f / songMs
                                TimeAdjustRow("Начало", from) { delta ->
                                    val a = ((from + delta).toFloat() / songMs).coerceIn(0f, trim.endInclusive - min)
                                    trim = a..trim.endInclusive
                                    if (preview.playing) listen()
                                }
                                TimeAdjustRow("Конец", to) { delta ->
                                    val b = ((to + delta).toFloat() / songMs).coerceIn(trim.start + min, 1f)
                                    trim = trim.start..b
                                    if (preview.playing) listen(fromEnd = true)
                                }
                                Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Pill("▶ С начала отрезка") { listen() }
                                    Pill("▶ Конец отрезка") { listen(fromEnd = true) }
                                }
                            }
                        } else {
                            Group("Откуда и докуда", hint = "Длина песни неизвестна — видео будет из всей песни.")
                        }
                        SliderRow(
                            "Плавное появление",
                            style.fadeIn,
                            if (style.fadeIn < 0.05f) "нет" else "%.1f с".format(style.fadeIn),
                            range = 0f..5f,
                            description = "В начале видео картинка выходит из черноты, а звук плавно становится громче",
                        ) { style = style.copy(fadeIn = it) }
                        SliderRow(
                            "Плавное затухание",
                            style.fadeOut,
                            if (style.fadeOut < 0.05f) "нет" else "%.1f с".format(style.fadeOut),
                            range = 0f..5f,
                            description = "В конце видео картинка уходит в черноту, а звук плавно стихает",
                        ) { style = style.copy(fadeOut = it) }
                        ResetButton("Сбросить отрезок") {
                            trim = 0f..1f
                            style = style.copy(fadeIn = defaults.fadeIn, fadeOut = defaults.fadeOut)
                        }
                    }
                }
            }

            QualityRow(style.quality, if (songMs > 0) ((trim.endInclusive - trim.start) * songMs).toLong() else DEFAULT_DURATION_MS) { style = style.copy(quality = it) }

            Button(
                onClick = {
                    val clip = if (songMs > 0 && trim != 0f..1f) {
                        VideoTrim((trim.start * songMs).toLong(), (trim.endInclusive * songMs).toLong())
                    } else {
                        VideoTrim()
                    }
                    preview.pause()
                    main.startVideo(source, style, customCover, clip, lyricLines)
                },
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text("Создать видео", fontWeight = FontWeight.Bold)
            }
        }
    }

    if (drawingOpen) {
        // Подсказка, где что в кадре: карточка вместе с обложкой и подписями (если они отдельными слоями).
        val guide = remember(scene, style.format) {
            scene?.takeIf { it.card.frameWidth == style.format.width && it.card.frameHeight == style.format.height && it.card.framed == style.isFramed }
                ?.let { it.card.drawGuide(it.cardLayer) }
        }
        Dialog(
            onDismissRequest = { drawingOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            DrawingScreen(
                style = style,
                artwork = artwork,
                customBackground = customBackground,
                coverLayer = guide,
                swatches = swatches,
                drawing = style.drawing,
                onDrawingChange = { style = style.copy(drawing = it) },
                onClose = { drawingOpen = false },
            )
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Сбросить все настройки?") },
            text = { Text("Фон, рисунок, обложка, полоски, частицы и эффекты вернутся к начальным.") },
            confirmButton = {
                TextButton(onClick = {
                    style = VideoStyle()
                    customCover = null
                    confirmReset = false
                }) { Text("Сбросить") }
            },
            dismissButton = {
                TextButton(onClick = { confirmReset = false }) { Text("Отмена") }
            },
        )
    }
}

/** Эффекты [only] — как в [defaults], остальные не трогаем. */
private fun Set<VideoEffect>.resetTo(defaults: Set<VideoEffect>, vararg only: VideoEffect): Set<VideoEffect> =
    this - only.toSet() + defaults.intersect(only.toSet())

private fun percent(value: Float) = "${(value * 100).roundToInt()} %"

/** Возле середины ползунок «прилипает» к обычному значению. */
private fun snapMiddle(value: Float) = if (abs(value - 0.5f) < 0.03f) 0.5f else value

@Composable
internal fun Section(title: String, hint: String? = null, content: @Composable () -> Unit) {
    Group(title, hint)
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        content()
    }
}

@Composable
internal fun Group(title: String, hint: String? = null) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        if (hint != null) {
            Text(
                hint,
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
internal fun SliderRow(
    title: String,
    value: Float,
    label: String,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    description: String? = null,
    onChange: (Float) -> Unit,
) {
    // Над каждым ползунком — что он делает и какое сейчас значение.
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            Text(label, style = MaterialTheme.typography.bodyMedium, color = Color.White)
        }
        if (description != null) {
            Text(description, style = MaterialTheme.typography.bodySmall, color = AppColors.TextSecondary)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.White,
                inactiveTrackColor = AppColors.Chip,
            ),
        )
    }
}

/** Сила полосок одной частоты: 0–200 %, возле 100 % «прилипает». */
@Composable
private fun GainRow(title: String, value: Float, description: String, onChange: (Float) -> Unit) {
    SliderRow(title, value, percent(value), range = 0f..BandGains.MAX, description = description) { v ->
        onChange(if (abs(v - 1f) < 0.06f) 1f else v)
    }
}

/** Сжатие: сколько будет весить видео. */
@Composable
private fun QualityRow(quality: VideoQuality, durationMs: Long, onPick: (VideoQuality) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Text(
            "Размер файла",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        Text(
            quality.hint,
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 2.dp),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            VideoQuality.entries.forEach { q ->
                Pill("${q.title} · ≈${q.estimateMb(durationMs)} МБ", selected = q == quality) { onPick(q) }
            }
        }
    }
}

@Composable
internal fun ResetButton(text: String, onClick: () -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
        Pill(text, onClick = onClick)
    }
}

// ---------- Живое превью ----------

/** Готовые слои превью: неподвижные (фон, карточка) пересобираются, только если поменялись. */
private class PreviewScene(
    val card: VideoCard,
    val background: Bitmap,
    val cardLayer: Bitmap,
    val backgroundKey: Any,
    val cardKey: Any,
)

private data class BackgroundKey(
    val format: VideoFormat,
    val kind: BackgroundKind,
    val blur: Float,
    val dim: Float,
    val blackWhite: Boolean,
    val color: Int,
    val gradient: Triple<Int, Int, GradientDirection>,
    val drawing: Drawing,
    val drawingBlur: Float,
    val crop: dev.bogjot.music.video.EdgeCrop,
    val framed: Boolean,
    val artwork: Bitmap?,
    val custom: Bitmap?,
)

private data class CardKey(
    val format: VideoFormat,
    val cover: CoverShape,
    val vignette: Boolean,
    val glow: Boolean,
    val showText: Boolean,
    val showTime: Boolean,
    val line: Boolean,
    val ring: Boolean,
    val artwork: Bitmap?,
    val pulse: Boolean = false,
    val layout: CoverLayout = CoverLayout.CENTER,
    val textCenter: Boolean = false,
    val lyrics: Boolean = false,
    val coverSize: Float = 0.5f,
    val framed: Boolean = false,
    val bars: BarsStyle = BarsStyle.COLUMNS,
)

private fun buildScene(
    previous: PreviewScene?,
    source: VideoSource,
    style: VideoStyle,
    artwork: Bitmap?,
    custom: Bitmap?,
    music: Spectrum,
    lyrics: List<KaraokeLine>,
): PreviewScene {
    val card = VideoCard(
        title = source.title,
        artist = source.artist,
        artwork = artwork,
        customBackground = custom,
        style = style,
        durationMs = source.durationMs ?: DEFAULT_DURATION_MS,
        frames = music.bars,
        bass = music.bass,
        bands = music.bands,
        bandHz = music.bandHz,
        fps = PREVIEW_FPS,
        loop = true,
        lyrics = lyrics,
    )
    val backgroundKey = BackgroundKey(
        style.format, style.background, style.blur, style.dim, style.has(VideoEffect.BLACK_WHITE),
        style.backgroundColor, Triple(style.gradientFrom, style.gradientTo, style.gradientDirection),
        style.drawing, style.drawingBlur, style.crop, card.framed, artwork, custom,
    )
    // При «карточке в середине» фон — копия карточки целиком (с обложкой и подписями): собираем заново.
    val background = if (previous != null && previous.backgroundKey == backgroundKey && !card.framed) {
        previous.background
    } else {
        card.drawFrameBackground().also { it.setHasMipMap(true) }
    }
    val cardKey = CardKey(
        style.format, style.cover, style.has(VideoEffect.VIGNETTE), style.has(VideoEffect.GLOW),
        style.showText, style.showTime, style.bars == BarsStyle.LINE, style.ringBars, artwork,
        style.pulsing, style.layout, style.lyrics.center, card.hasLyrics, style.coverSize,
        card.framed, style.bars,
    )
    val cardLayer = if (previous != null && previous.cardKey == cardKey) {
        previous.cardLayer
    } else {
        card.drawCard().also { it.setHasMipMap(true) }
    }
    // Превью меньше кадра: с «мипмапами» уменьшенная картинка не рябит.
    card.strip.setHasMipMap(true)
    card.ringLayer?.setHasMipMap(true)
    card.raysLayer?.setHasMipMap(true)
    card.coverLayer?.setHasMipMap(true)
    card.textLayer?.setHasMipMap(true)
    card.lyricsLayer?.setHasMipMap(true)
    card.vinyl?.setHasMipMap(true)
    card.particles?.setHasMipMap(true)
    card.grain?.setHasMipMap(true)
    return PreviewScene(card, background, cardLayer, backgroundKey, cardKey)
}

/**
 * Превью, которое двигается: полоски прыгают под ненастоящую музыку ([PreviewMusic]),
 * частицы летают, пластинка крутится — как будет в видео. Песня ещё не разобрана,
 * поэтому полоски примерные.
 */
@Composable
private fun LivePreview(
    scene: PreviewScene?,
    durationMs: Long,
    songTimeMs: () -> Long?,
    backgroundVideo: java.io.File?,
    videoVersion: Int,
    modifier: Modifier,
) {
    // Время кадра считается здесь (звук спрашиваем только из главного потока), а рисует отдельный поток.
    val clock = remember { PreviewClock() }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { now ->
            val durationUs = max(durationMs, 10_000L) * 1000
            val startUs = durationUs * 3 / 10
            val loopUs = startUs + ((now - start) / 1000) % (durationUs - startUs)
            // Играет отрезок — картинка идёт вместе со звуком (текст песни совпадает).
            val song = songTimeMs()
            clock.set(song?.times(1000) ?: loopUs, song != null)
        }
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        if (scene == null) {
            CircularProgressIndicator(color = Color.White)
        } else {
            val ratio = scene.card.frameWidth.toFloat() / scene.card.frameHeight
            val previewWidth = if (ratio > maxWidth / maxHeight) maxWidth else maxHeight * ratio
            val canvasModifier = if (ratio > maxWidth / maxHeight) {
                Modifier.width(maxWidth).height(maxWidth / ratio)
            } else {
                Modifier.height(maxHeight).width(maxHeight * ratio)
            }
            val card = scene.card
            if (card.videoBackground && backgroundVideo != null) {
                val previewScale = with(density) { previewWidth.toPx() } / card.frameWidth
                BackgroundVideoView(
                    file = backgroundVideo,
                    version = videoVersion,
                    blurPx = card.backgroundBlurSigma * previewScale,
                    dim = card.backgroundDim,
                    grayscale = card.style.has(VideoEffect.BLACK_WHITE),
                    scale = { card.backgroundScale(clock.nowUs()) },
                    crop = card.style.crop,
                    modifier = canvasModifier.clip(RoundedCornerShape(10.dp)),
                )
            }
            // Размер картинки превью: как на экране, но не больше [PREVIEW_MAX_SIDE] по длинной стороне.
            val widthPx = with(density) { previewWidth.toPx() }
            val fit = minOf(1f, PREVIEW_MAX_SIDE / maxOf(widthPx, widthPx / ratio))
            val bitmapW = (widthPx * fit).roundToInt().coerceAtLeast(16)
            val bitmapH = (widthPx * fit / ratio).roundToInt().coerceAtLeast(16)
            var shown by remember { mutableStateOf<Bitmap?>(null) }
            var shownVersion by remember { mutableLongStateOf(0L) }
            LaunchedEffect(scene, bitmapW, bitmapH) {
                withContext(PreviewRender.dispatcher) {
                    // Три картинки по кругу: одну показывают, в другую рисуем, третья — запас.
                    val buffers = Array(3) { Bitmap.createBitmap(bitmapW, bitmapH, Bitmap.Config.ARGB_8888) }
                    var next = 0
                    val sx = bitmapW.toFloat() / scene.card.frameWidth
                    val sy = bitmapH.toFloat() / scene.card.frameHeight
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val began = System.nanoTime()
                        val target = buffers[next]
                        val canvas = android.graphics.Canvas(target)
                        canvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
                        canvas.scale(sx, sy)
                        // Ошибка рисования не должна закрывать приложение — просто пропускаем кадр.
                        try {
                            scene.card.drawFrame(canvas, clock.nowUs(), scene.background, scene.cardLayer)
                        } catch (e: Exception) {
                            android.util.Log.w("VideoPreview", "кадр превью не нарисовался", e)
                        }
                        withContext(Dispatchers.Main) {
                            shown = target
                            shownVersion++
                        }
                        next = (next + 1) % buffers.size
                        // Не чаще [PREVIEW_RENDER_FPS] кадров в секунду — телефону хватит сил на остальное.
                        val spentMs = (System.nanoTime() - began) / 1_000_000
                        val wait = 1000L / PREVIEW_RENDER_FPS - spentMs
                        if (wait > 0) delay(wait)
                    }
                }
            }
            Canvas(canvasModifier.clip(RoundedCornerShape(10.dp))) {
                @Suppress("UNUSED_EXPRESSION") shownVersion
                val bitmap = shown ?: return@Canvas
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    native.drawBitmap(
                        bitmap,
                        null,
                        android.graphics.RectF(0f, 0f, size.width, size.height),
                        PreviewRender.paint,
                    )
                }
            }
        }
    }
}

/** Время превью: последний замер из главного потока и когда он сделан (между замерами — вперёд по часам). */
private class PreviewClock {
    @Volatile private var timeUs = 0L
    @Volatile private var atNs = System.nanoTime()

    fun set(us: Long, @Suppress("UNUSED_PARAMETER") playing: Boolean) {
        timeUs = us
        atNs = System.nanoTime()
    }

    fun nowUs(): Long = timeUs + (System.nanoTime() - atNs) / 1000
}

/** Отдельный поток рисования превью. */
private object PreviewRender {
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    val dispatcher = Dispatchers.Default.limitedParallelism(1)
    val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
}

// ---------- Цвета и рисование ----------

private val PALETTE = listOf(
    0xFFFFFFFF, 0xFF0B0B0F, 0xFF1E1B4B, 0xFF312E81, 0xFF1D4ED8, 0xFF0EA5E9, 0xFF0F766E, 0xFF16A34A,
    0xFF84CC16, 0xFFFACC15, 0xFFF97316, 0xFFDC2626, 0xFFDB2777, 0xFF9333EA, 0xFF7C3AED, 0xFF78350F,
    0xFF6B7280,
).map { it.toInt() }

/**
 * Кружки цветов; выбранный — с белой обводкой. Первый, радужный, кружок открывает палитру со
 * всеми цветами; выбранный там цвет появляется отдельным кружком.
 */
@Composable
internal fun ColorRow(selected: Int, colors: List<Int>, onPick: (Int) -> Unit) {
    var picking by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(Brush.sweepGradient(RAINBOW))
                .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                .clickable { picking = true },
            contentAlignment = Alignment.Center,
        ) {
            Box(
                Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f)),
                contentAlignment = Alignment.Center,
            ) {
                Text("+", color = Color.White, fontWeight = FontWeight.Bold)
            }
        }
        val shown = if (colors.any { it == selected }) colors else listOf(selected) + colors
        shown.forEach { c ->
            val chosen = c == selected
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color(c))
                    .border(
                        width = if (chosen) 3.dp else 1.dp,
                        color = if (chosen) Color.White else Color.White.copy(alpha = 0.25f),
                        shape = CircleShape,
                    )
                    .clickable { onPick(c) },
            )
        }
    }
    if (picking) {
        ColorPickerDialog(
            initial = selected,
            onDismiss = { picking = false },
            onPick = {
                picking = false
                onPick(it)
            },
        )
    }
}

private val RAINBOW = listOf(
    Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00), Color(0xFF00FFFF),
    Color(0xFF0000FF), Color(0xFFFF00FF), Color(0xFFFF0000),
)

/**
 * Любой цвет: полоса оттенков (радуга) и квадрат — по горизонтали насыщенность (от белого к
 * чистому цвету), по вертикали яркость (вниз — темнее, до чёрного).
 */
@Composable
private fun ColorPickerDialog(initial: Int, onDismiss: () -> Unit, onPick: (Int) -> Unit) {
    val start = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var hue by remember { mutableFloatStateOf(start[0]) }
    var saturation by remember { mutableFloatStateOf(start[1]) }
    var brightness by remember { mutableFloatStateOf(start[2]) }
    val picked = android.graphics.Color.HSVToColor(floatArrayOf(hue, saturation, brightness))
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Background,
        titleContentColor = Color.White,
        textContentColor = Color.White,
        title = { Text("Любой цвет") },
        text = {
            Column {
                // Насыщенность и яркость.
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(190.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .pointerInput(Unit) {
                            fun at(o: androidx.compose.ui.geometry.Offset) {
                                saturation = (o.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                brightness = 1f - (o.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                at(down.position)
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    at(change.position)
                                    change.consume()
                                }
                            }
                        },
                ) {
                    drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(hue, 1f, 1f))))
                    drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val center = androidx.compose.ui.geometry.Offset(saturation * size.width, (1f - brightness) * size.height)
                    drawCircle(Color.Black.copy(alpha = 0.5f), radius = 12.dp.toPx(), center = center, style = DrawStroke(5.dp.toPx()))
                    drawCircle(Color.White, radius = 12.dp.toPx(), center = center, style = DrawStroke(3.dp.toPx()))
                }
                // Оттенок.
                Canvas(
                    Modifier
                        .padding(top = 14.dp)
                        .fillMaxWidth()
                        .height(30.dp)
                        .clip(RoundedCornerShape(15.dp))
                        .pointerInput(Unit) {
                            fun at(o: androidx.compose.ui.geometry.Offset) {
                                hue = (o.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f) * 360f
                            }
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                at(down.position)
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    at(change.position)
                                    change.consume()
                                }
                            }
                        },
                ) {
                    drawRect(Brush.horizontalGradient(RAINBOW))
                    val x = hue / 360f * size.width
                    drawCircle(Color.Black.copy(alpha = 0.5f), radius = size.height / 2f - 2.dp.toPx(), center = androidx.compose.ui.geometry.Offset(x, size.height / 2f), style = DrawStroke(5.dp.toPx()))
                    drawCircle(Color.White, radius = size.height / 2f - 2.dp.toPx(), center = androidx.compose.ui.geometry.Offset(x, size.height / 2f), style = DrawStroke(3.dp.toPx()))
                }
                Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color(picked))
                            .border(1.dp, Color.White.copy(alpha = 0.4f), CircleShape),
                    )
                    Text(
                        "#%06X".format(picked and 0xFFFFFF),
                        color = AppColors.TextSecondary,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = { onPick(picked) }) { Text("Готово", color = Color.White) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = Color.White) } },
    )
}

/**
 * Рисование пальцем поверх фона. Каждая линия сразу попадает в настройки ([onDrawingChange]),
 * так что закрыть экран можно как угодно — рисунок не потеряется.
 */
@Composable
private fun DrawingScreen(
    style: VideoStyle,
    artwork: Bitmap?,
    customBackground: Bitmap?,
    coverLayer: Bitmap?,
    swatches: List<Int>,
    drawing: Drawing,
    onDrawingChange: (Drawing) -> Unit,
    onClose: () -> Unit,
) {
    val latestDrawing by rememberUpdatedState(drawing)
    val latestOnChange by rememberUpdatedState(onDrawingChange)
    var current by remember { mutableStateOf<Stroke?>(null) }
    var color by remember { mutableIntStateOf(android.graphics.Color.WHITE) }
    var thickness by remember { mutableFloatStateOf(0.35f) }
    var neon by remember { mutableStateOf(true) }
    // Рисунок — на карточке (при «карточке в середине» это карточка 16:9, а не весь кадр).
    val cardFormat = if (style.isFramed) VideoFormat.HORIZONTAL else style.format
    val frameWidth = cardFormat.width
    val frameHeight = cardFormat.height
    // Фон без рисунка и без его размытия — чтобы рисовать по чёткому.
    val base by produceState<Bitmap?>(null, style.format, style.isFramed) {
        val plain = style.copy(drawing = Drawing())
        value = withContext(Dispatchers.Default) {
            runCatching {
                VideoCard(
                    title = "",
                    artist = "",
                    artwork = artwork,
                    customBackground = customBackground,
                    style = plain,
                    durationMs = 1000,
                    frames = emptyList(),
                    bass = FloatArray(0),
                    fps = PREVIEW_FPS,
                ).drawBackground().also { it.setHasMipMap(true) }
            }.getOrNull()
        }
    }
    val layerPaint = remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG) }
    val coverPaint = remember { android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG).apply { alpha = 90 } }
    val frameRect = remember(frameWidth, frameHeight) { android.graphics.Rect(0, 0, frameWidth, frameHeight) }

    Surface(color = AppColors.Background, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onClose) { AppIcon(R.drawable.ic_back, "Назад") }
                Column(Modifier.weight(1f)) {
                    Text("Рисунок на фоне", style = MaterialTheme.typography.titleMedium, color = Color.White)
                    Text(
                        "Рисуйте пальцем. Обложка и текст видны бледно — чтобы было понятно, где они будут.",
                        style = MaterialTheme.typography.bodySmall,
                        color = AppColors.TextSecondary,
                    )
                }
            }
            BoxWithConstraints(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                val ratio = frameWidth.toFloat() / frameHeight
                val canvasModifier = if (ratio > maxWidth / maxHeight) {
                    Modifier.width(maxWidth).height(maxWidth / ratio)
                } else {
                    Modifier.height(maxHeight).width(maxHeight * ratio)
                }
                Canvas(
                    canvasModifier
                        .clip(RoundedCornerShape(10.dp))
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val down = awaitFirstDown()
                                down.consume()
                                val w = size.width.toFloat().coerceAtLeast(1f)
                                val h = size.height.toFloat().coerceAtLeast(1f)
                                val brush = brushWidth(thickness)
                                val strokeColor = color
                                val glow = neon
                                val already = latestDrawing.strokes.sumOf { it.pointCount }
                                val points = ArrayList<Float>(256)
                                var lastX = (down.position.x / w).coerceIn(0f, 1f)
                                var lastY = (down.position.y / h).coerceIn(0f, 1f)
                                points += lastX
                                points += lastY
                                current = Stroke(strokeColor, brush, glow, points.toFloatArray())
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                    if (!change.pressed) break
                                    val x = (change.position.x / w).coerceIn(0f, 1f)
                                    val y = (change.position.y / h).coerceIn(0f, 1f)
                                    if (abs(x - lastX) + abs(y - lastY) > MIN_STEP && already + points.size / 2 < Drawing.MAX_POINTS) {
                                        points += x
                                        points += y
                                        lastX = x
                                        lastY = y
                                        current = Stroke(strokeColor, brush, glow, points.toFloatArray())
                                    }
                                    change.consume()
                                }
                                current?.let { latestOnChange(latestDrawing + it) }
                                current = null
                            }
                        },
                ) {
                    drawIntoCanvas { canvas ->
                        val native = canvas.nativeCanvas
                        native.save()
                        native.scale(size.width / frameWidth, size.height / frameHeight)
                        base?.let { native.drawBitmap(it, null, frameRect, layerPaint) }
                        coverLayer?.let { native.drawBitmap(it, null, frameRect, coverPaint) }
                        DrawingPainter.draw(native, drawing, frameWidth.toFloat(), frameHeight.toFloat(), current)
                        native.restore()
                    }
                }
            }
            Group("Цвет кисти")
            ColorRow(color, swatches) { color = it }
            SliderRow("Толщина кисти", thickness, percent(thickness), description = "Насколько толстые линии.") { thickness = it }
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Pill("Неон (свечение)", selected = neon) { neon = !neon }
                Pill("Отменить линию") { onDrawingChange(drawing.undo()) }
                Pill("Очистить всё") { onDrawingChange(Drawing()) }
            }
            Button(
                onClick = onClose,
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                contentPadding = PaddingValues(vertical = 14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Text("Готово", fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Толщина кисти (доля меньшей стороны кадра) для ползунка 0..1. */
private fun brushWidth(thickness: Float) = 0.004f + thickness * thickness * 0.06f

/** Новую точку линии добавляем, только когда палец сдвинулся заметно (доля кадра). */
private const val MIN_STEP = 0.004f

private const val PREVIEW_FPS = 30
private const val PREVIEW_BARS = 48

/** Превью рисуется в отдельном потоке: не больше стольких кадров в секунду и не крупнее (px по длинной стороне). */
private const val PREVIEW_RENDER_FPS = 30
private const val PREVIEW_MAX_SIDE = 1100f
private const val DEFAULT_DURATION_MS = 200_000L

/** Найденный текст → строки для видео (у текста без привязки ко времени время не задано). */
/** Найденный текст → строки для видео; время слов (если оно есть в тексте) — отметки слов. */
private fun fromFound(found: dev.bogjot.music.sources.ytm.Lyrics?): List<KaraokeLine> =
    found?.lines?.map { line ->
        val time = if (found.synced) line.timeMs else null
        val words = line.wordTimesMs.takeIf { time != null }.orEmpty()
        val marks = words.withIndex()
            .mapNotNull { (i, ms) -> ms?.let { i to dev.bogjot.music.domain.WordMark(startMs = it) } }
            .toMap()
        KaraokeLine(time, line.text, marks)
    }.orEmpty()
