package dev.violet.music.feature.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import dev.violet.music.core.playback.PlaybackCommand
import dev.violet.music.core.playback.PlaybackCommands
import javax.inject.Inject

private const val ACTION_COMMAND = "dev.violet.music.widget.COMMAND"

@AndroidEntryPoint
class PlaybackWidget : AppWidgetProvider() {
    @Inject lateinit var renderer: PlaybackWidgetRenderer

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        // This receiver is not exported, so only the widget's own buttons can send this.
        if (intent.action != ACTION_COMMAND) return
        val command = PlaybackCommand.entries.firstOrNull { it.name == intent.data?.lastPathSegment } ?: return
        PlaybackCommands.send(context, command)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        renderer.refresh { pending.finish() }
    }

    companion object {
        fun command(context: Context, command: PlaybackCommand): PendingIntent = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, PlaybackWidget::class.java).setAction(ACTION_COMMAND)
                .setData(android.net.Uri.Builder().scheme("crimson").authority("widget").appendPath(command.name).build()),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
