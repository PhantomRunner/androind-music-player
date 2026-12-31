package dev.violet.music.core.download

import java.io.File
import java.io.IOException
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

/** Far more than any album. Stops an archive made to fill the phone. */
private const val MAX_TRACKS = 2_000
private const val MAX_FOLDERS = 3
private val AUDIO = FileKind.entries.filter { it.audio }

/** A track in an archive. [folders] tell discs apart and leave out a folder that holds everything. */
internal data class ArchivedTrack(val entry: ZipEntry, val folders: List<String>, val name: String, val kind: FileKind)

/** Names in archives made by older Windows programs are in the DOS encoding. */
internal fun openArchive(file: File): ZipFile = readable(file, Charsets.UTF_8) ?: readable(file, Charset.forName("IBM866"))
    ?: throw DownloadException(DownloadProblem.DAMAGED)

/** Null if the archive cannot be read this way. The names are checked only when they are listed. */
private fun readable(file: File, charset: Charset): ZipFile? {
    var archive: ZipFile? = null
    return try {
        archive = ZipFile(file, charset)
        archive.entries().asSequence().forEach { it.name }
        archive
    } catch (_: IOException) {
        archive?.close()
        null
    } catch (_: IllegalArgumentException) {
        archive?.close()
        null
    }
}

internal fun ZipFile.tracks(): List<ArchivedTrack> {
    val found = entries().asSequence().filterNot { it.isDirectory }.mapNotNull { entry ->
        val parts = entry.name.split('/', '\\').filter { it.isNotBlank() && it != "." && it != ".." }
        val name = parts.lastOrNull() ?: return@mapNotNull null
        val extension = name.substringAfterLast('.', "").lowercase()
        val kind = AUDIO.firstOrNull { extension in it.extensions } ?: return@mapNotNull null
        // Service files that macOS adds next to the real ones.
        if (name.startsWith("._") || parts.first() == "__MACOSX") return@mapNotNull null
        ArchivedTrack(entry, parts.dropLast(1).map(::cleanName).filter(String::isNotEmpty), fileName(name, kind), kind)
    }.take(MAX_TRACKS + 1).toList()
    if (found.isEmpty()) throw DownloadException(DownloadProblem.EMPTY_ARCHIVE)
    if (found.size > MAX_TRACKS) throw DownloadException(DownloadProblem.UNSUPPORTED)
    var shared = found.first().folders
    for (track in found) shared = shared.zip(track.folders).takeWhile { (a, b) -> a == b }.map { it.first }
    return found.map { it.copy(folders = it.folders.drop(shared.size).take(MAX_FOLDERS)) }
}
