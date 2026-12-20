package dev.violet.music.core.playback

import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val SAMPLE_RATE = 48_000
private const val FRAMES_PER_TRACK = 18_432
private const val TONE_AMPLITUDE = 8_192

@RunWith(AndroidJUnit4::class)
@androidx.annotation.OptIn(UnstableApi::class)
class GaplessPlaybackTest {
    @Test
    fun measuresDecodedPcmAtAlbumTransitions() = runBlocking {
        if (hasPlatformFlacDecoder()) measure("flac")
        for (extension in listOf("m4a", "mp3")) measure(extension)
    }

    private suspend fun measure(extension: String) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val capture = PcmCapture()
        val underruns = AtomicInteger()
        val finished = CompletableDeferred<List<String>>()
        val state = SoftTransitionState()
        val tracks = mutableListOf<File>()
        var player: ExoPlayer? = null
        try {
            // Two 384 ms mono clips, 1 kHz and 2 kHz, independently encoded at the same rate.
            val ids = listOf("first", "second")
            withContext(Dispatchers.IO) {
                for (id in ids) {
                    val file = File.createTempFile("gapless-$id-", ".$extension", context.cacheDir)
                    tracks += file
                    instrumentation.context.assets.open("gapless/$id.$extension").use { source ->
                        file.outputStream().use { destination -> source.copyTo(destination) }
                    }
                }
            }
            withContext(Dispatchers.Main) {
                val renderers = SoftTransitionRenderersFactory(context, state, TeeAudioProcessor(capture))
                val transitions = mutableListOf<String>()
                player = ExoPlayer.Builder(context, renderers).build().apply {
                    val transition = SoftTransitionController(this, state)
                    addListener(transition)
                    transition.setEnabled(true)
                    addListener(object : Player.Listener {
                        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                            mediaItem?.mediaId?.let(transitions::add)
                        }

                        override fun onPlaybackStateChanged(state: Int) {
                            if (state == Player.STATE_ENDED) finished.complete(transitions.toList())
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            finished.completeExceptionally(error)
                        }
                    })
                    addAnalyticsListener(object : AnalyticsListener {
                        override fun onAudioUnderrun(
                            eventTime: AnalyticsListener.EventTime,
                            bufferSize: Int,
                            bufferSizeMs: Long,
                            elapsedSinceLastFeedMs: Long,
                        ) {
                            underruns.incrementAndGet()
                        }
                    })
                    setMediaItems(tracks.zip(ids) { file, id ->
                        MediaItem.Builder().setUri(Uri.fromFile(file)).setMediaId(id)
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setExtras(Bundle().apply { putString(PLAYBACK_ALBUM_KEY, "fixture-album") })
                                    .build()
                            )
                            .build()
                    })
                    prepare()
                    play()
                }
            }

            assertEquals(ids, withTimeout(15_000) { finished.await() })
            val pcm = capture.samples()
            val extraFrames = pcm.size - 2 * FRAMES_PER_TRACK
            val quiet = longestQuietRun(pcm)
            Log.i(
                "VioletGapless",
                "format=$extension decodedFrames=${pcm.size} frameDelta=$extraFrames " +
                    "quietBoundaryMs=${quiet * 1_000.0 / SAMPLE_RATE} audioUnderruns=${underruns.get()}",
            )
            assertTrue("$extension produced both decoded segments", abs(extraFrames) <= 4_096)
            assertTrue("$extension first tone", crossings(pcm, 4_800) in 45..55)
            assertTrue("$extension second tone", crossings(pcm, 24_000) in 90..110)
            if (extension == "flac") assertLosslessBoundary(pcm)
        } finally {
            withContext(Dispatchers.Main) { player?.release() }
            withContext(Dispatchers.IO) { tracks.forEach(File::delete) }
        }
    }

    private fun longestQuietRun(pcm: ShortArray): Int {
        var current = 0
        var longest = 0
        val start = FRAMES_PER_TRACK - 4_096
        val end = minOf(pcm.size, FRAMES_PER_TRACK + 4_096)
        for (index in start until end) {
            current = if (abs(pcm[index].toInt()) <= 128) current + 1 else 0
            longest = maxOf(longest, current)
        }
        return longest
    }

    private fun crossings(pcm: ShortArray, start: Int): Int =
        (start + 1 until start + 2_400).count { pcm[it - 1] <= 0 && pcm[it] > 0 }

    private fun assertLosslessBoundary(pcm: ShortArray) {
        assertEquals(2 * FRAMES_PER_TRACK, pcm.size)
        for (index in FRAMES_PER_TRACK - 48 until FRAMES_PER_TRACK + 48) {
            val first = index < FRAMES_PER_TRACK
            val frame = if (first) index else index - FRAMES_PER_TRACK
            val frequency = if (first) 1_000 else 2_000
            val expected = (TONE_AMPLITUDE * sin(2 * PI * frequency * frame / SAMPLE_RATE)).roundToInt()
            assertTrue("FLAC sample at the boundary frame $index", abs(pcm[index] - expected) <= 1)
        }
    }

    private class PcmCapture : TeeAudioProcessor.AudioBufferSink {
        private val frames = ShortArray(2 * FRAMES_PER_TRACK + 8_192)
        private var count = 0
        private var formatExpected = true
        private var overflow = false

        @Synchronized
        override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
            formatExpected = formatExpected &&
                sampleRateHz == SAMPLE_RATE && channelCount == 1 && encoding == C.ENCODING_PCM_16BIT
        }

        @Synchronized
        override fun handleBuffer(buffer: ByteBuffer) {
            val samples = buffer.order(ByteOrder.nativeOrder()).asShortBuffer()
            val length = minOf(samples.remaining(), frames.size - count)
            overflow = overflow || length < samples.remaining()
            samples.get(frames, count, length)
            count += length
        }

        @Synchronized
        fun samples(): ShortArray {
            assertTrue("Audio sink supplied 48 kHz mono PCM16", formatExpected)
            assertTrue("Decoded PCM fits within the capture buffer", !overflow)
            return frames.copyOf(count)
        }
    }
}
