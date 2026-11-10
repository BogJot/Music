package dev.bogjot.music.desktop.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.TooltipPlacement
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import dev.bogjot.music.sources.api.ArtworkUrl

/** Цвета — как в телефонной версии: чёрный фон, белый текст, красный акцент. */
object Palette {
    val Background = Color(0xFF000000)
    val Sidebar = Color(0xFF0B0B0B)
    val Surface = Color(0xFF121212)
    val Card = Color(0xFF1F1F1F)
    val Chip = Color(0xFF272727)
    val Hover = Color(0xFF1A1A1A)
    val Divider = Color(0xFF2A2A2A)
    val TextSecondary = Color(0xFFAAAAAA)
    val Accent = Color(0xFFFF2E4D)
}

private val DarkColors = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    secondary = Palette.TextSecondary,
    background = Palette.Background,
    onBackground = Color.White,
    surface = Palette.Surface,
    onSurface = Color.White,
    surfaceVariant = Palette.Card,
    onSurfaceVariant = Palette.TextSecondary,
    surfaceContainer = Palette.Card,
    surfaceContainerHigh = Palette.Card,
    surfaceContainerHighest = Palette.Chip,
    outline = Palette.Divider,
    error = Palette.Accent,
)

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors) {
        Surface(color = Palette.Background, contentColor = Color.White, modifier = Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalContentColor provides Color.White) { content() }
        }
    }
}

/** Обложка нужного размера (с сервиса просим картинку под размер, а не крошечную). */
@Composable
fun Cover(url: String?, size: Dp, corner: Dp = 6.dp, modifier: Modifier = Modifier) {
    val px = with(LocalDensity.current) { size.roundToPx() }
    val sized = remember(url, px) { ArtworkUrl.sized(url, if (px <= 226) 226 else if (px <= 544) 544 else ArtworkUrl.LARGE) }
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(Palette.Card),
        contentAlignment = Alignment.Center,
    ) {
        Icon(AppIcons.note, null, tint = Palette.TextSecondary, modifier = Modifier.size(size * 0.4f))
        if (sized != null) {
            AsyncImage(model = sized, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

/** Кнопка-«таблетка» (вкладки, фильтры). */
@Composable
fun Pill(text: String, selected: Boolean = false, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(8.dp),
        color = if (selected) Color.White else Palette.Chip,
        contentColor = if (selected) Color.Black else Color.White,
    ) {
        Text(
            text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
        )
    }
}

/** Значок-кнопка с подсказкой при наведении мыши. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun IconAction(
    icon: ImageVector,
    hint: String,
    modifier: Modifier = Modifier,
    size: Dp = 22.dp,
    tint: Color = Color.White,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    TooltipArea(
        tooltip = {
            Surface(shape = RoundedCornerShape(6.dp), color = Palette.Chip, shadowElevation = 4.dp) {
                Text(hint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp))
            }
        },
        delayMillis = 500,
        tooltipPlacement = TooltipPlacement.CursorPoint(offset = DpOffset(0.dp, 16.dp)),
    ) {
        Box(
            modifier
                .size(size + 16.dp)
                .clip(RoundedCornerShape(50))
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, hint, tint = if (enabled) tint else tint.copy(alpha = 0.35f), modifier = Modifier.size(size))
        }
    }
}

@Composable
fun ScreenTitle(text: String, subtitle: String? = null) {
    Column(Modifier.padding(start = 28.dp, end = 28.dp, top = 24.dp, bottom = 12.dp)) {
        Text(text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        if (subtitle != null) Text(subtitle, fontSize = 14.sp, color = Palette.TextSecondary, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        modifier = modifier.padding(start = 28.dp, end = 28.dp, top = 20.dp, bottom = 10.dp),
    )
}

/** Пустой экран с пояснением, что сделать. */
@Composable
fun EmptyState(title: String, hint: String) {
    Column(
        Modifier.fillMaxWidth().padding(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(AppIcons.note, null, tint = Palette.TextSecondary, modifier = Modifier.size(48.dp))
        Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 12.dp), textAlign = TextAlign.Center)
        Text(hint, fontSize = 14.sp, color = Palette.TextSecondary, modifier = Modifier.padding(top = 6.dp), textAlign = TextAlign.Center)
    }
}

/** Enter в поле ввода (на ПК так надёжнее, чем действия клавиатуры телефона). */
fun Modifier.onEnter(action: () -> Unit): Modifier = onPreviewKeyEvent { e ->
    if ((e.key == Key.Enter || e.key == Key.NumPadEnter) && e.type == KeyEventType.KeyDown) {
        action()
        true
    } else {
        false
    }
}

fun formatTime(ms: Long): String {
    val total = (ms / 1000).coerceAtLeast(0)
    val h = total / 3600
    val m = total % 3600 / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

/** «12 песен», «1 песня», «3 песни». */
fun songsCount(n: Int): String {
    val mod10 = n % 10
    val mod100 = n % 100
    val word = when {
        mod10 == 1 && mod100 != 11 -> "песня"
        mod10 in 2..4 && mod100 !in 12..14 -> "песни"
        else -> "песен"
    }
    return "$n $word"
}
