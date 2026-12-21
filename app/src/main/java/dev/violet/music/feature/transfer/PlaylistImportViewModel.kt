package dev.violet.music.feature.transfer

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.violet.music.R
import dev.violet.music.core.data.TrackRelinkRepository
import dev.violet.music.core.model.PlaylistEntry
import dev.violet.music.core.transfer.ImportCandidate
import dev.violet.music.core.transfer.ImportMatch
import dev.violet.music.core.transfer.PlaylistImportPreview
import dev.violet.music.core.transfer.PlaylistImportRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class PlaylistImportUiState(
    val preview: List<PlaylistImportPreview> = emptyList(),
    val completed: List<Pair<String, String>> = emptyList(),
    val reading: Boolean = false,
    val saving: Boolean = false,
    val error: Int? = null,
)

data class ReconnectTrackUiState(
    val playlistId: String,
    val entry: PlaylistEntry,
    val query: String,
    val candidates: List<ImportCandidate> = emptyList(),
    val loading: Boolean = false,
    val saving: Boolean = false,
    val error: Boolean = false,
    val selected: ImportCandidate? = null,
)

data class RetryMatchesUiState(val playlistId: String, val loading: Boolean, val matched: Int? = null)

@HiltViewModel
class PlaylistImportViewModel @Inject constructor(
    private val repository: PlaylistImportRepository,
    private val relink: TrackRelinkRepository,
) : ViewModel() {
    private val importState = MutableStateFlow(PlaylistImportUiState())
    val uiState = importState.asStateFlow()

    private val reconnect = MutableStateFlow<ReconnectTrackUiState?>(null)
    val reconnectState = reconnect.asStateFlow()

    private val retryMatches = MutableStateFlow<RetryMatchesUiState?>(null)
    val retryMatchesState = retryMatches.asStateFlow()

    private var importWork: Job? = null
    private var lookup: Job? = null

    fun unlinkedEntryCount(playlistId: String) = repository.unlinkedEntryCount(playlistId)

    fun retryMatches(playlistId: String) {
        if (retryMatches.value?.loading == true) return
        retryMatches.value = RetryMatchesUiState(playlistId, loading = true)
        viewModelScope.launch {
            try {
                val count = repository.matchMissingEntries(playlistId)
                retryMatches.value = RetryMatchesUiState(playlistId, loading = false, matched = count)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                retryMatches.value = RetryMatchesUiState(playlistId, loading = false)
            }
        }
    }

    fun open(files: List<Uri>) {
        if (files.isEmpty() || importState.value.saving) return
        importWork?.cancel()
        importState.value = PlaylistImportUiState(reading = true)
        importWork = viewModelScope.launch {
            try {
                importState.value = PlaylistImportUiState(preview = repository.readPreview(files))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                importState.value = PlaylistImportUiState(error = R.string.transfer_open_error)
            }
        }
    }

    fun choose(playlist: Int, position: Int, candidate: ImportCandidate?) {
        importState.update { state ->
            if (state.saving) return@update state
            val preview = state.preview.getOrNull(playlist) ?: return@update state
            val options = preview.matches.getOrNull(position) as? ImportMatch.Review ?: return@update state
            if (candidate != null && candidate !in options.candidates) return@update state
            val chosen = if (candidate == null) preview.selections - position
            else preview.selections + (position to candidate)
            state.copy(preview = state.preview.mapIndexed { index, item ->
                if (index == playlist) item.copy(selections = chosen) else item
            })
        }
    }

    fun confirm() {
        val state = importState.value
        if (state.preview.isEmpty() || state.saving || state.reading || state.completed.isNotEmpty()) return
        importState.value = state.copy(saving = true, error = null)
        importWork = viewModelScope.launch {
            try {
                val ids = repository.commit(state.preview)
                val saved = ids.zip(state.preview.map { it.playlist.name }).distinctBy { it.first }
                importState.value = state.copy(completed = saved, saving = false, error = null)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                importState.value = state.copy(saving = false, error = R.string.transfer_save_error)
            }
        }
    }

    fun reset() {
        if (importState.value.saving) return
        importWork?.cancel()
        importState.value = PlaylistImportUiState()
    }

    fun openReconnect(playlistId: String, entry: PlaylistEntry) {
        reconnect.value = ReconnectTrackUiState(playlistId, entry, entry.track.title)
        updateReconnectQuery(entry.track.title, immediate = true)
    }

    fun updateReconnectQuery(query: String, immediate: Boolean = false) {
        val current = reconnect.value ?: return
        if (current.saving) return
        lookup?.cancel()
        reconnect.value = current.copy(query = query, loading = true, error = false, candidates = emptyList(), selected = null)
        lookup = viewModelScope.launch {
            if (!immediate) delay(250)
            try {
                val candidates = repository.reconnectCandidates(query)
                reconnect.update {
                    it?.takeIf { active -> active.entry.id == current.entry.id && active.query == query }
                        ?.copy(candidates = candidates, loading = false) ?: it
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                reconnect.update { it?.copy(loading = false, error = true) }
            }
        }
    }

    fun selectReconnect(candidate: ImportCandidate) {
        reconnect.update { state ->
            if (state == null || state.saving || candidate !in state.candidates) state
            else state.copy(selected = candidate, error = false)
        }
    }

    fun confirmReconnect() {
        val state = reconnect.value ?: return
        val candidate = state.selected ?: return
        if (state.saving) return
        reconnect.value = state.copy(saving = true)
        viewModelScope.launch {
            try {
                if (state.entry.isUnlinked) {
                    check(repository.reconnect(state.playlistId, state.entry.id, candidate.id))
                } else {
                    relink.relink(state.entry.track.id, candidate.id)
                }
                reconnect.value = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                reconnect.value = state.copy(saving = false, error = true)
            }
        }
    }

    fun closeReconnect() {
        if (reconnect.value?.saving == true) return
        lookup?.cancel()
        reconnect.value = null
    }
}
