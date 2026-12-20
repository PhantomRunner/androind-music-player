package dev.violet.music.core.playback

import android.os.Bundle
import android.os.SystemClock
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import androidx.media3.session.SessionError
import androidx.media3.session.SessionResult
import dev.violet.music.core.data.LocalRadioRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal const val SLEEP_DEADLINE = "sleep.deadline"
internal const val SLEEP_AFTER_TRACK = "sleep.afterTrack"
val sleepIntervals = listOf(5, 10, 15, 30, 45, 60)

/** Service-owned so neither closing the Activity nor reconnecting resets a running timer. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class PlaybackAutomation(
    private val player: ExoPlayer,
    private val scope: CoroutineScope,
    private val resolver: LocalPlayableSourceResolver,
    private val radio: LocalRadioRepository,
    private val publish: (Bundle) -> Unit,
) : Player.Listener {
    private var deadline = 0L
    private var stopAt: String? = null
    private var timer: Job? = null
    private var nextBatch: Job? = null
    var preparing = false
    private var autoplay = false

    fun setAutoplay(enabled: Boolean) {
        autoplay = enabled
        if (!enabled) nextBatch?.cancel()
    }

    fun setTimer(minutes: Int?): SessionResult {
        if (minutes == null || (minutes !in sleepIntervals && minutes != -1 && minutes != 0))
            return SessionResult(SessionError.ERROR_BAD_VALUE)
        if (minutes >= 0 && player.currentMediaItem == null)
            return SessionResult(SessionError.ERROR_INVALID_STATE)
        timer?.cancel()
        deadline = if (minutes > 0) SystemClock.elapsedRealtime() + minutes * 60_000L else 0
        stopAt = if (minutes == 0) player.currentMediaItem?.occurrenceId() else null
        player.setPauseAtEndOfMediaItems(stopAt != null)
        if (stopAt != null) nextBatch?.cancel()
        if (deadline > 0) timer = scope.launch {
            delay((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            player.pause()
            setTimer(-1)
        }
        publish(Bundle().apply {
            putLong(SLEEP_DEADLINE, deadline)
            putBoolean(SLEEP_AFTER_TRACK, stopAt != null)
        })
        return SessionResult(SessionResult.RESULT_SUCCESS)
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (!playWhenReady) nextBatch?.cancel()
        if (stopAt != null && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
            setTimer(-1)
    }

    override fun onEvents(player: Player, events: Player.Events) {
        val current = player.currentMediaItem
        if ((current == null && deadline > 0) || (stopAt != null && current?.occurrenceId() != stopAt))
            setTimer(-1)
        if (!eligible()) {
            nextBatch?.cancel()
            return
        }
        if (current == null || !events.contains(Player.EVENT_PLAYBACK_STATE_CHANGED)) return
        val timeline = player.currentTimeline
        val occurrence = current.occurrenceId()
        nextBatch?.cancel()
        nextBatch = scope.launch {
            try {
                val excluded = HashSet<String>(player.mediaItemCount)
                for (index in 0 until player.mediaItemCount) {
                    if (index > 0 && index % 512 == 0) kotlinx.coroutines.yield()
                    if (player.currentTimeline !== timeline || !eligible()) return@launch
                    excluded += player.getMediaItemAt(index).mediaId
                }
                val ids = radio.continuation(current.mediaId, excluded)
                if (ids.isEmpty()) return@launch
                val items = resolver.resolve(ids, skipUnavailable = true).map { it.withOccurrence() }
                if (items.isEmpty() || !eligible() || player.currentTimeline !== timeline ||
                    player.currentMediaItem?.occurrenceId() != occurrence) return@launch
                val start = player.mediaItemCount
                val oldOrder = if (player.shuffleModeEnabled) playbackOrder(player) else null
                player.addMediaItems(items)
                if (oldOrder != null) this@PlaybackAutomation.player.setShuffleOrder(
                    ShuffleOrder.DefaultShuffleOrder((oldOrder + (start until start + items.size)).toIntArray(), System.nanoTime())
                )
                player.seekToDefaultPosition(start)
                player.prepare()
                player.play()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Storage or permission changed. Leave the existing queue intact.
            }
        }
    }

    private fun eligible() = !preparing && autoplay && player.playWhenReady && player.playbackState == Player.STATE_ENDED &&
        player.repeatMode == Player.REPEAT_MODE_OFF && stopAt == null && player.playerError == null &&
        (deadline == 0L || deadline > SystemClock.elapsedRealtime())
}
