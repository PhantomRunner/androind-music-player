package dev.violet.music.core.playback

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import dev.violet.music.core.media.AudioPermission

enum class PlaybackCommand { TOGGLE, NEXT, PREVIOUS }

/** Commands from this app's own widget. Used only on the main thread. */
internal object PlaybackCommands {
    private const val ACTION = "dev.violet.music.action.PLAYBACK_COMMAND"
    private const val EXTRA_COMMAND = "command"

    /** Set while the service exists, which avoids starting it again just to pause. */
    var running: ((PlaybackCommand) -> Unit)? = null

    /** An update must not cut off music. */
    var playing: () -> Boolean = { false }

    fun send(context: Context, command: PlaybackCommand) {
        running?.let { return it(command) }
        if (!AudioPermission.isGranted(context)) return
        val intent = Intent(context, PlaybackService::class.java).setAction(ACTION).putExtra(EXTRA_COMMAND, command.name)
        PlaybackMediaButtonReceiver.sign(intent)
        try {
            ContextCompat.startForegroundService(context, intent)
        } catch (_: IllegalStateException) {
            // Android refused a background start. Opening the app still works.
        }
    }

    /** The service is exported, so an unsigned request is ignored. */
    fun read(intent: Intent?): PlaybackCommand? {
        if (intent?.action != ACTION || !PlaybackMediaButtonReceiver.accepts(intent)) return null
        return PlaybackCommand.entries.firstOrNull { it.name == intent.getStringExtra(EXTRA_COMMAND) }
    }
}
