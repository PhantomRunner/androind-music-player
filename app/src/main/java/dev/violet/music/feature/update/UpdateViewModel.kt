package dev.violet.music.feature.update

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.violet.music.core.data.SettingsRepository
import dev.violet.music.core.update.AppUpdater
import dev.violet.music.core.update.UpdateRequest
import dev.violet.music.core.update.UpdateStep
import javax.inject.Inject
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class UpdateViewModel @Inject constructor(
    private val updater: AppUpdater,
    settings: SettingsRepository,
) : ViewModel() {
    val state = updater.state
    val automatic = settings.autoUpdate.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), true)

    init {
        viewModelScope.launch { updater.start() }
    }

    fun visible(value: Boolean) {
        updater.appVisible = value
    }

    fun automatic(enabled: Boolean) {
        viewModelScope.launch { updater.automatic(enabled) }
    }

    fun checkOrInstall() {
        val ready = state.value.step == UpdateStep.READY
        viewModelScope.launch { updater.update(if (ready) UpdateRequest.INSTALL else UpdateRequest.CHECK) }
    }
}
