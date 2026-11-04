package dev.bogjot.music.sources.newpipe

/** Превращает то, что вставил пользователь (ссылка, ID, текст из «Поделиться»), в адрес. */
internal object InputParser {
    private val youtubeId = Regex("^[A-Za-z0-9_-]{11}$")
    private val urlInText = Regex("""https?://\S+""")
    private val knownHosts = listOf(
        "youtube.com", "youtu.be", "music.youtube.com", "m.youtube.com", "www.youtube.com",
        "soundcloud.com", "m.soundcloud.com", "on.soundcloud.com",
    )

    fun normalize(raw: String): String? {
        val s = raw.trim()
        if (s.isEmpty()) return null
        if (youtubeId.matches(s)) return "https://www.youtube.com/watch?v=$s"
        urlInText.find(s)?.let { return it.value.trimEnd('.', ',', ')', ']', '"', '\'') }
        val lower = s.lowercase()
        if (knownHosts.any { lower.startsWith(it) }) return "https://$s"
        return null
    }
}

/** Разделяет «Исполнитель - Название (Official Video)» на исполнителя и название. */
internal object TitleParser {
    private const val TOPIC_SUFFIX = " - Topic"
    private val dash = Regex("""^(.+?)\s+[-–—]\s+(.+)$""")
    private val noise = Regex(
        """\s*[(\[](official\s*(music\s*)?(video|audio|lyric video|visuali[sz]er)|lyrics?|lyric video|""" +
            """audio|video|hd|hq|4k|mv|official|клип|официальный клип|премьера клипа)[)\]]""",
        RegexOption.IGNORE_CASE,
    )

    fun split(rawTitle: String, uploader: String): Pair<String, String> {
        if (uploader.endsWith(TOPIC_SUFFIX)) {
            // Треки YouTube Music с автоматических каналов «Исполнитель - Topic».
            return uploader.removeSuffix(TOPIC_SUFFIX) to rawTitle
        }
        val cleaned = rawTitle.replace(noise, "").trim()
        val match = dash.find(cleaned)
        return if (match != null) {
            match.groupValues[1].trim() to match.groupValues[2].trim()
        } else {
            uploader to cleaned
        }
    }
}
