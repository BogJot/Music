package dev.bogjot.music.sources.ytm

import dev.bogjot.music.domain.MoodCategory
import dev.bogjot.music.domain.MoodKeywords
import dev.bogjot.music.domain.TextNormalizer
import dev.bogjot.music.sources.api.CatalogItem
import dev.bogjot.music.sources.api.CatalogSearch

/**
 * Настроение исполнителя по подборкам YouTube Music, где он встречается
 * («Мощь Ню-Метал», «Классика для концентрации», «Грустные песни»…).
 */
class ArtistMoods(
    private val catalog: YtmCatalog,
    private val search: CatalogSearch,
) {
    data class Result(val moods: Set<MoodCategory>, val playlistTitles: List<String>)

    /** Бросает исключение при сбое сети; пустой результат — исполнителя не нашли или подборок нет. */
    suspend fun of(artistName: String): Result {
        val wanted = TextNormalizer.normalize(artistName)
        val found = search.searchArtists(artistName)
        val artist = found.firstOrNull { TextNormalizer.normalize(it.title) == wanted } ?: found.firstOrNull()
            ?: return Result(emptySet(), emptyList())
        val page = catalog.artist(artist.id)
        val own = editorialTitles(page)
        val ownMoods = MoodKeywords.pick(MoodKeywords.score(own))
        if (ownMoods.isNotEmpty()) return Result(ownMoods, own)

        // Своих подборок нет (так бывает у многих русских исполнителей) — смотрим на похожих.
        val similar = page.sections.flatMap { it.items }.filter { it.kind == CatalogItem.Kind.ARTIST }.take(SIMILAR)
        val borrowed = similar.flatMap { other ->
            runCatching { editorialTitles(catalog.artist(other.id)) }.getOrDefault(emptyList())
        }.distinct()
        // Чужие подборки — слабый признак: нужно хотя бы два совпадения.
        return Result(MoodKeywords.pick(MoodKeywords.score(borrowed), minHits = 2), own + borrowed)
    }

    /** Подборки редакции YouTube Music (RDCLAK…) и блок «Где встречается». */
    private fun editorialTitles(page: ArtistPage): List<String> = page.sections
        .flatMap { section ->
            val featured = FEATURED.any { it in section.title.lowercase() }
            section.items.filter { item ->
                item.kind == CatalogItem.Kind.PLAYLIST && (featured || item.id.startsWith("RDCLAK"))
            }
        }
        .map { it.title }
        .filterNot { it.startsWith("Presenting") || it.startsWith("Только ") || it.startsWith("This Is") }
        .distinct()

    private companion object {
        val FEATURED = listOf("встречается", "featured")
        const val SIMILAR = 3
    }
}
