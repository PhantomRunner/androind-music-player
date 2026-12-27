package dev.violet.music.core.playback

import android.Manifest
import android.content.ComponentName
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.ParcelFileDescriptor
import androidx.media3.common.MediaItem
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaBrowser
import androidx.media3.session.MediaController
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionResult
import androidx.media3.session.SessionToken
import androidx.room.Room
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.util.concurrent.ListenableFuture
import dev.violet.music.JvmApplication
import dev.violet.music.MainActivity
import dev.violet.music.core.database.MusicDatabase
import java.io.File
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

/** Talks to the real service through Media3, the way a car or a watch does. */
@RunWith(AndroidJUnit4::class)
class PlaybackServiceConnectionTest {
    private val app = ApplicationProvider.getApplicationContext<JvmApplication>()

    @Test
    fun browsesPlaysAndTogglesFavouriteOverTheSession() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        val browser = MediaBrowser.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java)))
            .buildAsync().result()
        val database = app.service.database
        runBlocking {
            val fixture = LibraryFixture(app, database)
            for ((index, id) in listOf("a", "b", "c").withIndex()) fixture.track(id, number = index + 1)
        }
        fun children(id: String) = browser.getChildren(id, 0, 50, null).result().value.orEmpty()

        val root = requireNotNull(browser.getLibraryRoot(null).result().value)
        assertEquals(4, children(root.mediaId).size)
        val album = children(LibraryId.ALBUMS).single()
        val tracks = children(album.mediaId)
        assertEquals(LibraryResult.RESULT_ERROR_BAD_VALUE, browser.getChildren("missing", 0, 5, null).result().resultCode)

        browser.setMediaItem(tracks[1])
        until { browser.mediaItemCount == 3 }
        assertEquals(1, browser.currentMediaItemIndex)
        assertEquals("b", browser.currentMediaItem?.mediaId)

        until { browser.mediaButtonPreferences.firstOrNull()?.icon == CommandButton.ICON_HEART_UNFILLED }
        assertEquals(
            SessionResult.RESULT_SUCCESS,
            browser.sendCustomCommand(PlaybackButtons.FavouriteCommand, Bundle.EMPTY).result().resultCode,
        )
        until { browser.mediaButtonPreferences.firstOrNull()?.icon == CommandButton.ICON_HEART_FILLED }
        assertTrue(runBlocking { database.collectionDao().observeFavourite("b").first() })
        browser.sendCustomCommand(PlaybackButtons.ShuffleCommand, Bundle.EMPTY).result()
        until { browser.shuffleModeEnabled }
        browser.shuffleModeEnabled = false
        // The controller reports the new value before the service has applied it.
        shadowOf(Looper.getMainLooper()).idle()

        // The widget reaches the same player.
        requireNotNull(PlaybackCommands.running)(PlaybackCommand.NEXT)
        until { browser.currentMediaItem?.mediaId == "c" }

        val spoken = MediaItem.RequestMetadata.Builder().setSearchQuery("a").build()
        browser.setMediaItem(MediaItem.Builder().setRequestMetadata(spoken).build())
        until { browser.currentMediaItem?.mediaId == "a" }
        browser.release()
    }

    @Test
    fun launcherShortcutsWorkFromAColdStart() {
        shadowOf(app).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        Robolectric.buildContentProvider(ReadableMedia::class.java).create("media")
        val database = Room.databaseBuilder(app, MusicDatabase::class.java, "violet-catalogue.db").build()
        runBlocking { LibraryFixture(app, database).run { for (id in listOf("a", "b", "c")) track(id) } }
        database.close()
        val launch = Intent(app, MainActivity::class.java).setAction("dev.violet.music.action.SHUFFLE_ALL")
        ActivityScenario.launch<MainActivity>(launch).use {
            until { app.isConnected }
            val controller = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlaybackService::class.java)))
                .buildAsync().result()
            until { controller.mediaItemCount == 3 && controller.shuffleModeEnabled }
            controller.release()
        }
    }

    @Test
    fun onlyVerifiedAppsReachTheLibrary() {
        fun access(name: String, uid: Int, trusted: Boolean = false) = playbackAccess(
            app, MediaSession.ControllerInfo.createTestOnlyControllerInfo(name, 1, uid, 1, 1, trusted, Bundle.EMPTY))
        val own = app.applicationInfo.uid
        assertEquals(PlaybackAccess.OWNER, access(app.packageName, own))
        assertEquals(PlaybackAccess.NONE, access(app.packageName, own + 1))
        assertEquals(PlaybackAccess.LIBRARY, access("com.example.watch", own + 1, trusted = true))
        assertEquals(PlaybackAccess.NONE, access("com.example.player", own + 1))
        val car = "com.google.android.projection.gearhead"
        assertEquals(PlaybackAccess.NONE, access(car, own + 2))
        shadowOf(app.packageManager).setPackagesForUid(own + 2, car)
        assertEquals(PlaybackAccess.LIBRARY, access(car, own + 2))
    }

    private fun <T> ListenableFuture<T>.result(): T {
        until { isDone }
        return get()
    }

    private fun until(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 10_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Timed out" }
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
    }
}

/** Every track opens, although it holds no audio. */
internal class ReadableMedia : ContentProvider() {
    override fun onCreate() = true
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
        ParcelFileDescriptor.open(File.createTempFile("track", null), ParcelFileDescriptor.MODE_READ_ONLY)
    override fun query(uri: Uri, columns: Array<String>?, where: String?, args: Array<String>?, order: String?) = null
    override fun getType(uri: Uri) = "audio/mpeg"
    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun delete(uri: Uri, where: String?, args: Array<String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, where: String?, args: Array<String>?) = 0
}
