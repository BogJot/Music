package dev.bogjot.music.domain

/**
 * Настроения, по которым можно фильтровать плейлист. [keywords] — как такие подборки
 * называются в YouTube Music (по ним находим нужную кнопку «Настроения и жанры»).
 */
enum class MoodCategory(val title: String, val keywords: List<String>) {
    WORKOUT("Тренировка", listOf("заряд энергии", "тренировк", "спорт", "workout", "energy", "energi")),
    FOCUS("Концентрация", listOf("концентрац", "фокус", "focus", "учеб", "учёб")),
    CHILL("Спокойное", listOf("отдых", "спокой", "расслаб", "chill", "relax")),
    PARTY("Вечеринка", listOf("вечеринк", "party", "танц")),
    SAD("Грустное", listOf("грустн", "печал", "sad")),
    ;

    fun matches(buttonTitle: String): Boolean {
        val t = buttonTitle.lowercase()
        return keywords.any { it in t }
    }

    companion object {
        /** «WORKOUT,FOCUS» → множество; пустая строка — нет настроений. */
        fun parse(text: String?): Set<MoodCategory> =
            text.orEmpty().split(',').mapNotNull { name -> entries.firstOrNull { it.name == name.trim() } }.toSet()

        fun format(moods: Set<MoodCategory>): String = moods.sortedBy { it.ordinal }.joinToString(",") { it.name }
    }
}

/**
 * Что YouTube Music относит к каждому настроению: конкретные песни (id роликов) и
 * исполнители (сколько раз встречались в подборках настроения).
 */
class MoodIndex(
    val videoIds: Map<MoodCategory, Set<String>>,
    val artists: Map<MoodCategory, Map<String, Int>>,
    val builtAt: Long,
) {
    val isEmpty: Boolean get() = videoIds.values.all { it.isEmpty() } && artists.values.all { it.isEmpty() }

    /** Настроения трека; пусто — определить не удалось. */
    fun classify(videoId: String?, artist: String): Set<MoodCategory> {
        val keys = artistKeys(artist)
        val scores = MoodCategory.entries.associateWith { cat -> keys.sumOf { artists[cat]?.get(it) ?: 0 } }
        val total = scores.values.sum()
        return MoodCategory.entries.filter { cat ->
            // Сама песня есть в подборке настроения — точно оно.
            (videoId != null && videoIds[cat]?.contains(videoId) == true) ||
                // Исполнитель часто встречается в подборках этого настроения (и заметная доля от всех его появлений).
                (scores.getValue(cat) >= MIN_ARTIST_HITS && scores.getValue(cat).toDouble() / total >= MIN_SHARE)
        }.toSet()
    }

    /** Простой текстовый формат для хранения в файле. */
    fun serialize(): String = buildString {
        append("built\t").append(builtAt).append('\n')
        videoIds.forEach { (cat, ids) -> ids.forEach { append("V\t").append(cat.name).append('\t').append(it).append('\n') } }
        artists.forEach { (cat, map) ->
            map.forEach { (a, n) -> append("A\t").append(cat.name).append('\t').append(a).append('\t').append(n).append('\n') }
        }
    }

    companion object {
        const val MIN_ARTIST_HITS = 2
        const val MIN_SHARE = 0.25

        /** Ключи исполнителей: «A feat. B & C» → [a, b, c] в нормальной форме. */
        fun artistKeys(artist: String): List<String> =
            TrackMatcher.allArtists(artist).map { TextNormalizer.normalize(it) }.filter { it.isNotEmpty() }.distinct()

        fun deserialize(text: String): MoodIndex? {
            var built = 0L
            val ids = mutableMapOf<MoodCategory, MutableSet<String>>()
            val artists = mutableMapOf<MoodCategory, MutableMap<String, Int>>()
            text.lineSequence().forEach { line ->
                val p = line.split('\t')
                when (p.firstOrNull()) {
                    "built" -> built = p.getOrNull(1)?.toLongOrNull() ?: 0L
                    "V" -> {
                        val cat = MoodCategory.entries.firstOrNull { it.name == p.getOrNull(1) } ?: return@forEach
                        p.getOrNull(2)?.let { ids.getOrPut(cat) { mutableSetOf() } += it }
                    }
                    "A" -> {
                        val cat = MoodCategory.entries.firstOrNull { it.name == p.getOrNull(1) } ?: return@forEach
                        val name = p.getOrNull(2) ?: return@forEach
                        val n = p.getOrNull(3)?.toIntOrNull() ?: return@forEach
                        artists.getOrPut(cat) { mutableMapOf() }[name] = n
                    }
                }
            }
            if (built == 0L) return null
            return MoodIndex(ids, artists, built)
        }
    }
}
