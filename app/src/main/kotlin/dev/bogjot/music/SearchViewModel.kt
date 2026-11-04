package dev.bogjot.music

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.bogjot.music.sources.api.RemoteTrack
import dev.bogjot.music.sources.api.SearchSource
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class SearchUiState(
    val query: String = "",
    val source: SearchSource = SearchSource.YOUTUBE_MUSIC,
    val loading: Boolean = false,
    val results: List<RemoteTrack> = emptyList(),
    val error: String? = null,
    val searched: Boolean = false,
)

/** Поиск музыки в YouTube Music, YouTube и SoundCloud. */
class SearchViewModel(app: Application) : AndroidViewModel(app) {

    private val search = (app as MusicApp).graph.searchProvider

    private val _state = MutableStateFlow(SearchUiState())
    val state: StateFlow<SearchUiState> = _state.asStateFlow()

    private var job: Job? = null

    fun onQueryChange(query: String) = _state.update { it.copy(query = query) }

    fun setSource(source: SearchSource) {
        if (source == _state.value.source) return
        _state.update { it.copy(source = source) }
        if (_state.value.query.isNotBlank()) search()
    }

    fun search() {
        val query = _state.value.query.trim()
        if (query.isEmpty()) return
        val source = _state.value.source
        job?.cancel()
        job = viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null) }
            try {
                val results = search.search(query, source)
                _state.update { it.copy(loading = false, results = results, searched = true) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _state.update {
                    it.copy(loading = false, results = emptyList(), searched = true, error = e.message ?: "Ошибка поиска")
                }
            }
        }
    }
}
