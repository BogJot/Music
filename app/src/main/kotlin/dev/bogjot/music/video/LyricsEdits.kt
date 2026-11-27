package dev.bogjot.music.video

import android.content.Context
import dev.bogjot.music.domain.KaraokeLine
import dev.bogjot.music.domain.TimeKey
import dev.bogjot.music.domain.WordMark
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Свой текст песни для видео: исправленные строки, время, цвета и время закраски слов и слогов.
 * Хранится отдельно для каждой песни — в следующий раз видео из неё будет с тем же текстом.
 */
class LyricsEdits(context: Context) {
    private val dir = File(context.filesDir, "lyrics_edits")

    fun load(songUrl: String): List<KaraokeLine>? = runCatching {
        val file = fileFor(songUrl).takeIf { it.exists() } ?: return null
        val lines = JSONObject(file.readText()).getJSONArray("lines")
        List(lines.length()) { i ->
            val o = lines.getJSONObject(i)
            val marks = HashMap<Int, WordMark>()
            o.optJSONArray("marks")?.let { array ->
                for (k in 0 until array.length()) {
                    val m = array.getJSONObject(k)
                    val mark = WordMark(
                        color = if (m.has("color")) m.getInt("color") else null,
                        startMs = if (m.has("start")) m.getLong("start") else null,
                        endMs = if (m.has("end")) m.getLong("end") else null,
                    )
                    if (!mark.isEmpty) marks[m.getInt("word")] = mark
                }
            }
            val keys = ArrayList<TimeKey>()
            o.optJSONArray("keys")?.let { array ->
                for (k in 0 until array.length()) {
                    val pair = array.getJSONArray(k)
                    keys += TimeKey(pair.getInt(0), pair.getLong(1))
                }
            }
            KaraokeLine(
                timeMs = if (o.has("time")) o.getLong("time") else null,
                text = o.optString("text"),
                marks = marks,
                keys = keys,
            )
        }
    }.getOrNull()

    fun save(songUrl: String, lines: List<KaraokeLine>) {
        val array = JSONArray()
        lines.forEach { line ->
            val o = JSONObject()
            line.timeMs?.let { o.put("time", it) }
            o.put("text", line.text)
            if (line.marks.isNotEmpty()) {
                val marks = JSONArray()
                line.marks.toSortedMap().forEach { (word, mark) ->
                    val m = JSONObject().put("word", word)
                    mark.color?.let { m.put("color", it) }
                    mark.startMs?.let { m.put("start", it) }
                    mark.endMs?.let { m.put("end", it) }
                    marks.put(m)
                }
                o.put("marks", marks)
            }
            if (line.keys.isNotEmpty()) {
                val keys = JSONArray()
                line.keys.forEach { keys.put(JSONArray().put(it.pos).put(it.ms)) }
                o.put("keys", keys)
            }
            array.put(o)
        }
        dir.mkdirs()
        val file = fileFor(songUrl)
        val temp = File(file.path + ".tmp")
        temp.writeText(JSONObject().put("url", songUrl).put("lines", array).toString())
        temp.renameTo(file)
    }

    fun clear(songUrl: String) {
        fileFor(songUrl).delete()
    }

    private fun fileFor(songUrl: String): File {
        val digest = MessageDigest.getInstance("SHA-1").digest(songUrl.toByteArray())
        return File(dir, digest.joinToString("") { "%02x".format(it) } + ".json")
    }
}
