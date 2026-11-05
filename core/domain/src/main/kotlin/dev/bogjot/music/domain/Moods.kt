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
 * Настроение по словам в названиях: подборки, где встречается исполнитель
 * («Мощь Ню-Метал», «Классика для концентрации», «Sad Songs»…), и название самой песни.
 * Слово ищется с начала слова: «рок» найдётся в «Рок-хиты», но не в «Широкий».
 */
object MoodKeywords {

    private val words: Map<MoodCategory, List<String>> = mapOf(
        MoodCategory.WORKOUT to listOf(
            "workout", "gym", "fitness", "тренир", "спорт", "energy", "энерг", "заряд", "power", "мощ",
            "metal", "метал", "rock", "рок", "punk", "панк", "hardstyle", "hardcore", "hard rock", "phonk", "фонк",
            "drum & bass", "drum and bass", "dnb", "edm", "adrenaline", "адренал", "beast", "pump", "nu-metal", "ню-метал",
            "trap", "трэп", "rage",
        ),
        MoodCategory.FOCUS to listOf(
            "focus", "фокус", "концентр", "study", "учеб", "учёб", "lofi", "lo-fi", "instrumental", "инструмент",
            "classical", "классик", "классич", "piano", "фортепиан", "ambient", "эмбиент", "soundtrack", "саундтрек",
            "score", "jazz", "джаз", "coding", "deep work", "минимал", "minimal",
        ),
        MoodCategory.CHILL to listOf(
            "chill", "чил", "relax", "расслаб", "спокой", "отдых", "calm", "soft", "мягк", "acoustic", "акуст",
            "sleep", "сон", "lounge", "лаунж", "mellow", "easy", "лёгк", "легк", "вечерн", "coffee", "кофе",
            "sunday", "воскрес", "unplugged", "bossa", "босса", "dream", "мечт",
        ),
        MoodCategory.PARTY to listOf(
            "party", "вечеринк", "dance", "танц", "club", "клуб", "house", "хаус", "disco", "диско",
            "pop", "поп", "reggaeton", "latin", "латин", "friday", "пятниц", "summer", "лето", "летн", "banger",
            "бэнгер", "fiesta",
        ),
        MoodCategory.SAD to listOf(
            "sad", "грус", "печал", "heartbreak", "heartbroken", "broken heart", "разбит", "melanchol", "меланх",
            "тоск", "cry", "слез", "слёз", "alone", "lonely", "одинок", "одиноч", "emo", "эмо", "rainy", "дожд",
            "ballad", "баллад", "tears", "depress", "депресс", "breakup", "расстав",
        ),
    )

    private val patterns: Map<MoodCategory, List<Regex>> = words.mapValues { (_, list) ->
        list.map { Regex("(^|[^\\p{L}\\p{N}])" + Regex.escape(it), RegexOption.IGNORE_CASE) }
    }

    /** Сколько раз слова каждого настроения встретились в [texts] (не больше одного раза на текст). */
    fun score(texts: List<String>): Map<MoodCategory, Int> = MoodCategory.entries.associateWith { cat ->
        texts.count { text -> patterns.getValue(cat).any { it.containsMatchIn(text) } }
    }

    /** Настроения с заметным счётом: не меньше [minHits] и не меньше половины лучшего. */
    fun pick(scores: Map<MoodCategory, Int>, minHits: Int = 1): Set<MoodCategory> {
        val best = scores.values.maxOrNull() ?: 0
        if (best < minHits) return emptySet()
        return scores.filter { it.value >= minHits && it.value * 2 >= best }.keys
    }
}
