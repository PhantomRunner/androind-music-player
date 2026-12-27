package dev.violet.music.core.data

import android.content.Context
import android.util.AtomicFile
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal const val MAX_LYRICS_BYTES = 256 * 1024

/** Private copies of the lyrics files that the listener linked to tracks. */
@Singleton
class LyricsFiles @Inject constructor(@param:ApplicationContext private val context: Context) {
    private val edits = Mutex()
    private val directory get() = File(context.noBackupFilesDir, "lyrics")

    suspend fun read(trackId: String): ByteArray? = access { readFile(trackId) }

    suspend fun write(trackId: String, bytes: ByteArray) = access { writeFile(trackId, bytes) }

    suspend fun remove(trackId: String) = access { file(trackId).delete() }

    /** Tracks from [trackIds] that have a linked file. */
    suspend fun linked(trackIds: List<String>): List<String> = access {
        val names = directory.list()?.toSet().orEmpty()
        if (names.isEmpty()) emptyList() else trackIds.filter { fileName(it) in names }
    }

    /** Returns false when the target already has its own lyrics. */
    suspend fun writeIfAbsent(trackId: String, bytes: ByteArray): Boolean = access {
        if (readFile(trackId) != null) false else true.also { writeFile(trackId, bytes) }
    }

    suspend fun move(from: String, to: String) = access {
        val bytes = readFile(from) ?: return@access
        if (readFile(to) == null) writeFile(to, bytes)
        file(from).delete()
    }

    private suspend fun <T> access(block: () -> T): T =
        withContext(Dispatchers.IO) { edits.withLock { block() } }

    private fun readFile(trackId: String): ByteArray? = try {
        file(trackId).openRead().use(InputStream::readLyrics)
    } catch (_: FileNotFoundException) {
        null
    }

    private fun writeFile(trackId: String, bytes: ByteArray) {
        val file = file(trackId)
        val output = file.startWrite()
        try {
            output.write(bytes)
            file.finishWrite(output)
        } catch (error: Exception) {
            file.failWrite(output)
            throw error
        }
    }

    private fun file(trackId: String) = AtomicFile(File(directory, fileName(trackId)))

    private fun fileName(trackId: String): String {
        val hash = MessageDigest.getInstance("SHA-256").digest(trackId.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(hash, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) + ".lrc"
    }
}

internal fun InputStream.readLyrics(): ByteArray {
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
