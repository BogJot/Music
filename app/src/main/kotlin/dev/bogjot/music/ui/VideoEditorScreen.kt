package dev.bogjot.music.ui

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bogjot.music.MainViewModel
import dev.bogjot.music.R
import dev.bogjot.music.video.BackgroundKind
import dev.bogjot.music.video.BarsColor
import dev.bogjot.music.video.BarsStyle
import dev.bogjot.music.video.CoverShape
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
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.sin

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

@Composable
private fun VideoEditorScreen(source: VideoSource, main: MainViewModel, onClose: () -> Unit) {
    var style by remember { mutableStateOf(main.videoStyle()) }
    var artwork by remember { mutableStateOf<Bitmap?>(null) }
    var artworkLoaded by remember { mutableStateOf(false) }
    var custom by remember { mutableStateOf<Bitmap?>(null) }
    var customVersion by remember { mutableIntStateOf(0) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(source.artworkUrl) {
        artwork = main.videoArtwork(source.artworkUrl)
        artworkLoaded = true
    }
    LaunchedEffect(customVersion) {
        custom = withContext(Dispatchers.IO) { main.videoStyles.loadCustomBackground() }
    }
    LaunchedEffect(style, artwork, custom, artworkLoaded) {
        if (!artworkLoaded) return@LaunchedEffect
        delay(120) // пока перебирают варианты, не рисуем каждый
        preview = withContext(Dispatchers.Default) {
            runCatching { renderPreview(source, style, artwork, custom) }.getOrNull()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    runCatching { main.videoStyles.setCustomBackground(uri) }.isSuccess
                }
                if (ok) {
                    customVersion++
                    style = style.copy(background = BackgroundKind.CUSTOM)
                }
            }
        }
    }
    fun pickImage() = picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))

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
        }

        // Превью кадра.
        Box(
            Modifier
                .fillMaxWidth()
                .height(320.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            contentAlignment = Alignment.Center,
        ) {
            val image = preview
            if (image == null) {
                CircularProgressIndicator(color = Color.White)
            } else {
                Image(
                    bitmap = image,
                    contentDescription = "Превью",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp)),
                )
            }
        }

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(bottom = 8.dp),
        ) {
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
                        if (b == BackgroundKind.CUSTOM && custom == null) pickImage() else style = style.copy(background = b)
                    }
                }
                if (style.background == BackgroundKind.CUSTOM) {
                    Pill("Другая картинка…") { pickImage() }
                }
            }
            Section("Полоски") {
                BarsStyle.entries.forEach { b ->
                    Pill(b.title, selected = style.bars == b) { style = style.copy(bars = b) }
                }
            }
            Section("Цвет полосок") {
                BarsColor.entries.forEach { c ->
                    Pill(c.title, selected = style.barsColor == c) { style = style.copy(barsColor = c) }
                }
            }
            Section("Обложка") {
                CoverShape.entries.forEach { c ->
                    Pill(c.title, selected = style.cover == c) { style = style.copy(cover = c) }
                }
            }
            Section("Эффекты", hint = "Можно выбрать несколько. Всё движется плавно, без тряски и вспышек.") {
                VideoEffect.entries.forEach { e ->
                    Pill(e.title, selected = style.has(e)) { style = style.toggle(e) }
                }
            }
            Section("Показывать") {
                Pill("Название и исполнитель", selected = style.showText) { style = style.copy(showText = !style.showText) }
                Pill("Время", selected = style.showTime) { style = style.copy(showTime = !style.showTime) }
            }
            Row(Modifier.padding(horizontal = 16.dp, vertical = 16.dp)) {
                Pill("Сбросить настройки") { style = VideoStyle() }
            }
        }

        Button(
            onClick = { main.startVideo(source, style) },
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

@Composable
private fun Section(title: String, hint: String? = null, content: @Composable () -> Unit) {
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
}

/** Один кадр с выбранными настройками (полоски — примерные, звук ещё не разобран). */
private fun renderPreview(source: VideoSource, style: VideoStyle, artwork: Bitmap?, custom: Bitmap?): ImageBitmap {
    val duration = source.durationMs ?: 200_000L
    val levels = FloatArray(48) { i ->
        val d = abs(i - 23.5f) / 24f
        (0.9f * exp(-d * d * 3.5f) + 0.15f + 0.18f * abs(sin(d * 13f))).coerceIn(0f, 1f)
    }
    val card = VideoCard(
        title = source.title,
        artist = source.artist,
        artwork = artwork,
        customBackground = custom,
        style = style,
        durationMs = duration,
        frames = listOf(levels),
        bass = floatArrayOf(0.5f),
        fps = 60,
    )
    val full = card.drawPreview((duration * 0.38f).toLong() * 1000)
    val scale = PREVIEW_SIDE / max(full.width, full.height).toFloat()
    val small = Bitmap.createScaledBitmap(full, (full.width * scale).toInt(), (full.height * scale).toInt(), true)
    if (small !== full) full.recycle()
    return small.asImageBitmap()
}

private const val PREVIEW_SIDE = 900f
