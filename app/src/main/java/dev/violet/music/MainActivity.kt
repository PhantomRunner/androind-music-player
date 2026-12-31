package dev.violet.music

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import dagger.hilt.android.AndroidEntryPoint
import dev.violet.music.core.media.AudioPermission
import dev.violet.music.core.media.observeAudioChanges
import dev.violet.music.core.ui.VioletApp
import dev.violet.music.core.ui.theme.VioletTheme
import dev.violet.music.feature.backup.BackupViewModel
import dev.violet.music.feature.collection.CollectionViewModel
import dev.violet.music.feature.download.DownloadViewModel
import dev.violet.music.feature.library.LibraryViewModel
import dev.violet.music.feature.player.PlayerViewModel
import dev.violet.music.feature.player.LyricsViewModel
import dev.violet.music.feature.search.SearchViewModel
import dev.violet.music.feature.sound.SoundViewModel
import dev.violet.music.feature.update.UpdateViewModel
import dev.violet.music.feature.transfer.PlaylistImportViewModel
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val viewModel: LibraryViewModel by viewModels()
    private val searchViewModel: SearchViewModel by viewModels()
    private val playerViewModel: PlayerViewModel by viewModels()
    private val collectionViewModel: CollectionViewModel by viewModels()
    private val homeViewModel: dev.violet.music.feature.home.HomeViewModel by viewModels()
    private val statsViewModel: dev.violet.music.feature.stats.StatsViewModel by viewModels()
    private val selectionViewModel: dev.violet.music.feature.selection.SelectionViewModel by
        viewModels()
    private val playlistImportViewModel: PlaylistImportViewModel by viewModels()
    private val backupViewModel: BackupViewModel by viewModels()
    private val lyricsViewModel: LyricsViewModel by viewModels()
    private val soundViewModel: SoundViewModel by viewModels()
    private val updateViewModel: UpdateViewModel by viewModels()
    private val downloadViewModel: DownloadViewModel by viewModels()
    private val audioAccess = MutableStateFlow(false)
    private val openRoute = MutableStateFlow<String?>(null)
    private var pendingRequest: LaunchRequest? = null

    @OptIn(FlowPreview::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) accept(intent)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        lifecycleScope.launch {
            audioAccess.collectLatest { granted ->
                if (granted) observeAudioChanges(applicationContext).debounce(650L)
                    .catch {
                        if (it !is SecurityException && it !is IllegalArgumentException) throw it
                    }
                    .collect {
                        lifecycle.currentStateFlow.first { it.isAtLeast(Lifecycle.State.RESUMED) }
                        if (AudioPermission.isGranted(this@MainActivity)) viewModel.reconcileMediaChange()
                    }
            }
        }
        setContent {
            val permissionLauncher =
                rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
                    updateAudioAccess()
                }
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        updateAudioAccess()
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }
            val route by openRoute.collectAsStateWithLifecycle()
            val libraryState by viewModel.uiState.collectAsStateWithLifecycle()
            VioletTheme(libraryState.preferences.theme) {
                VioletApp(
                    viewModel = viewModel,
                    searchViewModel = searchViewModel,
                    playerViewModel = playerViewModel,
                    collectionViewModel = collectionViewModel,
                    homeViewModel = homeViewModel,
                    statsViewModel = statsViewModel,
                    selectionViewModel = selectionViewModel,
                    playlistImportViewModel = playlistImportViewModel,
                    backupViewModel = backupViewModel,
                    lyricsViewModel = lyricsViewModel,
                    soundViewModel = soundViewModel,
                    updateViewModel = updateViewModel,
                    downloadViewModel = downloadViewModel,
                    openRoute = route,
                    onRouteOpened = { openRoute.value = null },
                    onPermission = { permissionLauncher.launch(AudioPermission.name) },
                    onAndroidSettings = {
                        startActivity(
                            Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                "package:$packageName".toUri(),
                            )
                        )
                    },
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        updateViewModel.visible(true)
    }

    override fun onStop() {
        updateViewModel.visible(false)
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        accept(intent)
    }

    private fun accept(intent: Intent?) {
        val fromHistory = intent != null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY != 0
        val request = LaunchRequest.from(intent).takeUnless { fromHistory } ?: return
        when (request) {
            is LaunchRequest.Open -> openRoute.value = request.route
            is LaunchRequest.CheckLink -> {
                downloadViewModel.check(request.text)
                openRoute.value = "downloads"
            }
            else -> pendingRequest = request
        }
        startPending()
    }

    /** Music can only start once audio access exists, which may be after the permission dialog. */
    private fun startPending() {
        if (!AudioPermission.isGranted(this)) return
        when (val request = pendingRequest) {
            LaunchRequest.ShuffleAll -> playerViewModel.play(null, shuffle = true)
            is LaunchRequest.Play -> playerViewModel.playSpoken(request.query)
            is LaunchRequest.Open, is LaunchRequest.CheckLink, null -> return
        }
        pendingRequest = null
    }

    private fun updateAudioAccess() {
        val granted = AudioPermission.isGranted(this)
        viewModel.permissionChecked(granted)
        if (granted && !audioAccess.value) playerViewModel.controller.reconnect()
        audioAccess.value = granted
        startPending()
    }
}
