package dev.bogjot.music.ui.recap

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.bogjot.music.data.YearRecapData
import dev.bogjot.music.domain.RecapTrack
import dev.bogjot.music.domain.YearRecap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Какой слайд и сколько он показывается (null — ждёт действия: вопрос, финал). */
data class SlideSpec(val kind: Kind, val rank: Int = 0, val durationMs: Long? = 8_000, val music: RecapTrack? = null) {
    enum class Kind { INTRO, QUIZ, MINUTES, DAYS, LISTENS, BEST_DAY, TIME_OF_DAY, MOOD, TRACK, TRACK_ONE, ARTISTS, ARTIST_ONE, SEASONS, REPEAT, FIRST, FINALE }
}

/** Порядок историй: от общего к любимому, в конце — открытка. Пустые разделы пропускаются. */
fun buildSlides(r: YearRecap): List<SlideSpec> {
    if (r.isEmpty) return listOf(SlideSpec(SlideSpec.Kind.INTRO), SlideSpec(SlideSpec.Kind.FINALE, durationMs = null))
    val top = r.topTracks
    val background = (top.getOrNull(5) ?: top.lastOrNull())?.track
    val list = mutableListOf<SlideSpec>()
    fun add(kind: SlideSpec.Kind, ms: Long? = 8_000, rank: Int = 0, music: RecapTrack? = null) = list.add(SlideSpec(kind, rank, ms, music))
    add(SlideSpec.Kind.INTRO, 6_000, music = background)
    add(SlideSpec.Kind.QUIZ, null)
    add(SlideSpec.Kind.MINUTES, 8_500)
    add(SlideSpec.Kind.DAYS, 9_000)
    add(SlideSpec.Kind.LISTENS, 8_000)
    r.bestDay?.let { add(SlideSpec.Kind.BEST_DAY, 8_000) }
    r.timeOfDay?.let { add(SlideSpec.Kind.TIME_OF_DAY, 8_000) }
    r.topMood?.let { add(SlideSpec.Kind.MOOD, 7_000) }
    for (rank in minOf(5, top.size) downTo 2) add(SlideSpec.Kind.TRACK, 8_000, rank, top[rank - 1].track)
    top.firstOrNull()?.let { add(SlideSpec.Kind.TRACK_ONE, 10_000, 1, it.track) }
    if (r.topArtists.size >= 2) add(SlideSpec.Kind.ARTISTS, 9_000)
    r.topArtists.firstOrNull()?.let { add(SlideSpec.Kind.ARTIST_ONE, 9_000, music = it.topTrack) }
    if (r.seasons.size >= 2) add(SlideSpec.Kind.SEASONS, 9_000, music = r.seasons.last().track)
    r.onRepeat?.let { add(SlideSpec.Kind.REPEAT, 8_000, music = it.track) }
    if (r.firstListen != null || r.firstAdded != null) add(SlideSpec.Kind.FIRST, 8_000, music = r.firstListen?.track)
    add(SlideSpec.Kind.FINALE, null, music = top.firstOrNull()?.track)
    return list
}

/**
 * Итоги года историями во весь экран: полоски сверху, касание справа — дальше, слева — назад,
 * удержание — пауза. На слайдах песен играет их отрывок.
 */
@Composable
fun RecapStories(
    data: YearRecapData,
    photoFor: (String) -> String?,
    onClose: () -> Unit,
    playMusic: Boolean = true,
    startIndex: Int = 0,
) {
    val recap = data.recap
    val slides = remember(recap) { buildSlides(recap) }
    var index by remember { mutableIntStateOf(startIndex.coerceIn(0, slides.size - 1)) }
    /** Растёт при каждом переходе (и «заново этот слайд»): таймер начинается с нуля. */
    var visit by remember { mutableIntStateOf(0) }
    var shown by remember { mutableStateOf(-1 to -1) }
    var paused by remember { mutableStateOf(false) }
    var quizAnswer by remember { mutableStateOf<Long?>(null) }
    val progress = remember { Animatable(0f) }
    val music = if (playMusic) rememberRecapMusic() else null

    fun go(to: Int) {
        when {
            to < 0 -> visit++ // назад с первого — просто сначала
            to >= slides.size -> onClose()
            else -> {
                index = to
                visit++
            }
        }
    }

    BackHandler { onClose() }

    val spec = slides[index]
    // Музыка слайда: своя песня или продолжает предыдущая.
    LaunchedEffect(index) {
        val t = spec.music ?: return@LaunchedEffect
        music?.play(data.tracks[t.id])
    }
    // Свернули приложение — истории и музыка на паузе, вернулись — дальше.
    var inBackground by remember { mutableStateOf(false) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_STOP) {
        inBackground = true
        music?.pause()
    }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_START) {
        if (inBackground) music?.resume()
        inBackground = false
    }

    // Таймер слайда. Сброс — здесь же, до запуска (иначе сброс и запуск могут поменяться местами).
    LaunchedEffect(index, visit, paused, quizAnswer, inBackground) {
        if (shown != index to visit) {
            progress.snapTo(0f)
            shown = index to visit
        }
        if (paused || inBackground) return@LaunchedEffect
        val ms = when {
            spec.kind == SlideSpec.Kind.QUIZ && quizAnswer != null -> 2_200L
            else -> spec.durationMs
        } ?: return@LaunchedEffect
        val left = ((1f - progress.value) * ms).toInt().coerceAtLeast(1)
        progress.animateTo(1f, tween(left, easing = LinearEasing))
        go(index + 1)
    }

    Box(Modifier.fillMaxSize().background(RecapStyle.Night)) {
        // Слой касаний — под содержимым: кнопки слайда (ответы, «Поделиться») получают нажатия сами.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(slides) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        paused = true
                        val up = waitForUpOrCancellation()
                        paused = false
                        val held = (up?.uptimeMillis ?: down.uptimeMillis) - down.uptimeMillis
                        if (up != null && held < 300) {
                            if (down.position.x < size.width * 0.3f) go(index - 1) else if (slides[index].durationMs != null) go(index + 1)
                        }
                    }
                },
        )
        Crossfade(targetState = index, animationSpec = tween(260), label = "slide") { i ->
            key(i) {
                SlideContent(slides[i], data, photoFor, quizAnswer, onAnswer = { quizAnswer = it }, onRestart = {
                    quizAnswer = null
                    go(0)
                })
            }
        }
        // Полоски и кнопки.
        Column(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 10.dp, vertical = 8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                slides.indices.forEach { i ->
                    val fill = when {
                        i < index -> 1f
                        i == index -> progress.value
                        else -> 0f
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(Color.White.copy(alpha = 0.28f)),
                    ) {
                        Box(Modifier.fillMaxWidth(fill).height(3.dp).background(Color.White))
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Итоги ${recap.year}", style = RecapStyle.display(14.sp, FontWeight.Bold), modifier = Modifier.weight(1f).padding(start = 6.dp))
                RoundButton(if (music?.muted == true) "🔇" else "🔊", visible = music != null) { music?.toggleMute() }
                RoundButton("✕") { onClose() }
            }
        }
    }
}

@Composable
private fun RoundButton(text: String, visible: Boolean = true, onClick: () -> Unit) {
    if (!visible) return
    Box(
        Modifier
            .padding(start = 8.dp)
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.28f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Text(text, style = RecapStyle.display(16.sp, FontWeight.Bold)) }
}

@Composable
internal fun SlideContent(
    spec: SlideSpec,
    data: YearRecapData,
    photoFor: (String) -> String?,
    quizAnswer: Long?,
    onAnswer: (Long) -> Unit,
    onRestart: () -> Unit,
) {
    val r = data.recap
    when (spec.kind) {
        SlideSpec.Kind.INTRO -> IntroSlide(r.year)
        SlideSpec.Kind.QUIZ -> QuizSlide(remember(r) { r.quizOptions() }, maxOf(r.minutes, 1), quizAnswer, onAnswer)
        SlideSpec.Kind.MINUTES -> MinutesSlide(r.minutes)
        SlideSpec.Kind.DAYS -> DaysSlide(r)
        SlideSpec.Kind.LISTENS -> ListensSlide(r)
        SlideSpec.Kind.BEST_DAY -> r.bestDay?.let { BestDaySlide(it) }
        SlideSpec.Kind.TIME_OF_DAY -> r.timeOfDay?.let { TimeOfDaySlide(r, it) }
        SlideSpec.Kind.MOOD -> r.topMood?.let { MoodSlide(it) }
        SlideSpec.Kind.TRACK -> r.topTracks.getOrNull(spec.rank - 1)?.let { TrackRankSlide(spec.rank, it) }
        SlideSpec.Kind.TRACK_ONE -> r.topTracks.firstOrNull()?.let { TrackOneSlide(it) }
        SlideSpec.Kind.ARTISTS -> ArtistsSlide(r.topArtists, photoFor)
        SlideSpec.Kind.ARTIST_ONE -> r.topArtists.firstOrNull()?.let { ArtistOneSlide(it, photoFor(it.name)) }
        SlideSpec.Kind.SEASONS -> SeasonsSlide(r.seasons)
        SlideSpec.Kind.REPEAT -> r.onRepeat?.let { RepeatSlide(it) }
        SlideSpec.Kind.FIRST -> FirstSlide(r.firstListen, r.firstAdded, r.addedCount)
        SlideSpec.Kind.FINALE -> FinaleSlide(r, photoFor, onRestart)
    }
}

/** Финал: открытка с итогами и кнопки «Поделиться», «Сохранить», «Сначала». */
@Composable
fun FinaleSlide(recap: YearRecap, photoFor: (String) -> String?, onRestart: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val layer = rememberGraphicsLayer()
    var status by remember { mutableStateOf<String?>(null) }

    fun export(share: Boolean) = scope.launch {
        status = "Готовлю картинку…"
        val bitmap = layer.toImageBitmap().asAndroidBitmap()
        val uri = RecapShare.save(context, bitmap, recap.year)
        status = when {
            uri == null -> "Не получилось сохранить картинку"
            share -> null.also { RecapShare.share(context, uri, recap.year) }
            else -> "Сохранено в «Галерею» (BogJot Music)"
        }
        if (status != null) {
            delay(3_000)
            status = null
        }
    }

    Box(Modifier.fillMaxSize()) {
        NightSky(strands = listOf(0.05f), snow = true)
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(top = 64.dp, bottom = 16.dp, start = 20.dp, end = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .drawWithContent {
                        layer.record { this@drawWithContent.drawContent() }
                        drawLayer(layer)
                    },
                contentAlignment = Alignment.Center,
            ) {
                RecapPoster(recap, photoFor, Modifier.fillMaxSize())
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                ActionPill("Поделиться", primary = true) { export(share = true) }
                ActionPill("Сохранить") { export(share = false) }
                RoundButton("↺") { onRestart() }
            }
            status?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = RecapStyle.display(12.sp, FontWeight.Bold).copy(color = Color.White.copy(alpha = 0.8f)))
            }
        }
    }
}

@Composable
private fun ActionPill(text: String, primary: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (primary) Color.White else Color.White.copy(alpha = 0.14f))
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 12.dp),
    ) {
        Text(text, style = RecapStyle.display(14.sp, FontWeight.Bold).copy(color = if (primary) RecapStyle.Ink else Color.White))
    }
}

/** Фото исполнителей для историй: грузятся из YouTube Music понемногу, пока смотрим. */
@Composable
fun rememberArtistPhotos(recap: YearRecap, load: suspend (String) -> String?): (String) -> String? {
    val photos = remember(recap) { mutableStateMapOf<String, String>() }
    LaunchedEffect(recap) {
        for (a in recap.topArtists.take(5)) {
            if (photos.containsKey(a.name)) continue
            runCatching { load(a.name) }.getOrNull()?.let { photos[a.name] = it }
        }
    }
    return { name -> photos[name] }
}

