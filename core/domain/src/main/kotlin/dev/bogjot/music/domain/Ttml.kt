package dev.bogjot.music.domain

import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.StringReader
import javax.xml.parsers.SAXParserFactory

/**
 * Тексты песен с точным временем слов и слогов в формате TTML (как у Apple Music; в открытой базе
 * AMLL TTML DB их делают люди). В строке `<p begin end>` каждый слог или слово — `<span begin end>`;
 * пробелы между кусками — границы слов.
 *
 * Из файла получаются строки [KaraokeLine]: время начала строки и отметки [TimeKey] — когда
 * закраска доходит до начала и до конца каждого куска (если между концом куска и началом
 * следующего пауза — закраска на это время замирает).
 */
object Ttml {

    /** Разобранный файл. [syllables] — есть ли время отдельных кусков внутри строк. */
    class Result(
        val lines: List<KaraokeLine>,
        val title: List<String>,
        val artists: List<String>,
        /** Длительность записи, мс (из `<body dur>`), если указана. */
        val durationMs: Long?,
        val syllables: Boolean,
    )

    /** Пауза между строками не короче этой — между ними добавляется пустая строка («точки» ожидания). */
    const val PAUSE_LINE_MS = 2_500L

    /** null — файл не разобрался или в нём нет строк. */
    fun parse(xml: String): Result? {
        val handler = Handler()
        try {
            val factory = SAXParserFactory.newInstance()
            // Файлы из чужого источника: внешние сущности и схемы не читаем.
            runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
            runCatching { factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false) }
            factory.newSAXParser().parse(InputSource(StringReader(xml)), handler)
        } catch (e: Exception) {
            return null
        }
        return handler.result()
    }

    /** «1:23.456», «83.456», «1:02:03.4», «12.5s», «500ms» → миллисекунды (null — не время). */
    fun parseTime(value: String?): Long? {
        val v = value?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            when {
                v.endsWith("ms") -> v.removeSuffix("ms").toDouble().toLong()
                v.endsWith("s") && !v.contains(':') -> (v.removeSuffix("s").toDouble() * 1000).toLong()
                else -> {
                    val parts = v.split(':')
                    if (parts.size > 3) return null
                    var seconds = 0.0
                    for (p in parts) seconds = seconds * 60 + p.toDouble()
                    (seconds * 1000 + 0.5).toLong()
                }
            }
        } catch (e: NumberFormatException) {
            null
        }
    }

    private class Handler : DefaultHandler() {
        private class Line(val begin: Long?, val end: Long?) {
            val text = StringBuilder()
            val keys = ArrayList<TimeKey>()
            var lastEnd: Long? = null
        }

        private val lines = ArrayList<Line>()
        private var current: Line? = null

        /** Вложенность `<span>`: пропускаемые (фоновый вокал, перевод, транскрипция) и обычные. */
        private val spanStack = ArrayList<Span>()
        private var skipDepth = 0
        private var inMeta = false

        private class Span(val begin: Long?, val end: Long?, val skip: Boolean) {
            var hasChild = false
            val text = StringBuilder()
        }

        private val titles = ArrayList<String>()
        private val artists = ArrayList<String>()
        private var duration: Long? = null
        private var hasSyllables = false
        private var metaKey: String? = null

        override fun startElement(uri: String?, localName: String?, qName: String, attrs: Attributes) {
            when (qName.substringAfterLast(':')) {
                "meta" -> if (qName.startsWith("amll:")) {
                    val key = attrs.getValue("key")
                    val value = attrs.getValue("value")
                    if (key != null && value != null) {
                        when (key) {
                            "musicName" -> titles += value
                            "artists" -> artists += value
                        }
                    }
                }
                "body" -> duration = parseTime(attrs.getValue("dur"))
                "p" -> {
                    current = Line(parseTime(attrs.getValue("begin")), parseTime(attrs.getValue("end")))
                }
                "span" -> {
                    val role = attrs.getValue("ttm:role") ?: attrs.getValue("role")
                    val skip = skipDepth > 0 || role != null // x-bg, x-translation, x-roman
                    if (skip) skipDepth++
                    spanStack.lastOrNull()?.hasChild = true
                    spanStack += Span(parseTime(attrs.getValue("begin")), parseTime(attrs.getValue("end")), skip)
                }
                "br" -> current?.let { if (skipDepth == 0) append(it, " ") }
            }
        }

        override fun characters(ch: CharArray, start: Int, length: Int) {
            val line = current ?: return
            if (skipDepth > 0) return
            val s = String(ch, start, length)
            val span = spanStack.lastOrNull()
            if (span != null) span.text.append(s) else append(line, s)
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            when (qName.substringAfterLast(':')) {
                "span" -> {
                    val span = spanStack.removeLastOrNull() ?: return
                    if (span.skip) skipDepth--
                    val line = current ?: return
                    if (span.skip) return
                    // Составной кусок (внутри ещё куски) уже добавил свой текст; свой текст у листа.
                    if (!span.hasChild) addSpan(line, span)
                    else if (span.text.isNotBlank()) append(line, span.text.toString())
                }
                "p" -> {
                    val line = current ?: return
                    current = null
                    lines += line
                }
            }
        }

        private fun addSpan(line: Line, span: Span) {
            val raw = span.text.toString()
            val trimmed = raw.trim()
            // Пробелы по краям куска — границы слов, а не часть куска.
            if (raw.isNotEmpty() && raw.first().isWhitespace()) append(line, " ")
            if (trimmed.isEmpty()) return
            val startPos = line.text.length
            append(line, trimmed)
            val endPos = line.text.length
            val begin = span.begin
            val end = span.end
            if (begin != null && end != null && end >= begin) {
                hasSyllables = true
                line.keys += TimeKey(startPos, begin)
                line.keys += TimeKey(endPos, end)
                line.lastEnd = end
            }
            if (raw.last().isWhitespace()) append(line, " ")
        }

        /** Текст в строку: пробелы сжимаются, в начале строки — не добавляются. */
        private fun append(line: Line, s: String) {
            for (c in s) {
                if (c.isWhitespace()) {
                    if (line.text.isNotEmpty() && !line.text.endsWith(' ')) line.text.append(' ')
                } else {
                    line.text.append(c)
                }
            }
        }

        fun result(): Result? {
            val out = ArrayList<KaraokeLine>()
            var previousEnd: Long? = null
            for (line in lines) {
                val text = line.text.toString().trim()
                if (text.isEmpty()) continue
                val begin = line.begin ?: line.keys.firstOrNull()?.ms ?: continue
                // Отметки только внутри текста (после обрезки пробела в конце).
                val keys = line.keys.filter { it.pos in 0..text.length }
                val end = line.end ?: line.lastEnd ?: keys.lastOrNull()?.ms
                // Долгая пауза перед строкой — пустая строка (на ней рисуются «точки»).
                if (previousEnd != null && begin - previousEnd >= PAUSE_LINE_MS) {
                    out += KaraokeLine(previousEnd, "")
                }
                out += KaraokeLine(begin, text, keys = keys)
                previousEnd = end ?: begin
            }
            if (out.none { it.text.isNotBlank() }) return null
            return Result(out, titles.distinct(), artists.distinct(), duration, hasSyllables)
        }
    }
}
