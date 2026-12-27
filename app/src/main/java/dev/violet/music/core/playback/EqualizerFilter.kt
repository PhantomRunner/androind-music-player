package dev.violet.music.core.playback

import dev.violet.music.core.model.equalizerFrequencies
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Cascaded peaking biquads (RBJ cookbook) in transposed direct form II. The curve is lowered by its
 * own highest point, so boosting a band cannot push full-scale music into clipping.
 */
internal class EqualizerFilter(gainsDb: List<Float>, private val sampleRate: Int, private val channels: Int) {
    private val active = equalizerFrequencies.indices.filter {
        gainsDb[it] != 0f && equalizerFrequencies[it] < sampleRate * 0.45
    }
    private val coefficients = DoubleArray(active.size * COEFFICIENTS)
    private val states = DoubleArray(active.size * channels * 2)
    private val bandIds = active.toIntArray()

    init {
        active.forEachIndexed { slot, band ->
            val amplitude = 10.0.pow(gainsDb[band] / 40.0)
            val omega = 2 * PI * equalizerFrequencies[band] / sampleRate
            val alpha = sin(omega) / (2 * BAND_Q)
            val a0 = 1 + alpha / amplitude
            val at = slot * COEFFICIENTS
            coefficients[at] = (1 + alpha * amplitude) / a0
            coefficients[at + 1] = -2 * cos(omega) / a0
            coefficients[at + 2] = (1 - alpha * amplitude) / a0
            coefficients[at + 3] = -2 * cos(omega) / a0
            coefficients[at + 4] = (1 - alpha / amplitude) / a0
        }
    }

    val headroom: Double = 1 / max(1.0, (0..RESPONSE_POINTS).maxOf { point ->
        cascadeGain(LOWEST_HZ * (sampleRate * 0.5 / LOWEST_HZ).pow(point.toDouble() / RESPONSE_POINTS))
    })

    fun process(sample: Double, channel: Int): Double {
        var value = sample
        for (slot in bandIds.indices) {
            val c = slot * COEFFICIENTS
            val s = (slot * channels + channel) * 2
            val output = coefficients[c] * value + states[s]
            states[s] = coefficients[c + 1] * value - coefficients[c + 3] * output + states[s + 1]
            states[s + 1] = coefficients[c + 2] * value - coefficients[c + 4] * output
            value = output
        }
        return value * headroom
    }

    /** Continue from the running filter when a slider moves, instead of restarting from silence. */
    fun adoptState(previous: EqualizerFilter) {
        if (previous.channels != channels || previous.sampleRate != sampleRate) return
        for (slot in bandIds.indices) {
            val from = previous.bandIds.indexOf(bandIds[slot])
            if (from >= 0) previous.states.copyInto(
                states, slot * channels * 2, from * channels * 2, (from + 1) * channels * 2,
            )
        }
    }

    fun responseAt(frequency: Double): Double = cascadeGain(frequency) * headroom

    private fun cascadeGain(frequency: Double): Double {
        val omega = 2 * PI * frequency / sampleRate
        var gain = 1.0
        for (slot in bandIds.indices) {
            val c = slot * COEFFICIENTS
            gain *= magnitude(coefficients[c], coefficients[c + 1], coefficients[c + 2], omega) /
                magnitude(1.0, coefficients[c + 3], coefficients[c + 4], omega)
        }
        return gain
    }

    private fun magnitude(first: Double, second: Double, third: Double, omega: Double): Double {
        val real = first + second * cos(omega) + third * cos(2 * omega)
        val imaginary = second * sin(omega) + third * sin(2 * omega)
        return sqrt(real * real + imaginary * imaginary)
    }

    private companion object {
        const val COEFFICIENTS = 5
        const val BAND_Q = 1.41
        const val LOWEST_HZ = 10.0
        const val RESPONSE_POINTS = 256
    }
}

/** Decibels at logarithmically spaced frequencies from 20 Hz to 20 kHz, for drawing the curve. */
internal fun equalizerCurve(bands: List<Float>?, points: Int): List<Float> {
    if (bands == null) return List(points) { 0f }
    val filter = EqualizerFilter(bands, sampleRate = 48_000, channels = 1)
    return List(points) { point ->
        (20 * log10(filter.responseAt(20 * 1_000.0.pow(point / (points - 1.0))))).toFloat()
    }
}
