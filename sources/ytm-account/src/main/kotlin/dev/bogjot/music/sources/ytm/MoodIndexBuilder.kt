package dev.bogjot.music.sources.ytm

import dev.bogjot.music.domain.MoodCategory
import dev.bogjot.music.domain.MoodIndex
import dev.bogjot.music.sources.api.CatalogItem
import dev.bogjot.music.sources.api.LinkResolver
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * Собирает [MoodIndex] из подборок YouTube Music «Настроения»: для каждого настроения читает
 * его плейлисты и запоминает песни и исполнителей. Делается редко (раз в месяц) и в фоне.
 */
class MoodIndexBuilder(
    private val catalog: YtmCatalog,
    private val playlists: LinkResolver,
) {
    /** [onProgress] (прочитано плейлистов, всего). */
    suspend fun build(
        maxPlaylistsPerMood: Int = 12,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): MoodIndex = coroutineScope {
        val buttons = catalog.moods().flatMap { it.moods }
        // Для каждого нашего настроения — первая подходящая кнопка YouTube Music.
        val plan: Map<MoodCategory, List<CatalogItem>> = MoodCategory.entries.associateWith { cat ->
            val mood = buttons.firstOrNull { cat.matches(it.title) } ?: return@associateWith emptyList()
            runCatching { catalog.moodPlaylists(mood) }.getOrDefault(emptyList())
                .flatMap { it.items }
                .filter { it.kind == CatalogItem.Kind.PLAYLIST }
                .distinctBy { it.id }
                .take(maxPlaylistsPerMood)
        }
        val total = plan.values.sumOf { it.size }
        var done = 0
        onProgress(0, total)

        val gate = Semaphore(3)
        val videoIds = mutableMapOf<MoodCategory, MutableSet<String>>()
        val artists = mutableMapOf<MoodCategory, MutableMap<String, Int>>()
        plan.flatMap { (cat, items) -> items.map { cat to it } }
            .map { (cat, item) ->
                async {
                    val tracks = gate.withPermit {
                        try {
                            playlists.resolveLink(item.url).tracks
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            emptyList()
                        }
                    }
                    synchronized(videoIds) {
                        val ids = videoIds.getOrPut(cat) { mutableSetOf() }
                        val counts = artists.getOrPut(cat) { mutableMapOf() }
                        tracks.forEach { t ->
                            ids += t.origin.id
                            MoodIndex.artistKeys(t.artist).forEach { counts[it] = (counts[it] ?: 0) + 1 }
                        }
                        done++
                        onProgress(done, total)
                    }
                }
            }.awaitAll()

        MoodIndex(videoIds, artists, System.currentTimeMillis())
    }
}
