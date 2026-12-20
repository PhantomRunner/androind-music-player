package dev.violet.music.core.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/** Shape the PCM on either side of the unchanged Media3 transition. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class SoftTransitionAudioSink(
    sink: AudioSink,
    private val state: SoftTransitionState,
) : ForwardingAudioSink(sink) {
    private var period: Any? = null
    private var offsetUs = 0L
    private var format: Format? = null
    private var fadeOut: SoftTransitionPlan? = null
    private var fadeIn = false
    private var lastGain = 1f
    private var pending: ByteBuffer? = null
    private var scratch = ByteBuffer.allocateDirect(0).order(ByteOrder.LITTLE_ENDIAN)

    fun setPeriod(uid: Any?, offset: Long) {
        if (period == uid && offsetUs == offset) return
        fadeIn = state.enabled && uid != null && fadeOut?.targetPeriod == uid
        fadeOut = null
        lastGain = 1f
        period = uid
        offsetUs = offset
    }

    override fun configure(inputFormat: Format, specifiedBufferSize: Int, outputChannels: IntArray?) {
        format = inputFormat.takeIf {
            it.pcmEncoding == C.ENCODING_PCM_16BIT && it.sampleRate > 0 && it.channelCount > 0 &&
                it.encoderDelay == 0 && it.encoderPadding == 0
        }
        super.configure(inputFormat, specifiedBufferSize, outputChannels)
    }

    override fun handleBuffer(buffer: ByteBuffer, presentationTimeUs: Long, encodedAccessUnitCount: Int): Boolean {
        val output = pending ?: shape(buffer, presentationTimeUs)
        if (!super.handleBuffer(output, presentationTimeUs, encodedAccessUnitCount)) {
            pending = output
            return false
        }
        pending = null
        buffer.position(buffer.limit())
        return true
    }

    private fun shape(buffer: ByteBuffer, timeUs: Long): ByteBuffer {
        val pcm = format ?: return buffer
        val candidate = state.plan?.takeIf { state.enabled && it.sourcePeriod == period }
        if (fadeOut != candidate) fadeOut = null
        if (candidate == null && !fadeIn && lastGain == 1f) return buffer
        val frameBytes = pcm.channelCount * Short.SIZE_BYTES
        if (buffer.remaining() == 0 || buffer.remaining() % frameBytes != 0) return buffer
        val frame = framesAt(timeUs - offsetUs, pcm.sampleRate)
        val fadeFrames = framesAt(SOFT_TRANSITION_US, pcm.sampleRate).coerceAtLeast(2)
        val count = buffer.remaining() / frameBytes
        val fadeStart = candidate?.let { framesAt(it.durationUs, pcm.sampleRate) - fadeFrames }
        // An explicit seek into the tail should start at normal volume.
        if (fadeStart != null && frame <= fadeStart && frame + count > fadeStart) fadeOut = candidate
        if (!state.enabled || frame >= fadeFrames) fadeIn = false
        if (fadeOut == null && !fadeIn && lastGain == 1f) return buffer

        if (scratch.capacity() < buffer.remaining()) {
            scratch = ByteBuffer.allocateDirect(buffer.remaining()).order(ByteOrder.LITTLE_ENDIAN)
        }
        scratch.clear()
        scratch.put(buffer.duplicate()).flip()
        val restoreStep = 1f / (pcm.sampleRate / 100).coerceAtLeast(1)
        for (index in 0 until count) {
            val position = frame + index
            val progress = when {
                fadeIn && position < fadeFrames -> position
                fadeOut != null && fadeStart != null && position >= fadeStart -> fadeFrames - 1 - (position - fadeStart)
                else -> null
            }
            lastGain = if (progress == null) {
                // Queue edits or disabling the effect can interrupt a ramp between buffers.
                (lastGain + restoreStep).coerceAtMost(1f)
            } else {
                val fraction = progress.coerceIn(0, fadeFrames - 1).toFloat() / (fadeFrames - 1)
                fraction * fraction * (3f - 2f * fraction)
            }
            if (lastGain == 1f) continue
            val start = index * frameBytes
            for (sample in start until start + frameBytes step Short.SIZE_BYTES) {
                scratch.putShort(sample, (scratch.getShort(sample) * lastGain).roundToInt().toShort())
            }
        }
        return scratch
    }

    override fun flush() {
        clearTransition()
        super.flush()
    }

    override fun reset() {
        clearTransition()
        scratch = ByteBuffer.allocateDirect(0).order(ByteOrder.LITTLE_ENDIAN)
        super.reset()
    }

    private fun clearTransition() {
        pending = null
        fadeOut = null
        fadeIn = false
        lastGain = 1f
    }

    private fun framesAt(timeUs: Long, sampleRate: Int): Long =
        (timeUs * sampleRate + 500_000L) / 1_000_000L
}
