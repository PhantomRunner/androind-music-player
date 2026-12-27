package dev.violet.music.feature.sound

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.violet.music.core.data.SettingsRepository
import dev.violet.music.core.model.SoundSettings
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val SAVE_CONFIRMATION_MS = 1_000L

@HiltViewModel
class SoundViewModel @Inject constructor(private val settings: SettingsRepository) : ViewModel() {
    // Holds what the listener just set until storage reports the same value back.
    private val draft = MutableStateFlow<SoundSettings?>(null)
    private val mutableFailed = MutableStateFlow(false)
    val failed = mutableFailed.asStateFlow()

    /** Null until the saved settings are known, so defaults never overwrite them. */
    val state = combine(settings.sound, draft) { saved, edited -> edited ?: saved }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    init {
        viewModelScope.launch {
            // While one write is in progress a moving slider only keeps its latest position.
            draft.filterNotNull().conflate().collect { edited ->
                try {
                    settings.sound(edited)
                    withTimeoutOrNull(SAVE_CONFIRMATION_MS) { settings.sound.first { it == edited } }
                    mutableFailed.value = false
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    mutableFailed.value = true
                }
                draft.compareAndSet(edited, null)
            }
        }
    }

    fun edit(change: (SoundSettings) -> SoundSettings) {
        draft.value = change(draft.value ?: state.value ?: return)
    }
}
