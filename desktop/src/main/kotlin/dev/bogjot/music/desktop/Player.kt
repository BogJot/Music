package dev.bogjot.music.desktop

import dev.bogjot.music.domain.TrackMatcher
import dev.bogjot.music.sources.api.PlaybackSource
import dev.bogjot.music.sources.api.RelatedProvider
import dev.bogjot.music.sources.api.StreamResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class RepeatMode { OFF, ALL, ONE }

data class PlayerState(
    val queue: List<Song> = emptyList(),
    val index: Int = -1,
    val playing: Boolean = false,
    val loading: Boolean = false,
    val durationMs: Long = 0,
    val error: String? = null,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    val volume: Float = 0.8f,
) {
    val current: Song? get() = queue.getOrNull(index)
    val hasNext: Boolean get() = index + 1 < queue.size
}

/**
 * Очередь и управление: что играет, что дальше, повтор и перемешивание.
 * Для треков Spotify сначала ищет пару на YouTube Music, для скачанных — играет файл.
 * Когда очередь кончилась, продолжает похожими песнями (радио YouTube Music).
 */
class Player(
    private val scope: CoroutineScope,
    private val engine: AudioEngine,
    private val resolver: StreamResolver,
    private val related: RelatedProvider,
    private val matcher: TrackMatcher,
    private val proxy: StreamProxy,
    private val library: LibraryStore,
) {
    private val _state = MutableStateFlow(PlayerState(volume = library.data.value.volume))
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    /** Порядок до перемешивания — чтобы вернуть его. */
    private var unshuffled: List<Song>? = null
    private var startJob: Job? = null
    private var retries = 0
    /** Песня, оригинал которой не играет: берём другую версию / SoundCloud. */
    private var avoidOriginal: String? = null

    init {
        engine.volume = _state.value.volume
        applySound(library.data.value.sound)
    }

    /** Басс-буст, скорость и тон. Бас меняется сразу; скорость и тон — перезапуском с того же места. */
    fun setSound(sound: SoundSettings) {
        val old = library.data.value.sound
        library.setSound(sound)
        applySound(sound)
        val restart = old.speed != sound.speed || old.pitch != sound.pitch
        if (restart && _state.value.current != null && !_state.value.loading) seekTo(engine.positionMs())
    }

    private fun applySound(sound: SoundSettings) {
        engine.bass.gainDb = sound.bassDb
        engine.bass.frequencyHz = sound.bassHz
        engine.reverb.mix = sound.reverbMix
        engine.reverb.size = sound.reverbSize
        engine.reverb.damping = sound.reverbDamping
        engine.reverb.preDelayMs = 5f + 40f * sound.reverbSize
        engine.speed = sound.speed
        engine.pitch = sound.pitch
    }

    val positionMs: Long get() = engine.positionMs()

    // ---------- Что играть ----------

    fun playList(songs: List<Song>, startIndex: Int = 0) {
        if (songs.isEmpty()) return
        unshuffled = null
        _state.update { it.copy(queue = songs, index = startIndex.coerceIn(songs.indices), shuffle = false) }
        startCurrent(0)
    }

    fun playShuffled(songs: List<Song>) {
        if (songs.isEmpty()) return
        unshuffled = songs
        _state.update { it.copy(queue = songs.shuffled(), index = 0, shuffle = true) }
        startCurrent(0)
    }

    /** Сыграть сразу, остальная очередь — после неё. */
    fun playNow(song: Song) {
        val s = _state.value
        if (s.current == null) return playList(listOf(song))
        val queue = s.queue.toMutableList()
        queue.add(s.index + 1, song)
        _state.update { it.copy(queue = queue, index = s.index + 1) }
        startCurrent(0)
    }

    fun playNext(song: Song) {
        val s = _state.value
        if (s.current == null) return playList(listOf(song))
        _state.update { it.copy(queue = it.queue.toMutableList().apply { add(s.index + 1, song) }) }
    }

    fun addToQueue(songs: List<Song>) {
        if (_state.value.current == null) return playList(songs)
        _state.update { it.copy(queue = it.queue + songs) }
    }

    fun jumpTo(index: Int) {
        if (index !in _state.value.queue.indices) return
        _state.update { it.copy(index = index) }
        startCurrent(0)
    }

    fun removeFromQueue(index: Int) {
        val s = _state.value
        if (index !in s.queue.indices) return
        if (index == s.index) {
            val queue = s.queue.toMutableList().apply { removeAt(index) }
            _state.update { it.copy(queue = queue, index = index.coerceAtMost(queue.size - 1)) }
            if (queue.isEmpty()) stop() else startCurrent(0)
        } else {
            _state.update {
                it.copy(queue = it.queue.toMutableList().apply { removeAt(index) }, index = if (index < it.index) it.index - 1 else it.index)
            }
        }
    }

    fun clearQueue() {
        val current = _state.value.current ?: return
        _state.update { it.copy(queue = listOf(current), index = 0) }
    }

    // ---------- Управление ----------

    fun togglePlay() {
        val s = _state.value
        when {
            s.current == null -> Unit
            s.error != null -> startCurrent(0)
            s.playing -> {
                engine.pause()
                _state.update { it.copy(playing = false) }
            }
            else -> {
                engine.resume()
                _state.update { it.copy(playing = true) }
            }
        }
    }

    fun next() {
        val s = _state.value
        when {
            s.hasNext -> {
                _state.update { it.copy(index = it.index + 1) }
                startCurrent(0)
            }
            s.repeat == RepeatMode.ALL && s.queue.isNotEmpty() -> {
                _state.update { it.copy(index = 0) }
                startCurrent(0)
            }
            else -> continueWithRadio()
        }
    }

    fun previous() {
        val s = _state.value
        if (engine.positionMs() > RESTART_THRESHOLD_MS || s.index <= 0) {
            seekTo(0)
        } else {
            _state.update { it.copy(index = it.index - 1) }
            startCurrent(0)
        }
    }

    fun seekTo(ms: Long) {
        if (_state.value.current == null) return
        startCurrent(ms.coerceAtLeast(0), keepPaused = !_state.value.playing && !_state.value.loading)
    }

    fun setVolume(volume: Float) {
        engine.volume = volume
        _state.update { it.copy(volume = volume) }
        library.setVolume(volume)
    }

    fun toggleShuffle() {
        val s = _state.value
        val current = s.current
        if (!s.shuffle) {
            unshuffled = s.queue
            val rest = s.queue.filterIndexed { i, _ -> i != s.index }.shuffled()
            val queue = listOfNotNull(current) + rest
            _state.update { it.copy(queue = queue, index = if (current == null) -1 else 0, shuffle = true) }
        } else {
            val original = unshuffled ?: s.queue
            unshuffled = null
            val index = current?.let { c -> original.indexOfFirst { it.url == c.url } }?.takeIf { it >= 0 } ?: 0
            _state.update { it.copy(queue = original, index = if (original.isEmpty()) -1 else index, shuffle = false) }
        }
    }

    fun cycleRepeat() = _state.update {
        it.copy(repeat = when (it.repeat) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        })
    }

    fun stop() {
        startJob?.cancel()
        engine.stop()
        _state.update { it.copy(playing = false, loading = false) }
    }

    /** Песня в очереди обновилась (нашлась пара, скачалась) — подменить. */
    fun refresh(song: Song) = _state.update { s -> s.copy(queue = s.queue.map { if (it.url == song.url) song else it }) }

    // ---------- Запуск ----------

    private fun startCurrent(fromMs: Long, keepPaused: Boolean = false, retry: Boolean = false) {
        startJob?.cancel()
        engine.stop()
        val song = _state.value.current ?: return
        if (!retry) { retries = 0; avoidOriginal = null }
        _state.update { it.copy(loading = true, playing = !keepPaused, error = null, durationMs = song.durationMs ?: 0) }
        startJob = scope.launch(Dispatchers.IO) {
            try {
                val input = inputFor(song)
                engine.play(input, fromMs, finishListener(song), startPaused = keepPaused)
                _state.update { it.copy(loading = false) }
                if (fromMs == 0L && !retry) library.addHistory(song)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                fail(song, e.message ?: "Не удалось воспроизвести")
            }
        }
    }

    /** Откуда брать звук: скачанный файл, ссылка через [StreamProxy] или HLS напрямую. */
    private suspend fun inputFor(song: Song): AudioInput {
        library.fileFor(song)?.let { return AudioInput(it.path) }
        val url = playableUrl(song)
        if (avoidOriginal == song.url) {
            val alt = alternativeFor(song, url)
                ?: throw IllegalStateException("Эту песню сейчас не удаётся получить ни с YouTube, ни с SoundCloud")
            return inputOf(song, alt)
        }
        val resolved = try {
            resolver.resolve(url)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            AppLog.write("Не удалось получить звук «${song.label}» ($url): ${e.message ?: e.javaClass.simpleName}")
            alternativeFor(song, url) ?: throw e
        }
        return inputOf(song, resolved)
    }

    private fun inputOf(song: Song, resolved: dev.bogjot.music.sources.api.ResolvedStream): AudioInput {
        resolved.track.durationMs?.let { d -> if (song.durationMs == null) _state.update { it.copy(durationMs = d) } }
        return when (val source = resolved.source) {
            is PlaybackSource.Progressive -> AudioInput(proxy.register(source.url, source.http))
            is PlaybackSource.DashManifest -> AudioInput(proxy.register(source.baseUrl, source.http))
            is PlaybackSource.Hls -> AudioInput(source.url, source.http.headers)
        }
    }

    /**
     * YouTube не отдал звук (сломалась ссылка, просит «подтвердить, что вы не робот» и т. п.) —
     * другая версия той же песни на YouTube Music, а если и там нет — та же песня на SoundCloud.
     */
    private suspend fun alternativeFor(song: Song, failedUrl: String): dev.bogjot.music.sources.api.ResolvedStream? {
        val tried = mutableSetOf(failedUrl)
        val youtube = runCatching {
            matcher.candidates(song.title, song.artist, song.durationMs)
                .filter { it.score >= TrackMatcher.MIN_SCORE }
                .map { it.track.ref.url }
                .take(MAX_ALTERNATIVES)
        }.getOrDefault(emptyList())
        for (alt in youtube) {
            if (!tried.add(alt)) continue
            runCatching { resolver.resolve(alt) }.onSuccess { AppLog.write("Играю другую версию: $alt"); return it }
                .onFailure { AppLog.write("Другая версия тоже не играет ($alt): ${it.message}") }
        }
        val soundCloud = runCatching { matcher.findOnSoundCloud(song.title, song.artist, song.durationMs) }
            .onFailure { AppLog.write("Поиск на SoundCloud не удался: ${it.message}") }
            .getOrDefault(emptyList())
        for (match in soundCloud) {
            val alt = match.track.ref.url
            runCatching { resolver.resolve(alt) }.onSuccess { AppLog.write("Играю с SoundCloud: $alt"); return it }
                .onFailure { AppLog.write("SoundCloud не отдал звук ($alt): ${it.message}") }
        }
        return null
    }

    /** Адрес, который можно играть. Для Spotify — найденная на YouTube Music пара. */
    private suspend fun playableUrl(song: Song): String {
        if (song.playable) return song.url
        song.matchedUrl?.let { return it }
        val match = matcher.findBest(song.title, song.artist, song.durationMs)
            ?: throw IllegalStateException("Не нашлось на YouTube: ${song.label}")
        val url = match.track.ref.url
        library.rememberMatch(song, url)
        refresh(song.copy(matchedUrl = url))
        return url
    }

    private fun finishListener(song: Song) = object : AudioEngine.Listener {
        override fun onFinished(error: String?) {
            scope.launch {
                if (_state.value.current?.url != song.url) return@launch
                val position = engine.positionMs()
                val duration = _state.value.durationMs
                val cutShort = duration > 0 && position < duration - END_TOLERANCE_MS
                when {
                    // Связь оборвалась посреди песни (или ссылка устарела) — продолжить с того же места.
                    (error != null || cutShort) && retries < MAX_RETRIES -> {
                        retries++
                        if (song.file == null) resolver.invalidate(song.matchedUrl ?: song.url)
                        startCurrent(position.coerceAtLeast(0), keepPaused = !_state.value.playing, retry = true)
                    }
                    // Звук по ссылке так и не пошёл — пробуем другую версию или SoundCloud.
                    error != null && song.file == null && avoidOriginal != song.url -> {
                        AppLog.write("Оригинал не играет ($error) — ищу замену для «${song.label}»")
                        avoidOriginal = song.url
                        retries = MAX_RETRIES - 1
                        startCurrent(position.coerceAtLeast(0), keepPaused = !_state.value.playing, retry = true)
                    }
                    error != null -> fail(song, error)
                    _state.value.repeat == RepeatMode.ONE -> startCurrent(0)
                    else -> next()
                }
            }
        }
    }

    private suspend fun fail(song: Song, rawMessage: String) {
        AppLog.write("Ошибка «${song.label}»: $rawMessage")
        val message = NetProxy.explain(rawMessage)
        _state.update { it.copy(loading = false, playing = false, error = message) }
        // Не останавливаемся на одной сломанной песне: через пару секунд — следующая.
        delay(SKIP_AFTER_ERROR_MS)
        val s = _state.value
        if (s.current?.url == song.url && s.error != null && s.hasNext) next()
    }

    /** Очередь кончилась: продолжить похожими (если включено). */
    private fun continueWithRadio() {
        val s = _state.value
        val last = s.current
        if (last == null || !library.data.value.autoplay) {
            engine.stop()
            _state.update { it.copy(playing = false) }
            return
        }
        _state.update { it.copy(loading = true) }
        scope.launch(Dispatchers.IO) {
            val more = runCatching { related.radio(last.matchedUrl ?: last.url) }.getOrDefault(emptyList())
            val known = _state.value.queue.map { it.url }.toSet()
            val fresh = more.map(Song::of).filterNot { it.url in known }.take(RADIO_BATCH)
            if (fresh.isEmpty()) {
                _state.update { it.copy(loading = false, playing = false) }
                return@launch
            }
            _state.update { it.copy(queue = it.queue + fresh, index = it.index + 1) }
            startCurrent(0)
        }
    }

    private companion object {
        const val RESTART_THRESHOLD_MS = 3_000L
        const val END_TOLERANCE_MS = 4_000L
        const val MAX_RETRIES = 3
        const val MAX_ALTERNATIVES = 2
        const val SKIP_AFTER_ERROR_MS = 2_500L
        const val RADIO_BATCH = 25
    }
}
