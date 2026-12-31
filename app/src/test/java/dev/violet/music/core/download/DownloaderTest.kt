package dev.violet.music.core.download

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.violet.music.core.data.SettingsRepository
import dev.violet.music.core.database.MusicDatabase
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.charset.Charset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private val SONG = "ID3".toByteArray() + ByteArray(200_000) { it.toByte() }

@RunWith(AndroidJUnit4::class)
class DownloaderTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database =
        Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).allowMainThreadQueries().build()

    private class Request(val url: String, val file: String, val wifiOnly: Boolean)

    private val system = object : SystemDownloads {
        val requests = mutableMapOf<Long, Request>()
        val states = mutableMapOf<Long, SystemDownloads.Progress>()
        val removed = mutableListOf<Long>()
        override val directory = File(context.cacheDir, "unfinished").apply { mkdirs() }
        override fun start(url: String, title: String, file: String, wifiOnly: Boolean): Long {
            val id = requests.size + 1L
            requests[id] = Request(url, file, wifiOnly)
            states[id] = SystemDownloads.Progress(DownloadStep.WAITING)
            return id
        }
        override fun progress() = states.toMap()
        override fun remove(id: Long) {
            removed += id
            states.remove(id)
            requests[id]?.let { File(directory, it.file).delete() }
        }
    }

    private val music = object : MusicFolder {
        val files = linkedMapOf<String, ByteArray>()
        var broken = false
        override fun has(name: String, size: Long) =
            files.any { it.key.substringAfterLast('/') == name && it.value.size.toLong() == size }
        override suspend fun save(folders: List<String>, name: String, kind: FileKind, write: suspend (OutputStream) -> Unit) {
            if (broken) throw IOException()
            val output = ByteArrayOutputStream()
            write(output)
            files[(folders + name).joinToString("/")] = output.toByteArray()
        }
    }

    private lateinit var downloader: Downloader

    @Before fun open() {
        downloader = Downloader(LinkInspector { throw IOException() }, system, music, DownloadStore(context), SettingsRepository(database))
    }

    @After fun close() = database.close()

    private val only get() = downloader.downloads.value.single()

    private fun start(name: String = "song.mp3", url: String = "https://site.test/$name") =
        runBlocking { downloader.start(LinkPreview(url, name, FileKind.MP3, 10)) }

    /** The bytes have arrived, and Android says so. */
    private fun arrive(content: ByteArray, id: Long = only.systemId) = runBlocking {
        File(system.directory, requireNotNull(system.requests[id]).file).writeBytes(content)
        system.states[id] = SystemDownloads.Progress(DownloadStep.SAVING)
        assertTrue(downloader.refresh())
        downloader.save()
    }

    private fun fail(problem: DownloadProblem, id: Long = only.systemId) = runBlocking {
        system.states[id] = SystemDownloads.Progress(DownloadStep.FAILED, problem = problem)
        downloader.refresh()
    }

    private fun zip(vararg names: String, charset: Charset = Charsets.UTF_8) = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes, charset).use { zip ->
            names.forEachIndexed { index, name ->
                zip.putNextEntry(ZipEntry(name))
                if (!name.endsWith('/')) zip.write(SONG + index.toByte())
                zip.closeEntry()
            }
        }
    }.toByteArray()

    @Test
    fun trackGoesFromTheQueueToTheMusicFolder() = runBlocking {
        start()
        start()
        assertEquals("The same link is not taken twice", DownloadStep.WAITING, only.step)
        system.states[1] = SystemDownloads.Progress(DownloadStep.LOADING, 5, 10)
        assertFalse(downloader.refresh())
        assertEquals(5L to 10L, only.received to only.total)
        arrive(SONG)
        assertEquals(DownloadStep.DONE to 1, only.step to only.saved)
        assertTrue(SONG.contentEquals(music.files.getValue("song.mp3")))
        assertEquals(listOf(1L), system.removed)
        assertTrue(system.directory.list().orEmpty().isEmpty())
        // The same file again is recognised even when the server hid its size.
        start()
        arrive(SONG, 2)
        assertEquals(1, downloader.downloads.value.first().alreadyThere)
        assertEquals(1, music.files.size)
    }

    @Test
    fun albumKeepsItsDiscsAndLeavesOutTheRest() {
        start("Album.zip")
        arrive(zip("Artist/", "Artist/CD 1/01.mp3", "Artist/CD 2/01.mp3", "Artist/cover.jpg", "__MACOSX/Artist/CD 1/._01.mp3", "../../evil.txt"))
        assertEquals(DownloadStep.DONE to 2, only.step to only.saved)
        assertEquals(setOf("Album/CD 1/01.mp3", "Album/CD 2/01.mp3"), music.files.keys)
    }

    @Test
    fun namesFromAnOldWindowsArchiveAreReadable() {
        start("Альбом.zip")
        arrive(zip("Кино/Группа крови.mp3", charset = Charset.forName("IBM866")))
        assertEquals(setOf("Альбом/Группа крови.mp3"), music.files.keys)
    }

    @Test
    fun interruptedAlbumContinuesFromWhereItStopped() = runBlocking {
        start("Album.zip")
        music.files["Album/01.mp3"] = SONG + 0
        arrive(zip("01.mp3", "02.mp3"))
        assertEquals(1 to 1, only.saved to only.alreadyThere)
    }

    @Test
    fun whatIsNotMusicIsExplainedAndNotSaved() {
        for ((content, problem) in listOf(
            "<html>sign in</html>".toByteArray() to DownloadProblem.WEB_PAGE,
            "words".toByteArray() to DownloadProblem.UNSUPPORTED,
            zip("readme.txt") to DownloadProblem.EMPTY_ARCHIVE,
            zip("01.mp3").let { it.copyOf(it.size / 2) } to DownloadProblem.DAMAGED,
        )) {
            start()
            arrive(content)
            assertEquals(problem, only.problem)
            runBlocking { downloader.forgetFinished() }
        }
        // One flipped byte inside a stored track.
        val stored = ByteArrayOutputStream().also { bytes ->
            ZipOutputStream(bytes).use { zip ->
                zip.setLevel(0)
                zip.putNextEntry(ZipEntry("01.mp3"))
                zip.write(SONG)
                zip.closeEntry()
            }
        }.toByteArray().also { it[50_000] = (it[50_000] + 1).toByte() }
        start()
        arrive(stored)
        assertEquals(DownloadProblem.DAMAGED, only.problem)
        music.broken = true
        runBlocking { downloader.forgetFinished() }
        start()
        arrive(SONG)
        assertEquals(DownloadProblem.FAILED, only.problem)
        assertTrue(music.files.isEmpty())
        assertTrue(system.states.isEmpty())
    }

    @Test
    fun brokenConnectionStartsAgainOnlyAFewTimes() {
        start()
        repeat(3) {
            fail(DownloadProblem.INTERRUPTED)
            assertEquals(DownloadStep.WAITING, only.step)
        }
        fail(DownloadProblem.INTERRUPTED)
        assertEquals(DownloadStep.FAILED to DownloadProblem.INTERRUPTED, only.step to only.problem)
        assertEquals(4, system.requests.values.map { it.file }.toSet().size)
        runBlocking { downloader.retry(only.key) }
        assertEquals(DownloadStep.WAITING, only.step)
        arrive(SONG)
        assertEquals(DownloadStep.DONE, only.step)
    }

    @Test
    fun cancellingWorksHereAndInTheNotification() = runBlocking {
        start()
        downloader.remove(only.key)
        assertEquals(listOf(1L), system.removed)
        assertTrue(downloader.downloads.value.isEmpty())
        start()
        system.states.clear()
        downloader.refresh()
        assertTrue(downloader.downloads.value.isEmpty())
    }

    @Test
    fun switchLetsGoOfDownloadsThatWaitForWifi() = runBlocking {
        downloader.wifiOnly(true)
        start()
        assertTrue(system.requests.getValue(1).wifiOnly)
        downloader.wifiOnly(false)
        assertEquals(listOf(1L), system.removed)
        assertFalse(system.requests.getValue(only.systemId).wifiOnly)
    }

    @Test
    fun listSurvivesARestart() {
        start()
        start("other.mp3")
        fail(DownloadProblem.NOT_FOUND, 1)
        val before = downloader.downloads.value
        open()
        assertEquals(before, downloader.downloads.value)
        assertEquals(DownloadProblem.NOT_FOUND, downloader.downloads.value.last().problem)
    }

    @Test
    fun hugeFileIsRefusedBeforeItStarts() {
        val error = runCatching {
            runBlocking { downloader.start(LinkPreview("https://site.test/a.zip", "a.zip", FileKind.ZIP, Long.MAX_VALUE / 4)) }
        }.exceptionOrNull()
        assertEquals(DownloadProblem.NO_SPACE, (error as DownloadException).problem)
        assertTrue(system.requests.isEmpty())
    }
}
