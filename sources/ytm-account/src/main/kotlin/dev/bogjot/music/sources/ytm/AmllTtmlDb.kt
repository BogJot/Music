package dev.bogjot.music.sources.ytm

import dev.bogjot.music.domain.TimedLyricsIndex
import dev.bogjot.music.domain.Ttml
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import kotlin.math.abs

/**
 * Открытая база текстов с точным временем слов и слогов — AMLL TTML DB
 * (github.com/amll-dev/amll-ttml-db, лицензия CC0 — общественное достояние). Тексты там делают люди
 * по записям Apple Music, NetEase, QQ и Spotify; в базе несколько тысяч песен.
 *
 * Список песен (1,7 МБ) скачивается раз в неделю и хранится в [cacheDir]; файл с текстом песни — только
 * для той, что ищем, и тоже запоминается.
 */
class AmllTtmlDb(
    private val client: OkHttpClient,
    private val cacheDir: File,
    private val baseUrl: String = BASE,
) {
    private val mutex = Mutex()
    private var index: TimedLyricsIndex? = null

    /** Разметка найденной песни. [title] и [artists] — как в базе (для показа). */
    class Found(val result: Ttml.Result, val title: String, val artists: List<String>)

    /**
     * Ищет песню по названию и исполнителю; [durationMs] — длина записи (если известна): файл с
     * другой длиной — другая версия песни, его не берём. null — в базе нет или нет сети.
     */
    suspend fun find(title: String, artist: String, durationMs: Long?): Found? = withContext(Dispatchers.IO) {
        val idx = loadIndex() ?: return@withContext null
        for (entry in idx.candidates(title, artist).take(MAX_TRIES)) {
            val xml = loadFile(entry.file) ?: continue
            val parsed = Ttml.parse(xml) ?: continue
            val length = parsed.durationMs
            if (durationMs != null && length != null && abs(length - durationMs) > DURATION_TOLERANCE_MS) continue
            if (!parsed.syllables && parsed.lines.none { it.timeMs != null }) continue
            return@withContext Found(parsed, entry.titles.firstOrNull() ?: title, entry.artists)
        }
        null
    }

    // ---------- Список песен ----------

    private suspend fun loadIndex(): TimedLyricsIndex? = mutex.withLock {
        index?.let { return it }
        val file = File(cacheDir, "index.jsonl")
        val fresh = file.exists() && System.currentTimeMillis() - file.lastModified() < INDEX_MAX_AGE_MS
        var text = if (fresh) runCatching { file.readText() }.getOrNull() else null
        if (text == null) {
            text = download("$baseUrl/metadata/raw-lyrics-index.jsonl")?.also {
                file.parentFile?.mkdirs()
                runCatching { file.writeText(it) }
            } ?: runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull() // нет сети — прежний список
        }
        val parsed = text?.let(::parseIndex)
        if (parsed != null && parsed.size > 0) index = parsed
        parsed
    }

    private fun loadFile(name: String): String? {
        // Имя приходит из списка: только буквы, цифры, тире и точка (никаких путей).
        if (!name.matches(Regex("[A-Za-z0-9._-]+"))) return null
        val file = File(File(cacheDir, "files"), name)
        if (file.exists()) runCatching { return file.readText() }
        val xml = download("$baseUrl/raw-lyrics/$name") ?: return null
        file.parentFile?.mkdirs()
        runCatching { file.writeText(xml) }
        return xml
    }

    private fun download(url: String): String? = try {
        val request = Request.Builder().url(url).header("User-Agent", "Music personal app (https://github.com/BogJot/Music)").build()
        client.newCall(request).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        null
    }

    private fun parseIndex(text: String): TimedLyricsIndex {
        val entries = ArrayList<TimedLyricsIndex.Entry>()
        for (line in text.lineSequence()) {
            if (line.isBlank()) continue
            try {
                val o = json.parseToJsonElement(line).jsonObject
                val file = o["rawLyricFile"]?.jsonPrimitive?.content ?: continue
                val titles = ArrayList<String>()
                val artists = ArrayList<String>()
                for (pair in (o["metadata"] as? JsonArray).orEmpty()) {
                    val p = pair.jsonArray
                    val values = (p.getOrNull(1) as? JsonArray).orEmpty().map { (it as JsonPrimitive).content }
                    when (p.getOrNull(0)?.jsonPrimitive?.content) {
                        "musicName" -> titles += values
                        "artists" -> artists += values
                    }
                }
                if (titles.isNotEmpty() && artists.isNotEmpty()) entries += TimedLyricsIndex.Entry(file, titles, artists)
            } catch (e: Exception) {
                // Битая строка — пропускаем.
            }
        }
        return TimedLyricsIndex(entries)
    }

    companion object {
        const val BASE = "https://raw.githubusercontent.com/amll-dev/amll-ttml-db/main"
        private val json = Json { ignoreUnknownKeys = true }

        /** Список песен обновляется раз в неделю. */
        private const val INDEX_MAX_AGE_MS = 7L * 24 * 60 * 60 * 1000

        /** Длина записи в файле и у песни не должна отличаться больше, чем на столько (другая версия). */
        private const val DURATION_TOLERANCE_MS = 8_000L

        /** Сколько подходящих файлов пробуем скачать, пока не найдём с верной длиной. */
        private const val MAX_TRIES = 4
    }
}
