package dev.bogjot.music.sources.newpipe

import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.io.OutputStream
import java.net.URI
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Скачивание HLS-потока (так звук отдаёт SoundCloud): плейлист .m3u8 со списком кусочков.
 * Кусочки скачиваются по порядку и склеиваются в один файл; зашифрованные AES-128
 * расшифровываются. Что получилось внутри файла, говорит [Container]: MP3 и ADTS можно
 * слушать как есть, MPEG-TS и фрагментированный MP4 лучше перепаковать (иначе плохо
 * работает перемотка).
 */
object HlsDownloader {

    enum class Container { MP3, ADTS, MPEG_TS, FMP4, UNKNOWN }

    /** Звук защищён (DRM) — скачать нельзя. */
    class Protected : IOException("звук защищён, скачать нельзя")

    class Key(val method: String, val uri: String?, val iv: ByteArray?)

    class Segment(
        val url: String,
        val sequence: Long,
        val key: Key?,
        /** Кусок файла: длина и начало (null — весь файл). */
        val byteRange: LongRange? = null,
    )

    class MediaPlaylist(val segments: List<Segment>, val initUrl: String?, val initRange: LongRange?)

    /** Скачать поток по адресу плейлиста в [out]. Возвращает, что внутри получившегося файла. */
    fun download(
        client: OkHttpClient,
        playlistUrl: String,
        headers: Map<String, String>,
        out: OutputStream,
        onFraction: (Float) -> Unit,
    ): Container {
        var url = playlistUrl
        var text = fetchText(client, url, headers)
        // Главный плейлист с несколькими качествами — берём лучшее.
        repeat(3) {
            val variant = pickVariant(text, url) ?: return@repeat
            url = variant
            text = fetchText(client, url, headers)
        }
        val playlist = parseMedia(text, url)
        if (playlist.segments.isEmpty()) throw IOException("в плейлисте нет кусочков звука")
        if (playlist.segments.any { it.key != null && it.key.method != "AES-128" }) {
            throw Protected()
        }

        val keys = HashMap<String, ByteArray>()
        var container = Container.UNKNOWN
        playlist.initUrl?.let {
            out.write(fetchBytes(client, it, headers, playlist.initRange))
            container = Container.FMP4
        }
        playlist.segments.forEachIndexed { index, segment ->
            var bytes = fetchBytes(client, segment.url, headers, segment.byteRange)
            val key = segment.key
            if (key != null) {
                val keyUri = key.uri ?: throw IOException("нет ключа расшифровки")
                val keyBytes = keys.getOrPut(keyUri) { fetchBytes(client, keyUri, headers, null) }
                bytes = decrypt(bytes, keyBytes, key.iv ?: ivFor(segment.sequence))
            }
            if (index == 0 && container == Container.UNKNOWN) container = sniff(bytes)
            out.write(bytes)
            onFraction((index + 1f) / playlist.segments.size)
        }
        return container
    }

    /** Адрес лучшего варианта, если это главный плейлист; null — это уже список кусочков. */
    internal fun pickVariant(text: String, baseUrl: String): String? {
        val lines = text.lines().map { it.trim() }
        var best: String? = null
        var bestBandwidth = -1L
        lines.forEachIndexed { i, line ->
            if (!line.startsWith("#EXT-X-STREAM-INF")) return@forEachIndexed
            val bandwidth = attributes(line)["BANDWIDTH"]?.toLongOrNull() ?: 0L
            val uri = lines.drop(i + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") } ?: return@forEachIndexed
            if (bandwidth > bestBandwidth) {
                bestBandwidth = bandwidth
                best = resolve(baseUrl, uri)
            }
        }
        return best
    }

    internal fun parseMedia(text: String, baseUrl: String): MediaPlaylist {
        val segments = ArrayList<Segment>()
        var sequence = 0L
        var key: Key? = null
        var initUrl: String? = null
        var initRange: LongRange? = null
        var pendingRange: LongRange? = null
        var lastRangeEnd = 0L
        for (raw in text.lines()) {
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXT-X-MEDIA-SEQUENCE:") ->
                    sequence = line.substringAfter(':').trim().toLongOrNull() ?: 0L
                line.startsWith("#EXT-X-KEY:") -> {
                    val a = attributes(line)
                    val method = a["METHOD"] ?: "NONE"
                    key = if (method == "NONE") {
                        null
                    } else {
                        Key(method, a["URI"]?.let { resolve(baseUrl, it) }, a["IV"]?.let(::hex))
                    }
                }
                line.startsWith("#EXT-X-MAP:") -> {
                    val a = attributes(line)
                    initUrl = a["URI"]?.let { resolve(baseUrl, it) }
                    initRange = a["BYTERANGE"]?.let { parseRange(it, 0L) }
                }
                line.startsWith("#EXT-X-BYTERANGE:") -> {
                    val range = parseRange(line.substringAfter(':'), lastRangeEnd)
                    pendingRange = range
                    lastRangeEnd = range.last + 1
                }
                line.startsWith("#") -> Unit
                else -> {
                    segments += Segment(resolve(baseUrl, line), sequence, key, pendingRange)
                    sequence++
                    pendingRange = null
                }
            }
        }
        return MediaPlaylist(segments, initUrl, initRange)
    }

    /** «длина@начало» → диапазон байтов. */
    private fun parseRange(value: String, defaultStart: Long): LongRange {
        val length = value.substringBefore('@').trim().toLong()
        val start = value.substringAfter('@', "").trim().toLongOrNull() ?: defaultStart
        return start until start + length
    }

    /** Что внутри файла — по первым байтам. */
    internal fun sniff(bytes: ByteArray): Container {
        if (bytes.isEmpty()) return Container.UNKNOWN
        if ((bytes[0].toInt() and 0xFF) == 0x47) return Container.MPEG_TS
        var offset = 0
        // ID3-метка в начале MP3 (и иногда перед ADTS).
        if (bytes.size > 10 && bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()) {
            val size = (bytes[6].toInt() and 0x7F shl 21) or (bytes[7].toInt() and 0x7F shl 14) or
                (bytes[8].toInt() and 0x7F shl 7) or (bytes[9].toInt() and 0x7F)
            offset = 10 + size
            if (offset + 1 >= bytes.size) return Container.MP3
        }
        if (bytes.size > offset + 8) {
            val type = String(bytes, offset + 4, 4, Charsets.ISO_8859_1)
            if (type == "ftyp" || type == "styp" || type == "moof") return Container.FMP4
        }
        if (offset + 1 < bytes.size) {
            val b0 = bytes[offset].toInt() and 0xFF
            val b1 = bytes[offset + 1].toInt() and 0xFF
            if (b0 == 0xFF && (b1 and 0xE0) == 0xE0) {
                // Слой 00 — это ADTS (AAC), остальные — MPEG audio (MP3).
                return if ((b1 and 0x06) == 0) Container.ADTS else Container.MP3
            }
        }
        return if (offset > 0) Container.MP3 else Container.UNKNOWN
    }

    private fun decrypt(bytes: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return cipher.doFinal(bytes)
    }

    /** IV по умолчанию — номер кусочка, 16 байт. */
    internal fun ivFor(sequence: Long): ByteArray = ByteArray(16).also {
        for (i in 0 until 8) it[15 - i] = (sequence ushr (8 * i)).toByte()
    }

    private fun hex(value: String): ByteArray {
        val clean = value.removePrefix("0x").removePrefix("0X").padStart(32, '0')
        return ByteArray(16) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    }

    /** Атрибуты тега: KEY=VALUE через запятую, значения бывают в кавычках. */
    internal fun attributes(line: String): Map<String, String> {
        val result = HashMap<String, String>()
        val body = line.substringAfter(':', "")
        val regex = Regex("""([A-Z0-9-]+)=("[^"]*"|[^,]*)""")
        regex.findAll(body).forEach { m ->
            result[m.groupValues[1]] = m.groupValues[2].trim('"')
        }
        return result
    }

    private fun resolve(base: String, relative: String): String = try {
        URI(base).resolve(relative.trim()).toString()
    } catch (e: Exception) {
        relative
    }

    private fun fetchText(client: OkHttpClient, url: String, headers: Map<String, String>): String =
        fetchBytes(client, url, headers, null).toString(Charsets.UTF_8)

    private fun fetchBytes(client: OkHttpClient, url: String, headers: Map<String, String>, range: LongRange?): ByteArray {
        var last: IOException? = null
        repeat(ATTEMPTS) { attempt ->
            try {
                val builder = Request.Builder().url(url)
                headers.forEach { (k, v) -> builder.header(k, v) }
                range?.let { builder.header("Range", "bytes=${it.first}-${it.last}") }
                client.newCall(builder.build()).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("сервер ответил ${response.code}")
                    return response.body?.bytes() ?: throw IOException("пустой ответ")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: IOException) {
                last = e
                if (attempt < ATTEMPTS - 1) Thread.sleep(RETRY_DELAY_MS * (attempt + 1))
            }
        }
        throw last ?: IOException("не удалось скачать")
    }

    private const val ATTEMPTS = 3
    private const val RETRY_DELAY_MS = 1_000L
}
