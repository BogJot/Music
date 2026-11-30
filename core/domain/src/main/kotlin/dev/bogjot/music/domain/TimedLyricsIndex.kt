package dev.bogjot.music.domain

/**
 * Поиск песни в открытой базе текстов с точным временем слов (AMLL TTML DB): по названию и
 * исполнителю. В базе у песни перечислены названия и исполнители на разных языках — подходит любое.
 *
 * Осторожно с версиями: «Live», «Remix», «Acoustic», «Instrumental» и т. п. — другая запись, у неё
 * другое время; такие пометки у песни и у записи в базе должны совпадать. Мелочи, которые время не
 * меняют («Remastered», «Explicit», «Deluxe», «Taylor's Version», год…), не мешают.
 */
class TimedLyricsIndex(private val entries: List<Entry>) {

    /** Запись базы: файл с текстом, названия и исполнители (на всех языках). */
    class Entry(val file: String, val titles: List<String>, val artists: List<String>) {
        internal val keys: List<Pair<String, Set<String>>> by lazy {
            titles.map { titleKey(it) to versionOf(it) }.distinct()
        }
        internal val artistKeys: List<String> by lazy { artists.map { TextNormalizer.normalize(it) }.filter { it.isNotEmpty() }.distinct() }
    }

    val size: Int get() = entries.size

    /** Подходящие записи, лучшие первыми (последние присланные версии — раньше). */
    fun candidates(title: String, artist: String): List<Entry> {
        val key = titleKey(title)
        if (key.isEmpty()) return emptyList()
        val version = versionOf(title)
        val mine = artistTokens(artist)
        return entries.filter { e ->
            e.keys.any { (k, v) -> k == key && v == version } && sameArtist(mine, e)
        }.sortedByDescending { it.file }
    }

    private fun sameArtist(mine: Set<String>, e: Entry): Boolean {
        if (mine.isEmpty()) return false
        return e.artistKeys.any { a ->
            val theirs = a.split(' ').filter { it.isNotEmpty() }.toSet()
            // Все слова одного исполнителя есть у другого («taylor swift» и «taylor swift feat …»).
            theirs.containsAll(mine) || mine.containsAll(theirs)
        }
    }

    companion object {
        /** Слова-«шум»: на запись не влияют. */
        private val benign = setOf(
            "remaster", "remastered", "remasterizado", "explicit", "clean", "deluxe", "bonus", "track", "mono", "stereo",
            "official", "audio", "video", "lyrics", "lyric", "version", "ver", "edition", "anniversary", "single", "album",
            "taylor", "s", "from", "soundtrack", "motion", "picture", "original", "with", "feat", "featuring", "ft",
            "the", "a", "and", "of", "and", "radio", "ost", "game", "movie", "film", "theme",
        )

        /** Слова, которые делают запись другой (другое время слов). */
        private val harmful = setOf(
            "live", "remix", "acoustic", "instrumental", "demo", "stripped", "sped", "slowed", "reverb", "nightcore",
            "karaoke", "cover", "extended", "edit", "piano", "orchestral", "unplugged", "session", "rehearsal",
            "reprise", "interlude", "intro", "outro", "english", "japanese", "chinese", "korean", "spanish", "french",
            "german", "russian", "mix", "dub", "vip", "bootleg", "rework", "flip", "lofi", "lo", "fi", "8d", "mashup",
        )

        private val bracketed = Regex("""[(\[{（【][^)\]}）】]*[)\]}）】]""")
        private val dashSuffix = Regex("""\s+[-–—]\s+.*$""")

        /** Название без пометок: «Love Story (Taylor's Version) - Remastered» → «love story». */
        fun titleKey(title: String): String {
            var t = bracketed.replace(title, " ")
            t = dashSuffix.replace(t, "")
            t = t.replace(Regex("""(?i)\s+(feat\.?|ft\.?|featuring|with)\s+.*$"""), "")
            return TextNormalizer.normalize(t).ifEmpty { TextNormalizer.normalize(title) }
        }

        /** Пометки названия, из-за которых запись другая («live», «remix», «acoustic»…). */
        fun versionOf(title: String): Set<String> {
            val marks = ArrayList<String>()
            bracketed.findAll(title).forEach { marks += it.value }
            dashSuffix.find(title)?.let { marks += it.value }
            val words = marks.flatMap { TextNormalizer.normalize(it).split(' ') }.filter { it.isNotEmpty() }
            // Пометка может быть и в самом названии без скобок: «Song Live».
            val all = TextNormalizer.normalize(title).split(' ')
            val tail = all.takeLast(2)
            return (words + tail).filter { it in harmful && it !in benign }.toSet()
        }

        /** Слова главного исполнителя: «Taylor Swift, Ed Sheeran» → {taylor, swift}. */
        fun artistTokens(artist: String): Set<String> =
            TextNormalizer.normalize(TextNormalizer.primaryArtist(artist)).split(' ').filter { it.isNotEmpty() }.toSet()
    }
}
