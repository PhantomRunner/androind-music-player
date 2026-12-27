package dev.violet.music.core.update

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Looper
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.violet.music.BuildConfig
import dev.violet.music.core.data.SettingsRepository
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.playback.PlaybackCommands
import java.io.File
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.security.MessageDigest
import kotlin.concurrent.thread
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

private const val REPOSITORY = "owner/player"

@RunWith(AndroidJUnit4::class)
class AppUpdaterTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val database =
        Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).allowMainThreadQueries().build()
    private val settings = SettingsRepository(database)
    private var release: AppRelease? = AppRelease("99.0", "https://example.test/app.apk", 3, null)
    private var online = true
    private var failure: IOException? = null
    private var downloads = 0
    private var accepted = true
    private var silent = true
    private var installs = 0
    private val updater = AppUpdater(
        context,
        object : ReleaseSource {
            override suspend fun latest() = failure?.let { throw it } ?: if (online) release else throw IOException()
            override suspend fun download(release: AppRelease, target: File) {
                downloads++
                target.writeText("apk")
            }
        },
        object : UpdateInstaller {
            override val unattended get() = silent
            override suspend fun accepts(apk: File) = accepted
            override suspend fun install(apk: File) { installs++ }
        },
        settings,
    )

    @After fun close() {
        PlaybackCommands.playing = { false }
        database.close()
    }

    private fun update(request: UpdateRequest) = runBlocking { updater.update(request) }

    @Test
    fun backgroundUpdateWaitsForMusicAndForTheAppToClose() {
        PlaybackCommands.playing = { true }
        assertTrue(update(UpdateRequest.BACKGROUND))
        PlaybackCommands.playing = { false }
        updater.appVisible = true
        assertTrue(update(UpdateRequest.BACKGROUND))
        assertEquals(UpdateState(UpdateStep.READY, "99.0"), updater.state.value)
        assertEquals(0, installs)
        updater.appVisible = false
        assertFalse(update(UpdateRequest.BACKGROUND))
        assertEquals(1, installs)
        // The finished download is reused.
        assertEquals(1, downloads)
    }

    @Test
    fun manualCheckDownloadsAndInstallsOnlyWhenAsked() {
        update(UpdateRequest.CHECK)
        assertEquals(UpdateStep.READY, updater.state.value.step)
        assertEquals(0, installs)
        update(UpdateRequest.INSTALL)
        assertEquals(1, installs)
    }

    @Test
    fun foreignFileIsRefusedOnceAndNotDownloadedDaily() {
        accepted = false
        assertFalse(update(UpdateRequest.BACKGROUND))
        assertFalse(update(UpdateRequest.BACKGROUND))
        assertEquals(1, downloads)
        assertEquals(UpdateStep.REJECTED, updater.state.value.step)
        // The author replaced the file in the same release.
        accepted = true
        release = release?.copy(sha256 = "new")
        update(UpdateRequest.BACKGROUND)
        assertEquals(1, installs)
    }

    @Test
    fun nothingNewerOrNoConnectionLeavesTheAppAlone() {
        for (current in listOf(null, release?.copy(version = BuildConfig.VERSION_NAME), release?.copy(version = "0.1"))) {
            release = current
            assertFalse(update(UpdateRequest.BACKGROUND))
            assertEquals(UpdateStep.CURRENT, updater.state.value.step)
        }
        online = false
        assertTrue(update(UpdateRequest.BACKGROUND))
        assertFalse(update(UpdateRequest.CHECK))
        assertEquals(UpdateStep.NO_CONNECTION, updater.state.value.step)
        assertEquals(0, downloads + installs)
    }

    @Test
    fun olderAndroidAsksThroughOneNotificationPerVersion() {
        silent = false
        val notifications = shadowOf(context.getSystemService(NotificationManager::class.java))
        assertFalse(update(UpdateRequest.BACKGROUND))
        assertEquals(1, notifications.size())
        context.getSystemService(NotificationManager::class.java).cancelAll()
        update(UpdateRequest.BACKGROUND)
        assertEquals(0, notifications.size())
        assertEquals(0, installs)
    }

    @Test
    fun confirmationOpensOnlyWhileTheAppIsVisible() {
        update(UpdateRequest.CHECK)
        val status = Intent(UpdateReceiver.ACTION_STATUS)
            .putExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_PENDING_USER_ACTION)
            .putExtra(Intent.EXTRA_INTENT, Intent("confirm"))
        updater.onInstallStatus(status)
        val application = shadowOf(context as android.app.Application)
        assertNull(application.nextStartedActivity)
        updater.appVisible = true
        updater.onInstallStatus(status)
        assertEquals("confirm", application.nextStartedActivity.action)
        assertEquals(UpdateState(UpdateStep.READY, "99.0"), updater.state.value)
    }

    @Test
    fun finishedDownloadIsRememberedAndOldOnesAreRemoved() {
        val directory = File(context.cacheDir, "updates").apply { mkdirs() }
        val old = File(directory, "0.1.apk").apply { writeText("x") }
        File(directory, "98.5.apk").writeText("x")
        updater.restore()
        assertFalse(old.exists())
        assertEquals(UpdateState(UpdateStep.READY, "98.5"), updater.state.value)
    }

    @Test
    fun scheduleFollowsTheSwitch() = runBlocking {
        assertTrue(settings.autoUpdate.first())
        val jobs = context.getSystemService(android.app.job.JobScheduler::class.java)
        UpdateJobService.schedule(context, now = true)
        assertEquals(2, jobs.allPendingJobs.size)
        assertEquals(1, jobs.allPendingJobs.count { it.isPeriodic && it.isPersisted })
        UpdateJobService.cancel(context)
        assertTrue(jobs.allPendingJobs.isEmpty())
        settings.autoUpdate(false)
        assertFalse(settings.autoUpdate.first())
    }

    @Test
    fun realInstallerCommitsTheWholeFile() = runBlocking {
        val apk = File(context.cacheDir, "candidate.apk").apply { writeText("not an apk") }
        val installer = PackageUpdateInstaller(context)
        assertFalse(installer.accepts(apk))
        installer.install(apk)
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(context.packageName, context.packageManager.packageInstaller.allSessions.single().appPackageName)
    }

    @Test
    fun downloadIsCheckedAgainstSizeAndChecksum() = runBlocking {
        val body = ByteArray(200_000) { it.toByte() }
        val hash = MessageDigest.getInstance("SHA-256").digest(body).joinToString("") { "%02x".format(it) }
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { socket ->
                    val request = socket.getInputStream().bufferedReader()
                    while (request.readLine().isNotEmpty()) Unit
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                        write(body)
                        flush()
                    }
                }
            }
        }
        try {
            val good = AppRelease("2.0", "http://127.0.0.1:${server.localPort}/a.apk", body.size.toLong(), hash)
            val target = File(context.cacheDir, "ok.apk")
            GitHubReleases().download(good, target)
            assertTrue(body.contentEquals(target.readBytes()))
            val bad = File(context.cacheDir, "bad.apk")
            for (wrong in listOf(good.copy(sha256 = "00"), good.copy(size = 10), good.copy(size = 300_000))) {
                assertTrue(runCatching { GitHubReleases().download(wrong, bad) }.exceptionOrNull() is IOException)
                assertFalse(bad.exists() || File(context.cacheDir, "bad.apk.part").exists())
            }
        } finally {
            server.close()
        }
    }

    @Test
    fun readsOnlyStableReleasesOfThisRepository() {
        fun json(tag: String = "v1.2.0", url: String = "https://github.com/$REPOSITORY/releases/download/v1.2.0/app-observer.apk", extra: String = "") =
            """{"tag_name":"$tag","draft":false$extra,"assets":[
                {"name":"notes.txt","size":5,"browser_download_url":"https://github.com/$REPOSITORY/releases/download/v1.2.0/notes.txt"},
                {"name":"app-observer.apk","size":10,"digest":"sha256:AB","browser_download_url":"$url"}]}"""
        assertEquals(
            AppRelease("1.2.0", "https://github.com/$REPOSITORY/releases/download/v1.2.0/app-observer.apk", 10, "ab"),
            parseRelease(json(), REPOSITORY, "observer"),
        )
        assertNull(parseRelease(json(tag = "v1.2.0-beta"), REPOSITORY, "observer"))
        assertNull(parseRelease(json(tag = "../evil"), REPOSITORY, "observer"))
        assertNull(parseRelease(json(url = "https://example.test/app.apk"), REPOSITORY, "observer"))
        assertNull(parseRelease(json(extra = ",\"prerelease\":true"), REPOSITORY, "observer"))
        assertTrue(isNewerVersion("1.10.0", "1.9.9") && isNewerVersion("2", "1.9") && isNewerVersion("1.0.1", "1.0"))
        assertFalse(isNewerVersion("1.0.0", "1.0") || isNewerVersion("0.9", "1.0.0") || isNewerVersion("latest", "1.0"))
    }

    @Test
    fun eachEditionTakesOnlyItsOwnFile() {
        fun json(vararg names: String) = """{"tag_name":"v1.3.1","assets":[${names.joinToString { name ->
            """{"name":"$name","size":10,"browser_download_url":"https://github.com/$REPOSITORY/releases/download/v1.3.1/$name"}"""
        }}]}"""
        fun file(edition: String, vararg names: String) =
            parseRelease(json(*names), REPOSITORY, edition)?.url?.substringAfterLast('/')
        val observer = "crimson-music-observer-v1.3.1.apk"
        val standard = "local-music-standard-v1.3.1.apk"
        for (order in listOf(arrayOf(observer, standard), arrayOf(standard, observer))) {
            assertEquals(observer, file("observer", *order))
            assertEquals(standard, file("standard", *order))
        }
        // The names that Gradle gives, for a release made by hand.
        assertEquals("app-observer-personal.apk", file("observer", "app-standard-personal.apk", "app-observer-personal.apk"))
        assertNull(file("standard", observer))
        assertNull(file("observer", standard, "nonstandard.apk"))
    }

    @Test
    fun descriptionOfTheReleaseIsPreferredToTheLimitedApi() = runBlocking {
        val repository = BuildConfig.UPDATE_REPOSITORY
        fun release(version: String) = """{"tag_name":"v$version","assets":[{"name":"app-${BuildConfig.FLAVOR}.apk","size":10,
            "digest":"sha256:ab","browser_download_url":"https://github.com/$repository/releases/download/v$version/app-${BuildConfig.FLAVOR}.apk"}]}"""
        val answers = mutableMapOf<String, Pair<Int, String>>()
        val asked = java.util.Collections.synchronizedList(mutableListOf<String>())
        val server = ServerSocket(0, 5, InetAddress.getByName("127.0.0.1"))
        thread(isDaemon = true) {
            while (!server.isClosed) runCatching {
                server.accept().use { socket ->
                    val request = socket.getInputStream().bufferedReader()
                    val path = request.readLine().split(' ')[1]
                    while (request.readLine().isNotEmpty()) Unit
                    asked += path
                    val (code, body) = answers[path] ?: (404 to "")
                    socket.getOutputStream().apply {
                        write("HTTP/1.1 $code X\r\nContent-Length: ${body.toByteArray().size}\r\nConnection: close\r\n\r\n$body".toByteArray())
                        flush()
                    }
                }
            }
        }
        try {
            val address = "http://127.0.0.1:${server.localPort}"
            val source = GitHubReleases("$address/site", "$address/api")
            val file = "/site/$repository/releases/latest/download/update.json"
            val api = "/api/repos/$repository/releases/latest"
            answers[file] = 200 to release("2.0")
            answers[api] = 403 to "{}"
            assertEquals("2.0", source.latest()?.version)
            assertEquals(listOf(file), asked.toList())
            // A release made by hand has no description.
            answers.remove(file)
            answers[api] = 200 to release("3.0")
            assertEquals("3.0", source.latest()?.version)
            answers[api] = 403 to "{}"
            assertTrue(runCatching { source.latest() }.exceptionOrNull() is ReleasesUnavailableException)
            answers.clear()
            assertNull(source.latest())
        } finally {
            server.close()
        }
    }

    @Test
    fun refusalOfGitHubIsNotReportedAsAMissingConnection() {
        failure = ReleasesUnavailableException(403)
        assertTrue(update(UpdateRequest.BACKGROUND))
        assertEquals(UpdateStep.UNAVAILABLE, updater.state.value.step)
        failure = IOException()
        assertFalse(update(UpdateRequest.CHECK))
        assertEquals(UpdateStep.NO_CONNECTION, updater.state.value.step)
    }
}
