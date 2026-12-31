package dev.violet.music.core.download

import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.violet.music.MainActivity

/** Hears from Android about downloads. Whoever sends this, the app only looks at its own list. */
class DownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            DownloadManager.ACTION_DOWNLOAD_COMPLETE -> DownloadJobService.schedule(context)
            DownloadManager.ACTION_NOTIFICATION_CLICKED -> context.startActivity(
                Intent(context, MainActivity::class.java).setAction("dev.violet.music.action.DOWNLOADS")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }
}
