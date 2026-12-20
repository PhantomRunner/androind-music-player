package dev.violet.music.core.playback

import android.content.Context
import android.os.Handler
import androidx.media3.common.Format
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId

@androidx.annotation.OptIn(UnstableApi::class)
internal class SoftTransitionRenderersFactory(
    context: Context,
    private val state: SoftTransitionState,
    private vararg val processors: AudioProcessor,
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioTrackPlaybackParams: Boolean,
    ): AudioSink = SoftTransitionAudioSink(
        DefaultAudioSink.Builder(context)
            .setEnableFloatOutput(enableFloatOutput)
            .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
            .setAudioProcessors(processors)
            .build(),
        state,
    )

    override fun buildAudioRenderers(
        context: Context,
        extensionRendererMode: Int,
        mediaCodecSelector: MediaCodecSelector,
        enableDecoderFallback: Boolean,
        audioSink: AudioSink,
        eventHandler: Handler,
        eventListener: AudioRendererEventListener,
        out: ArrayList<Renderer>,
    ) {
        val transitionSink = audioSink as SoftTransitionAudioSink
        out += object : MediaCodecAudioRenderer(
            context, codecAdapterFactory, mediaCodecSelector, enableDecoderFallback,
            eventHandler, eventListener, transitionSink,
        ) {
            // Queue reading can advance while the codec is still emitting the previous period.
            // Associate the exact output offset with the period rather than the app's current index.
            private val periods = LinkedHashMap<Long, Any>()

            override fun onStreamChanged(
                formats: Array<out Format>,
                startPositionUs: Long,
                offsetUs: Long,
                mediaPeriodId: MediaPeriodId,
            ) {
                periods[offsetUs] = mediaPeriodId.periodUid
                super.onStreamChanged(formats, startPositionUs, offsetUs, mediaPeriodId)
            }

            override fun onOutputStreamOffsetUsChanged(outputStreamOffsetUs: Long) {
                val current = periods[outputStreamOffsetUs]
                val older = periods.keys.iterator()
                while (older.hasNext() && older.next() != outputStreamOffsetUs) older.remove()
                transitionSink.setPeriod(current, outputStreamOffsetUs)
                super.onOutputStreamOffsetUsChanged(outputStreamOffsetUs)
            }

            override fun onPositionReset(positionUs: Long, joining: Boolean) {
                super.onPositionReset(positionUs, joining)
                val activeOffset = outputStreamOffsetUs
                periods.keys.retainAll(setOf(activeOffset))
            }

            override fun onDisabled() {
                super.onDisabled()
                periods.clear()
                transitionSink.setPeriod(null, 0)
            }
        }
    }
}
