package dev.bogjot.music.desktop

import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import coil3.ImageLoader
import coil3.compose.setSingletonImageLoaderFactory
import coil3.disk.DiskCache
import coil3.request.crossfade
import dev.bogjot.music.desktop.ui.App
import dev.bogjot.music.desktop.ui.DesktopUi
import dev.bogjot.music.desktop.ui.Screen
import okio.Path.Companion.toOkioPath
import org.jetbrains.skia.Image
import java.awt.Dimension
import java.io.File

fun main() {
    // Прокси из Windows / вручную — до любых запросов в сеть.
    NetProxy.install()
    val graph = AppGraph()
    val icon = Thread.currentThread().contextClassLoader.getResourceAsStream("icon.png")?.use { stream ->
        BitmapPainter(Image.makeFromEncoded(stream.readBytes()).toComposeImageBitmap())
    }
    application {
        setSingletonImageLoaderFactory { context ->
            ImageLoader.Builder(context)
                .diskCache {
                    DiskCache.Builder()
                        .directory(File(AppDirs.cache, "images").toOkioPath())
                        .maxSizeBytes(300L * 1024 * 1024)
                        .build()
                }
                .crossfade(true)
                .build()
        }
        val ui = remember { DesktopUi(graph) }
        val state = rememberWindowState(width = 1280.dp, height = 820.dp, position = WindowPosition(Alignment.Center))
        Window(
            onCloseRequest = {
                graph.close()
                exitApplication()
            },
            title = "Music",
            icon = icon,
            state = state,
            onKeyEvent = { e ->
                if (e.type != KeyEventType.KeyDown) return@Window false
                when {
                    e.key == Key.Spacebar -> graph.player.togglePlay()
                    e.key == Key.MediaPlayPause -> graph.player.togglePlay()
                    e.key == Key.MediaNext || (e.isCtrlPressed && e.key == Key.DirectionRight) -> graph.player.next()
                    e.key == Key.MediaPrevious || (e.isCtrlPressed && e.key == Key.DirectionLeft) -> graph.player.previous()
                    e.isCtrlPressed && e.key == Key.F -> ui.openRoot(Screen.Search)
                    else -> return@Window false
                }
                true
            },
        ) {
            window.minimumSize = Dimension(960, 620)
            App(ui)
        }
    }
}
