package dev.violet.music.core.playback

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class PlaybackCheckpointCodecTest {
    private val queue = listOf(
        SavedQueueItem("track-a", "first-a"),
        SavedQueueItem("track-b", "first-b"),
        SavedQueueItem("track-a", "second-a"),
    )

    @Test
    fun roundTripPreservesOccurrenceShuffleAndPosition() {
        val snapshot = PlaybackCheckpoint(queue, 2, 12_345, RepeatMode.ALL, listOf(2, 0, 1))
        assertEquals(snapshot, decode(encode(snapshot)))
        assertNull(decode(encode(null)))
    }

    @Test
    fun incompleteOrInvalidSnapshotIsRejected() {
        val snapshot = PlaybackCheckpoint(queue, 0, 250, RepeatMode.ONE, listOf(0, 1, 2))
        val valid = encode(snapshot)
        assertThrows(IOException::class.java) { decode(valid.copyOf(valid.size - 1)) }
        assertThrows(IOException::class.java) { decode(encode(snapshot.copy(shuffleOrder = listOf(0, 0, 2)))) }
        assertThrows(IOException::class.java) { decode(encode(snapshot.copy(items = listOf(queue[0], queue[0])))) }
        assertThrows(IOException::class.java) { decode(valid.clone().apply { this[3] = 2 }) }
    }

    private fun encode(snapshot: PlaybackCheckpoint?): ByteArray =
        ByteArrayOutputStream().let { bytes ->
            DataOutputStream(bytes).use { PlaybackCheckpointCodec.write(it, snapshot) }
            bytes.toByteArray()
        }

    private fun decode(bytes: ByteArray): PlaybackCheckpoint? =
        DataInputStream(bytes.inputStream()).use(PlaybackCheckpointCodec::read)
}
