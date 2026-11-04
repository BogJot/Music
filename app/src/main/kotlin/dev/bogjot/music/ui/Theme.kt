package dev.bogjot.music.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight

/** Цвета приложения: всегда тёмная тема на чёрном фоне, белые кнопки. */
object AppColors {
    val Background = Color(0xFF000000)
    val Surface = Color(0xFF0F0F0F)
    val Card = Color(0xFF1F1F1F)
    val Chip = Color(0xFF272727)
    val Divider = Color(0xFF2A2A2A)
    val TextSecondary = Color(0xFFAAAAAA)
    val Accent = Color(0xFFFF2E4D)

    /** Обложка «Моих треков». */
    val LibraryGradient = Brush.linearGradient(listOf(Color(0xFF8E5CF7), Color(0xFFE85BB5)))
}

private val DarkColors = darkColorScheme(
    primary = Color.White,
    onPrimary = Color.Black,
    primaryContainer = AppColors.Chip,
    onPrimaryContainer = Color.White,
    secondary = AppColors.TextSecondary,
    onSecondary = Color.Black,
    secondaryContainer = AppColors.Chip,
    onSecondaryContainer = Color.White,
    tertiary = AppColors.Accent,
    onTertiary = Color.White,
    background = AppColors.Background,
    onBackground = Color.White,
    surface = AppColors.Background,
    onSurface = Color.White,
    surfaceVariant = AppColors.Card,
    onSurfaceVariant = AppColors.TextSecondary,
    surfaceContainerLowest = AppColors.Background,
    surfaceContainerLow = AppColors.Surface,
    surfaceContainer = AppColors.Surface,
    surfaceContainerHigh = AppColors.Card,
    surfaceContainerHighest = AppColors.Chip,
    inverseSurface = Color.White,
    inverseOnSurface = Color.Black,
    outline = Color(0xFF3D3D3D),
    outlineVariant = AppColors.Divider,
    error = Color(0xFFFF6B6B),
    errorContainer = Color(0xFF5C1A1A),
    onErrorContainer = Color.White,
)

private val AppTypography = Typography().let { base ->
    base.copy(
        headlineLarge = base.headlineLarge.copy(fontWeight = FontWeight.Bold),
        headlineMedium = base.headlineMedium.copy(fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.copy(fontWeight = FontWeight.Bold),
        titleLarge = base.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    )
}

@Composable
fun MusicTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, typography = AppTypography, content = content)
}
