package dev.bogjot.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import dev.bogjot.music.domain.Karaoke
import dev.bogjot.music.domain.KaraokeLine

/** Если у строки нет следующей — сколько длится её «отрезок» для прослушивания и ползунка. */
private const val LAST_LINE_MS = 8_000L

/**
 * Текст песни для видео: исправить строки, сдвинуть их время, покрасить отдельные слова и
 * выбрать, когда до слова доходит закраска (на нём она «задерживается»). Строку можно
 * послушать — превью сверху показывает её вместе со звуком. Текст без времени можно
 * разметить под музыку: нажимать «Строка началась», когда её начинают петь.
 * «Слова под музыку» — нажимать, когда начинается каждое слово (долгое слово — держать, пока
 * его поют): закраска пойдёт точно как поют.
 */
@Composable
fun LyricsEditor(
    lines: List<KaraokeLine>,
    onChange: (List<KaraokeLine>) -> Unit,
    edited: Boolean,
    onRestore: () -> Unit,
    preview: SegmentPreview,
    songUrl: String,
    songMs: Long,
    fill: Boolean,
    fillColor: Int,
    swatches: List<Int>,
) {
    var selected by remember { mutableIntStateOf(-1) }
    var word by remember { mutableIntStateOf(-1) }
    var syncing by remember { mutableStateOf(false) }
    var syncIndex by remember { mutableIntStateOf(0) }
    var pasting by remember { mutableStateOf(false) }
    val untimed = lines.count { it.timeMs == null && it.text.isNotBlank() }

    // «Слова под музыку»: какую строку и какое слово отмечаем, скорость песни.
    var wordSync by remember { mutableStateOf(false) }
    var syncLine by remember { mutableIntStateOf(0) }
    var syncWord by remember { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(1f) }
    /** Слово, на котором сейчас держат кнопку (строка, слово). */
    var pressed by remember { mutableStateOf<Pair<Int, Int>?>(null) }
    val current = rememberUpdatedState(lines)
    // Ушли из редактора — песня снова с обычной скоростью.
    DisposableEffect(Unit) { onDispose { preview.setSpeed(1f) } }

    fun update(i: Int, line: KaraokeLine) = onChange(lines.toMutableList().also { it[i] = line })

    /** Где заканчивается строка [i]: начало следующей строки со временем. */
    fun endOf(i: Int): Long {
        val start = lines[i].timeMs ?: 0L
        val next = (i + 1 until lines.size).firstNotNullOfOrNull { lines[it].timeMs }
        val end = next ?: (start + LAST_LINE_MS)
        return if (songMs > 0) end.coerceAtMost(songMs) else end
    }

    /** Время строки можно двигать только между соседними строками — порядок не путается. */
    fun clampTime(i: Int, ms: Long): Long {
        val prev = (i - 1 downTo 0).firstNotNullOfOrNull { lines[it].timeMs } ?: 0L
        val next = (i + 1 until lines.size).firstNotNullOfOrNull { lines[it].timeMs }
            ?: if (songMs > 0) songMs else Long.MAX_VALUE
        return ms.coerceIn(prev, maxOf(prev, next))
    }

    fun playLine(i: Int, fromMs: Long? = null) {
        val start = lines[i].timeMs ?: return
        val from = (fromMs ?: (start - 300)).coerceAtLeast(0)
        val to = maxOf(endOf(i), from + 1_000)
        preview.play(songUrl, from, to)
    }

    fun startSync(from: Int) {
        syncIndex = from.coerceIn(0, (lines.size - 1).coerceAtLeast(0))
        syncing = true
        selected = -1
        val before = (syncIndex - 1 downTo 0).firstNotNullOfOrNull { lines[it].timeMs }
        val startAt = ((before ?: 0L) - 2_000).coerceAtLeast(0)
        if (songMs > 0) preview.play(songUrl, 0, songMs, startAt)
    }

    fun hasWords(i: Int) = Karaoke.words(current.value[i].text).isNotEmpty()

    /** Первая строка со словами, начиная с [from] (−1 — нет). */
    fun wordLineFrom(from: Int): Int = (from.coerceAtLeast(0) until current.value.size).firstOrNull { hasWords(it) } ?: -1

    /** Когда начинается строка [i] (или ближайшая раньше неё со временем). */
    fun timeBefore(i: Int): Long = (i downTo 0).firstNotNullOfOrNull { current.value.getOrNull(it)?.timeMs } ?: 0L

    /** Песня с [ms] (с запасом в 2 с, чтобы успеть приготовиться). */
    fun listenFrom(ms: Long) {
        if (songMs <= 0) return
        preview.setSpeed(speed)
        preview.play(songUrl, 0, songMs, (ms - 2_000).coerceIn(0, songMs))
    }

    fun startWordSync(from: Int) {
        val line = wordLineFrom(from)
        if (line < 0 || songMs <= 0) return
        syncLine = line
        syncWord = 0
        wordSync = true
        syncing = false
        selected = -1
        word = -1
        listenFrom(timeBefore(line))
    }

    fun stopWordSync() {
        wordSync = false
        pressed = null
        preview.pause()
        preview.setSpeed(1f)
    }

    /** Нажали кнопку: текущее слово начинается сейчас. false — песня ещё не играет. */
    fun markWordStart(): Boolean {
        val now = preview.songPositionMs() ?: return false
        val all = current.value
        val line = all.getOrNull(syncLine) ?: return false
        val words = Karaoke.words(line.text)
        if (syncWord !in words.indices) return false
        // Новое нажатие заменяет прежние отметки слова (и «допето» тоже).
        var updated = line.withMark(syncWord, line.mark(syncWord).copy(startMs = now, endMs = null))
        if (syncWord == 0) {
            // Строка появляется не позже своего первого слова (но не раньше предыдущей строки).
            val previous = (syncLine - 1 downTo 0).firstNotNullOfOrNull { all[it].timeMs } ?: 0L
            val time = line.timeMs
            if (time == null || now < time) updated = updated.copy(timeMs = maxOf(now, previous))
        }
        onChange(all.toMutableList().also { it[syncLine] = updated })
        pressed = syncLine to syncWord
        if (syncWord + 1 < words.size) {
            syncWord++
        } else {
            val next = wordLineFrom(syncLine + 1)
            if (next >= 0) {
                syncLine = next
                syncWord = 0
            } else {
                syncWord = words.size // все слова отмечены
            }
        }
        return true
    }

    /** Отпустили кнопку: если держали долго — слово допето сейчас. */
    fun markWordEnd(heldMs: Long) {
        val (lineIndex, w) = pressed ?: return
        pressed = null
        if (heldMs < HOLD_MS) return
        val now = preview.songPositionMs() ?: return
        val all = current.value
        val line = all.getOrNull(lineIndex) ?: return
        val start = line.mark(w).startMs ?: return
        if (now <= start) return
        onChange(all.toMutableList().also { it[lineIndex] = line.withMark(w, line.mark(w).copy(endMs = now)) })
    }

    /** На слово назад: песня — немного раньше его начала. */
    fun wordBack() {
        val all = current.value
        if (syncWord > 0) {
            syncWord--
        } else {
            val prev = (syncLine - 1 downTo 0).firstOrNull { hasWords(it) } ?: return
            syncLine = prev
            syncWord = Karaoke.words(all[prev].text).size - 1
        }
        val line = all[syncLine]
        val at = line.mark(syncWord).startMs ?: timeBefore(syncLine)
        preview.setSpeed(speed)
        preview.seekToSong((at - 2_000).coerceAtLeast(0))
        if (!preview.playing) listenFrom(at)
    }

    fun skipWord() {
        val words = Karaoke.words(current.value.getOrNull(syncLine)?.text.orEmpty())
        if (syncWord + 1 < words.size) {
            syncWord++
        } else {
            val next = wordLineFrom(syncLine + 1)
            if (next >= 0) {
                syncLine = next
                syncWord = 0
            } else {
                syncWord = words.size
            }
        }
    }

    Group(
        "Слова песни",
        hint = "Нажмите на строку, чтобы исправить её, сдвинуть по времени или покрасить слова. " +
            "Исправления запоминаются для этой песни.",
    )
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (lines.isNotEmpty() && songMs > 0) {
            Pill(if (untimed > 0) "⏱ Расставить время" else "⏱ Разметить заново") {
                startSync(if (untimed > 0) lines.indexOfFirst { it.timeMs == null }.coerceAtLeast(0) else 0)
            }
        }
        if (lines.any { it.text.isNotBlank() } && songMs > 0) {
            Pill("🎤 Слова под музыку") { startWordSync(if (selected in lines.indices) selected else 0) }
        }
        Pill("Вставить свой текст…") { pasting = true }
        Pill("+ Строка") {
            val at = if (selected in lines.indices) selected + 1 else lines.size
            val time = if (selected in lines.indices) lines[selected].timeMs?.let { minOf(it + 2_000, endOf(selected)) } else null
            onChange(lines.toMutableList().also { it.add(at, KaraokeLine(time, "")) })
            selected = at
            word = -1
        }
        if (edited) Pill("Вернуть найденный текст") { selected = -1; word = -1; onRestore() }
    }
    if (untimed > 0 && !syncing) {
        Text(
            "У $untimed строк нет времени — в видео они не появятся. Нажмите «⏱ Расставить время».",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }

    if (wordSync) {
        WordSyncPanel(
            lines = lines,
            line = syncLine,
            word = syncWord,
            playing = preview.playing,
            speed = speed,
            onPress = ::markWordStart,
            onRelease = ::markWordEnd,
            onBack = ::wordBack,
            onSkip = ::skipWord,
            onRestartLine = {
                syncWord = 0
                val at = timeBefore(syncLine)
                preview.setSpeed(speed)
                if (preview.playing) preview.seekToSong((at - 2_000).coerceAtLeast(0)) else listenFrom(at)
            },
            onSpeed = {
                speed = it
                preview.setSpeed(it)
            },
            onDone = ::stopWordSync,
        )
        return
    }

    if (syncing) {
        SyncPanel(
            lines = lines,
            index = syncIndex,
            playing = preview.playing,
            onMark = {
                val now = preview.songPositionMs()
                if (now != null && syncIndex in lines.indices) {
                    update(syncIndex, lines[syncIndex].copy(timeMs = now))
                    if (syncIndex + 1 < lines.size) syncIndex++ else syncing = false
                }
            },
            onSkip = { if (syncIndex + 1 < lines.size) syncIndex++ else syncing = false },
            onBack = { if (syncIndex > 0) startSync(syncIndex - 1) },
            onDone = { syncing = false; preview.pause() },
        )
        return
    }

    lines.forEachIndexed { i, line ->
        val open = i == selected
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 1.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(if (open) AppColors.Chip else Color.Transparent)
                .clickable {
                    selected = if (open) -1 else i
                    word = -1
                }
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                line.timeMs?.let(::formatPrecise) ?: "—",
                style = MaterialTheme.typography.bodySmall,
                color = AppColors.TextSecondary,
                modifier = Modifier.width(56.dp),
            )
            Text(coloredText(line), style = MaterialTheme.typography.bodyMedium, color = Color.White)
        }
        if (open) LineEditor(
            line = line,
            index = i,
            word = word,
            onWord = { word = it },
            onLine = { update(i, it) },
            onDelete = {
                onChange(lines.toMutableList().also { it.removeAt(i) })
                selected = -1
                word = -1
            },
            clampTime = { clampTime(i, it) },
            endMs = endOf(i),
            nextLineMs = (i + 1 until lines.size).firstNotNullOfOrNull { lines[it].timeMs },
            onPlay = { from -> playLine(i, from) },
            onWordSync = { startWordSync(i) },
            fill = fill,
            fillColor = fillColor,
            swatches = swatches,
        )
    }

    if (pasting) {
        PasteLyricsDialog(
            onDismiss = { pasting = false },
            onPaste = { text ->
                pasting = false
                val pasted = text.lines().map { it.trim() }.filter { it.isNotEmpty() }.map { KaraokeLine(null, it) }
                if (pasted.isNotEmpty()) {
                    selected = -1
                    word = -1
                    onChange(pasted)
                }
            },
        )
    }
}

/** Строка, где слова со своим цветом показаны этим цветом. */
private fun coloredText(line: KaraokeLine) = buildAnnotatedString {
    val text = line.text.ifBlank { "(пустая строка — пауза)" }
    if (line.text.isBlank() || line.marks.values.none { it.color != null }) {
        append(text)
        return@buildAnnotatedString
    }
    var pos = 0
    Karaoke.words(line.text).forEachIndexed { w, range ->
        append(line.text.substring(pos, range.first))
        val color = line.marks[w]?.color
        if (color != null) {
            withStyle(SpanStyle(color = Color(color), fontWeight = FontWeight.Bold)) { append(line.text.substring(range)) }
        } else {
            append(line.text.substring(range))
        }
        pos = range.last + 1
    }
    append(line.text.substring(pos))
}

@Composable
private fun LineEditor(
    line: KaraokeLine,
    index: Int,
    word: Int,
    onWord: (Int) -> Unit,
    onLine: (KaraokeLine) -> Unit,
    onDelete: () -> Unit,
    clampTime: (Long) -> Long,
    endMs: Long,
    nextLineMs: Long?,
    onPlay: (fromMs: Long?) -> Unit,
    onWordSync: () -> Unit,
    fill: Boolean,
    fillColor: Int,
    swatches: List<Int>,
) {
    Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        OutlinedTextField(
            value = line.text,
            onValueChange = { onLine(line.withText(it.replace('\n', ' '))) },
            label = { Text("Строка ${index + 1}") },
            modifier = Modifier.fillMaxWidth(),
        )
        val time = line.timeMs
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                if (time != null) "Начало ${formatPrecise(time)}" else "Без времени",
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            if (time != null) {
                Pill("−0,5") { onLine(line.copy(timeMs = clampTime(time - 500))) }
                Pill("−0,1") { onLine(line.copy(timeMs = clampTime(time - 100))) }
                Pill("+0,1") { onLine(line.copy(timeMs = clampTime(time + 100))) }
                Pill("+0,5") { onLine(line.copy(timeMs = clampTime(time + 500))) }
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (time != null) Pill("▶ Послушать строку") { onPlay(null) }
            if (line.text.isNotBlank()) Pill("🎤 Слова под музыку") { onWordSync() }
            Pill("Удалить строку", onClick = onDelete)
        }

        val words = Karaoke.words(line.text)
        if (words.isEmpty()) return@Column
        Text(
            "Слова — нажмите на слово, чтобы покрасить его или выбрать, когда до него дойдёт закраска:",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
            modifier = Modifier.padding(top = 10.dp),
        )
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            words.forEachIndexed { w, range ->
                val color = line.marks[w]?.color
                val text = line.text.substring(range)
                Pill(if (color != null) "● $text" else text, selected = w == word) { onWord(if (w == word) -1 else w) }
            }
        }
        if (word !in words.indices) return@Column

        val mark = line.mark(word)
        Text(
            "Цвет слова «${line.text.substring(words[word])}»" + if (fill) " (им слово закрашивается)" else "",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(top = 6.dp),
        )
        ColorRow(mark.color ?: (if (fill) fillColor else 0), swatches) { onLine(line.withMark(word, mark.copy(color = it))) }
        if (mark.color != null) {
            Pill("Обычный цвет") { onLine(line.withMark(word, mark.copy(color = null))) }
        }

        if (time == null) return@Column
        val starts = Karaoke.wordStarts(line, nextLineMs)
        val at = mark.startMs ?: starts.getOrElse(word) { time }
        Text(
            "Когда закраска доходит до слова",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = Color.White,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(
            (if (fill) "" else "Работает, когда включена «Закраска слов» выше. ") +
                "Сдвиньте позже — закраска задержится на предыдущих словах; раньше — пробежит их быстрее.",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
        )
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                formatPrecise(at) + if (mark.startMs == null) " (само)" else "",
                color = Color.White,
                modifier = Modifier.weight(1f),
            )
            Pill("−0,1") { onLine(line.withMark(word, mark.copy(startMs = (at - 100).coerceIn(time, endMs)))) }
            Pill("+0,1") { onLine(line.withMark(word, mark.copy(startMs = (at + 100).coerceIn(time, endMs)))) }
            if (mark.startMs != null) Pill("Само") { onLine(line.withMark(word, mark.copy(startMs = null))) }
        }
        if (endMs > time) {
            Slider(
                value = at.coerceIn(time, endMs).toFloat(),
                onValueChange = { onLine(line.withMark(word, mark.copy(startMs = it.toLong()))) },
                valueRange = time.toFloat()..endMs.toFloat(),
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Color.White,
                    inactiveTrackColor = AppColors.Chip,
                ),
            )
        }
        mark.endMs?.let { end ->
            Row(
                Modifier.padding(top = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("Допето в ${formatPrecise(end)} — дальше закраска ждёт", color = Color.White, modifier = Modifier.weight(1f))
                Pill("Убрать") { onLine(line.withMark(word, mark.copy(endMs = null))) }
            }
        }
        Pill("▶ Послушать с этого слова") { onPlay((at - 1_000).coerceAtLeast(time - 300)) }
    }
}

/** Сколько нужно держать кнопку, чтобы отметить, когда слово допето (иначе — просто нажатие). */
private const val HOLD_MS = 350L

/**
 * «Слова под музыку»: песня играет (можно медленнее), а вы нажимаете кнопку, когда начинается
 * каждое слово. Долгое слово — держите кнопку, пока его поют, и отпустите, когда оно кончится.
 */
@Composable
private fun WordSyncPanel(
    lines: List<KaraokeLine>,
    line: Int,
    word: Int,
    playing: Boolean,
    speed: Float,
    onPress: () -> Boolean,
    onRelease: (heldMs: Long) -> Unit,
    onBack: () -> Unit,
    onSkip: () -> Unit,
    onRestartLine: () -> Unit,
    onSpeed: (Float) -> Unit,
    onDone: () -> Unit,
) {
    val current = lines.getOrNull(line)
    val words = current?.let { Karaoke.words(it.text) }.orEmpty()
    val finished = word >= words.size
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Card)
            .padding(14.dp),
    ) {
        Text(
            "Песня играет. Нажимайте кнопку, когда начинается каждое слово. Если слово тянут долго — " +
                "держите кнопку, пока его поют, и отпустите, когда оно кончится. Закраска пойдёт точно так же. " +
                "Если не успеваете — включите медленнее.",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
        )
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf(0.5f to "Медленно ×0,5", 0.75f to "×0,75", 1f to "Обычно").forEach { (v, title) ->
                Pill(title, selected = speed == v) { onSpeed(v) }
            }
        }
        if (current != null) {
            Text(
                "Строка ${line + 1} из ${lines.size}" + if (!finished) " · слово ${word + 1} из ${words.size}" else "",
                color = AppColors.TextSecondary,
                modifier = Modifier.padding(top = 8.dp),
            )
            Text(
                buildAnnotatedString {
                    var pos = 0
                    words.forEachIndexed { w, range ->
                        append(current.text.substring(pos, range.first))
                        val style = when {
                            w < word -> SpanStyle(color = Color.White)
                            w == word -> SpanStyle(color = Color.Black, background = Color(0xFFFACC15))
                            else -> SpanStyle(color = AppColors.TextSecondary)
                        }
                        withStyle(style) { append(current.text.substring(range)) }
                        pos = range.last + 1
                    }
                    append(current.text.substring(pos))
                },
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
            )
            lines.drop(line + 1).firstOrNull { it.text.isNotBlank() }?.let {
                Text("Дальше: ${it.text}", color = AppColors.TextSecondary, modifier = Modifier.padding(top = 2.dp))
            }
        }

        val press by rememberUpdatedState(onPress)
        val release by rememberUpdatedState(onRelease)
        var down by remember { mutableStateOf(false) }
        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .height(96.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(
                    when {
                        finished || !playing -> AppColors.Chip
                        down -> Color(0xFFFACC15)
                        else -> Color.White
                    },
                )
                .pointerInput(Unit) {
                    detectTapGestures(onPress = {
                        val t0 = android.os.SystemClock.uptimeMillis()
                        if (press()) {
                            down = true
                            tryAwaitRelease()
                            down = false
                            release(android.os.SystemClock.uptimeMillis() - t0)
                        }
                    })
                },
            contentAlignment = Alignment.Center,
        ) {
            val label = when {
                finished -> "Все слова отмечены"
                !playing -> "Включаю песню…"
                else -> "«${current!!.text.substring(words[word])}»\nнажмите, когда начнут петь"
            }
            Text(
                label,
                color = if (finished || !playing) Color.White else Color.Black,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Pill("← Слово назад", onClick = onBack)
            Pill("Строку заново", onClick = onRestartLine)
            Pill("Пропустить слово", onClick = onSkip)
            Pill("Готово", selected = true, onClick = onDone)
        }
    }
}

/** Разметка под музыку: песня играет, а вы нажимаете, когда начинается каждая строка. */
@Composable
private fun SyncPanel(
    lines: List<KaraokeLine>,
    index: Int,
    playing: Boolean,
    onMark: () -> Unit,
    onSkip: () -> Unit,
    onBack: () -> Unit,
    onDone: () -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.Card)
            .padding(14.dp),
    ) {
        Text(
            "Песня играет. Нажимайте «Строка началась» в тот момент, когда начинают петь строку.",
            style = MaterialTheme.typography.bodySmall,
            color = AppColors.TextSecondary,
        )
        Text("Строка ${index + 1} из ${lines.size}", color = AppColors.TextSecondary, modifier = Modifier.padding(top = 8.dp))
        Text(
            lines.getOrNull(index)?.text?.ifBlank { "(пауза)" } ?: "",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
        lines.getOrNull(index + 1)?.let {
            Text("Дальше: ${it.text.ifBlank { "(пауза)" }}", color = AppColors.TextSecondary)
        }
        Button(
            onClick = onMark,
            enabled = playing,
            colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
        ) { Text(if (playing) "Строка началась" else "Включаю песню…") }
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Pill("← Назад", onClick = onBack)
            Pill("Пропустить", onClick = onSkip)
            Pill("Готово", selected = true, onClick = onDone)
        }
    }
}

@Composable
private fun PasteLyricsDialog(onDismiss: () -> Unit, onPaste: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = AppColors.Card,
        title = { Text("Свой текст песни") },
        text = {
            Column {
                Text(
                    "Каждая строка песни — с новой строки. Потом расставьте время под музыку кнопкой «⏱ Расставить время».",
                    style = MaterialTheme.typography.bodySmall,
                    color = AppColors.TextSecondary,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    minLines = 6,
                    maxLines = 12,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onPaste(text) }, enabled = text.isNotBlank()) { Text("Готово") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } },
    )
}
