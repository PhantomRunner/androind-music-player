package dev.violet.music.core.playback

import android.content.Context
import android.content.Intent
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver
import dev.violet.music.core.media.AudioPermission
import java.util.UUID

@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackMediaButtonReceiver : MediaButtonReceiver() {
    override fun shouldStartForegroundService(context: Context, intent: Intent): Boolean {
        if (!AudioPermission.isGranted(context)) return false
        intent.putExtra(EXTRA_RECEIVER_TOKEN, receiverToken)
        return true
    }

    companion object {
        private const val EXTRA_RECEIVER_TOKEN = "dev.violet.music.extra.MEDIA_BUTTON_RECEIVER_TOKEN"
        private val receiverToken = UUID.randomUUID().toString()

        internal fun accepts(intent: Intent): Boolean =
            intent.getStringExtra(EXTRA_RECEIVER_TOKEN) == receiverToken
    }
}
