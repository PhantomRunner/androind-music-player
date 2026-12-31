package dev.violet.music.core.download

import dev.violet.music.core.data.SettingsRepository
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.CRC32
import java.util.zip.CheckedInputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

private const val MAX_ATTEMPTS = 3
private const val FINISHED_KEPT = 50
private const val SPARE_BYTES = 50L * 1024 * 1024

/** Downloads tracks and albums by link and puts them into the music folder of the phone. */
@Singleton
class Downloader @Inject constructor(
    private val inspector: LinkInspector,
    private val system: SystemDownloads,
    private val music: MusicFolder,
    private val store: DownloadStore,
    private val settings: SettingsRepository,
) {
    private val mutableDownloads = MutableStateFlow(store.read())

    /** Newest first. */
    val downloads = mutableDownloads.asStateFlow()

    /** Guards the list together with what Android downloads. */
    private val list = Mutex()
    private val saving = Mutex()

    /** Throws [DownloadException] when [text] leads to nothing that can be downloaded. */
    suspend fun inspect(text: String): LinkPreview {
        val link = findLink(text) ?: throw DownloadException(DownloadProblem.NO_LINK)
        val preview = inspector.inspect(link)
        val size = preview.size
        return withContext(Dispatchers.IO) {
            preview.copy(exists = size != null && preview.kind.audio && music.has(preview.name, size))
        }
    }

    suspend fun start(preview: LinkPreview) = change {
        if (downloads.value.any { it.url == preview.url && !it.finished }) return@change
        // The finished file is copied, and an archive is unpacked, before the download is removed.
        if (preview.size != null && system.directory.usableSpace < preview.size * 2 + SPARE_BYTES)
            throw DownloadException(DownloadProblem.NO_SPACE)
        val download = Download(UUID.randomUUID().toString(), preview.url, preview.name, settings.wifiOnlyDownloads.first())
        val started = started(download)
        edit { listOf(started) + it }
    }

    suspend fun retry(key: String) = change {
        val download = downloads.value.firstOrNull { it.key == key && it.step == DownloadStep.FAILED } ?: return@change
        val started = started(download.copy(attempts = 0, wifiOnly = settings.wifiOnlyDownloads.first()))
        replace(started)
    }

    /** Stops a download or forgets a finished one. Saved music stays. */
    suspend fun remove(key: String) = change {
        val download = downloads.value.firstOrNull { it.key == key && it.step != DownloadStep.SAVING } ?: return@change
        if (download.loading) system.remove(download.systemId)
        edit { all -> all.filterNot { it.key == key } }
    }

    suspend fun forgetFinished() = change { edit { all -> all.filterNot { it.finished } } }

    /** Turning the switch off also lets go of downloads that are waiting for Wi-Fi. */
    suspend fun wifiOnly(enabled: Boolean) = change {
        settings.wifiOnlyDownloads(enabled)
        if (enabled) return@change
        for (download in downloads.value) if (download.wifiOnly && download.step == DownloadStep.WAITING) {
            system.remove(download.systemId)
            replace(started(download.copy(wifiOnly = false)))
        }
    }

    /** Takes over what has changed in Android. Returns true if something waits for [save]. */
    suspend fun refresh(): Boolean {
        change {
            if (downloads.value.any { it.loading }) {
                val progress = system.progress()
                for (download in downloads.value) if (download.loading) refresh(download, progress[download.systemId])
            }
            val kept = downloads.value.mapTo(HashSet()) { it.file }
            system.directory.listFiles().orEmpty().filterNot { it.name in kept }.forEach { it.delete() }
        }
        return downloads.value.any { it.step == DownloadStep.SAVING }
    }

    private fun refresh(download: Download, now: SystemDownloads.Progress?) {
        when {
            // Cancelled in the notification.
            now == null -> edit { all -> all.filterNot { it.key == download.key } }
            now.step != DownloadStep.FAILED ->
                replace(download.copy(step = now.step, received = now.received, total = now.total))
            else -> {
                system.remove(download.systemId)
                if (now.problem == DownloadProblem.INTERRUPTED && download.attempts < MAX_ATTEMPTS)
                    replace(started(download.copy(attempts = download.attempts + 1)))
                else replace(download.copy(step = DownloadStep.FAILED, problem = now.problem))
            }
        }
    }

    /** Puts everything that has arrived into the music folder. */
    suspend fun save() = saving.withLock {
        withContext(Dispatchers.IO) {
            while (true) {
                val download = downloads.value.firstOrNull { it.step == DownloadStep.SAVING } ?: break
                val result = try {
                    save(download)
                } catch (cancelled: CancellationException) {
                    // The next call starts this file again and skips what is already saved.
                    throw cancelled
                } catch (error: DownloadException) {
                    download.copy(step = DownloadStep.FAILED, problem = error.problem)
                } catch (_: Exception) {
                    download.copy(step = DownloadStep.FAILED, problem = DownloadProblem.FAILED)
                }
                withContext(NonCancellable) {
                    change {
                        replace(result)
                        system.remove(download.systemId)
                    }
                }
            }
        }
    }

    private suspend fun save(download: Download): Download {
        val file = File(system.directory, download.file)
        val done = download.copy(step = DownloadStep.DONE)
        // The server may answer differently the second time, so the file itself is checked again.
        val kind = kindOf(file.inputStream().use { it.readHead() }, download.name)
        return when {
            kind == FileKind.ZIP -> unpack(file, done)
            kind == FileKind.WEB_PAGE -> throw DownloadException(DownloadProblem.WEB_PAGE)
            !kind.audio -> throw DownloadException(DownloadProblem.UNSUPPORTED)
            else -> {
                val name = fileName(download.name, kind)
                if (music.has(name, file.length())) return done.copy(alreadyThere = 1)
                requireSpace(file.length())
                music.save(emptyList(), name, kind) { output -> file.inputStream().use { copy(it, output, file.length()) } }
                done.copy(saved = 1)
            }
        }
    }

    private suspend fun unpack(file: File, done: Download): Download = openArchive(file).use { archive ->
        val tracks = archive.tracks()
        val missing = tracks.filterNot { music.has(it.name, it.entry.size) }
        requireSpace(missing.sumOf { it.entry.size.coerceAtLeast(0) })
        val album = cleanName(done.name.removeSuffix(".zip")).ifEmpty { "album" }
        for (track in missing) {
            music.save(listOf(album) + track.folders, track.name, track.kind) { output ->
                try {
                    val input = CheckedInputStream(archive.getInputStream(track.entry), CRC32())
                    input.use { copy(it, output, track.entry.size) }
                    if (track.entry.crc != -1L && input.checksum.value != track.entry.crc) throw DownloadException(DownloadProblem.DAMAGED)
                } catch (error: java.util.zip.ZipException) {
                    // Also thrown for an archive with a password.
                    throw DownloadException(DownloadProblem.DAMAGED, error)
                }
            }
        }
        done.copy(saved = missing.size, alreadyThere = tracks.size - missing.size)
    }

    private fun requireSpace(size: Long) {
        if (system.directory.usableSpace < size + SPARE_BYTES) throw DownloadException(DownloadProblem.NO_SPACE)
    }

    /** Copies exactly [size] bytes, so an archive cannot unpack into more than it promised. */
    private suspend fun copy(input: InputStream, output: OutputStream, size: Long) {
        val buffer = ByteArray(64 * 1024)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val count = input.read(buffer)
            if (count < 0) break
            total += count
            if (total > size) break
            output.write(buffer, 0, count)
        }
        if (total != size) throw DownloadException(DownloadProblem.DAMAGED)
    }

    private fun started(download: Download): Download {
        val file = UUID.randomUUID().toString()
        return download.copy(
            step = DownloadStep.WAITING, problem = null, received = 0, total = null, file = file,
            systemId = system.start(download.url, download.name, file, download.wifiOnly),
        )
    }

    /** Android reports a switched-off or broken download service in several ways. */
    private suspend fun change(action: suspend () -> Unit) = list.withLock {
        withContext(Dispatchers.IO) {
            try {
                action()
            } catch (error: CancellationException) {
                throw error
            } catch (error: DownloadException) {
                throw error
            } catch (error: Exception) {
                throw DownloadException(DownloadProblem.FAILED, error)
            }
        }
    }

    private fun replace(download: Download) = edit { all -> all.map { if (it.key == download.key) download else it } }

    private fun edit(action: (List<Download>) -> List<Download>) {
        val before = downloads.value
        mutableDownloads.update { all ->
            val changed = action(all)
            changed - changed.filter { it.finished }.drop(FINISHED_KEPT).toSet()
        }
        // Progress alone changes twice a second and is not worth writing.
        if (before.map(::lasting) != downloads.value.map(::lasting)) store.write(downloads.value)
    }

    private fun lasting(download: Download) = download.copy(received = 0, total = null)
}
