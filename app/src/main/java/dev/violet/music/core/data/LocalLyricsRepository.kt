package dev.violet.music.core.data

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.media.EmbeddedLyricsReader
import dev.violet.music.core.model.LocalLyrics
import dev.violet.music.core.model.TrackLyrics
import dev.violet.music.core.model.parseLocalLyrics
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Singleton
class LocalLyricsRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val files: LyricsFiles,
    private val database: MusicDatabase,
    private val embedded: EmbeddedLyricsReader,
) {
    /** A file linked by the listener wins over lyrics stored in the audio tags. */
    suspend fun load(trackId: String): TrackLyrics? {
        val linked = files.read(trackId)?.let { parseLocalLyrics(decodeLyrics(it)) }?.takeUnless(LocalLyrics::isEmpty)
        if (linked != null) return TrackLyrics(linked, embedded = false)
        val uri = database.libraryDao().playableTracks(listOf(trackId)).firstOrNull()?.uri ?: return null
        return embedded.read(uri)?.let { TrackLyrics(it, embedded = true) }
    }

    suspend fun save(trackId: String, uri: Uri) {
        val bytes = withContext(Dispatchers.IO) {
            context.contentResolver.openInputStream(uri)?.use(InputStream::readLyrics)
        } ?: throw IOException("Lyrics file could not be opened")
        require(!parseLocalLyrics(decodeLyrics(bytes)).isEmpty) { "Lyrics file has no text" }
        files.write(trackId, bytes)
    }

    suspend fun remove(trackId: String) = files.remove(trackId)
}

internal fun decodeLyrics(bytes: ByteArray): String {
    val utf16 = bytes.size >= 2 &&
        (bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() || bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte())
    val text = if (utf16) decode(bytes, Charsets.UTF_16) else try {
        decode(bytes, Charsets.UTF_8)
    } catch (error: CharacterCodingException) {
        // Many Russian .lrc collections predate UTF-8.
        if (!Charset.isSupported("windows-1251")) throw error
        decode(bytes, Charset.forName("windows-1251"))
    }
    require(text.none { it.isISOControl() && it !in "\n\r\t" }) { "Lyrics file is not plain text" }
    return text
}

private fun decode(bytes: ByteArray, charset: Charset) =
    charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
