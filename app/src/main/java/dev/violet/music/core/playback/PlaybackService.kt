package dev.violet.music.core.playback

import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.core.content.IntentCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import com.google.common.util.concurrent.ListenableFuture
import dagger.hilt.android.AndroidEntryPoint
import dev.violet.music.MainActivity
import dev.violet.music.core.data.HistoryRepository
import dev.violet.music.core.data.SettingsRepository
import dev.violet.music.core.media.AudioPermission
import java.io.FileNotFoundException
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

private const val MEDIA_BUTTON_RESTORE_TIMEOUT_MS = 3_000L

@AndroidEntryPoint
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {
    @Inject lateinit var resolver: LocalPlayableSourceResolver
    @Inject lateinit var history: HistoryRepository
    @Inject lateinit var settings: SettingsRepository
    @Inject lateinit var radio: dev.violet.music.core.data.LocalRadioRepository
    @Inject lateinit var checkpointStore: PlaybackCheckpointStore
    private var recorder: PlaybackHistoryRecorder? = null
    private var checkpointRecorder: PlaybackCheckpointRecorder? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var session: MediaSession? = null
    private val failedIds = mutableSetOf<String>()
    private var queueRevision = 0L
    private lateinit var automation: PlaybackAutomation
    private var restoreJob: Job? = null
    private var attemptedPausedRestore = false
    private var resumedShuffle: PreparedPlaybackQueue? = null

    override fun onCreate() {
        super.onCreate()
        var normalizeLoudness = false
        val transitionState = SoftTransitionState()
        val player =
            ExoPlayer.Builder(this, SoftTransitionRenderersFactory(this, transitionState)).build().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                        .build(),
                    true,
                )
                setHandleAudioBecomingNoisy(true)
                setWakeMode(C.WAKE_MODE_LOCAL)
                addListener(
                    object : Player.Listener {
                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            volume = if (normalizeLoudness) mediaItem.replayGain() else 1f
                        }

                        override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                            val resumed = resumedShuffle ?: return
                            val order = resumed.shuffleOrder ?: return
                            if (mediaItemCount == resumed.items.size &&
                                getMediaItemAt(0).occurrenceId() == resumed.items.first().occurrenceId()) {
                                resumedShuffle = null
                                setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order.toIntArray(), System.nanoTime()))
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            currentMediaItem?.mediaId?.let(failedIds::add)
                            if (currentTimeline.isEmpty || currentMediaItemIndex == C.INDEX_UNSET) {
                                pause()
                                return
                            }
                            // Never loop forever over an unreadable queue, including repeat-all.
                            val recoveryRepeat =
                                if (repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF
                                else repeatMode
                            var candidate =
                                currentTimeline.getNextWindowIndex(
                                    currentMediaItemIndex,
                                    recoveryRepeat,
                                    shuffleModeEnabled,
                                )
                            val checked = mutableSetOf<Int>()
                            while (candidate != C.INDEX_UNSET && checked.add(candidate)) {
                                if (getMediaItemAt(candidate).mediaId !in failedIds) {
                                    seekToDefaultPosition(candidate)
                                    prepare()
                                    return
                                }
                                candidate =
                                    currentTimeline.getNextWindowIndex(
                                        candidate,
                                        recoveryRepeat,
                                        shuffleModeEnabled,
                                    )
                            }
                            pause()
                        }
                    }
                )
            }
        automation = PlaybackAutomation(player, scope, resolver, radio) { session?.setSessionExtras(it) }
        player.addListener(automation)
        scope.launch {
            settings.preferences.map { it.autoplay }.distinctUntilChanged().collect(automation::setAutoplay)
        }
        val transitions = SoftTransitionController(player, transitionState)
        player.addListener(transitions)
        scope.launch { settings.softTransitionsEnabled.collect(transitions::setEnabled) }
        scope.launch {
            settings.preferences.map { it.normalizeLoudness }.distinctUntilChanged().collect { enabled ->
                normalizeLoudness = enabled
                player.volume = if (enabled) player.currentMediaItem.replayGain() else 1f
            }
        }
        val historyRecorder =
            PlaybackHistoryRecorder(player, this, history, scope).also { recorder = it }
        checkpointRecorder = PlaybackCheckpointRecorder(player, checkpointStore, scope)
        val queue = ServiceQueue(player, resolver, historyRecorder)
        val preparation = PlaybackQueuePreparation(resolver)
        fun restorePausedQueue() {
            if (attemptedPausedRestore || player.mediaItemCount != 0 || !AudioPermission.isGranted(this)) return
            attemptedPausedRestore = true
            val revision = queueRevision
            restoreJob = scope.launch {
                try {
                    val saved = checkpointStore.read() ?: return@launch
                    val prepared = preparation.restore(saved)
                    if (revision != queueRevision || player.mediaItemCount != 0) return@launch
                    player.repeatMode = saved.repeat.playerValue
                    installQueue(player, prepared, play = false)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    attemptedPausedRestore = false
                }
            }
        }
        val activity =
            PendingIntent.getActivity(
                this,
                0,
                Intent(this, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        session =
            MediaSession.Builder(this, player)
                .setSessionActivity(activity)
                .setCallback(
                    object : MediaSession.Callback {
                        override fun onConnect(
                            mediaSession: MediaSession,
                            controller: MediaSession.ControllerInfo,
                        ): MediaSession.ConnectionResult =
                            MediaSession.ConnectionResult.AcceptedResultBuilder(mediaSession)
                                .setAvailableSessionCommands(
                                    MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                                        .buildUpon()
                                        .apply {
                                            if (isOwnController(controller))
                                                add(QueueCommand)
                                        }
                                        .build()
                                )
                                .build()

                        override fun onPostConnect(
                            mediaSession: MediaSession,
                            controller: MediaSession.ControllerInfo,
                        ) {
                            if (isOwnController(controller)) restorePausedQueue()
                        }

                        override fun onCustomCommand(
                            mediaSession: MediaSession,
                            controller: MediaSession.ControllerInfo,
                            customCommand: SessionCommand,
                            args: Bundle,
                        ): ListenableFuture<SessionResult> =
                            scope.future {
                                if (
                                    !isOwnController(controller) ||
                                        customCommand.customAction != QUEUE_ACTION
                                )
                                    return@future SessionResult(
                                        SessionError.ERROR_PERMISSION_DENIED
                                    )
                                try {
                                    when (args.getString("operation")) {
                                        "timer" -> automation.setTimer(args.getString("id")?.toIntOrNull())
                                        "start" -> startQueue(player, preparation, args)
                                        "restore" -> {
                                            restorePausedQueue()
                                            SessionResult(SessionResult.RESULT_SUCCESS)
                                        }
                                        else -> queue.execute(args)
                                    }
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: SecurityException) {
                                    SessionResult(SessionError.ERROR_PERMISSION_DENIED)
                                } catch (_: FileNotFoundException) {
                                    SessionResult(SessionError.ERROR_IO)
                                } catch (_: Exception) {
                                    SessionResult(SessionError.ERROR_UNKNOWN)
                                }
                            }

                        override fun onPlaybackResumption(
                            mediaSession: MediaSession,
                            controller: MediaSession.ControllerInfo,
                        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
                            scope.future {
                                val revision = beginQueueRequest()
                                val saved = checkpointStore.read() ?: throw UnsupportedOperationException()
                                val restored = preparation.restore(saved)
                                if (revision != queueRevision || player.mediaItemCount != 0) throw CancellationException()
                                player.repeatMode = saved.repeat.playerValue
                                player.shuffleModeEnabled = restored.shuffleOrder != null
                                resumedShuffle = restored.takeIf { it.shuffleOrder != null }
                                failedIds.clear()
                                MediaSession.MediaItemsWithStartPosition(
                                    restored.items, restored.startIndex, restored.positionMs,
                                )
                            }

                        override fun onAddMediaItems(
                            mediaSession: MediaSession,
                            controller: MediaSession.ControllerInfo,
                            mediaItems: List<MediaItem>,
                        ): ListenableFuture<List<MediaItem>> =
                            scope.future {
                                beginQueueRequest()
                                val resolved =
                                    resolver.resolve(mediaItems.map { it.mediaId }).map {
                                        it.withOccurrence()
                                    }
                                failedIds.clear()
                                resolved
                            }
                    }
                )
                .build()
    }

    private fun finishPreparation() {
        automation.preparing = false
        checkpointRecorder?.deferUpdates = false
    }

    private fun beginQueueRequest(): Long {
        finishPreparation()
        restoreJob?.cancel()
        resumedShuffle = null
        return ++queueRevision
    }

    private suspend fun startQueue(
        player: ExoPlayer,
        preparation: PlaybackQueuePreparation,
        args: Bundle,
    ): SessionResult {
        val request = QueueStartRequests.take(args.getString("token"))
            ?: return SessionResult(SessionError.ERROR_BAD_VALUE)
        if (request.isCancelled) return SessionResult(SessionError.ERROR_INVALID_STATE)
        val revision = beginQueueRequest()
        val prepared = try {
            preparation.play(player, request, valid = { !request.isCancelled && revision == queueRevision }) {
                failedIds.clear()
                if (request.ids.size >= LARGE_QUEUE_SIZE) {
                    automation.preparing = true
                    checkpointRecorder?.deferUpdates = true
                }
            } ?: return SessionResult(SessionError.ERROR_INVALID_STATE)
        } finally {
            if (revision == queueRevision) finishPreparation()
        }
        return SessionResult(
            SessionResult.RESULT_SUCCESS,
            Bundle().apply { putInt("skipped", prepared.skipped) },
        )
    }

    private fun isOwnController(controller: MediaSession.ControllerInfo): Boolean =
        controller.uid == applicationInfo.uid && controller.packageName == packageName

    private fun installQueue(player: ExoPlayer, queue: PreparedPlaybackQueue, play: Boolean) {
        failedIds.clear()
        if (!play) player.pause()
        player.shuffleModeEnabled = queue.shuffleOrder != null
        player.setMediaItems(queue.items, queue.startIndex, queue.positionMs)
        queue.shuffleOrder?.let { order ->
            player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(order.toIntArray(), System.nanoTime()))
        }
        player.prepare()
        if (play) player.play()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action != Intent.ACTION_MEDIA_BUTTON) {
            return super.onStartCommand(intent, flags, startId)
        }
        val forwardedByReceiver = PlaybackMediaButtonReceiver.accepts(intent)
        if (!forwardedByReceiver && intent.data != null) {
            return super.onStartCommand(intent, flags, startId)
        }
        super.onStartCommand(null, flags, startId)
        val currentSession = session
        val key = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_KEY_EVENT, KeyEvent::class.java)
        // Cold button events are dispatched before a trusted media controller is connected.
        if (currentSession == null || key == null || !forwardedByReceiver) {
            if (currentSession?.player?.isPlaying != true) stopSelfResult(startId)
            return START_NOT_STICKY
        }
        if (!isSessionAdded(currentSession)) addSession(currentSession)
        val player = currentSession.player as ExoPlayer
        if (player.mediaItemCount == 0) {
            restoreFromMediaButton(player, startId)
        } else if (player.playWhenReady && key.keyCode != KeyEvent.KEYCODE_MEDIA_PLAY) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            if (player.playbackState == Player.STATE_IDLE) player.prepare()
            player.play()
        }
        return START_NOT_STICKY
    }

    private fun restoreFromMediaButton(player: ExoPlayer, startId: Int) {
        val revision = beginQueueRequest()
        scope.launch {
            var started = false
            try {
                // A cold foreground service must start playback promptly or stop itself.
                val (saved, queue) = withTimeoutOrNull(MEDIA_BUTTON_RESTORE_TIMEOUT_MS) {
                    val checkpoint = checkpointStore.read() ?: return@withTimeoutOrNull null
                    checkpoint to PlaybackQueuePreparation(resolver).restore(checkpoint)
                } ?: return@launch
                if (revision != queueRevision || player.mediaItemCount != 0) return@launch
                player.repeatMode = saved.repeat.playerValue
                installQueue(player, queue, play = true)
                started = true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the checkpoint for the next time the audio becomes available.
            } finally {
                if (!started && player.mediaItemCount == 0) stopSelfResult(startId)
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? =
        session.takeIf { isOwnController(controllerInfo) || controllerInfo.isTrusted }

    override fun onDestroy() {
        checkpointRecorder?.close()
        recorder?.close()
        scope.cancel()
        session?.run {
            player.release()
            release()
        }
        session = null
        super.onDestroy()
    }
}

private val RepeatMode.playerValue: Int
    get() = when (this) {
        RepeatMode.OFF -> Player.REPEAT_MODE_OFF
        RepeatMode.ALL -> Player.REPEAT_MODE_ALL
        RepeatMode.ONE -> Player.REPEAT_MODE_ONE
    }

private fun MediaItem?.replayGain(): Float {
    val tags = this?.mediaMetadata?.extras ?: return 1f
    return replayGainVolume(
        tags.getDouble(REPLAY_GAIN_DB, Double.NaN),
        tags.getDouble(REPLAY_GAIN_PEAK, Double.NaN),
    )
}
