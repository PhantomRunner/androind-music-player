package dev.violet.music.core.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ShuffleOrder
import java.io.FileNotFoundException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal const val LARGE_QUEUE_SIZE = 512

internal data class PreparedPlaybackQueue(
    val items: List<MediaItem>,
    val startIndex: Int,
    val positionMs: Long,
    val shuffleOrder: List<Int>?,
    val skipped: Int,
)

internal class PlaybackQueuePreparation(private val resolver: LocalPlayableSourceResolver) {
    /** Run on the player's looper. Insert the remaining occurrences around the playing one
     * without seeking back, replacing its source, or overwriting a concurrent stop / queue edit. */
    @androidx.annotation.OptIn(UnstableApi::class)
    suspend fun play(
        player: ExoPlayer,
        request: QueueStartRequests.Request,
        valid: () -> Boolean,
        beforeInstall: () -> Unit = {},
    ): PreparedPlaybackQueue? {
        var seed: MediaItem? = null
        val prepared = start(request) { item ->
            if (!valid()) return@start
            seed = item
            beforeInstall()
            player.shuffleModeEnabled = request.shuffle
            player.setMediaItem(item)
            player.prepare()
            player.play()
        }
        if (!valid()) return null
        val first = seed
        if (first == null) {
            beforeInstall()
            player.shuffleModeEnabled = request.shuffle
            player.setMediaItems(prepared.items, prepared.startIndex, 0)
        } else {
            if (player.mediaItemCount != 1 || player.currentMediaItem?.occurrenceId() != first.occurrenceId())
                return null
            val index = prepared.startIndex
            if (prepared.items[index].occurrenceId() != first.occurrenceId()) {
                // A concurrent rescan invalidated the seed. Use the newly verified selection.
                player.setMediaItems(prepared.items, index, 0)
            } else {
                if (index > 0) player.addMediaItems(0, prepared.items.subList(0, index))
                if (index < prepared.items.lastIndex)
                    player.addMediaItems(prepared.items.subList(index + 1, prepared.items.size))
            }
        }
        prepared.shuffleOrder?.let {
            player.setShuffleOrder(ShuffleOrder.DefaultShuffleOrder(it.toIntArray(), System.nanoTime()))
        }
        if (first == null) {
            player.prepare()
            player.play()
        } else if (player.playbackState == Player.STATE_ENDED && player.playWhenReady && player.hasNextMediaItem()) {
            player.seekToNextMediaItem()
            player.prepare()
        }
        return prepared
    }

    suspend fun start(
        request: QueueStartRequests.Request,
        onSeed: (suspend (MediaItem) -> Unit)? = null,
    ): PreparedPlaybackQueue =
        withContext(Dispatchers.IO) {
            val ids = request.ids
            val explicit = request.startIndex?.coerceIn(ids.indices)
            val sessionId = UUID.randomUUID().toString()
            val playbackOrder = if (request.shuffle) {
                ids.indices.shuffled().toMutableList().apply {
                    if (explicit != null) {
                        remove(explicit)
                        add(0, explicit)
                    }
                }
            } else null
            // Small queues benefit from a single query. For large ones bound time to first audio
            // by resolving one occurrence before building the full Media3 timeline.
            if (onSeed != null && ids.size >= LARGE_QUEUE_SIZE) {
                val index = explicit ?: playbackOrder?.first() ?: 0
                val seed = resolver.resolveOccurrences(listOf(ids[index])) { "$sessionId:$index" }.single()
                if (seed != null) {
                    try {
                        resolver.verifyReadable(seed)
                        withContext(Dispatchers.Main.immediate) { onSeed(seed) }
                    } catch (_: FileNotFoundException) {
                        // Fall through to the normal explicit selection / missing-track policy.
                    }
                }
            }
            val items = resolver.resolveOccurrences(ids) { "$sessionId:$it" }
            val candidates: Iterable<Int> = explicit?.let(::listOf) ?: playbackOrder ?: ids.indices
            val (start, unreadable) = findReadable(items, candidates)
            build(items, start, 0, playbackOrder, unreadable)
        }

    suspend fun restore(saved: PlaybackCheckpoint): PreparedPlaybackQueue =
        withContext(Dispatchers.IO) {
            val ids = saved.items.map(SavedQueueItem::trackId)
            val items = resolver.resolveOccurrences(ids) { saved.items[it].occurrenceId }
            val order = saved.playbackOrder
            val at = order.indexOf(saved.currentIndex)
            val candidates = order.subList(at, order.size) + order.subList(0, at)
            val (start, unreadable) = findReadable(items, candidates)
            val savedPosition = if (start == saved.currentIndex) saved.positionMs else 0L
            val duration = items[start]?.mediaMetadata?.durationMs?.takeIf { it > 0 }
            val position = if (duration == null) savedPosition else savedPosition.coerceAtMost(duration)
            build(items, start, position, saved.shuffleOrder, unreadable)
        }

    private suspend fun findReadable(
        items: List<MediaItem?>,
        candidates: Iterable<Int>,
    ): Pair<Int, Set<String>> {
        val unreadable = mutableSetOf<String>()
        for (index in candidates) {
            val item = items[index] ?: continue
            if (item.mediaId in unreadable) continue
            try {
                resolver.verifyReadable(item)
                return index to unreadable
            } catch (_: FileNotFoundException) {
                unreadable += item.mediaId
            }
        }
        throw FileNotFoundException("No readable item in the requested queue")
    }

    private fun build(
        items: List<MediaItem?>,
        start: Int,
        positionMs: Long,
        shuffle: List<Int>?,
        unreadable: Set<String>,
    ): PreparedPlaybackQueue {
        val indexMap = IntArray(items.size) { -1 }
        val playable = buildList(items.size) {
            items.forEachIndexed { index, item ->
                if (item != null && item.mediaId !in unreadable) {
                    indexMap[index] = size
                    add(item)
                }
            }
        }
        return PreparedPlaybackQueue(
            playable,
            indexMap[start],
            positionMs,
            shuffle?.mapNotNull { indexMap[it].takeIf { mapped -> mapped >= 0 } },
            items.size - playable.size,
        )
    }
}
