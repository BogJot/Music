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
        val titles = page.sections
            .flatMap { section ->
                val featured = FEATURED.any { it in section.title.lowercase() }
                section.items.filter { item ->
                    item.kind == CatalogItem.Kind.PLAYLIST &&
                        // Подборки редакции YouTube Music (RDCLAK…) или блок «Где встречается».
                        (featured || item.id.startsWith("RDCLAK"))
                }
            }
            .map { it.title }
            .distinct()
        return Result(MoodKeywords.pick(MoodKeywords.score(titles)), titles)
    }

    private companion object {
        val FEATURED = listOf("встречается", "featured")
    }
}
