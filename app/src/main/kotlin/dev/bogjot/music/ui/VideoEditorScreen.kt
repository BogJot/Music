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
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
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
import dev.bogjot.music.domain.ParticleKind
import dev.bogjot.music.domain.PreviewMusic
import dev.bogjot.music.domain.Spectrum
import dev.bogjot.music.video.BackgroundKind
import dev.bogjot.music.video.BarsColor
import dev.bogjot.music.video.BarsStyle
import dev.bogjot.music.video.CoverShape
import dev.bogjot.music.video.ParticleColor
import dev.bogjot.music.video.ParticleSettings
import dev.bogjot.music.video.VideoCard
import dev.bogjot.music.video.VideoEffect
import dev.bogjot.music.video.VideoFormat
import dev.bogjot.music.video.VideoSource
import dev.bogjot.music.video.VideoStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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
    BARS("Полоски"),
    PARTICLES("Частицы"),
    EFFECTS("Эффекты"),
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
    var tab by remember { mutableStateOf(EditorTab.BACKGROUND) }
    var confirmReset by remember { mutableStateOf(false) }
    var scene by remember { mutableStateOf<PreviewScene?>(null) }
    val music = remember { PreviewMusic.generate(PREVIEW_FPS, PREVIEW_BARS) }
    val scope = rememberCoroutineScope()
    val artwork = customCover ?: songArtwork
    val defaults = remember { VideoStyle() }

    LaunchedEffect(source.artworkUrl) {
        songArtwork = main.videoArtwork(source.artworkUrl)
        artworkLoaded = true
    }
    LaunchedEffect(backgroundVersion) {
        customBackground = withContext(Dispatchers.IO) { runCatching { main.videoStyles.loadCustomBackground() }.getOrNull() }
    }
    LaunchedEffect(style, artwork, customBackground, artworkLoaded) {
        if (!artworkLoaded) return@LaunchedEffect
        delay(90) // пока двигают ползунок, не пересобираем на каждый шаг
        val previous = scene
        val built = withContext(Dispatchers.Default) {
            runCatching { buildScene(previous, source, style, artwork, customBackground, music) }.getOrNull()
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

    Column(
        Modifier
            .fillMaxSize()
            .background(AppColors.Background)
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
            modifier = Modifier
                .fillMaxWidth()
                .height(300.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        )

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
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
                    Section("Фон") {
                        BackgroundKind.entries.forEach { b ->
                            Pill(b.title, selected = style.background == b) {
                                if (b == BackgroundKind.CUSTOM && customBackground == null) {
                                    backgroundPicker.launch(imageOnly)
                                } else {
                                    style = style.copy(background = b)
                                }
                            }
                        }
                        if (style.background == BackgroundKind.CUSTOM) {
                            Pill("Другая картинка…") { backgroundPicker.launch(imageOnly) }
                        }
                    }
                    if (style.background.isImage) {
                        SliderRow("Размытие", style.blur, percent(style.blur)) { style = style.copy(blur = it) }
                        SliderRow("Затемнение", style.dim, percent(style.dim)) { style = style.copy(dim = it) }
                    }
                    Section("Цвет") {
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
                    Section(
                        "Картинка",
                        hint = "Своя обложка — только для видео. В приложении у песни останется прежняя.",
                    ) {
                        Pill("Обложка песни", selected = customCover == null) { customCover = null }
                        Pill(if (customCover == null) "Своя из Галереи…" else "Другая из Галереи…", selected = customCover != null) {
                            coverPicker.launch(imageOnly)
                        }
                    }
                    Section("Вокруг обложки") {
                        Pill("Свечение", selected = style.has(VideoEffect.GLOW)) { style = style.toggle(VideoEffect.GLOW) }
                    }
                    Section("Показывать") {
                        Pill("Название и исполнитель", selected = style.showText) { style = style.copy(showText = !style.showText) }
                        Pill("Время", selected = style.showTime) { style = style.copy(showTime = !style.showTime) }
                    }
                    ResetButton("Сбросить обложку") {
                        customCover = null
                        style = style.copy(
                            cover = defaults.cover,
                            showText = defaults.showText,
                            showTime = defaults.showTime,
                            effects = style.effects.resetTo(defaults.effects, VideoEffect.GLOW),
                        )
                    }
                }

                EditorTab.BARS -> {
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
                    Group(
                        "Сила по частотам",
                        hint = "Например, бас посильнее, а голос послабее. 100 % — как в песне, 0 % — эти полоски почти стоят.",
                    )
                    val g = style.gains
                    GainRow("Бас", g.bass) { style = style.copy(gains = g.copy(bass = it)) }
                    GainRow("Низкие (барабаны, гитара)", g.low) { style = style.copy(gains = g.copy(low = it)) }
                    GainRow("Голос", g.voice) { style = style.copy(gains = g.copy(voice = it)) }
                    GainRow("Высокие (тарелки)", g.high) { style = style.copy(gains = g.copy(high = it)) }
                    ResetButton("Сбросить полоски") {
                        style = style.copy(bars = defaults.bars, barsColor = defaults.barsColor, gains = defaults.gains)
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
                        SliderRow("Количество", p.amount, "${p.count} шт.") { update(p.copy(amount = it)) }
                        SliderRow("Размер", p.size, percent(p.sizeScale)) { update(p.copy(size = snapMiddle(it))) }
                        SliderRow("Скорость", p.speed, percent(p.speedScale)) { update(p.copy(speed = snapMiddle(it))) }
                        Section("Цвет") {
                            ParticleColor.entries.forEach { c ->
                                Pill(c.title, selected = p.color == c) { update(p.copy(color = c)) }
                            }
                        }
                        Section("Бас") {
                            Pill("Ускоряются на басах", selected = p.followBass) { update(p.copy(followBass = !p.followBass)) }
                        }
                    }
                    ResetButton("Сбросить частицы") { update(defaults.particles) }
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
            }
        }

        Button(
            onClick = { main.startVideo(source, style, customCover) },
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            contentPadding = PaddingValues(vertical = 14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text("Создать видео", fontWeight = FontWeight.Bold)
        }
    }

    if (confirmReset) {
        AlertDialog(
            onDismissRequest = { confirmReset = false },
            title = { Text("Сбросить все настройки?") },
            text = { Text("Фон, обложка, полоски, частицы и эффекты вернутся к начальным.") },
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
private fun Section(title: String, hint: String? = null, content: @Composable () -> Unit) {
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
private fun Group(title: String, hint: String? = null) {
    Column(Modifier.padding(top = 12.dp)) {
        Text(
            title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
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
private fun SliderRow(
    title: String,
    value: Float,
    label: String,
    range: ClosedFloatingPointRange<Float> = 0f..1f,
    onChange: (Float) -> Unit,
) {
    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(label, style = MaterialTheme.typography.bodyMedium, color = AppColors.TextSecondary)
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
private fun GainRow(title: String, value: Float, onChange: (Float) -> Unit) {
    SliderRow(title, value, percent(value), range = 0f..BandGains.MAX) { v ->
        onChange(if (abs(v - 1f) < 0.06f) 1f else v)
    }
}

@Composable
private fun ResetButton(text: String, onClick: () -> Unit) {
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
    val artwork: Bitmap?,
)

private fun buildScene(
    previous: PreviewScene?,
    source: VideoSource,
    style: VideoStyle,
    artwork: Bitmap?,
    custom: Bitmap?,
    music: Spectrum,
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
        fps = PREVIEW_FPS,
        loop = true,
    )
    val backgroundKey = BackgroundKey(
        style.format, style.background, style.blur, style.dim, style.has(VideoEffect.BLACK_WHITE), artwork, custom,
    )
    val background = if (previous != null && previous.backgroundKey == backgroundKey) {
        previous.background
    } else {
        card.drawBackground().also { it.setHasMipMap(true) }
    }
    val cardKey = CardKey(
        style.format, style.cover, style.has(VideoEffect.VIGNETTE), style.has(VideoEffect.GLOW),
        style.showText, style.showTime, style.bars == BarsStyle.LINE, artwork,
    )
    val cardLayer = if (previous != null && previous.cardKey == cardKey) {
        previous.cardLayer
    } else {
        card.drawCard().also { it.setHasMipMap(true) }
    }
    // Превью меньше кадра: с «мипмапами» уменьшенная картинка не рябит.
    card.strip.setHasMipMap(true)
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
private fun LivePreview(scene: PreviewScene?, durationMs: Long, modifier: Modifier) {
    var clockNs by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        val start = withFrameNanos { it }
        while (true) withFrameNanos { clockNs = it - start }
    }
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        if (scene == null) {
            CircularProgressIndicator(color = Color.White)
        } else {
            val ratio = scene.card.width.toFloat() / scene.card.height
            val canvasModifier = if (ratio > maxWidth / maxHeight) {
                Modifier.width(maxWidth).height(maxWidth / ratio)
            } else {
                Modifier.height(maxHeight).width(maxHeight * ratio)
            }
            Canvas(canvasModifier.clip(RoundedCornerShape(10.dp))) {
                val durationUs = max(durationMs, 10_000L) * 1000
                val startUs = durationUs * 3 / 10
                val timeUs = startUs + (clockNs / 1000) % (durationUs - startUs)
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    native.save()
                    native.scale(size.width / scene.card.width, size.height / scene.card.height)
                    scene.card.drawFrame(native, timeUs, scene.background, scene.cardLayer)
                    native.restore()
                }
            }
        }
    }
}

private const val PREVIEW_FPS = 30
private const val PREVIEW_BARS = 48
private const val DEFAULT_DURATION_MS = 200_000L
