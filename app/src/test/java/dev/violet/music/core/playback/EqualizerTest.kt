package dev.violet.music.core.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import dev.violet.music.core.model.EqualizerPreset
import dev.violet.music.core.model.SoundSettings
import dev.violet.music.core.model.decodeBands
import dev.violet.music.core.model.encodeBands
import dev.violet.music.core.model.equalizerFrequencies
import dev.violet.music.core.model.playbackSpeed
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.log10
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerTest {
    private val rate = 48_000

    @Test
    fun boostRaisesItsBandRelativeToDistantFrequenciesWithoutExceedingFullScale() {
        val gains = equalizerFrequencies.map { if (it == 1_000.0) 12f else 0f }
        val filter = EqualizerFilter(gains, rate, 2)
        val centre = decibels(filter.responseAt(1_000.0))
        assertEquals(0.0, centre, 0.05)
        assertEquals(-12.0, decibels(filter.responseAt(40.0)), 0.3)
        for (preset in EqualizerPreset.entries) for (sampleRate in listOf(8_000, 44_100, 96_000)) {
            val curve = EqualizerFilter(preset.bands, sampleRate, 2)
            for (step in 1 until 400) {
                val response = curve.responseAt(step * sampleRate / 800.0)
                assertTrue("$preset at $sampleRate: $response", response.isFinite() && response <= 1.001)
            }
        }
    }

    @Test
    fun processedToneMatchesTheCalculatedResponseOnBothChannels() {
        val filter = EqualizerFilter(EqualizerPreset.BASS.bands, rate, 2)
        for (frequency in listOf(60, 1_000, 9_000)) for (channel in 0..1) {
            val expected = filter.responseAt(frequency.toDouble())
            val output = DoubleArray(rate) {
                filter.process(10_000 * sin(2 * PI * frequency * it / rate), channel)
            }
            assertEquals(10_000 * expected, amplitude(output, rate / 2, frequency), 40.0)
        }
    }

    @Test
    fun passesSamplesThroughUnchangedWithoutACurve() {
        val processor = processor()
        val source = ShortArray(960) { (it * 37 - 12_000).toShort() }
        assertArrayEquals(source, processor.render(source))
        processor.setBands(EqualizerPreset.BASS.bands)
        processor.render(source)
        processor.setBands(null)
        processor.render(source)
        assertArrayEquals(source, processor.render(source))
    }

    @Test
    fun changingTheCurveMidStreamDoesNotJumpBetweenSamples() {
        val processor = processor()
        val tone = ShortArray(4_800) { (12_000 * sin(2 * PI * 200 * (it / 2) / rate)).toInt().toShort() }
        val output = processor.render(tone).toMutableList()
        processor.setBands(EqualizerPreset.ELECTRONIC.bands)
        output += processor.render(tone).toList()
        processor.setBands(EqualizerPreset.VOCAL.bands)
        output += processor.render(tone).toList()
        val left = output.filterIndexed { index, _ -> index % 2 == 0 }
        val steepest = 12_000 * 2 * PI * 200 / rate
        assertTrue(left.zipWithNext().all { (a, b) -> abs(a - b) < steepest * 3 })
    }

    @Test
    fun gaplessTrackChangeKeepsTheRunningFilterButASeekStartsClean() {
        val tone = ShortArray(9_600) { (12_000 * sin(2 * PI * 100 * (it / 2) / rate)).toInt().toShort() }
        val curve = EqualizerPreset.BASS.bands
        val expected = processor(curve).run { render(tone) + render(tone) }
        val gapless = processor(curve)
        val first = gapless.render(tone)
        gapless.queueEndOfStream()
        gapless.flush()
        assertArrayEquals(expected, first + gapless.render(tone))
        gapless.flush()
        assertArrayEquals(first, gapless.render(tone))
    }

    @Test
    fun storedCurvesRoundTripAndDamagedValuesFallBackToFlat() {
        for (preset in EqualizerPreset.entries) {
            assertEquals(preset.bands, decodeBands(encodeBands(preset.bands)))
            assertEquals(preset, SoundSettings(bands = preset.bands).preset)
        }
        for (value in listOf(null, "", "1,2", "1,2,3,4,5,6,7,8,9,NaN", "a,b,c,d,e,f,g,h,i,j"))
            assertEquals(EqualizerPreset.FLAT.bands, decodeBands(value))
        assertEquals(12f, decodeBands("99,0,0,0,0,0,0,0,0,0").first())
        assertNull(SoundSettings(equalizerEnabled = true).activeBands)
        assertNull(SoundSettings(bands = EqualizerPreset.ROCK.bands).activeBands)
        assertEquals(1f, playbackSpeed(Float.NaN))
        assertEquals(2f, playbackSpeed(9f))
    }

    private fun processor(bands: List<Float>? = null) = EqualizerProcessor().apply {
        setBands(bands)
        configure(AudioFormat(rate, 2, C.ENCODING_PCM_16BIT))
        flush()
    }

    private fun EqualizerProcessor.render(samples: ShortArray): ShortArray {
        val input = ByteBuffer.allocateDirect(samples.size * 2).order(ByteOrder.nativeOrder())
        input.asShortBuffer().put(samples)
        queueInput(input)
        assertEquals(0, input.remaining())
        val output = getOutput().asShortBuffer()
        return ShortArray(output.remaining()).also(output::get)
    }

    private fun decibels(gain: Double) = 20 * log10(gain)

    private fun amplitude(samples: DoubleArray, from: Int, frequency: Int): Double {
        var inPhase = 0.0
        var quadrature = 0.0
        for (index in from until samples.size) {
            val phase = 2 * PI * frequency * index / rate
            inPhase += samples[index] * cos(phase)
            quadrature += samples[index] * sin(phase)
        }
        return 2 * hypot(inPhase, quadrature) / (samples.size - from)
    }
}
