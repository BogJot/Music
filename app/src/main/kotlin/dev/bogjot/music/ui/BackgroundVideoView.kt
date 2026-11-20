package dev.bogjot.music.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.RenderEffect
import android.graphics.Shader
import android.net.Uri
import android.view.TextureView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import java.io.File

/**
 * Своё видео на фоне превью: без звука, по кругу, обрезано по кадру (как в готовом видео),
 * с размытием [blurPx] (в точках экрана), затемнением [dim] (0..1) и чёрно-белым [grayscale].
 * [scale] — наезд и «дыхание» фона, вызывается на каждом кадре.
 */
@Composable
fun BackgroundVideoView(
    file: File,
    version: Int,
    blurPx: Float,
    dim: Float,
    grayscale: Boolean,
    scale: () -> Float,
    crop: dev.bogjot.music.video.EdgeCrop,
    modifier: Modifier = Modifier,
) {
    val edges = crop.safe()
    val currentCrop = androidx.compose.runtime.rememberUpdatedState(edges)
    val context = LocalContext.current
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            volume = 0f
            repeatMode = Player.REPEAT_MODE_ONE
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    LaunchedEffect(file, version) {
        if (file.exists()) {
            player.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            player.prepare()
            player.play()
        }
    }
    val effect = remember(blurPx, grayscale) {
        val blur = if (blurPx >= 0.5f) {
            // Радиус размытия для RenderEffect ≈ (сигма − 0.5) / 0.577.
            val radius = ((blurPx - 0.5f) / 0.57735f).coerceAtLeast(0.5f)
            RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
        } else {
            null
        }
        val gray = if (grayscale) {
            RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) }))
        } else {
            null
        }
        when {
            blur != null && gray != null -> RenderEffect.createChainEffect(blur, gray)
            else -> blur ?: gray
        }
    }
    Box(modifier) {
        AndroidView(
            factory = { ctx ->
                TextureView(ctx).also { view ->
                    player.setVideoTextureView(view)
                    fun fit(size: VideoSize) {
                        val vw = view.width.toFloat()
                        val vh = view.height.toFloat()
                        if (vw <= 0f || vh <= 0f || size.width <= 0 || size.height <= 0) return
                        // Как в готовом видео: срезать края, оставшееся — заполнить кадр, лишнее обрезать.
                        val c = currentCrop.value
                        val w = size.width * size.pixelWidthHeightRatio
                        val h = size.height.toFloat()
                        val cw = w * (1f - c.left - c.right)
                        val ch = h * (1f - c.top - c.bottom)
                        val s = maxOf(vw / cw, vh / ch)
                        val cx = w * (c.left + (1f - c.left - c.right) / 2f)
                        val cy = h * (c.top + (1f - c.top - c.bottom) / 2f)
                        // TextureView сам растягивает видео на весь вид; поправляем это растяжение.
                        view.setTransform(
                            Matrix().apply {
                                setScale(w * s / vw, h * s / vh)
                                postTranslate(vw / 2f - cx * s, vh / 2f - cy * s)
                            },
                        )
                    }
                    view.tag = { fit(player.videoSize) }
                    player.addListener(object : Player.Listener {
                        override fun onVideoSizeChanged(videoSize: VideoSize) = fit(videoSize)
                    })
                    view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> fit(player.videoSize) }
                }
            },
            update = { view ->
                @Suppress("UNCHECKED_CAST")
                (view.tag as? () -> Unit)?.invoke()
            },
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val s = scale()
                    scaleX = s
                    scaleY = s
                    renderEffect = effect?.asComposeRenderEffect()
                },
        )
        if (dim > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = dim.coerceIn(0f, 1f))),
            )
        }
    }
}
