package dev.violet.music.core.playback

import org.junit.Assert.assertEquals
import org.junit.Test

class ReplayGainVolumeTest {
    @Test
    fun missingInvalidAndPositiveGainStayAtUnity() {
        assertEquals(1f, replayGainVolume(null, 2.0), 0f)
        assertEquals(1f, replayGainVolume(Double.NaN, 2.0), 0f)
        assertEquals(1f, replayGainVolume(6.0, null), 0f)
    }

    @Test
    fun negativeGainAndPeakLimitAttenuate() {
        assertEquals(0.501f, replayGainVolume(-6.0, 0.9), 0.001f)
        assertEquals(0.5f, replayGainVolume(6.0, 2.0), 0.001f)
    }
}
