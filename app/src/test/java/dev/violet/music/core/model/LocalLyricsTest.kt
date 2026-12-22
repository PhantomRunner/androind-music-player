package dev.violet.music.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalLyricsTest {
    @Test
    fun repeatedAndTranslatedLinesAreSortedAndSelectedAfterSeek() {
        val lyrics = parseLocalLyrics(
            """
            [ti:Example]
            [00:03.2][00:09.2]Repeat
            [offset:+200]
            [00:01.00]First
            [00:03.200]Translation
            [00:08]
            """.trimIndent()
        )
        assertEquals(listOf(800L, 3_000L, 7_800L, 9_000L), lyrics.lines.map(TimedLyric::positionMs))
        assertEquals("Repeat\nTranslation", lyrics.lines[1].text)
        assertEquals("", lyrics.lines[2].text)
        assertEquals(-1, lyrics.lineAt(799L))
        assertEquals(3, lyrics.lineAt(12_000L))
        assertEquals(1, lyrics.lineAt(3_000L))
        assertEquals(0, lyrics.lineAt(2_000L))
    }

    @Test
    fun acceptsPlainUnicodeAndSkipsMetadataWithoutLyrics() {
        assertEquals("Первая строка\nDeuxième ligne", parseLocalLyrics("\uFEFFПервая строка\r\nDeuxième ligne").plainText)
        assertTrue(parseLocalLyrics("[ar:Artist]\n[offset:+100]").isEmpty)
    }
}
