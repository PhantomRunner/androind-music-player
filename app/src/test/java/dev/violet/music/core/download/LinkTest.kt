package dev.violet.music.core.download

import android.app.DownloadManager
import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.violet.music.LaunchRequest
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LinkTest {
    @Test
    fun linkIsFoundInSharedTextAndMadeSafe() {
        assertEquals("https://site.test/a.mp3", findLink("Песня: http://site.test/a.mp3, послушай!"))
        assertEquals("https://site.test/a.mp3?x=1&y=2", findLink("HTTPS://site.test/a.mp3?x=1&y=2#t=5"))
        assertEquals("https://site.test/a%20b.mp3", findLink("https://site.test/a%20b.mp3"))
        assertEquals("https://site.test/%D0%AF.mp3", findLink("https://site.test/Я.mp3"))
        assertEquals("https://xn--e1aybc.xn--p1ai/a.mp3", findLink("https://тест.рф/a.mp3"))
        assertEquals("https://site.test/Song_(Live)", findLink("https://site.test/Song_(Live)"))
        assertEquals("https://site.test/a.mp3", findLink("(https://site.test/a.mp3)"))
        for (text in listOf("", "just words", "ftp://site.test/a.mp3", "file:///sdcard/a.mp3", "https://"))
            assertNull(text, findLink(text))
    }

    @Test
    fun sharedTextOnlyOpensTheCheck() {
        val shared = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "https://site.test/a.mp3")
        assertEquals(LaunchRequest.CheckLink("https://site.test/a.mp3"), LaunchRequest.from(shared))
        assertEquals(LaunchRequest.CheckLink(""), LaunchRequest.from(Intent(Intent.ACTION_SEND)))
    }

    @Test
    fun nameComesFromTheServerOrTheAddress() {
        val url = "https://site.test/files/%D0%9F%D0%B5%D1%81%D0%BD%D1%8F+1.mp3?token=1"
        assertEquals("Песня+1.mp3", announcedName(null, url))
        assertEquals("a; b.mp3", announcedName("attachment; filename=\"a; b.mp3\"", url))
        assertEquals("a.mp3", announcedName("attachment; filename=a.mp3; size=5", url))
        assertEquals("Я.mp3", announcedName("attachment; filename=\"x.mp3\"; filename*=UTF-8''%D0%AF.mp3", url))
        // The bytes of UTF-8, read as Latin-1.
        assertEquals("Я.mp3", announcedName("attachment; filename=\"\u00D0\u00AF.mp3\"", url))
        assertEquals("passwd", announcedName("attachment; filename=\"../../etc/passwd\"", url))
    }

    @Test
    fun savedNameFitsTheContentAndTheFileSystem() {
        assertEquals("Song.mp3", fileName("Song.mp3", FileKind.MP3))
        assertEquals("Song.OPUS".lowercase(), fileName("Song.OPUS", FileKind.OGG).lowercase())
        assertEquals("download.flac", fileName("download.php", FileKind.FLAC))
        assertEquals("Song feat.Ivan.mp3", fileName("Song feat.Ivan", FileKind.MP3))
        assertEquals("AC DC Live.mp3", fileName("AC/DC: Live?.mp3", FileKind.MP3))
        assertEquals("track.mp3", fileName("...", FileKind.MP3))
        val long = fileName("Я".repeat(300) + "🎵".repeat(100) + ".mp3", FileKind.MP3)
        assertTrue(long.toByteArray().size <= 205 && long.endsWith("Я.mp3"))
        assertTrue(cleanName("🎵".repeat(100)).none { it == '\uFFFD' } && cleanName("🎵".repeat(100)).length % 2 == 0)
    }

    @Test
    fun contentDecidesWhatAFileIs() {
        for (kind in listOf(FileKind.MP3, FileKind.M4A, FileKind.FLAC)) {
            val file = File("src/androidTest/assets/gapless/first.${kind.extensions.first()}")
            assertEquals(kind, kindOf(file.inputStream().use { it.readHead() }, file.name))
        }
        fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }
        assertEquals(FileKind.MP3, kindOf(ByteArray(400) + bytes(0xFF, 0xFB, 0x90, 0)))
        assertEquals(FileKind.AAC, kindOf(bytes(0xFF, 0xF1, 0x50, 0x80)))
        assertEquals(FileKind.OGG, kindOf("OggS123".toByteArray()))
        assertEquals(FileKind.WAV, kindOf("RIFF1234WAVEfmt ".toByteArray()))
        assertEquals(FileKind.ZIP, kindOf("PK\u0003\u0004".toByteArray()))
        val video = "1234ftypisom0000".toByteArray()
        assertEquals(FileKind.OTHER, kindOf(video, "clip.mp4", "video/mp4"))
        assertEquals(FileKind.M4A, kindOf(video, "song", "audio/mp4"))
        // An error page under the name of a track.
        assertEquals(FileKind.WEB_PAGE, kindOf("\n<!DOCTYPE html><html>".toByteArray(), "song.mp3", "audio/mpeg"))
        assertEquals(FileKind.OTHER, kindOf("{\"error\":1}".toByteArray(), "song.mp3", "audio/mpeg"))
        assertEquals(FileKind.OTHER, kindOf(ByteArray(0)))
    }

    @Test
    fun serverIsAskedOnlyForTheBeginning() {
        val song = "ID3".toByteArray() + ByteArray(5_000)
        val answers = mapOf(
            "/song.mp3" to ("206 Partial\r\nContent-Range: bytes 0-1023/5003" to song.copyOf(1024)),
            "/whole" to ("200 OK\r\nContent-Disposition: attachment; filename=\"whole.mp3\"" to song),
            "/moved" to ("302 Found\r\nLocation: /song.mp3" to ByteArray(0)),
            "/page" to ("200 OK\r\nContent-Type: text/html" to "<html></html>".toByteArray()),
            "/text" to ("200 OK\r\nContent-Type: text/plain" to "words".toByteArray()),
            "/loop" to ("302 Found\r\nLocation: /loop" to ByteArray(0)),
            "/private" to ("403 No" to ByteArray(0)),
            "/broken" to ("500 No" to ByteArray(0)),
        )
        val requests = java.util.Collections.synchronizedList(mutableListOf<String>())
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { socket ->
                    val lines = socket.getInputStream().bufferedReader().let { input ->
                        generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }.toList()
                    }
                    requests += lines
                    val (head, body) = answers[lines.first().split(' ')[1]] ?: ("404 No" to ByteArray(0))
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 $head\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body)
                        flush()
                    }
                }
            }
        }
        try {
            val site = "https://127.0.0.1:${server.localPort}"
            // The local server does not speak HTTPS, which the app insists on.
            val inspector = LinkInspector { URL(it.replace("https:", "http:")).openConnection() as HttpURLConnection }
            fun inspect(path: String, from: String = site) = runBlocking { inspector.inspect(from + path) }
            fun problem(path: String, from: String = site) = (runCatching { inspect(path, from) }.exceptionOrNull() as DownloadException).problem
            assertEquals(LinkPreview("$site/song.mp3", "song.mp3", FileKind.MP3, 5003), inspect("/song.mp3"))
            assertTrue("Range: bytes=0-1023" in requests)
            assertEquals(LinkPreview("$site/whole", "whole.mp3", FileKind.MP3, 5003), inspect("/whole"))
            assertEquals("song.mp3", inspect("/moved").name)
            assertEquals(DownloadProblem.WEB_PAGE, problem("/page"))
            assertEquals(DownloadProblem.UNSUPPORTED, problem("/text"))
            assertEquals(DownloadProblem.REFUSED, problem("/loop"))
            assertEquals(DownloadProblem.FORBIDDEN, problem("/private"))
            assertEquals(DownloadProblem.REFUSED, problem("/broken"))
            assertEquals(DownloadProblem.NOT_FOUND, problem("/missing"))
            // Not the port of the server above: Linux may still accept a connection while that one is closing.
            val silent = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { it.localPort }
            assertEquals(DownloadProblem.NO_CONNECTION, problem("/song.mp3", "https://127.0.0.1:$silent"))
        } finally {
            server.close()
        }
    }

    @Test
    fun reasonsOfAndroidAreExplained() {
        assertEquals(DownloadProblem.NOT_FOUND, systemProblem(404))
        assertEquals(DownloadProblem.FORBIDDEN, systemProblem(403))
        assertEquals(DownloadProblem.REFUSED, systemProblem(503))
        assertEquals(DownloadProblem.INTERRUPTED, systemProblem(DownloadManager.ERROR_CANNOT_RESUME))
        assertEquals(DownloadProblem.NO_SPACE, systemProblem(DownloadManager.ERROR_INSUFFICIENT_SPACE))
        assertEquals(DownloadProblem.FAILED, systemProblem(DownloadManager.ERROR_UNKNOWN))
    }
}
