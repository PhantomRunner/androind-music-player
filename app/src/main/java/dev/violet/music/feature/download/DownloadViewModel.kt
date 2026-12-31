package dev.violet.music.feature.download

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.violet.music.core.data.SettingsRepository
import dev.violet.music.core.download.DownloadException
import dev.violet.music.core.download.DownloadProblem
import dev.violet.music.core.download.Downloader
import dev.violet.music.core.download.LinkPreview
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

private const val PROGRESS_EVERY_MS = 700L

data class LinkUiState(
    val text: String = "",
    val checking: Boolean = false,
    val preview: LinkPreview? = null,
    val problem: DownloadProblem? = null,
)

@HiltViewModel
class DownloadViewModel @Inject constructor(
    private val downloader: Downloader,
    settings: SettingsRepository,
) : ViewModel() {
    private val mutableLink = MutableStateFlow(LinkUiState())
    val link = mutableLink.asStateFlow()
    val downloads = downloader.downloads
    val wifiOnly = settings.wifiOnlyDownloads.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)
    private var check: Job? = null
    private var saving: Job? = null

    init {
        // Android may have finished something while the app was closed.
        viewModelScope.launch { refreshQuietly() }
    }

    fun edit(text: String) {
        check?.cancel()
        mutableLink.value = LinkUiState(text)
    }

    fun check(text: String = link.value.text) {
        check?.cancel()
        mutableLink.value = LinkUiState(text.trim(), checking = true)
        check = viewModelScope.launch {
            mutableLink.value = try {
                LinkUiState(text.trim(), preview = downloader.inspect(text))
            } catch (error: DownloadException) {
                LinkUiState(text.trim(), problem = error.problem)
            }
        }
    }

    fun download() {
        val preview = link.value.preview ?: return
        mutableLink.value = LinkUiState()
        perform { downloader.start(preview) }
    }

    fun retry(key: String) = perform { downloader.retry(key) }

    fun remove(key: String) = perform { downloader.remove(key) }

    fun forgetFinished() = perform { downloader.forgetFinished() }

    fun wifiOnly(enabled: Boolean) = perform { downloader.wifiOnly(enabled) }

    /** Keeps the progress on the screen current until cancelled. */
    suspend fun watch() {
        while (true) {
            downloads.first { all -> all.any { it.loading } }
            refreshQuietly()
            delay(PROGRESS_EVERY_MS)
        }
    }

    /** The job that Android starts does the same. Whoever comes second finds nothing left to save. */
    private suspend fun refreshQuietly() {
        val arrived = try {
            downloader.refresh()
        } catch (_: DownloadException) {
            // Android may answer the next time.
            return
        }
        if (arrived && saving?.isActive != true) saving = perform { downloader.save() }
    }

    private fun perform(action: suspend () -> Unit) = viewModelScope.launch {
        try {
            action()
        } catch (error: DownloadException) {
            mutableLink.update { it.copy(problem = error.problem) }
        }
    }
}
