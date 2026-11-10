package dev.bogjot.music.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import androidx.compose.ui.use
import dev.bogjot.music.desktop.ui.App
import dev.bogjot.music.desktop.ui.DesktopUi
import dev.bogjot.music.desktop.ui.Panel
import dev.bogjot.music.desktop.ui.Screen
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Снимки экранов ПК-версии (без настоящего окна): `./gradlew :desktop:test -Pscreenshots=true`.
 * Картинки — в desktop/build/screenshots. Нужны, чтобы посмотреть вид, не запуская Windows.
 */
class ScreenshotTest {

    @Test
    fun renderScreens() {
        assumeTrue(System.getProperty("screenshots") == "true")
        val home = Files.createTempDirectory("home").toFile()
        System.setProperty("user.home", home.path)
        val out = File(System.getProperty("screenshots.dir") ?: "build/screenshots").apply { mkdirs() }

        val graph = AppGraph()
        val songs = listOf(
            Song("https://music.youtube.com/watch?v=a1", "Drown", "Bring Me The Horizon", 222_000, null),
            Song("https://music.youtube.com/watch?v=a2", "Can You Feel My Heart", "Bring Me The Horizon", 228_000, null),
            Song("https://music.youtube.com/watch?v=a3", "Numb", "Linkin Park", 187_000, null),
            Song("https://open.spotify.com/track/x", "Blinding Lights", "The Weeknd", 200_000, null, service = "SPOTIFY", playable = false),
            Song("https://soundcloud.com/a/b", "Night Drive", "Somebody", 315_000, null, service = "SOUNDCLOUD"),
        )
        songs.take(3).forEach { graph.library.toggleLike(it) }
        graph.library.createPlaylist("Для дороги", songs)
        graph.library.createPlaylist("Спокойное", songs.takeLast(2))
        songs.reversed().forEach { graph.library.addHistory(it) }
        listOf("bring me the horizon", "linkin park numb").forEach { graph.library.addSearch(it) }
        val ui = DesktopUi(graph)
        graph.player.addToQueue(songs)

        fun shot(name: String, setup: () -> Unit) {
            setup()
            ImageComposeScene(1280, 820, Density(1f)) { App(ui) }.use { scene ->
                var t = 0L
                repeat(12) {
                    scene.render(t)
                    t += 50_000_000L
                    Thread.sleep(60)
                }
                val image = scene.render(t)
                File(out, "$name.png").writeBytes(image.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            }
        }

        shot("1-home") { ui.openRoot(Screen.Home) }
        shot("2-search") { ui.openRoot(Screen.Search) }
        shot("3-liked") { ui.openRoot(Screen.Liked) }
        shot("4-playlist-queue") {
            ui.openRoot(Screen.Playlist(graph.library.data.value.playlists.first().id))
            ui.panel = Panel.QUEUE
        }
        shot("5-downloads") {
            ui.panel = Panel.NONE
            ui.openRoot(Screen.Downloads)
        }
        shot("6-link") { ui.openRoot(Screen.OpenLink) }
        shot("7-lyrics") {
            ui.openRoot(Screen.History)
            ui.panel = Panel.LYRICS
        }
        graph.player.stop()
    }
}
