package dev.violet.music.core.model

import kotlin.math.pow

/** Centre frequencies of the graphic equalizer, one octave apart. */
val equalizerFrequencies = listOf(31.25, 62.5, 125.0, 250.0, 500.0, 1_000.0, 2_000.0, 4_000.0, 8_000.0, 16_000.0)

const val MAX_BAND_GAIN_DB = 12f
const val MIN_PLAYBACK_SPEED = 0.5f
const val MAX_PLAYBACK_SPEED = 2f
const val MAX_PITCH_SEMITONES = 6

private val flatBands = List(equalizerFrequencies.size) { 0f }

enum class EqualizerPreset(val bands: List<Float>) {
    FLAT(flatBands),
    BASS(listOf(7f, 6f, 5f, 2.5f, 0f, 0f, 0f, 0f, 0f, 0f)),
    TREBLE(listOf(0f, 0f, 0f, 0f, 0f, 1f, 2.5f, 4.5f, 6f, 6.5f)),
    VOCAL(listOf(-3f, -2.5f, -1.5f, 0.5f, 3f, 4.5f, 4f, 2.5f, 0.5f, -1f)),
    ROCK(listOf(4.5f, 4f, 2.5f, 0f, -1.5f, -0.5f, 1.5f, 3f, 4f, 4f)),
    ELECTRONIC(listOf(5.5f, 5f, 2.5f, 0f, -2f, 1f, 0.5f, 2f, 4.5f, 5f)),
    ACOUSTIC(listOf(3f, 3f, 2f, 0.5f, 1f, 1f, 2f, 2.5f, 2f, 1.5f)),
    CLASSICAL(listOf(3.5f, 3f, 2f, 1f, -0.5f, -0.5f, 0f, 1.5f, 2.5f, 3f)),
    QUIET(listOf(6f, 4.5f, 2f, 0f, -1f, 0f, 0.5f, 2f, 4f, 5f)),
}

data class SoundSettings(
    val equalizerEnabled: Boolean = false,
    val bands: List<Float> = flatBands,
    val speed: Float = 1f,
    val pitchSemitones: Int = 0,
    val skipSilence: Boolean = false,
) {
    /** Null keeps decoded audio untouched, down to the last sample. */
    val activeBands: List<Float>? get() = bands.takeIf { equalizerEnabled && it.any { gain -> gain != 0f } }

    val preset: EqualizerPreset? get() = EqualizerPreset.entries.firstOrNull { it.bands == bands }

    fun withBand(index: Int, gainDb: Float) =
        copy(bands = bands.mapIndexed { at, gain -> if (at == index) bandGain(gainDb) else gain })
}

fun encodeBands(bands: List<Float>): String = bands.joinToString(",")

/** A damaged or foreign value falls back to a flat curve instead of a partial one. */
fun decodeBands(value: String?): List<Float> {
    val gains = value?.split(',')?.map { it.trim().toFloatOrNull()?.takeIf(Float::isFinite) } ?: return flatBands
    if (gains.size != equalizerFrequencies.size || gains.any { it == null }) return flatBands
    return gains.map { bandGain(requireNotNull(it)) }
}

fun playbackSpeed(value: Float?): Float =
    value?.takeIf(Float::isFinite)?.coerceIn(MIN_PLAYBACK_SPEED, MAX_PLAYBACK_SPEED) ?: 1f

fun pitchSemitones(value: Int?): Int = (value ?: 0).coerceIn(-MAX_PITCH_SEMITONES, MAX_PITCH_SEMITONES)

fun pitchRatio(semitones: Int): Float = 2f.pow(semitones / 12f)

// Half-decibel steps keep stored curves comparable with presets.
private fun bandGain(value: Float): Float =
    (Math.round(value * 2f) / 2f).coerceIn(-MAX_BAND_GAIN_DB, MAX_BAND_GAIN_DB)
