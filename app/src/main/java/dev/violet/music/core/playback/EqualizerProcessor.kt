package dev.violet.music.core.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/** Applies the graphic equalizer to decoded PCM16. With no curve, samples pass through unchanged. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class EqualizerProcessor : BaseAudioProcessor() {
    // Written on the application looper, read on the playback thread.
    @Volatile private var requested: List<Float>? = null
    private var applied: List<Float>? = null
    private var filter: EqualizerFilter? = null
    private var drained = false

    fun setBands(bands: List<Float>?) {
        requested = bands
    }

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat =
        if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) inputAudioFormat else AudioFormat.NOT_SET

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val output = replaceOutputBuffer(size)
        val target = requested
        val previous = filter
        if (target != applied) {
            val next = createFilter(target)
            if (next != null && previous != null) next.adoptState(previous)
            filter = next
            applied = target
            crossfade(inputBuffer, output, previous, next)
        } else if (previous == null) {
            output.put(inputBuffer)
        } else {
            val channels = inputAudioFormat.channelCount
            while (inputBuffer.remaining() >= channels * Short.SIZE_BYTES) {
                for (channel in 0 until channels) {
                    output.putShort(previous.process(inputBuffer.short.toDouble(), channel).toPcm())
                }
            }
        }
        inputBuffer.position(inputBuffer.limit())
        output.flip()
    }

    /** Spread a curve change over one buffer so that moving a slider does not click. */
    private fun crossfade(input: ByteBuffer, output: ByteBuffer, from: EqualizerFilter?, to: EqualizerFilter?) {
        val channels = inputAudioFormat.channelCount
        val frames = input.remaining() / (channels * Short.SIZE_BYTES)
        for (frame in 0 until frames) {
            val progress = (frame + 1).toDouble() / frames
            for (channel in 0 until channels) {
                val sample = input.short.toDouble()
                val before = from?.process(sample, channel) ?: sample
                val after = to?.process(sample, channel) ?: sample
                output.putShort((before + (after - before) * progress).toPcm())
            }
        }
    }

    override fun onQueueEndOfStream() {
        drained = true
    }

    override fun onFlush() {
        // The sink also flushes between gapless tracks. Only a seek should start from silence.
        val previous = filter.takeIf { drained }
        drained = false
        applied = requested
        filter = createFilter(applied)?.also { next -> previous?.let(next::adoptState) }
    }

    override fun onReset() {
        applied = null
        filter = null
        drained = false
    }

    private fun createFilter(bands: List<Float>?): EqualizerFilter? =
        if (bands == null || inputAudioFormat.sampleRate <= 0 || inputAudioFormat.channelCount <= 0) null
        else EqualizerFilter(bands, inputAudioFormat.sampleRate, inputAudioFormat.channelCount)

    private fun Double.toPcm(): Short =
        roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
}
