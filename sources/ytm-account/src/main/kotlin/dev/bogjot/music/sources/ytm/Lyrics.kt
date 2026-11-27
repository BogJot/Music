package dev.bogjot.music.sources.ytm

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.math.abs

/**
 * Строка текста; [timeMs] — когда она звучит (null, если текст без времени).
 * [wordTimesMs] — когда начинается каждое слово (слова — куски [text] между пробелами), если
 * в тексте было время слов («<01:02.34>слово»); null — только время строки.
 */
data class LyricLine(val timeMs: Long?, val text: String, val wordTimesMs: List<Long?>? = null)

data class Lyrics(val lines: List<LyricLine>, val synced: Boolean, val source: String)

/**
 * Тексты песен. Сначала LRCLIB (lrclib.net — открытая база, часто с привязкой ко времени,
 * без ключей), если там нет — текст из YouTube Music.
 */
class LyricsProvider(
    private val client: OkHttpClient,
    private val catalog: YtmCatalog,
) {
    suspend fun find(title: String, artist: String, durationMs: Long?, videoId: String?): Lyrics? {
        val fromLrclib = runCatching { lrclib(title, artist, durationMs) }
            .onFailure { if (it is CancellationException) throw it }
            .getOrNull()
        if (fromLrclib != null) return fromLrclib
        val text = videoId?.let { id ->
            runCatching { catalog.lyrics(id) }.onFailure { if (it is CancellationException) throw it }.getOrNull()
        } ?: return null
        return Lyrics(LrcParser.plain(text), synced = false, source = "YouTube Music")
    }

    private suspend fun lrclib(title: String, artist: String, durationMs: Long?): Lyrics? = withContext(Dispatchers.IO) {
        val cleanTitle = LrcParser.cleanTitle(title)
        val mainArtist = LrcParser.mainArtist(artist)
        val url = "https://lrclib.net/api/search".toHttpUrl().newBuilder()
            .addQueryParameter("track_name", cleanTitle)
            .addQueryParameter("artist_name", mainArtist)
            .build()
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "Music personal app (https://github.com/BogJot/Music)")
            .build()
        val body = client.newCall(request).execute().use { r ->
            if (!r.isSuccessful) return@withContext null
            r.body?.string().orEmpty()
        }
        val results = (json.parseToJsonElement(body) as? JsonArray).orEmpty()
        val best = LrcParser.pickBest(results, durationMs) ?: return@withContext null
        val synced = best.str("syncedLyrics")?.let(LrcParser::parse)?.takeIf { it.isNotEmpty() }
        if (synced != null) return@withContext Lyrics(synced, synced = true, source = "LRCLIB")
        val plain = best.str("plainLyrics")?.takeIf { it.isNotBlank() } ?: return@withContext null
        Lyrics(LrcParser.plain(plain), synced = false, source = "LRCLIB")
    }

    private companion object {
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** Разбор формата LRC («[01:23.45] строка») и выбор лучшего результата. */
object LrcParser {

    private val timeTag = Regex("""\[(\d{1,3}):(\d{1,2}(?:[.:]\d{1,3})?)]""")

    /** Время слова в «расширенном» LRC: «<01:02.34>слово». */
    private val wordTag = Regex("""<(\d{1,3}):(\d{1,2}(?:[.:]\d{1,3})?)>""")

    fun parse(lrc: String): List<LyricLine> {
        val out = mutableListOf<LyricLine>()
        lrc.lineSequence().forEach { raw ->
            val tags = timeTag.findAll(raw).toList()
            if (tags.isEmpty()) return@forEach
            val (text, words) = words(raw.substring(tags.last().range.last + 1))
            tags.forEach { m ->
                out += LyricLine(ms(m.groupValues[1], m.groupValues[2]), text, words)
            }
        }
        return out.sortedBy { it.timeMs }
    }

    private fun ms(minutes: String, seconds: String): Long =
        minutes.toLong() * 60_000 + (seconds.replace(':', '.').toDouble() * 1000).toLong()

    /**
     * Текст без меток времени слов и время начала каждого слова (null — у слова метки нет).
     * Без меток — время слов null.
     */
    private fun words(body: String): Pair<String, List<Long?>?> {
        if (!wordTag.containsMatchIn(body)) return body.trim() to null
        val text = StringBuilder()
        val times = ArrayList<Long?>()
        var pending: Long? = null
        var inWord = false
        var pos = 0
        fun take(chunk: String) {
            for (c in chunk) {
                if (c.isWhitespace()) {
                    inWord = false
                } else if (!inWord) {
                    inWord = true
                    times += pending
                    pending = null
                }
                text.append(c)
            }
        }
        for (m in wordTag.findAll(body)) {
            take(body.substring(pos, m.range.first))
            pending = ms(m.groupValues[1], m.groupValues[2])
            // Метка посреди слова (слоги) — новое слово не начинается.
            if (inWord) pending = null
            pos = m.range.last + 1
        }
        take(body.substring(pos))
        // Пробелы по краям убираем — слова и их время не сдвигаются.
        val clean = text.toString().trim()
        return clean to times.takeIf { list -> list.any { it != null } }
    }

    fun plain(text: String): List<LyricLine> = text.lines().map { LyricLine(null, it.trim()) }

    /** Название без «(feat. …)», «(Official Video)», «[Remastered]» и т.п. */
    fun cleanTitle(title: String): String = title
        .replace(Regex("""\s*[(\[](feat|ft|with|prod|official|lyric|audio|video|remaster|explicit)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s+(feat|ft)\.?\s.*$""", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifEmpty { title }

    fun mainArtist(artist: String): String =
        artist.split(",", "&", " feat.", " ft.", " x ", " и ").first().trim().ifEmpty { artist }

    /** Сначала с привязкой ко времени, затем ближе по длительности (не дальше 10 с). */
    fun pickBest(results: List<JsonElement>, durationMs: Long?): JsonElement? {
        val usable = results.filter {
            it.path("instrumental").let { v -> (v as? JsonPrimitive)?.content != "true" } &&
                (!it.str("syncedLyrics").isNullOrBlank() || !it.str("plainLyrics").isNullOrBlank())
        }
        val wanted = durationMs?.div(1000.0)
        val fitting = if (wanted == null) usable else usable.filter { r ->
            val d = (r.path("duration") as? JsonPrimitive)?.doubleOrNull ?: return@filter true
            abs(d - wanted) <= 10
        }
        return fitting.firstOrNull { !it.str("syncedLyrics").isNullOrBlank() } ?: fitting.firstOrNull()
    }
}
