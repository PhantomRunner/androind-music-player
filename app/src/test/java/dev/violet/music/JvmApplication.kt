package dev.violet.music

import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.Looper
import dev.violet.music.core.playback.PlaybackService
import org.robolectric.Robolectric
import org.robolectric.android.controller.ServiceController

/** Robolectric does not start bound services, so this connects the real playback service. */
class JvmApplication : VioletApplication() {
    private var running: ServiceController<PlaybackService>? = null
    val isConnected get() = running != null
    val service: PlaybackService get() = requireNotNull(running).get()

    override fun bindService(service: Intent, connection: ServiceConnection, flags: Int): Boolean {
        val component = service.component
        if (component?.className != PlaybackService::class.java.name) return super.bindService(service, connection, flags)
        val target = running ?: Robolectric.buildService(PlaybackService::class.java).create().also { running = it }
        val binder = target.get().onBind(service) ?: return false
        Handler(Looper.getMainLooper()).post { connection.onServiceConnected(component, binder) }
        return true
    }

    override fun unbindService(connection: ServiceConnection) = Unit

    override fun onTerminate() {
        running?.destroy()
        running = null
        super.onTerminate()
    }
}
