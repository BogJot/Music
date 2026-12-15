package dev.bogjot.music.ui.recap

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToLong

/** Появление: проявляется и поднимается снизу через [delayMs]. */
@Composable
fun Reveal(
    modifier: Modifier = Modifier,
    delayMs: Int = 0,
    durationMs: Int = 700,
    distance: Dp = 32.dp,
    content: @Composable () -> Unit,
) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        a.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing))
    }
    Box(
        modifier.graphicsLayer {
            alpha = a.value
            translationY = (1f - a.value) * distance.toPx()
        },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Появление «с пружинкой»: из маленького в обычный размер. */
@Composable
fun PopIn(modifier: Modifier = Modifier, delayMs: Int = 0, from: Float = 0.6f, content: @Composable () -> Unit) {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        a.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow))
    }
    Box(
        modifier.graphicsLayer {
            val s = from + (1f - from) * a.value
            scaleX = s
            scaleY = s
            alpha = a.value.coerceIn(0f, 1f)
        },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/** Число, которое «набегает» от нуля до [target]. */
@Composable
fun rememberCountUp(target: Long, delayMs: Int = 250, durationMs: Int = 1800): Long {
    val a = remember(target) { Animatable(0f) }
    LaunchedEffect(target) {
        delay(delayMs.toLong())
        a.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing))
    }
    return (target * a.value).roundToLong()
}

/** 0 → 1 за [durationMs] после [delayMs] (для полосок, точек календаря и т. п.). */
@Composable
fun rememberProgress(delayMs: Int = 0, durationMs: Int = 1200): Float {
    val a = remember { Animatable(0f) }
    LaunchedEffect(Unit) {
        delay(delayMs.toLong())
        a.animateTo(1f, tween(durationMs, easing = FastOutSlowInEasing))
    }
    return a.value
}
