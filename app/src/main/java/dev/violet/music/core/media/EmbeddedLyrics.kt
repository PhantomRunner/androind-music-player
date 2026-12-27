package dev.violet.music.core.media

import android.content.Context
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.metadata.id3.BinaryFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.violet.music.core.model.LocalLyrics
import dev.violet.music.core.model.TimedLyric
import dev.violet.music.core.model.parseLocalLyrics
import java.nio.charset.Charset
import java.util.Locale
import javax.inject.Inject

private const val MAX_EMBEDDED_CHARACTERS = 256 * 1024
private const val LANGUAGE_BYTES = 3
private const val MILLISECOND_TIMESTAMPS = 2
private const val LYRICS_CONTENT = 1

class EmbeddedLyricsReader @Inject constructor(@param:ApplicationContext private val context: Context) {
    suspend fun read(uri: String): LocalLyrics? = readAudioMetadata(context, uri)?.let(::embeddedLyrics)
}

/** Synchronized text wins over plain text when a file carries both. */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun embeddedLyrics(entries: List<Metadata.Entry>): LocalLyrics? {
    val found = entries.mapNotNull { entry ->
        when (entry) {
            is BinaryFrame -> when (entry.id) {
                "SYLT", "SLT" -> synchronizedLyrics(entry.data)
                "USLT", "ULT" -> unsynchronizedText(entry.data)?.let(::parse)
                else -> null
            }
            // MP4 files expose their lyrics atom under the ID3 name.
            is TextInformationFrame -> when {
                entry.id == "USLT" -> parse(entry.values.joinToString("\n"))
                entry.id == "TXXX" && entry.description.isLyricsKey() -> parse(entry.values.joinToString("\n"))
                else -> null
            }
            is VorbisComment -> if (entry.key.isLyricsKey()) parse(entry.value) else null
            else -> null
        }
    }.filterNot(LocalLyrics::isEmpty)
    return found.firstOrNull { it.lines.isNotEmpty() } ?: found.firstOrNull()
}

private fun String?.isLyricsKey() =
    this?.uppercase(Locale.ROOT) in setOf("LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS", "SYNCEDLYRICS")

private fun parse(text: String): LocalLyrics? =
    text.takeIf { it.length <= MAX_EMBEDDED_CHARACTERS }?.replace("\r\n", "\n")?.replace('\r', '\n')
        ?.filterNot { it.isISOControl() && it != '\n' && it != '\t' }
        ?.let(::parseLocalLyrics)

private fun unsynchronizedText(data: ByteArray): String? {
    if (data.size <= 1 + LANGUAGE_BYTES) return null
    val encoding = data[0].toInt()
    val start = skipText(data, 1 + LANGUAGE_BYTES, encoding) ?: return null
    return decodeText(data, start, data.size, encoding)
}

private fun synchronizedLyrics(data: ByteArray): LocalLyrics? {
    if (data.size < 6 || data[4].toInt() != MILLISECOND_TIMESTAMPS || data[5].toInt() != LYRICS_CONTENT) return null
    val encoding = data[0].toInt()
    var at = skipText(data, 6, encoding) ?: return null
    val parts = mutableListOf<TimedLyric>()
    while (at < data.size) {
        val next = skipText(data, at, encoding) ?: break
        if (next + 4 > data.size) break
        val time = (0 until 4).fold(0L) { value, byte -> value shl 8 or (data[next + byte].toLong() and 0xff) }
        parts += TimedLyric(time, decodeText(data, at, next, encoding).trimEnd('\u0000'))
        at = next + 4
    }
    // Karaoke files store syllables and mark each new line with a leading break.
    val syllables = parts.drop(1).any { it.text.startsWith('\n') } && parts.drop(1).any { !it.text.startsWith('\n') }
    val lines = mutableListOf<TimedLyric>()
    for (part in parts) {
        val last = lines.lastOrNull()
        if (syllables && last != null && !part.text.startsWith('\n')) {
            lines[lines.lastIndex] = last.copy(text = last.text + part.text)
        } else lines += part.copy(text = part.text.removePrefix("\n"))
    }
    return LocalLyrics(
        lines.groupBy(TimedLyric::positionMs).toSortedMap().map { (position, same) ->
            TimedLyric(position, same.joinToString("\n") { it.text.trim() }.trim())
        }
    )
}

/** Index after the terminator of the text that starts at [from]. */
private fun skipText(data: ByteArray, from: Int, encoding: Int): Int? {
    val wide = encoding == 1 || encoding == 2
    var at = from
    while (at < data.size) {
        if (!wide && data[at] == 0.toByte()) return at + 1
        if (wide && at + 1 < data.size && data[at] == 0.toByte() && data[at + 1] == 0.toByte()) return at + 2
        at += if (wide) 2 else 1
    }
    return null
}

private fun decodeText(data: ByteArray, from: Int, to: Int, encoding: Int): String {
    val charset = when (encoding) {
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> singleByteCharset(data, from, to)
    }
    // Some writers repeat the byte order mark at every line instead of only at the start.
    return String(data, from, to - from, charset).replace("\uFEFF", "")
}

/** Older Russian taggers wrote Windows-1251 into frames that are declared as Latin-1. */
private fun singleByteCharset(data: ByteArray, from: Int, to: Int): Charset {
    var ascii = 0
    var high = 0
    for (index in from until to) {
        val value = data[index].toInt() and 0xff
        if (value >= 0xC0) high++
        else if (value.toChar() in 'a'..'z' || value.toChar() in 'A'..'Z') ascii++
    }
    return if (high > ascii && Charset.isSupported("windows-1251")) Charset.forName("windows-1251")
    else Charsets.ISO_8859_1
}
