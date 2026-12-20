package dev.violet.music.core.playback

import kotlin.math.pow

internal const val REPLAY_GAIN_DB = "violet.replayGain.gainDb"
internal const val REPLAY_GAIN_PEAK = "violet.replayGain.peak"

internal fun replayGainVolume(gainDb: Double?, peak: Double?): Float {
    if (gainDb == null || !gainDb.isFinite()) return 1f
    val limit = if (peak != null && peak.isFinite() && peak > 1.0) 1.0 / peak else 1.0
    return 10.0.pow(gainDb / 20.0).coerceAtMost(limit).toFloat()
}
