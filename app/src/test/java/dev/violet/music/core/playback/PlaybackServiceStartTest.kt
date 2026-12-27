package dev.violet.music.core.playback

import android.Manifest
import android.app.Application
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.test.core.app.ApplicationProvider
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf

@RunWith(AndroidJUnit4::class)
class PlaybackServiceStartTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()

    @After fun reset() { PlaybackCommands.running = null }

    @Test
    fun coldCommandWithNothingSavedShowsANotificationThenStops() {
        shadowOf(context).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
        PlaybackCommands.send(context, PlaybackCommand.TOGGLE)
        val intent = requireNotNull(shadowOf(context).nextStartedService)
        assertEquals(PlaybackCommand.TOGGLE, PlaybackCommands.read(intent))
        val controller = Robolectric.buildService(PlaybackService::class.java, intent).create().startCommand(0, 1)
        val service = shadowOf(controller.get())
        // Without this Android crashes an app that was started in the foreground and then stopped.
        // The notification itself may be gone already, because the empty queue is found quickly.
        assertEquals(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID, service.lastForegroundNotificationId)
        assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK, controller.get().foregroundServiceType)
        val deadline = System.currentTimeMillis() + 10_000
        while (!service.isStoppedBySelf && System.currentTimeMillis() < deadline) {
            shadowOf(android.os.Looper.getMainLooper()).idle()
            Thread.sleep(20)
        }
        assertTrue(service.isStoppedBySelf)
        assertTrue(service.isForegroundStopped)
        assertNotNull(PlaybackCommands.running)
        controller.destroy()
        assertNull(PlaybackCommands.running)
    }

    @Test
    fun ignoresCommandsFromOtherAppsAndWithoutPermission() {
        PlaybackCommands.send(context, PlaybackCommand.NEXT)
        assertNull(shadowOf(context).nextStartedService)
        val forged = Intent("dev.violet.music.action.PLAYBACK_COMMAND").putExtra("command", "TOGGLE")
        assertNull(PlaybackCommands.read(forged))
        assertFalse(PlaybackMediaButtonReceiver.accepts(forged))
    }
}
