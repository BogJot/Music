package dev.bogjot.music.domain

import java.text.Normalizer

/** Приведение названий к единому виду для поиска и сравнения. */
object TextNormalizer {

    private val diacritics = Regex("\\p{M}+")
    private val nonWord = Regex("[^\\p{L}\\p{N}]+")
    private val bracketed = Regex("""\s*[(\[{][^)\]}]*[)\]}]""")
    private val dashSuffix = Regex(
        """\s+[-–—]\s+(.*(remaster|version|edit|mix|mono|stereo|live|acoustic|ремастер|версия).*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val feat = Regex("""\s+(feat\.?|ft\.?|featuring|при уч\.?)\s+.*$""", RegexOption.IGNORE_CASE)

    /** Нижний регистр, ё→е, без диакритики и знаков препинания, слова через пробел. */
    fun normalize(text: String): String {
        val lower = text.lowercase().replace('ё', 'е')
        // Снимаем диакритику (é → e), но не трогаем «й»: это отдельная буква.
        val noMarks = buildString(lower.length) {
            for (ch in lower) {
                if (ch == 'й') append(ch) else append(diacritics.replace(Normalizer.normalize(ch.toString(), Normalizer.Form.NFD), ""))
            }
        }
        return nonWord.replace(noMarks, " ").trim()
    }

    /** «Song (feat. X) - Remastered 2011» → «song». */
    fun coreTitle(title: String): String {
        var t = bracketed.replace(title, "")
        t = dashSuffix.replace(t, "")
        t = feat.replace(t, "")
        return normalize(t).ifEmpty { normalize(title) }
    }

    /** Ключ для поиска дублей: «исполнитель|название». */
    fun matchKey(title: String, artist: String): String =
        "${normalize(primaryArtist(artist))}|${coreTitle(title)}"

    /** Первый исполнитель из «A, B & C feat. D». */
    fun primaryArtist(artist: String): String =
        artist.split(",", "&", " x ", " feat", " ft.", " и ", ";").first().trim()

    /** Строка, по которой ищем в своей библиотеке. */
    fun searchText(vararg parts: String?): String =
        parts.filterNotNull().joinToString(" ") { normalize(it) }
}
