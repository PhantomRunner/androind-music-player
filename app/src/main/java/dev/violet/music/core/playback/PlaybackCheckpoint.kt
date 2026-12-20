package dev.violet.music.core.playback

import java.io.DataInput
import java.io.DataOutput
import java.io.IOException

internal data class SavedQueueItem(val trackId: String, val occurrenceId: String)

internal data class PlaybackCheckpoint(
    val items: List<SavedQueueItem>,
    val currentIndex: Int,
    val positionMs: Long,
    val repeat: RepeatMode,
    val shuffleOrder: List<Int>?,
) {
    val playbackOrder: List<Int> get() = shuffleOrder ?: items.indices.toList()
}

internal object PlaybackCheckpointCodec {
    private const val VERSION = 1
    private const val MAX_ITEMS = 500_000

    fun write(out: DataOutput, value: PlaybackCheckpoint?) {
        out.writeInt(VERSION)
        if (value == null) {
            out.writeInt(0)
            return
        }
        out.writeInt(value.items.size)
        for (entry in value.items) {
            out.writeUTF(entry.trackId)
            out.writeUTF(entry.occurrenceId)
        }
        out.writeInt(value.currentIndex)
        out.writeLong(value.positionMs)
        out.writeByte(value.repeat.ordinal)
        val shuffle = value.shuffleOrder
        out.writeBoolean(shuffle != null)
        shuffle?.forEach(out::writeInt)
    }

    fun read(input: DataInput): PlaybackCheckpoint? {
        if (input.readInt() != VERSION) throw IOException("Unknown playback checkpoint version")
        val count = input.readInt()
        if (count == 0) return null
        if (count !in 1..MAX_ITEMS) throw IOException("Invalid saved queue length")
        val occurrences = HashSet<String>()
        val items = List(count) {
            val trackId = input.readUTF()
            val occurrenceId = input.readUTF()
            if (trackId.isBlank() || occurrenceId.isBlank() || !occurrences.add(occurrenceId)) {
                throw IOException("Invalid saved queue item")
            }
            SavedQueueItem(trackId, occurrenceId)
        }
        val current = input.readInt()
        val position = input.readLong()
        if (current !in items.indices || position < 0) throw IOException("Invalid saved position")
        val repeat = RepeatMode.entries.getOrNull(input.readUnsignedByte())
            ?: throw IOException("Invalid repeat mode")
        val shuffle = if (input.readBoolean()) {
            val seen = BooleanArray(count)
            List(count) {
                val index = input.readInt()
                if (index !in items.indices || seen[index]) throw IOException("Invalid shuffle order")
                seen[index] = true
                index
            }
        } else null
        return PlaybackCheckpoint(items, current, position, repeat, shuffle)
    }
}
