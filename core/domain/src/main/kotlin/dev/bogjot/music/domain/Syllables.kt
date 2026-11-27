package dev.bogjot.music.domain

/**
 * Слоги слова — чтобы закраска шла по слогам, как поют: на гласной слога закраска может
 * «тянуться», согласные проходят быстро. Правила простые (английский и русский), иногда
 * ошибаются, но для закраски этого хватает.
 *
 * Английское немое «e» не считается слогом: «come», «love», «comes», «loved»; внутри составных
 * слов — тоже («come·back», «lone·ly», «some·thing»).
 */
object Syllables {

    /** Гласные (латиница с ударениями и кириллица). */
    private const val VOWELS = "aeiouyàáâãäåæèéêëìíîïòóôõöøùúûüýÿœаеёиоуыэюяіїєў"

    /** Пары согласных, с которых в английском начинается слог: «mon·ster», «a·gree». */
    private val ONSETS = setOf(
        "bl", "br", "ch", "cl", "cr", "dr", "fl", "fr", "gl", "gr", "kn", "ph", "pl", "pr", "qu", "sc", "sh",
        "sk", "sl", "sm", "sn", "sp", "st", "sw", "th", "tr", "tw", "wh", "wr",
    )

    /** Вторые части составных слов после немого «e»: «come·back», «lone·ly», «some·thing». */
    private val SUFFIXES = setOf(
        "ly", "less", "ness", "ment", "ments", "ful", "thing", "things", "body", "one", "where", "how",
        "time", "times", "back", "line", "lines", "teen", "ty", "way", "ways", "day", "days", "light",
        "work", "land", "side", "life", "place", "self", "while", "night", "nights",
    )

    /** Слоги слова — диапазоны символов внутри слова. Слово без гласных — один слог; без букв — ни одного. */
    fun split(word: String): List<IntRange> {
        val n = word.length
        if (n == 0) return emptyList()
        val vowel = vowelMask(word)
        val nuclei = nuclei(vowel)
        if (nuclei.isEmpty()) return if (word.any { it.isLetterOrDigit() }) listOf(0 until n) else emptyList()
        val result = ArrayList<IntRange>()
        var start = 0
        for (k in 0 until nuclei.size - 1) {
            val cut = cutPoint(word, nuclei[k].last + 1, nuclei[k + 1].first)
            result += start until cut
            start = cut
        }
        result += start until n
        return result
    }

    /** Сколько слогов в слове. */
    fun count(word: String): Int = split(word).size

    /** Какие буквы слова — гласные, звучащие в слоге (немое «e» — нет). */
    fun vowelMask(word: String): BooleanArray {
        val n = word.length
        val vowel = BooleanArray(n) { isVowel(word, it) }
        silentE(word, vowel)
        return vowel
    }

    private fun isVowel(word: String, i: Int): Boolean {
        val c = word[i].lowercaseChar()
        if (c !in VOWELS) return false
        if (c == 'y') {
            // «y» в начале слова или перед гласной — согласная («you», «yes», «beyond»).
            if (i == 0) return false
            val next = word.getOrNull(i + 1)?.lowercaseChar()
            if (next != null && next != 'y' && next in VOWELS) return false
        }
        return true
    }

    private fun nuclei(vowel: BooleanArray): List<IntRange> {
        val result = ArrayList<IntRange>()
        var i = 0
        while (i < vowel.size) {
            if (vowel[i]) {
                val s = i
                while (i < vowel.size && vowel[i]) i++
                result += s until i
            } else {
                i++
            }
        }
        return result
    }

    /** Где кончается слог: согласные между гласными [a] и [b] делятся между слогами. */
    private fun cutPoint(word: String, a: Int, b: Int): Int {
        val count = b - a
        if (count <= 0) return a
        val cluster = word.substring(a, b).lowercase()
        val cyrillic = cluster.any { it in 'Ѐ'..'ӿ' }
        if (count == 1) {
            // Одна согласная уходит в следующий слог («o·pen», «ма·ма»); «x», «й», «ь» — остаются.
            return if (cluster[0] in "xйьъ" || !cluster[0].isLetter()) b else a
        }
        if (cyrillic) {
            // В следующий слог — одна согласная; «й», «ь», «ъ» остаются в конце слога («семь·я»).
            var cut = b - 1
            while (cut < b && cluster[cut - a] in "йьъ") cut++
            return cut
        }
        // «ck», «ng», «x» остаются в конце слога: «pock·et», «sing·er», «ang·le».
        if (cluster.startsWith("ck") || cluster.startsWith("ng")) return a + 2
        if (cluster.startsWith("x")) return a + 1
        // «lit·tle», «can·dle»: согласная перед конечным «le» уходит к нему.
        val finalLe = cluster.endsWith("l") && word.lowercase().trimEnd { !it.isLetter() }.length == b + 1 &&
            word[b].lowercaseChar() == 'e'
        if (finalLe) return b - 2
        return if (cluster.takeLast(2) in ONSETS) b - 2 else b - 1
    }

    /** Отмечает немое английское «e» как не-гласную. */
    private fun silentE(word: String, vowel: BooleanArray) {
        val lower = word.lowercase()
        // Только английские слова (апостроф и знаки по краям не мешают).
        val letters = lower.filter { it.isLetter() }
        if (letters.isEmpty() || !letters.all { it in 'a'..'z' }) return
        val n = lower.length
        fun groups(): Int = nuclei(vowel).size
        val lastLetter = lower.indexOfLast { it.isLetter() }
        if (lastLetter < 1) return

        // На конце: «come», «love», «believe» (но не «little», «the», «free»).
        val end = lastLetter
        if (lower[end] == 'e' && vowel[end] && !vowel[end - 1] && lower[end - 1].isLetter() &&
            !(lower[end - 1] == 'l' && end >= 2 && !vowel[end - 2]) && groups() > 1
        ) {
            vowel[end] = false
        }
        // «comes», «loved»: «e» перед конечными «s»/«d» после согласной (но не «kisses», «wanted», «places»).
        if (end >= 2 && (lower[end] == 's' || lower[end] == 'd') && lower[end - 1] == 'e' && vowel[end - 1] &&
            !vowel[end - 2] && lower[end - 2].isLetter() && groups() > 1
        ) {
            val before = lower[end - 2]
            val keeps = if (lower[end] == 's') before in "szxcg" || lower.substring(0, end - 1).endsWith("ch") ||
                lower.substring(0, end - 1).endsWith("sh") else before in "td"
            if (!keeps) vowel[end - 1] = false
        }
        // Внутри составного слова: «come·back», «lone·ly», «some·thing».
        for (j in 2 until n - 1) {
            if (lower[j] != 'e' || !vowel[j] || vowel[j - 1] || (j + 1 < n && vowel[j + 1])) continue
            if (!lower[j - 1].isLetter() || !vowel[j - 2] || lower[j - 2] == 'e') continue
            if (lower.substring(j + 1).trimEnd { !it.isLetter() } in SUFFIXES) vowel[j] = false
        }
    }
}
