package dev.bogjot.music

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import dev.bogjot.music.diagnostics.Diagnostics
import dev.bogjot.music.playback.PlaybackContract
import dev.bogjot.music.player.PlayerConnection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class InputUiState(
    val text: String = "",
    val busy: Boolean = false,
    val message: String? = null,
    val diagnosticsRunning: Boolean = false,
    val diagnosticsResult: String? = null,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val graph = (app as MusicApp).graph
    private val diagnostics = Diagnostics(graph.streamResolver, graph.okHttpClient)

    val player = PlayerConnection(app, viewModelScope)

    private val _input = MutableStateFlow(InputUiState())
    val input: StateFlow<InputUiState> = _input.asStateFlow()

    fun onTextChange(text: String) {
        _input.update { it.copy(text = text) }
    }

    /** Добавить трек по ссылке или ID (из поля ввода или из «Поделиться»). */
    fun add(raw: String = _input.value.text) {
        if (raw.isBlank()) return
        viewModelScope.launch {
            _input.update { it.copy(busy = true, message = "Ищу трек…") }
            try {
                val track = graph.metadataProvider.getTrack(raw)
                player.add(
                    PlaybackContract.buildMediaItem(
                        source = track.ref.url,
                        title = track.title,
                        artist = track.artist,
                        artworkUrl = track.artworkUrl,
                        durationMs = track.durationMs,
                    ),
                )
                _input.update { it.copy(text = "", busy = false, message = "Добавлено: ${track.artist} — ${track.title}") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _input.update { it.copy(busy = false, message = e.message ?: e.javaClass.simpleName) }
            }
        }
    }

    fun runDiagnostics() {
        viewModelScope.launch {
            _input.update { it.copy(diagnosticsRunning = true, diagnosticsResult = null) }
            val result = diagnostics.checkYoutube()
            _input.update { it.copy(diagnosticsRunning = false, diagnosticsResult = result) }
        }
    }

    override fun onCleared() {
        player.release()
    }
}
