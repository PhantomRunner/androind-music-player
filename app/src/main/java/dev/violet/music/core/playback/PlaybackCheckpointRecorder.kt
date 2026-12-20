package dev.violet.music.core.playback

import androidx.media3.common.Player
import androidx.media3.common.Timeline
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal class PlaybackCheckpointRecorder(
    private val player: Player,
    private val store: PlaybackCheckpointStore,
    private val scope: CoroutineScope,
) : Player.Listener {
    private var items: List<SavedQueueItem> = emptyList()
    private var shuffle: List<Int>? = null
    private var sampling: Job? = null
    private var playlistChanged = false
    var deferUpdates = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) {
                refreshQueue(true)
                checkpoint()
                updateSampling()
            }
        }

    init {
        player.addListener(this)
    }

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) playlistChanged = true
    }

    override fun onEvents(player: Player, events: Player.Events) {
        if (deferUpdates) return
        val timelineChanged = playlistChanged || player.mediaItemCount != items.size
        playlistChanged = false
        val shuffleChanged = events.contains(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED)
        if (timelineChanged || shuffleChanged) refreshQueue(timelineChanged)
        if (events.containsAny(
                Player.EVENT_TIMELINE_CHANGED,
                Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED,
                Player.EVENT_REPEAT_MODE_CHANGED,
                Player.EVENT_POSITION_DISCONTINUITY,
                Player.EVENT_PLAY_WHEN_READY_CHANGED,
                Player.EVENT_MEDIA_ITEM_TRANSITION,
            )) checkpoint()
        if (events.contains(Player.EVENT_IS_PLAYING_CHANGED)) updateSampling()
    }

    private fun refreshQueue(timelineChanged: Boolean) {
        if (timelineChanged) {
            val hadItems = items.isNotEmpty()
            items = List(player.mediaItemCount) { index ->
                val item = player.getMediaItemAt(index)
                SavedQueueItem(item.mediaId, item.occurrenceId())
            }
            if (hadItems && items.isEmpty()) store.checkpoint(null)
        }
        shuffle = if (player.shuffleModeEnabled) playbackOrder(player) else null
    }

    private fun checkpoint() {
        if (deferUpdates) return
        val current = player.currentMediaItemIndex
        if (current !in items.indices) return
        val repeat = when (player.repeatMode) {
            Player.REPEAT_MODE_ONE -> RepeatMode.ONE
            Player.REPEAT_MODE_ALL -> RepeatMode.ALL
            else -> RepeatMode.OFF
        }
        store.checkpoint(PlaybackCheckpoint(items, current, player.currentPosition.coerceAtLeast(0), repeat, shuffle))
    }

    private fun updateSampling() {
        if (!player.isPlaying) {
            sampling?.cancel()
            sampling = null
        } else if (sampling?.isActive != true) {
            sampling = scope.launch {
                while (player.isPlaying) {
                    delay(15_000)
                    checkpoint()
                }
            }
        }
    }

    fun close() {
        player.removeListener(this)
        sampling?.cancel()
        refreshQueue(timelineChanged = true)
        checkpoint()
    }
}
