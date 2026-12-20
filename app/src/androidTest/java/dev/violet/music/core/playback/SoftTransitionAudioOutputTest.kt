package dev.violet.music.core.playback

import android.app.Instrumentation
import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val FIRST_HZ = 1_000
private const val SECOND_HZ = 2_000
private const val TRACK_SECONDS = 12
private const val FADE_DURATION_MS = 250

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class SoftTransitionAudioOutputTest {
    @Test
    fun softensWavBoundaryWithoutOverlappingOrShorteningTracks() = runBlocking {
        assertSoftTransition(playAndCapture(sameAlbum = false, enabled = true, seconds = TRACK_SECONDS))
    }

    @Test
    fun softensFlacBoundaryWithoutOverlappingOrShorteningTracks() = runBlocking {
        assumeTrue("The platform exposes a FLAC decoder", hasPlatformFlacDecoder())
        assertSoftTransition(playAndCapture(sameAlbum = false, enabled = true, seconds = TRACK_SECONDS, flac = true))
    }

    @Test
    fun keepsBothTracksCompleteWhenSampleRatesDiffer() = runBlocking {
        val incomingRate = 44_100
        val pcm = playAndCapture(sameAlbum = false, enabled = true, seconds = 2, incomingRate = incomingRate)
        assertSoftTransition(pcm, seconds = 2, incomingRate = incomingRate)
    }

    private fun assertSoftTransition(
        pcm: CapturedPcm,
        seconds: Int = TRACK_SECONDS,
        incomingRate: Int = TransitionToneFixture.sampleRate,
    ) {
        val outgoingRate = TransitionToneFixture.sampleRate
        val boundary = seconds * outgoingRate
        assertEquals(boundary + seconds * incomingRate, pcm.size)
        assertTrackPositions(pcm, seconds)

        fun amplitude(offsetMs: Int, frequency: Int): Double {
            val rate = if (offsetMs < 0) outgoingRate else incomingRate
            return pcm.amplitude(boundary + offsetMs * rate / 1_000, frequency, rate)
        }

        val fadeOut = listOf(-225, -135, -30).map { amplitude(it, FIRST_HZ) }
        val fadeIn = listOf(10, 115, 205).map { amplitude(it, SECOND_HZ) }
        assertTrue("Outgoing fade levels: $fadeOut", fadeOut[0] > fadeOut[1] && fadeOut[1] > fadeOut[2])
        assertTrue("Incoming fade levels: $fadeIn", fadeIn[0] < fadeIn[1] && fadeIn[1] < fadeIn[2])
        assertTrue("Outgoing midpoint: ${fadeOut[1]}", fadeOut[1] in 1_500.0..7_000.0)
        assertTrue("Incoming midpoint: ${fadeIn[1]}", fadeIn[1] in 1_500.0..7_000.0)
        assertTrue("Outgoing level at track boundary: ${fadeOut[2]}", fadeOut[2] < 1_500)
        assertTrue("Incoming level at track boundary: ${fadeIn[0]}", fadeIn[0] < 1_500)
        assertTrue(amplitude(-135, SECOND_HZ) < 50)
        assertTrue(amplitude(115, FIRST_HZ) < 50)

        for (offset in 1..96) {
            val outgoingFrame = boundary - FADE_DURATION_MS * outgoingRate / 1_000 - offset
            val incomingFrame = FADE_DURATION_MS * incomingRate / 1_000 + offset
            assertEquals(TransitionToneFixture.sample(FIRST_HZ, outgoingFrame), pcm[outgoingFrame])
            assertEquals(TransitionToneFixture.sample(SECOND_HZ, incomingFrame, incomingRate), pcm[boundary + incomingFrame])
        }
    }

    @Test
    fun keepsSameAlbumBoundarySampleExactWithSoftTransitionsEnabled() = runBlocking {
        assertUnchangedBoundary(playAndCapture(sameAlbum = true, enabled = true, seconds = 2), seconds = 2)
    }

    @Test
    fun keepsDifferentAlbumBoundarySampleExactWithSoftTransitionsDisabled() = runBlocking {
        assertUnchangedBoundary(playAndCapture(sameAlbum = false, enabled = false, seconds = 2), seconds = 2)
    }

    private suspend fun playAndCapture(
        sameAlbum: Boolean,
        enabled: Boolean,
        seconds: Int,
        flac: Boolean = false,
        incomingRate: Int = TransitionToneFixture.sampleRate,
    ): CapturedPcm {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val mime = if (flac) "audio/flac" else "audio/wav"
        val capture = PcmCapture(seconds, incomingRate)
        val state = SoftTransitionState()
        val finished = CompletableDeferred<TransitionObservation>()
        val tracks = mutableListOf<File>()
        var player: ExoPlayer? = null
        try {
            withContext(Dispatchers.IO) {
                if (flac) {
                    for (name in listOf("first", "second")) {
                        tracks += TransitionToneFixture.privateFixture(context, "flac") { output ->
                            TransitionToneFixture.writeFlac(instrumentation, name, output)
                        }
                    }
                } else {
                    tracks += TransitionToneFixture.create(context, FIRST_HZ, seconds)
                    tracks += TransitionToneFixture.create(context, SECOND_HZ, seconds, incomingRate)
                }
            }
            withContext(Dispatchers.Main) {
                ExoPlayer.Builder(context, SoftTransitionRenderersFactory(context, state, TeeAudioProcessor(capture)))
                    .build().also { player = it }.apply {
                        val transition = SoftTransitionController(this, state)
                        addListener(transition)
                        transition.setEnabled(enabled)
                        val transitions = mutableListOf<String>()
                        var incomingPosition = -1L
                        var incomingDuration = -1L
                        addListener(object : Player.Listener {
                            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                                mediaItem?.mediaId?.let(transitions::add)
                                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                                    incomingPosition = currentPosition
                                    incomingDuration = duration
                                }
                            }

                            override fun onPlaybackStateChanged(playbackState: Int) {
                                if (playbackState == Player.STATE_ENDED) {
                                    finished.complete(TransitionObservation(transitions.toList(), incomingPosition, incomingDuration))
                                }
                            }

                            override fun onPlayerError(error: PlaybackException) {
                                finished.completeExceptionally(error)
                            }
                        })
                        setMediaItems(listOf(
                            item("first", Uri.fromFile(tracks[0]), "album-a", mime, seconds),
                            item("second", Uri.fromFile(tracks[1]), if (sameAlbum) "album-a" else "album-b", mime, seconds),
                        ))
                        prepare()
                        play()
                    }
            }
            return capture.samples(withTimeout(40_000) { finished.await() })
        } finally {
            withContext(Dispatchers.Main) { player?.release() }
            withContext(Dispatchers.IO) { tracks.forEach { it.delete() } }
        }
    }

    private fun item(id: String, uri: Uri, album: String, mime: String, seconds: Int): MediaItem = MediaItem.Builder()
        .setMediaId(id)
        .setUri(uri)
        .setMimeType(mime)
        .setMediaMetadata(MediaMetadata.Builder()
            .setTitle(id)
            .setAlbumTitle(album)
            .setArtist("Violet test fixtures")
            .setDurationMs(seconds * 1_000L)
            .setExtras(Bundle().apply { putString(PLAYBACK_ALBUM_KEY, album) })
            .build())
        .build()
        .withOccurrence(id)

    private fun assertUnchangedBoundary(pcm: CapturedPcm, seconds: Int) {
        val boundary = seconds * TransitionToneFixture.sampleRate
        assertTrackPositions(pcm, seconds)
        assertEquals(2 * boundary, pcm.size)
        val fadeFrames = FADE_DURATION_MS * TransitionToneFixture.sampleRate / 1_000
        for (index in boundary - fadeFrames until boundary + fadeFrames) {
            val first = index < boundary
            val frequency = if (first) FIRST_HZ else SECOND_HZ
            val expected = TransitionToneFixture.sample(frequency, if (first) index else index - boundary)
            assertEquals("PCM sample at album boundary frame $index", expected, pcm[index])
        }
    }

    private fun assertTrackPositions(pcm: CapturedPcm, seconds: Int) {
        assertEquals(listOf("first", "second"), pcm.observation.mediaIds)
        assertTrue("Next track started at ${pcm.observation.incomingPositionMs} ms",
            pcm.observation.incomingPositionMs in 0..250)
        assertEquals(seconds * 1_000L, pcm.observation.incomingDurationMs)
    }

    private data class TransitionObservation(
        val mediaIds: List<String>,
        val incomingPositionMs: Long,
        val incomingDurationMs: Long,
    )

    private data class CapturedPcm(private val samples: ShortArray, val observation: TransitionObservation) {
        val size: Int get() = samples.size

        operator fun get(index: Int): Short = samples[index]

        fun amplitude(startFrame: Int, frequency: Int, sampleRate: Int): Double {
            val window = sampleRate / 50
            var inPhase = 0.0
            var quadrature = 0.0
            for (frame in 0 until window) {
                val phase = 2 * PI * frequency * frame / sampleRate
                val sample = samples[startFrame + frame]
                inPhase += sample * cos(phase)
                quadrature += sample * sin(phase)
            }
            return 2.0 * hypot(inPhase, quadrature) / window
        }
    }

    private class PcmCapture(seconds: Int, private val incomingRate: Int) : TeeAudioProcessor.AudioBufferSink {
        private val frames = ShortArray((2 * seconds + 1) * TransitionToneFixture.sampleRate)
        private var frameCount = 0
        private var expectedFormat = true
        private var overflow = false

        @Synchronized
        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            expectedFormat = expectedFormat && (sampleRateHz == TransitionToneFixture.sampleRate || sampleRateHz == incomingRate) &&
                channelCount == 2 && encoding == C.ENCODING_PCM_16BIT
        }

        @Synchronized
        override fun handleBuffer(buffer: ByteBuffer) {
            val samples = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
            while (samples.remaining() >= 2 && frameCount < frames.size) {
                frames[frameCount++] = samples.get()
                samples.get()
            }
            overflow = overflow || samples.hasRemaining()
        }

        @Synchronized
        fun samples(observation: TransitionObservation): CapturedPcm {
            assertTrue("Capture saw stereo PCM16 at the expected sample rates", expectedFormat)
            assertTrue("Decoded PCM fits in the capture buffer", !overflow)
            return CapturedPcm(frames.copyOf(frameCount), observation)
        }
    }
}

internal object TransitionToneFixture {
    const val sampleRate = 48_000
    private const val amplitude = 8_192
    private const val bytesPerFrame = 4

    fun sample(frequency: Int, frame: Int, rate: Int = sampleRate): Short =
        (amplitude * sin(2 * PI * frequency * frame / rate)).roundToInt().toShort()

    fun create(context: Context, frequency: Int, seconds: Int, rate: Int = sampleRate): File =
        privateFixture(context, "wav") { output ->
            val pcmSecond = ByteBuffer.allocate(rate * bytesPerFrame).order(ByteOrder.LITTLE_ENDIAN)
            for (frame in 0 until rate) {
                val sample = sample(frequency, frame, rate)
                pcmSecond.putShort(sample)
                pcmSecond.putShort(sample)
            }
            val bytes = pcmSecond.capacity() * seconds
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray())
                putInt(bytes + 36)
                put("WAVEfmt ".toByteArray())
                putInt(16)
                putShort(1)
                putShort(2)
                putInt(rate)
                putInt(rate * bytesPerFrame)
                putShort(bytesPerFrame.toShort())
                putShort(16)
                put("data".toByteArray())
                putInt(bytes)
            }
            output.write(header.array())
            repeat(seconds) { output.write(pcmSecond.array()) }
        }

    fun writeFlac(instrumentation: Instrumentation, name: String, output: OutputStream) {
        instrumentation.context.assets.open("soft-transition/$name.flac").use { source -> source.copyTo(output) }
    }

    fun privateFixture(context: Context, extension: String, write: (OutputStream) -> Unit): File {
        val file = File.createTempFile("violet-tone-", ".$extension", context.cacheDir)
        try {
            file.outputStream().use(write)
            return file
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }
}
