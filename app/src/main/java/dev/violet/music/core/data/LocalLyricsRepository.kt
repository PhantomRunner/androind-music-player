package dev.violet.music.core.data

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.violet.music.core.model.LocalLyrics
import dev.violet.music.core.model.parseLocalLyrics
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val MAX_LYRICS_BYTES = 256 * 1024

@Singleton
class LocalLyricsRepository @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val edits = Mutex()

    suspend fun load(trackId: String): LocalLyrics? = access {
        val bytes = try {
            lyricsFile(trackId).openRead().use(InputStream::readLyrics)
        } catch (_: FileNotFoundException) {
            return@access null
        }
        parseLocalLyrics(decodeLyrics(bytes)).takeUnless(LocalLyrics::isEmpty)
    }

    suspend fun save(trackId: String, uri: Uri) = access {
        val bytes = context.contentResolver.openInputStream(uri)?.use(InputStream::readLyrics)
            ?: throw IOException("Lyrics file could not be opened")
        val source = decodeLyrics(bytes)
        require(!parseLocalLyrics(source).isEmpty) { "Lyrics file has no text" }
        val file = lyricsFile(trackId)
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    suspend fun remove(trackId: String) = access { lyricsFile(trackId).delete() }

    private suspend fun <T> access(block: () -> T): T =
        withContext(Dispatchers.IO) { edits.withLock { block() } }

    private fun lyricsFile(trackId: String): AtomicFile {
        val hash = MessageDigest.getInstance("SHA-256").digest(trackId.toByteArray(Charsets.UTF_8))
        val name = Base64.encodeToString(hash, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        return AtomicFile(File(File(context.noBackupFilesDir, "lyrics"), "$name.lrc"))
    }
}

private fun InputStream.readLyrics(): ByteArray {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8_192)
    while (true) {
        val size = read(buffer)
        if (size < 0) break
        if (output.size() > MAX_LYRICS_BYTES - size) throw IOException("Lyrics file is too large")
        output.write(buffer, 0, size)
    }
    return output.toByteArray()
}

private fun decodeLyrics(bytes: ByteArray): String {
    val charset = when {
        bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16
        bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16
        else -> Charsets.UTF_8
    }
    val text = charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
    require(text.none { it.isISOControl() && it !in "\n\r\t" }) { "Lyrics file is not plain text" }
    return text
}
