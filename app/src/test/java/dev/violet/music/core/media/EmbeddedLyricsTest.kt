package dev.violet.music.core.media

import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import com.google.common.collect.ImmutableList
import dev.violet.music.core.data.decodeLyrics
import dev.violet.music.core.model.TimedLyric
import java.nio.charset.Charset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EmbeddedLyricsTest {
    private val language = "rus".toByteArray()

    @Test
    fun readsPlainTextFramesInEveryId3Encoding() {
        val text = "Первая строка\r\nВторая"
        val frames = listOf(
            byteArrayOf(1) + language + "описание".toByteArray(Charsets.UTF_16) + byteArrayOf(0, 0) + text.toByteArray(Charsets.UTF_16),
            byteArrayOf(2) + language + byteArrayOf(0, 0) + text.toByteArray(Charsets.UTF_16BE),
            byteArrayOf(3) + language + byteArrayOf(0) + text.toByteArray(),
            byteArrayOf(0) + language + byteArrayOf(0) + text.toByteArray(Charset.forName("windows-1251")),
        )
        for (frame in frames)
            assertEquals("Первая строка\nВторая", embeddedLyrics(listOf(BinaryFrame("USLT", frame)))?.plainText)
        val latin = byteArrayOf(0) + language + byteArrayOf(0) + "Déjà vu".toByteArray(Charsets.ISO_8859_1)
        assertEquals("Déjà vu", embeddedLyrics(listOf(BinaryFrame("USLT", latin)))?.plainText)
    }

    @Test
    fun prefersSynchronizedLinesOverPlainText() {
        val plain = BinaryFrame("USLT", byteArrayOf(3) + language + byteArrayOf(0) + "plain".toByteArray())
        val lines = synchronizedFrame("One" to 1_000, "Two" to 65_500)
        assertEquals(
            listOf(TimedLyric(1_000, "One"), TimedLyric(65_500, "Two")),
            embeddedLyrics(listOf(plain, lines))?.lines,
        )
        val syllables = synchronizedFrame("Hel" to 1_000, "lo" to 1_300, "\nworld" to 2_000)
        assertEquals(
            listOf(TimedLyric(1_000, "Hello"), TimedLyric(2_000, "world")),
            embeddedLyrics(listOf(syllables))?.lines,
        )
    }

    @Test
    fun readsVorbisAndMp4LyricsIncludingLrcTimestamps() {
        assertEquals(
            listOf(TimedLyric(12_340, "Line")),
            embeddedLyrics(listOf(VorbisComment("lyrics", "[00:12.34]Line")))?.lines,
        )
        assertEquals(
            "Text",
            embeddedLyrics(listOf(TextInformationFrame("USLT", null, ImmutableList.of("Text"))))?.plainText,
        )
    }

    @Test
    fun ignoresDamagedEmptyAndUnrelatedTags() {
        val damaged = listOf(byteArrayOf(), byteArrayOf(3), byteArrayOf(3) + language, byteArrayOf(1) + language + byteArrayOf(0))
        for (bytes in damaged) for (id in listOf("USLT", "SYLT"))
            assertNull(embeddedLyrics(listOf(BinaryFrame(id, bytes))))
        assertNull(embeddedLyrics(listOf(VorbisComment("TITLE", "Lyrics"), VorbisComment("LYRICS", " "))))
    }

    @Test
    fun linkedFilesMayUseTheLegacyCyrillicEncoding() {
        val text = "[00:01.00]Привет"
        assertEquals(text, decodeLyrics(text.toByteArray(Charset.forName("windows-1251"))))
        assertEquals(text, decodeLyrics(text.toByteArray()))
    }

    private fun synchronizedFrame(vararg lines: Pair<String, Int>): BinaryFrame {
        var data = byteArrayOf(3) + language + byteArrayOf(2, 1, 0)
        for ((text, time) in lines) {
            data += text.toByteArray() + byteArrayOf(0)
            for (shift in listOf(24, 16, 8, 0)) data += (time shr shift).toByte()
        }
        return BinaryFrame("SYLT", data)
    }
}
