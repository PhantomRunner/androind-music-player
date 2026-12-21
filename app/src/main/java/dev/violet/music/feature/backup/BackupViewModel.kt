package dev.violet.music.feature.backup

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.violet.music.core.backup.BackupPreview
import dev.violet.music.core.backup.CollectionBackupRepository
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

enum class BackupMessage { SAVED, RESTORED, READ_FAILED, SAVE_FAILED, RESTORE_FAILED }

data class BackupUiState(
    val busy: Boolean = false,
    val preview: BackupPreview? = null,
    val message: BackupMessage? = null,
)

@HiltViewModel
class BackupViewModel @Inject constructor(private val repository: CollectionBackupRepository) : ViewModel() {
    private val mutableState = MutableStateFlow(BackupUiState())
    val state = mutableState.asStateFlow()

    fun export(uri: Uri) = perform(BackupMessage.SAVE_FAILED) {
        repository.export(uri)
        BackupUiState(message = BackupMessage.SAVED)
    }

    fun preview(uri: Uri) = perform(BackupMessage.READ_FAILED) {
        BackupUiState(preview = repository.preview(uri))
    }

    fun restore() {
        val preview = mutableState.value.preview ?: return
        perform(BackupMessage.RESTORE_FAILED) {
            repository.restore(preview)
            BackupUiState(message = BackupMessage.RESTORED)
        }
    }

    fun dismissPreview() {
        if (!mutableState.value.busy) mutableState.value = BackupUiState()
    }

    private fun perform(error: BackupMessage, action: suspend () -> BackupUiState) {
        if (mutableState.value.busy) return
        val previous = mutableState.value
        mutableState.value = previous.copy(busy = true, message = null)
        viewModelScope.launch {
            try {
                mutableState.value = action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutableState.value = previous.copy(busy = false, message = error)
            }
        }
    }
}
