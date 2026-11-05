package dev.bogjot.music.library

import dev.bogjot.music.data.LibraryRepository
import dev.bogjot.music.domain.MoodCategory
import dev.bogjot.music.domain.MoodKeywords
import dev.bogjot.music.domain.TextNormalizer
import dev.bogjot.music.sources.ytm.ArtistMoods
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Раскладывает треки по настроениям (тренировка, концентрация…).
 *
 * Настроение берётся у исполнителя: по подборкам YouTube Music, где он встречается
 * ([ArtistMoods]). Результат по исполнителю запоминается на 2 месяца в файле [file].
 * Если исполнитель не нашёлся — смотрим на слова в названии песни («lofi», «piano»…).
 */
class MoodTagger(
    private val scope: CoroutineScope,
    private val library: LibraryRepository,
    private val artistMoods: ArtistMoods,
    private val file: File,
) {
    sealed interface Progress {
        /** Узнаём настроение исполнителей. */
        data class Tagging(val done: Int, val total: Int) : Progress

        data class Failed(val message: String) : Progress
    }

    private data class Cached(val moods: Set<MoodCategory>, val at: Long)

    private val _progress = MutableStateFlow<Progress?>(null)

    /** null — ничего не делаем. */
    val progress: StateFlow<Progress?> = _progress.asStateFlow()

    private var job: Job? = null
    private var cache: MutableMap<String, Cached>? = null

    /** Определить настроение треков, у которых его ещё нет. */
    fun ensureRunning() {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                run()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _progress.value = Progress.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private suspend fun run() {
        val pending = library.tracksWithoutMood()
        if (pending.isEmpty()) return
        val known = loadCache()
        val now = System.currentTimeMillis()

        // Исполнители, которых ещё не знаем (или давно проверяли).
        val names = pending.map { TextNormalizer.primaryArtist(it.artist).ifBlank { it.artist } }
            .filter { it.isNotBlank() }
            .distinctBy(::keyOf)
            .filter { name -> known[keyOf(name)]?.let { now - it.at > MAX_AGE_MS } ?: true }

        var done = 0
        var failed = 0
        _progress.value = Progress.Tagging(0, names.size)
        val gate = Semaphore(3)
        coroutineScope {
            names.map { name ->
                async {
                    val result = gate.withPermit {
                        try {
                            artistMoods.of(name).moods
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            null
                        }
                    }
                    synchronized(known) {
                        if (result != null) known[keyOf(name)] = Cached(result, now) else failed++
                        done++
                    }
                    _progress.value = Progress.Tagging(done, names.size)
                }
            }.awaitAll()
        }
        saveCache(known)

        pending.forEach { t ->
            val key = keyOf(TextNormalizer.primaryArtist(t.artist).ifBlank { t.artist })
            val artist = known[key] ?: return@forEach // сеть подвела — попробуем в следующий раз
            val moods = artist.moods.ifEmpty { MoodKeywords.pick(MoodKeywords.score(listOf(t.title))) }
            library.setMoodAuto(t.id, moods)
        }

        _progress.value = if (names.isNotEmpty() && failed == names.size) {
            Progress.Failed("нет связи с YouTube Music")
        } else {
            null
        }
    }

    private fun keyOf(artist: String) = TextNormalizer.normalize(artist)

    private suspend fun loadCache(): MutableMap<String, Cached> {
        cache?.let { return it }
        val loaded = withContext(Dispatchers.IO) {
            val map = mutableMapOf<String, Cached>()
            runCatching {
                file.readLines().forEach { line ->
                    val p = line.split('\t')
                    if (p.size == 3) map[p[0]] = Cached(MoodCategory.parse(p[1]), p[2].toLongOrNull() ?: 0L)
                }
            }
            map
        }
        cache = loaded
        return loaded
    }

    private suspend fun saveCache(map: Map<String, Cached>) = withContext(Dispatchers.IO) {
        runCatching {
            file.writeText(
                synchronized(map) {
                    map.entries.joinToString("\n") { (k, v) -> "$k\t${MoodCategory.format(v.moods)}\t${v.at}" }
                },
            )
        }
    }

    private companion object {
        const val MAX_AGE_MS = 60L * 24 * 60 * 60 * 1000
    }
}
