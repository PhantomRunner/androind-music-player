package dev.violet.music.core.playback

import androidx.media3.common.C
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer

internal const val PLAYBACK_ALBUM_KEY = "playback.albumKey"
internal const val SOFT_TRANSITION_US = 250_000L

@androidx.annotation.OptIn(UnstableApi::class)
internal class SoftTransitionController(
    private val player: ExoPlayer,
    private val state: SoftTransitionState,
) : Player.Listener {
    private val window = Timeline.Window()

    fun setEnabled(enabled: Boolean) {
        state.enabled = enabled
        update()
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (events.containsAny(
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION,
                Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_REPEAT_MODE_CHANGED,
                Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                Player.EVENT_PLAYBACK_STATE_CHANGED,
                Player.EVENT_PLAYBACK_PARAMETERS_CHANGED,
            )
        ) update()
    }

    private fun update() {
        val next = findTransition()
        if (state.plan != next) state.plan = next
    }

    private fun findTransition(): SoftTransitionPlan? {
        if (!state.enabled || player.repeatMode == Player.REPEAT_MODE_ONE ||
            player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED ||
            player.playbackParameters != PlaybackParameters.DEFAULT
        ) return null
        val timeline = player.currentTimeline
        val from = player.currentMediaItemIndex
        val to = player.nextMediaItemIndex
        if (from !in 0 until timeline.windowCount || to !in 0 until timeline.windowCount || from == to) return null

        val source = player.getMediaItemAt(from)
        val target = player.getMediaItemAt(to)
        val sourceAlbum = source.mediaMetadata.extras?.getString(PLAYBACK_ALBUM_KEY)
        val targetAlbum = target.mediaMetadata.extras?.getString(PLAYBACK_ALBUM_KEY)
        if (source.mediaId == target.mediaId || sourceAlbum != null && sourceAlbum == targetAlbum) return null

        val sourcePeriod = periodFor(timeline, from) ?: return null
        val durationUs = window.durationUs
        if (window.isPlaceholder || durationUs == C.TIME_UNSET || durationUs < 2 * SOFT_TRANSITION_US) return null
        val targetPeriod = periodFor(timeline, to) ?: return null
        val targetDurationUs = window.durationUs
        if (targetDurationUs != C.TIME_UNSET && targetDurationUs < SOFT_TRANSITION_US ||
            target.mediaMetadata.durationMs?.let { it > 0 && it < SOFT_TRANSITION_US / 1_000 } == true
        ) return null
        return SoftTransitionPlan(sourcePeriod, targetPeriod, durationUs)
    }

    private fun periodFor(timeline: Timeline, index: Int): Any? {
        timeline.getWindow(index, window)
        if (window.firstPeriodIndex != window.lastPeriodIndex || window.positionInFirstPeriodUs != 0L) return null
        return timeline.getUidOfPeriod(window.firstPeriodIndex)
    }
}

/** The application looper publishes the next natural transition to the audio renderer. */
internal class SoftTransitionState {
    @Volatile var enabled = false
    @Volatile var plan: SoftTransitionPlan? = null
}

internal data class SoftTransitionPlan(
    val sourcePeriod: Any,
    val targetPeriod: Any,
    val durationUs: Long,
)
