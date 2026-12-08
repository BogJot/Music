package dev.bogjot.music.domain

import dev.bogjot.music.sources.api.RemoteTrack
import dev.bogjot.music.sources.api.SearchProvider
import dev.bogjot.music.sources.api.SearchSource
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Находит на YouTube Music песню, соответствующую треку из Spotify (или любому треку,
 * у которого есть только название, исполнитель и длительность).
 */
class TrackMatcher(private val search: SearchProvider) {

    data class Match(val track: RemoteTrack, val score: Double) {
        val confident: Boolean get() = score >= CONFIDENT_SCORE
    }

    /** Лучший кандидат или null, если ничего похожего нет. Ищем только в YouTube Music. */
    suspend fun findBest(title: String, artist: String, durationMs: Long?): Match? =
        candidates(title, artist, durationMs).firstOrNull()?.takeIf { it.score >= MIN_SCORE }

    /**
     * Все найденные варианты (песни и клипы YouTube Music), лучшие первыми.
     * Нужны и для автоподбора, и для ручной «Заменить версию».
     */
    suspend fun candidates(title: String, artist: String, durationMs: Long?): List<Match> {
        val core = TextNormalizer.coreTitle(title)
        val primary = "${TextNormalizer.primaryArtist(artist)} $core".trim()
        // С соавторами (feat.) часто находится именно версия с их голосом.
        val withAll = "${allArtists(artist).joinToString(" ")} $core".trim()
        val songs = (search.search(withAll, SearchSource.YOUTUBE_MUSIC).take(MAX_CANDIDATES) +
            if (withAll != primary) runCatching { search.search(primary, SearchSource.YOUTUBE_MUSIC).take(MAX_CANDIDATES) }.getOrDefault(emptyList()) else emptyList())
        val videos = runCatching { search.search(withAll, SearchSource.YOUTUBE_MUSIC_VIDEOS).take(MAX_CANDIDATES) }
            .getOrDefault(emptyList())
        val scored = songs.mapIndexed { i, t -> Match(t, score(title, artist, durationMs, t) + MUSIC_BONUS + rankBonus(i)) } +
            videos.mapIndexed { i, t -> Match(t, score(title, artist, durationMs, t) + rankBonus(i)) }
        return scored
            .distinctBy { it.track.ref.id }
            .sortedByDescending { it.score }
            .map { it.normalized() }
    }

    /**
     * Та же песня на SoundCloud — запасной вариант, если YouTube не отдаёт звук. Несколько лучших
     * (у части песен там только платный звук — тогда пробуем следующую загрузку).
     */
    suspend fun findOnSoundCloud(title: String, artist: String, durationMs: Long?): List<Match> {
        val query = "${TextNormalizer.primaryArtist(artist)} ${TextNormalizer.coreTitle(title)}".trim()
        return search.search(query, SearchSource.SOUNDCLOUD).take(MAX_CANDIDATES * 2)
            .map { Match(it, score(title, artist, durationMs, it)).normalized() }
            .filter { it.score >= MIN_SCORE }
            .sortedByDescending { it.score }
            .take(MAX_SOUNDCLOUD)
    }

    /** Верхние результаты поиска YouTube Music обычно и есть «та самая» версия. */
    private fun rankBonus(index: Int) = when (index) {
        0 -> 0.06
        1 -> 0.03
        else -> 0.0
    }

    private fun Match.normalized() = copy(score = score.coerceIn(0.0, 1.0))

    companion object {
        const val CONFIDENT_SCORE = 0.75
        const val MIN_SCORE = 0.55
        private const val MAX_CANDIDATES = 8
        private const val MAX_SOUNDCLOUD = 4
        private const val MUSIC_BONUS = 0.05

        /** Слова, которые означают «не тот вариант песни», если их нет в исходном названии. */
        private val variantWords = listOf(
            "live", "cover", "remix", "karaoke", "instrumental", "inst", "instrumentals", "minus",
            "backing track", "off vocal", "acapella", "a cappella", "without vocals", "no vocals",
            "sped up", "slowed", "nightcore", "8d", "acoustic", "reverb", "bass boosted", "piano version",
            "remake", "edit", "bootleg", "rework", "mashup", "flip", "hardstyle", "phonk", "vip mix", "extended mix",
            "концерт", "кавер", "караоке", "минус", "минусовка", "без слов", "инструментал", "ремикс",
        )

        /** Оценка сходства 0..1: название 45%, исполнитель 35%, длительность 20%, минус штрафы. */
        fun score(title: String, artist: String, durationMs: Long?, candidate: RemoteTrack): Double {
            val wantedArtist = TextNormalizer.normalize(TextNormalizer.primaryArtist(artist))
            // У роликов название часто «Исполнитель - Песня»: исполнителя из названия убираем.
            var candidateTitle = TextNormalizer.coreTitle(candidate.title)
            if (wantedArtist.isNotEmpty() && candidateTitle != wantedArtist && containsWord(candidateTitle, wantedArtist)) {
                candidateTitle = " $candidateTitle ".replace(" $wantedArtist ", " ").trim()
            }
            val titleScore = similarity(TextNormalizer.coreTitle(title), candidateTitle)
            val artistScore = artistSimilarity(artist, candidate)
            val durationScore = durationSimilarity(durationMs, candidate.durationMs)

            val source = TextNormalizer.normalize("$title $artist")
            val target = TextNormalizer.normalize("${candidate.title} ${candidate.artist}")
            val penalty = variantWords.count { word ->
                val w = TextNormalizer.normalize(word)
                containsWord(target, w) && !containsWord(source, w)
            } * 0.4

            return 0.45 * titleScore + 0.35 * artistScore + 0.20 * durationScore - penalty
        }

        /** Все исполнители: «A, B & C feat. D» → [A, B, C, D]. */
        fun allArtists(artist: String): List<String> =
            artist.split(",", "&", " x ", " feat.", " feat ", " ft.", " и ", ";")
                .map { it.trim() }
                .filter { it.isNotEmpty() }

        private fun artistSimilarity(artist: String, candidate: RemoteTrack): Double {
            val base = primaryArtistSimilarity(artist, candidate)
            val others = allArtists(artist).drop(1).map { TextNormalizer.normalize(it) }.filter { it.isNotEmpty() }
            if (others.isEmpty()) return base
            // Соавторы есть в исходном треке: версия без них ценится ниже.
            val text = TextNormalizer.normalize("${candidate.artist} ${candidate.title}")
            val found = others.count { containsWord(text, it) }.toDouble() / others.size
            return base * (0.7 + 0.3 * found)
        }

        private fun primaryArtistSimilarity(artist: String, candidate: RemoteTrack): Double {
            val wanted = TextNormalizer.normalize(TextNormalizer.primaryArtist(artist))
            if (wanted.isEmpty()) return 0.5
            val candArtist = TextNormalizer.normalize(candidate.artist)
            val candTitle = TextNormalizer.normalize(candidate.title)
            // Исполнитель может быть и в названии ролика («Artist - Song»).
            if (containsWord(candArtist, wanted) || containsWord(candTitle, wanted)) return 1.0
            return similarity(wanted, candArtist)
        }

        private fun durationSimilarity(a: Long?, b: Long?): Double {
            if (a == null || b == null || a <= 0 || b <= 0) return 0.5
            val diff = abs(a - b) / 1000.0
            return when {
                diff <= 2 -> 1.0
                diff <= 5 -> 0.8
                diff <= 10 -> 0.5
                diff <= 15 -> 0.2
                else -> 0.0
            }
        }

        private fun containsWord(text: String, word: String): Boolean =
            word.isNotEmpty() && " $text ".contains(" $word ")

        /** Сходство строк: максимум из совпадения слов и редакционного расстояния. */
        fun similarity(a: String, b: String): Double {
            if (a.isEmpty() || b.isEmpty()) return 0.0
            if (a == b) return 1.0
            val wordsA = a.split(' ').toSet()
            val wordsB = b.split(' ').toSet()
            val jaccard = wordsA.intersect(wordsB).size.toDouble() / wordsA.union(wordsB).size
            val lev = 1.0 - levenshtein(a, b).toDouble() / max(a.length, b.length)
            return max(jaccard, lev)
        }

        private fun levenshtein(a: String, b: String): Int {
            var prev = IntArray(b.length + 1) { it }
            var curr = IntArray(b.length + 1)
            for (i in 1..a.length) {
                curr[0] = i
                for (j in 1..b.length) {
                    val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                    curr[j] = min(min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost)
                }
                val tmp = prev
                prev = curr
                curr = tmp
            }
            return prev[b.length]
        }
    }
}
