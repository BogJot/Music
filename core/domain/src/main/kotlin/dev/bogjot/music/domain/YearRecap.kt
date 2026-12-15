package dev.bogjot.music.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.max
import kotlin.math.roundToLong

/** Трек для итогов года (без лишнего из базы). */
data class RecapTrack(
    val id: Long,
    val title: String,
    val artist: String,
    val artworkUrl: String?,
    val durationMs: Long?,
    val moods: Set<MoodCategory> = emptySet(),
)

/** Одно прослушивание: когда, сколько реально звучало (null — не знаем, старые записи) и что. */
data class RecapPlay(val playedAt: Long, val listenedMs: Long?, val track: RecapTrack)

/** Трек, добавленный в коллекцию. */
data class RecapAdded(val addedAt: Long, val track: RecapTrack)

/**
 * Итоги года: сколько музыки, любимые песни и исполнители, самые музыкальные дни.
 * Считаются из журнала прослушиваний ([RecapPlay]).
 */
data class YearRecap(
    val year: Int,
    /** Сколько минут звучала музыка. */
    val minutes: Long,
    /** Сколько раз песни дослушивали хотя бы до [LISTEN_MIN_MS] (пропуски не считаются). */
    val listens: Int,
    val distinctTracks: Int,
    val distinctArtists: Int,
    /** В сколько разных дней что-то слушали. */
    val daysWithMusic: Int,
    /** Самая длинная серия дней подряд с музыкой. */
    val longestStreak: Int,
    val bestDay: DayStat?,
    val topTracks: List<TrackStat>,
    val topArtists: List<ArtistStat>,
    /** Минуты по дням (только дни, когда что-то звучало). */
    val minutesByDay: Map<LocalDate, Long>,
    /** Минуты по месяцам (12 чисел, январь первым). */
    val minutesByMonth: List<Long>,
    /** Минуты по часам суток (24 числа). */
    val minutesByHour: List<Long>,
    val timeOfDay: TimeOfDayStat?,
    val seasons: List<SeasonStat>,
    val topMood: MoodStat?,
    /** Песня, которую больше всего раз включали за один день. */
    val onRepeat: RepeatStat?,
    /** С чего начался музыкальный год. */
    val firstListen: FirstListen?,
    /** Сколько песен добавили в коллекцию за год и какая была первой. */
    val addedCount: Int,
    val firstAdded: FirstListen?,
) {
    data class TrackStat(val track: RecapTrack, val listens: Int, val minutes: Long)
    data class ArtistStat(val name: String, val minutes: Long, val listens: Int, val topTrack: RecapTrack, val trackCount: Int)
    data class DayStat(val date: LocalDate, val minutes: Long)
    data class SeasonStat(val season: Season, val track: RecapTrack, val listens: Int)
    data class MoodStat(val mood: MoodCategory, val share: Float)
    data class RepeatStat(val track: RecapTrack, val times: Int, val date: LocalDate)
    data class FirstListen(val date: LocalDate, val track: RecapTrack)
    data class TimeOfDayStat(val part: DayPart, val share: Float)

    enum class Season(val title: String) { WINTER("Зима"), SPRING("Весна"), SUMMER("Лето"), AUTUMN("Осень") }

    enum class DayPart(val title: String, val hours: IntRange) {
        NIGHT("Ночь", 0..5), MORNING("Утро", 6..11), DAY("День", 12..17), EVENING("Вечер", 18..23),
    }

    /** Есть ли что показывать. */
    val isEmpty: Boolean get() = listens == 0

    /**
     * Три ответа для вопроса «Сколько минут вы провели с музыкой?»: правильный и два похожих.
     * Порядок не меняется от запуска к запуску.
     */
    fun quizOptions(): List<Long> {
        val m = max(minutes, 1)
        fun nice(v: Double): Long {
            val x = v.roundToLong().coerceAtLeast(1)
            // Похожие на настоящие числа: без нулей на конце, если правильный ответ «некруглый».
            return if (x > 100 && x % 10 == 0L) x + 7 else x
        }
        var high = nice(m * 1.4)
        if (high <= m) high = m + max(2, m / 3)
        var low = nice(m * 0.7)
        if (low >= m) low = m - max(2, m / 3)
        // Меньше правильного ответа не придумать (1–2 минуты) — второй вариант тоже больше.
        if (low < 1) low = high + max(3, m / 2)
        val options = listOf(low, m, high).distinct()
        // Правильный ответ — на разных местах в разные годы.
        val shift = year % options.size
        return options.indices.map { options[(it + shift) % options.size] }
    }

    companion object {
        /** Короче — песню пропустили, это не прослушивание. */
        const val LISTEN_MIN_MS = 30_000L
        /** Если не знаем, сколько звучало, а длина песни неизвестна. */
        private const val UNKNOWN_DURATION_MS = 3 * 60_000L
        /** Очень длинные записи (миксы) без точного времени не раздуваем. */
        private const val MAX_GUESS_MS = 10 * 60_000L
        private const val TOP = 10

        /** Сколько звучало это прослушивание (точно или по длине песни). */
        fun effectiveMs(play: RecapPlay): Long =
            play.listenedMs ?: (play.track.durationMs ?: UNKNOWN_DURATION_MS).coerceIn(0, MAX_GUESS_MS)

        fun counts(play: RecapPlay): Boolean = play.listenedMs == null || play.listenedMs >= LISTEN_MIN_MS

        fun compute(year: Int, plays: List<RecapPlay>, added: List<RecapAdded>, zone: ZoneId): YearRecap {
            fun dateOf(t: Long): LocalDate = Instant.ofEpochMilli(t).atZone(zone).toLocalDate()
            val inYear = plays.filter { dateOf(it.playedAt).year == year }.sortedBy { it.playedAt }
            val listened = inYear.filter(::counts)
            val totalMs = inYear.sumOf(::effectiveMs)

            // Песни: по числу прослушиваний, при равенстве — по минутам.
            val byTrack = listened.groupBy { it.track.id }
            val msByTrack = inYear.groupBy { it.track.id }.mapValues { (_, list) -> list.sumOf(::effectiveMs) }
            val topTracks = byTrack.map { (id, list) -> TrackStat(list.last().track, list.size, (msByTrack[id] ?: 0) / 60_000) }
                .sortedWith(compareByDescending<TrackStat> { it.listens }.thenByDescending { msByTrack[it.track.id] ?: 0 })
                .take(TOP)

            // Исполнители: по минутам (первый исполнитель из «A, B feat. C»).
            fun artistKey(a: String) = TextNormalizer.normalize(TextNormalizer.primaryArtist(a))
            val byArtist = inYear.filter { artistKey(it.track.artist).isNotEmpty() }.groupBy { artistKey(it.track.artist) }
            val topArtists = byArtist.map { (_, list) ->
                val trackMs = list.groupBy { it.track.id }.mapValues { (_, l) -> l.sumOf(::effectiveMs) }
                val best = list.first { it.track.id == trackMs.maxBy { e -> e.value }.key }.track
                ArtistStat(
                    name = TextNormalizer.primaryArtist(best.artist).ifBlank { best.artist },
                    minutes = list.sumOf(::effectiveMs) / 60_000,
                    listens = list.count(::counts),
                    topTrack = best,
                    trackCount = trackMs.size,
                ) to list.sumOf(::effectiveMs)
            }.sortedByDescending { it.second }.map { it.first }.take(TOP)

            // Дни.
            val msByDay = inYear.groupBy { dateOf(it.playedAt) }.mapValues { (_, l) -> l.sumOf(::effectiveMs) }
            val days = msByDay.keys.sorted()
            var streak = 0
            var best = 0
            var prev: LocalDate? = null
            for (d in days) {
                streak = if (prev != null && prev.plusDays(1) == d) streak + 1 else 1
                best = max(best, streak)
                prev = d
            }
            val bestDay = msByDay.maxByOrNull { it.value }?.let { DayStat(it.key, it.value / 60_000) }

            val months = LongArray(12)
            val hours = LongArray(24)
            for (p in inYear) {
                val z = Instant.ofEpochMilli(p.playedAt).atZone(zone)
                months[z.monthValue - 1] += effectiveMs(p)
                hours[z.hour] += effectiveMs(p)
            }
            val timeOfDay = if (totalMs > 0) {
                DayPart.entries.map { part -> part to part.hours.sumOf { hours[it] } }
                    .maxBy { it.second }
                    .let { (part, ms) -> TimeOfDayStat(part, ms.toFloat() / totalMs) }
            } else null

            // Сезоны: самая слушаемая песня каждого.
            fun seasonOf(d: LocalDate) = when (d.monthValue) {
                12, 1, 2 -> Season.WINTER
                in 3..5 -> Season.SPRING
                in 6..8 -> Season.SUMMER
                else -> Season.AUTUMN
            }
            // У каждого сезона — своя песня: если любимая уже досталась прошлому сезону, берём следующую.
            val used = HashSet<Long>()
            val seasons = listened.groupBy { seasonOf(dateOf(it.playedAt)) }
                .filter { it.value.size >= MIN_SEASON_LISTENS }
                .toSortedMap(compareBy { it.ordinal })
                .map { (season, list) ->
                    val ranked = list.groupBy { it.track.id }.entries
                        .sortedWith(compareByDescending<Map.Entry<Long, List<RecapPlay>>> { it.value.size }.thenByDescending { e -> e.value.sumOf(::effectiveMs) })
                    val top = ranked.firstOrNull { it.key !in used } ?: ranked.first()
                    used += top.key
                    SeasonStat(season, top.value.last().track, top.value.size)
                }

            // Настроение года: доля минут песен с этим настроением.
            val moodMs = HashMap<MoodCategory, Long>()
            for (p in inYear) for (m in p.track.moods) moodMs[m] = (moodMs[m] ?: 0) + effectiveMs(p)
            val topMood = moodMs.maxByOrNull { it.value }
                ?.takeIf { totalMs > 0 && it.value.toFloat() / totalMs >= MIN_MOOD_SHARE }
                ?.let { MoodStat(it.key, it.value.toFloat() / totalMs) }

            // На повторе: больше всего раз за один день.
            val onRepeat = listened.groupBy { dateOf(it.playedAt) to it.track.id }
                .maxByOrNull { it.value.size }
                ?.takeIf { it.value.size >= MIN_REPEAT }
                ?.let { (key, list) -> RepeatStat(list.last().track, list.size, key.first) }

            val addedInYear = added.filter { dateOf(it.addedAt).year == year }.sortedBy { it.addedAt }

            return YearRecap(
                year = year,
                minutes = totalMs / 60_000,
                listens = listened.size,
                distinctTracks = listened.map { it.track.id }.distinct().size,
                distinctArtists = byArtist.size,
                daysWithMusic = days.size,
                longestStreak = best,
                bestDay = bestDay,
                topTracks = topTracks,
                topArtists = topArtists,
                minutesByDay = msByDay.mapValues { it.value / 60_000 },
                minutesByMonth = months.map { it / 60_000 },
                minutesByHour = hours.map { it / 60_000 },
                timeOfDay = timeOfDay,
                seasons = seasons,
                topMood = topMood,
                onRepeat = onRepeat,
                firstListen = listened.firstOrNull()?.let { FirstListen(dateOf(it.playedAt), it.track) },
                addedCount = addedInYear.size,
                firstAdded = addedInYear.firstOrNull()?.let { FirstListen(dateOf(it.addedAt), it.track) },
            )
        }

        private const val MIN_SEASON_LISTENS = 3
        private const val MIN_REPEAT = 3
        private const val MIN_MOOD_SHARE = 0.15f
    }
}
