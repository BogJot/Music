package dev.bogjot.music.ui.recap

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.test.core.app.ApplicationProvider
import coil3.ImageLoader
import coil3.SingletonImageLoader
import coil3.annotation.DelicateCoilApi
import coil3.asImage
import coil3.test.FakeImageLoaderEngine
import com.github.takahirom.roborazzi.captureRoboImage
import dev.bogjot.music.data.YearRecapData
import dev.bogjot.music.domain.MoodCategory
import dev.bogjot.music.domain.RecapAdded
import dev.bogjot.music.domain.RecapPlay
import dev.bogjot.music.domain.RecapTrack
import dev.bogjot.music.domain.YearRecap
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import kotlin.random.Random

/**
 * Снимки «Итогов года» на примерных данных: ./gradlew :app:testDebugUnitTest -Pscreenshots=true
 * (картинки — в app/build/screenshots/recap).
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w384dp-h823dp-xxhdpi")
class RecapScreenshotTest {
    @get:Rule val compose = createComposeRule()

    private val zone = ZoneId.of("Europe/Moscow")

    private val tracks = listOf(
        RecapTrack(1, "Fever", "Buckshot, fakemink", "cover://1", 170_000, setOf(MoodCategory.PARTY)),
        RecapTrack(2, "fake ur face", "s0rrow", "cover://2", 150_000),
        RecapTrack(3, "type london", "ONDA ANDAR", "cover://3", 190_000, setOf(MoodCategory.CHILL)),
        RecapTrack(4, "Модель (Model) - slowed", "DJ ZUP RAiii", "cover://4", 140_000, setOf(MoodCategory.PARTY)),
        RecapTrack(5, "А ты будешь моей женой", "KSB muzic", "cover://5", 200_000, setOf(MoodCategory.SAD)),
        RecapTrack(6, "SPIT IN MY FACE!", "ThxSoMch", "cover://6", 130_000, setOf(MoodCategory.PARTY)),
        RecapTrack(7, "Как тебя покорить", "Перемотка", "cover://7", 210_000),
        RecapTrack(8, "Она похоронена здесь", "Щенки", "cover://8", 230_000, setOf(MoodCategory.SAD)),
        RecapTrack(9, "Haunted", "Laura Les", "cover://9", 160_000),
        RecapTrack(10, "The Love I Lost", "Fried By Fluoride", "cover://10", 180_000),
        RecapTrack(11, "KSB MUZIC 5: Жизнь и страда", "KSB muzic", "cover://11", 220_000),
    )

    private fun sampleRecap(): YearRecap {
        val rnd = Random(2026)
        val weights = listOf(40, 30, 26, 22, 20, 16, 12, 10, 8, 7, 9)
        val plays = ArrayList<RecapPlay>()
        var date = LocalDate.of(2026, 1, 1)
        while (date.year == 2026 && date <= LocalDate.of(2026, 12, 14)) {
            if (rnd.nextFloat() < 0.91f) {
                val n = 20 + rnd.nextInt(60) + if (date == LocalDate.of(2026, 11, 25)) 160 else 0
                repeat(n) {
                    var pick = rnd.nextInt(weights.sum())
                    var i = 0
                    while (pick >= weights[i]) { pick -= weights[i]; i++ }
                    val hour = listOf(0, 1, 2, 3, 22, 23, 14, 18, 20, 1).random(rnd)
                    val t = date.atTime(hour, rnd.nextInt(60)).atZone(zone).toInstant().toEpochMilli()
                    val tr = tracks[i]
                    val listened = if (rnd.nextFloat() < 0.12f) 8_000L else tr.durationMs!!
                    plays += RecapPlay(t, listened, tr)
                }
            }
            date = date.plusDays(1)
        }
        // Fever на повторе 25 ноября.
        repeat(14) { plays += RecapPlay(LocalDate.of(2026, 11, 25).atTime(13, it).atZone(zone).toInstant().toEpochMilli(), 170_000, tracks[0]) }
        val added = listOf(
            RecapAdded(LocalDate.of(2026, 1, 1).atTime(0, 40).atZone(zone).toInstant().toEpochMilli(), tracks[8]),
            RecapAdded(LocalDate.of(2026, 2, 3).atTime(12, 0).atZone(zone).toInstant().toEpochMilli(), tracks[2]),
        ) + (1..160).map { RecapAdded(LocalDate.of(2026, 3, 1).plusDays(it.toLong()).atStartOfDay(zone).toInstant().toEpochMilli(), tracks[it % 11]) }
        return YearRecap.compute(2026, plays, added, zone)
    }

    /** Обложки-заглушки: у каждой песни свои цвета. */
    @OptIn(DelicateCoilApi::class)
    private fun installFakeCovers() {
        val palette = listOf(
            0xFF6D28D9 to 0xFFF472B6, 0xFF0EA5E9 to 0xFF1E3A8A, 0xFFD6C6A5 to 0xFF6B5B3E, 0xFF111111 to 0xFFB91C1C,
            0xFF7F1D1D to 0xFF0B0B0B, 0xFF1F2937 to 0xFF9CA3AF, 0xFF475569 to 0xFFE2E8F0, 0xFFF59E0B to 0xFF7C2D12,
            0xFF64748B to 0xFF0F172A, 0xFF22C55E to 0xFF064E3B, 0xFF991B1B to 0xFF1C1917,
        )
        val builder = FakeImageLoaderEngine.Builder()
        palette.forEachIndexed { i, (a, b) ->
            val bmp = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
            val c = Canvas(bmp)
            val p = Paint().apply { shader = LinearGradient(0f, 0f, 300f, 300f, a.toInt(), b.toInt(), Shader.TileMode.CLAMP) }
            c.drawRect(0f, 0f, 300f, 300f, p)
            val circle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55FFFFFF }
            c.drawCircle(80f + i * 15f, 200f - i * 9f, 70f + i * 4f, circle)
            builder.intercept({ it is String && it == "cover://${i + 1}" }, bmp.asImage())
        }
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        SingletonImageLoader.setUnsafe(ImageLoader.Builder(context).components { add(builder.default(Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888).asImage()).build()) }.build())
    }

    @Test
    fun emptyYear() {
        assumeTrue(System.getProperty("screenshots") == "true")
        val dir = File(System.getProperty("screenshots.dir"), "recap").apply { mkdirs() }
        val empty = YearRecapData(YearRecap.compute(2026, emptyList(), emptyList(), zone), emptyMap())
        compose.mainClock.autoAdvance = false
        compose.setContent { RecapHub(listOf(2026), 2026, empty, { null }, {}, {}, {}, {}) }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage(File(dir, "00d_hub_empty.png").path)
    }

    /** Истории листаются сами, вопрос ждёт ответа, касания справа/слева листают. */
    @Test
    fun storiesFlow() {
        installFakeCovers()
        val data = YearRecapData(sampleRecap(), emptyMap())
        var closed = false
        compose.mainClock.autoAdvance = false
        compose.setContent { RecapStories(data, { null }, onClose = { closed = true }, playMusic = false) }
        compose.mainClock.advanceTimeBy(1_000)
        compose.onNodeWithText("ваш год\nв музыке").assertExists()
        // Заставка 6 секунд — потом вопрос.
        compose.mainClock.advanceTimeBy(6_000)
        compose.onNodeWithText("Сколько минут\nвы провели\nс музыкой?").assertExists()
        // Вопрос ждёт ответа сколько угодно.
        compose.mainClock.advanceTimeBy(30_000)
        compose.onNodeWithText("Выберите ответ").assertExists()
        compose.onNodeWithText(groupThousands(data.recap.minutes)).performClick()
        compose.mainClock.advanceTimeBy(500)
        compose.onNodeWithText("Точно! Вы знаете себя").assertExists()
        compose.mainClock.advanceTimeBy(2_500)
        compose.onNodeWithText("Минуты с музыкой").assertExists()
        // Касание справа — дальше, слева — назад.
        compose.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.9f, height * 0.75f)) }
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText("Дни с музыкой").assertExists()
        compose.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.1f, height * 0.75f)) }
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText("Минуты с музыкой").assertExists()
        // Три быстрых касания — три слайда вперёд (дни, прослушивания, лучший день)…
        repeat(3) {
            compose.onRoot().performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.9f, height * 0.75f)) }
            compose.mainClock.advanceTimeBy(100)
        }
        compose.mainClock.advanceTimeBy(800)
        compose.onNodeWithText("Самый музыкальный день").assertExists()
        // …и таймер после них не сломался: через 8 секунд слайд сменится сам.
        compose.mainClock.advanceTimeBy(8_500)
        compose.onNodeWithText("Ваше время для музыки").assertExists()
        org.junit.Assert.assertFalse(closed)
    }

    @Test
    fun recapScreens() {
        assumeTrue(System.getProperty("screenshots") == "true")
        val dir = File(System.getProperty("screenshots.dir"), "recap").apply { mkdirs() }
        installFakeCovers()
        val recap = sampleRecap()
        val data = YearRecapData(recap, emptyMap())
        val slides = buildSlides(recap)
        var current by mutableIntStateOf(-1)
        compose.mainClock.autoAdvance = false
        compose.setContent {
            key(current) {
                Box(Modifier.fillMaxSize()) {
                    when {
                        current == -1 -> RecapHub(listOf(2026, 2025), 2026, data, { null }, {}, {}, {}, {})
                        current == 100 -> QuizSlide(recap.quizOptions(), recap.minutes, recap.quizOptions().first { it != recap.minutes }) {}
                        else -> RecapStories(data, { null }, onClose = {}, playMusic = false, startIndex = current)
                    }
                }
            }
        }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage(File(dir, "00_hub.png").path)
        compose.onRoot().performTouchInput { swipeUp() }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage(File(dir, "00b_hub_scrolled.png").path)
        compose.onRoot().performTouchInput { swipeUp() }
        compose.mainClock.advanceTimeBy(1_500)
        compose.onRoot().captureRoboImage(File(dir, "00c_hub_bottom.png").path)
        current = 100
        compose.mainClock.advanceTimeBy(2_000)
        compose.onRoot().captureRoboImage(File(dir, "02b_quiz_answered.png").path)
        slides.forEachIndexed { i, spec ->
            current = i
            compose.mainClock.advanceTimeBy(if (spec.kind == SlideSpec.Kind.DAYS) 4_000 else 3_200)
            val name = "%02d_%s%s.png".format(i + 1, spec.kind.name.lowercase(), if (spec.rank > 0) spec.rank.toString() else "")
            compose.onRoot().captureRoboImage(File(dir, name).path)
        }
    }
}
