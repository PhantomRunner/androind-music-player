package dev.violet.music.feature.player

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.violet.music.core.data.LocalLyricsRepository
import dev.violet.music.core.model.LocalLyrics
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val PENDING_TRACK = "lyrics.picker.track"

internal data class LyricsUiState(
    val trackId: String? = null,
    val lyrics: LocalLyrics? = null,
    /** Read from the audio file itself, so there is no linked copy to remove. */
    val embedded: Boolean = false,
    val loading: Boolean = false,
    val saving: Boolean = false,
    val error: Boolean = false,
)

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class LyricsViewModel @Inject constructor(
    private val repository: LocalLyricsRepository,
    private val savedState: SavedStateHandle,
) : ViewModel() {
    private val currentTrack = MutableStateFlow<String?>(null)
    private val revision = MutableStateFlow(0)
    private data class Edit(val trackId: String, val saving: Boolean, val failed: Boolean = false)
    private val edit = MutableStateFlow<Edit?>(null)
    private val documents = combine(currentTrack, revision) { track, _ -> track }.flatMapLatest { track ->
        if (track == null) flowOf(LyricsUiState())
        else flow {
            emit(LyricsUiState(track, loading = true))
            val found = repository.load(track)
            emit(LyricsUiState(track, found?.lyrics, embedded = found?.embedded == true))
        }.catch { emit(LyricsUiState(track, error = true)) }
    }
    internal val state = combine(documents, edit) { doc, operation ->
        doc.copy(
            saving = operation?.saving == true,
            error = doc.error || (operation?.trackId == doc.trackId && operation?.failed == true),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LyricsUiState())

    internal fun show(trackId: String?) {
        currentTrack.value = trackId
    }

    internal fun pickFor(trackId: String) {
        savedState[PENDING_TRACK] = trackId
    }

    internal fun picked(uri: Uri?) {
        val trackId = savedState.remove<String>(PENDING_TRACK)
        if (uri != null && trackId != null) change(trackId) { repository.save(trackId, uri) }
    }

    internal fun remove(trackId: String) = change(trackId) { repository.remove(trackId) }

    private fun change(trackId: String, action: suspend () -> Unit) {
        if (edit.value?.saving == true) return
        edit.value = Edit(trackId, saving = true)
        viewModelScope.launch {
            try {
                action()
                revision.update { it + 1 }
                edit.value = null
            } catch (cancelled: CancellationException) {
                edit.value = null
                throw cancelled
            } catch (_: Exception) {
                edit.value = Edit(trackId, saving = false, failed = true)
            }
        }
    }
}
