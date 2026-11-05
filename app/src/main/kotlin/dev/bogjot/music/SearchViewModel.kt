package dev.bogjot.music

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.bogjot.music.sources.api.CatalogItem
import dev.bogjot.music.sources.api.RemoteTrack
import dev.bogjot.music.sources.api.SearchSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Вкладки поиска. */
enum class SearchTab(val title: String) {
    SONGS("Песни"),
    ARTISTS("Исполнители"),
    ALBUMS("Альбомы"),
    YOUTUBE("YouTube"),
    SOUNDCLOUD("SoundCloud"),
}

data class SearchUiState(
    val query: String = "",
    val tab: SearchTab = SearchTab.SONGS,
    val loading: Boolean = false,
    val tracks: List<RemoteTrack> = emptyList(),
    val items: List<CatalogItem> = emptyList(),
    val error: String? = null,
    /** Запрос, по которому показаны результаты (null — ещё не искали). */
    val searchedQuery: String? = null,
    val suggestions: List<String> = emptyList(),
    val history: List<String> = emptyList(),
) {
    val searched: Boolean get() = searchedQuery != null

    /** Пользователь печатает новый запрос — показываем подсказки и историю вместо результатов. */
    val typing: Boolean get() = searchedQuery == null || query.trim() != searchedQuery
}

/** Поиск: песни, исполнители и альбомы YouTube Music, ролики YouTube, SoundCloud. История и подсказки. */
class SearchViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = (app as MusicApp).graph
    private val search = graph.searchProvider
    private val catalog = graph.catalogSearch
    private val prefs = app.getSharedPreferences("search", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(SearchUiState(history = loadHistory()))
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var job: Job? = null
    private var suggestJob: Job? = null

    fun onQueryChange(query: String) {
        _state.update { it.copy(query = query) }
        suggestJob?.cancel()
        if (query.isBlank()) {
            _state.update { it.copy(suggestions = emptyList()) }
            return
        }
        // Подсказки — с небольшой паузой, чтобы не спрашивать на каждую букву.
        suggestJob = viewModelScope.launch {
            delay(250)
            val list = runCatching { catalog.suggestions(query.trim()) }.getOrDefault(emptyList())
            if (_state.value.query == query) _state.update { it.copy(suggestions = list) }
        }
    }

    fun setTab(tab: SearchTab) {
        if (tab == _state.value.tab) return
        _state.update { it.copy(tab = tab) }
        _state.value.searchedQuery?.let { search(it) }
    }

    fun search(text: String = _state.value.query) {
        val query = text.trim()
        if (query.isEmpty()) return
        val tab = _state.value.tab
        suggestJob?.cancel()
        addToHistory(query)
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(query = query, searchedQuery = query, loading = true, error = null, suggestions = emptyList()) }
            try {
                var tracks = emptyList<RemoteTrack>()
                var items = emptyList<CatalogItem>()
                when (tab) {
                    SearchTab.SONGS -> tracks = search.search(query, SearchSource.YOUTUBE_MUSIC)
                    SearchTab.YOUTUBE -> tracks = search.search(query, SearchSource.YOUTUBE)
                    SearchTab.SOUNDCLOUD -> tracks = search.search(query, SearchSource.SOUNDCLOUD)
                    SearchTab.ARTISTS -> items = catalog.searchArtists(query)
                    SearchTab.ALBUMS -> items = catalog.searchAlbums(query)
                }
                _state.update { it.copy(loading = false, tracks = tracks, items = items) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(loading = false, tracks = emptyList(), items = emptyList(), error = e.message ?: "Ошибка поиска")
                }
            }
        }
    }

    // ---------- История ----------

    fun removeFromHistory(query: String) = saveHistory(_state.value.history - query)

    fun clearHistory() = saveHistory(emptyList())

    private fun addToHistory(query: String) =
        saveHistory((listOf(query) + _state.value.history.filterNot { it.equals(query, ignoreCase = true) }).take(MAX_HISTORY))

    private fun saveHistory(list: List<String>) {
        prefs.edit().putString(KEY_HISTORY, list.joinToString("\n")).apply()
        _state.update { it.copy(history = list) }
    }

    private fun loadHistory(): List<String> =
        prefs.getString(KEY_HISTORY, null)?.split('\n')?.filter { it.isNotBlank() } ?: emptyList()

    private companion object {
        const val KEY_HISTORY = "history"
        const val MAX_HISTORY = 20
    }
}
