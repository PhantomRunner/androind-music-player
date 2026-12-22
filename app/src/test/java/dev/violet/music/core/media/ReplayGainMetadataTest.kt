package dev.violet.music.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ReplayGainMetadataTest {
    @Test
    fun readsDecimalGainAndPeakFromTags() {
        assertEquals(-9.42, checkNotNull(parseReplayGain(" -9.42 dB ")), 0.001)
        assertEquals(3.0, checkNotNull(parseReplayGain("+3 DB")), 0.001)
        assertEquals(1.12, checkNotNull(parseReplayPeak("1.12")), 0.001)
        assertNull(parseReplayGain(null))
        assertNull(parseReplayGain("NaN"))
        assertNull(parseReplayGain("-999 dB"))
        assertNull(parseReplayPeak("0"))
    }
}
