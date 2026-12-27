package dev.violet.music.feature.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import androidx.core.graphics.drawable.toBitmap
import androidx.media3.common.Player
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import coil.transform.RoundedCornersTransformation
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.violet.music.MainActivity
import dev.violet.music.R
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.playback.PlaybackCheckpointStore
import dev.violet.music.core.playback.PlaybackCommand
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val ARTWORK_PIXELS = 256

private data class WidgetState(
    val title: String,
    val artist: String,
    val artwork: String?,
    val artworkVersion: Long,
    val playing: Boolean,
)

/** Draws the home screen widget from the player, or from the saved queue while nothing runs. */
@Singleton
class PlaybackWidgetRenderer @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val checkpoints: PlaybackCheckpointStore,
    private val database: MusicDatabase,
) {
    // Outlives the service, whose last update must still show the paused state.
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val component = ComponentName(context, PlaybackWidget::class.java)
    private var player: Player? = null
    private var drawing: Job? = null

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION,
                    Player.EVENT_MEDIA_METADATA_CHANGED,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED,
                )) refresh()
        }
    }

    fun attach(player: Player) {
        this.player = player
        player.addListener(listener)
    }

    fun detach(player: Player) {
        player.removeListener(listener)
        val last = live(player)
        this.player = null
        if (last != null) draw { last.copy(playing = false) }
    }

    fun refresh(onDone: () -> Unit = {}) {
        val live = player?.let(::live)
        draw(onDone) { live ?: saved() }
    }

    private fun draw(onDone: () -> Unit = {}, state: suspend () -> WidgetState?) {
        drawing?.cancel()
        drawing = scope.launch {
            val manager = AppWidgetManager.getInstance(context) ?: return@launch
            if (manager.getAppWidgetIds(component).isEmpty()) return@launch
            val current = try {
                state()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            manager.updateAppWidget(component, views(current, current?.let { artwork(it) }))
        }.apply { invokeOnCompletion { onDone() } }
    }

    private fun live(player: Player): WidgetState? {
        val metadata = player.currentMediaItem?.mediaMetadata ?: return null
        return WidgetState(
            metadata.title?.toString().orEmpty(),
            metadata.artist?.toString().orEmpty(),
            metadata.artworkUri?.toString(),
            metadata.extras?.getLong("artwork.version") ?: 0,
            player.playWhenReady && player.playbackState != Player.STATE_ENDED && player.playbackState != Player.STATE_IDLE,
        )
    }

    private suspend fun saved(): WidgetState? {
        val checkpoint = checkpoints.read() ?: return null
        val track = database.libraryDao().track(checkpoint.items[checkpoint.currentIndex].trackId).first() ?: return null
        return WidgetState(track.title, track.artistName, track.artworkUri, track.artworkVersion, playing = false)
    }

    private suspend fun artwork(state: WidgetState): Bitmap? {
        val result = context.imageLoader.execute(
            ImageRequest.Builder(context)
                .data(state.artwork ?: return null)
                .size(ARTWORK_PIXELS)
                .allowHardware(false)
                .transformations(RoundedCornersTransformation(ARTWORK_PIXELS / 10f))
                .memoryCacheKey("widget:${state.artwork}:${state.artworkVersion}")
                .build()
        )
        return (result as? SuccessResult)?.drawable?.toBitmap()
    }

    private fun views(state: WidgetState?, artwork: Bitmap?): RemoteViews {
        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return RemoteViews(context.packageName, R.layout.playback_widget).apply {
            setTextViewText(R.id.widget_title, state?.title ?: context.getString(R.string.nothing_playing))
            setTextViewText(R.id.widget_artist, state?.artist ?: context.getString(R.string.choose_track))
            if (artwork == null) setImageViewResource(R.id.widget_artwork, R.drawable.observer_mono)
            else setImageViewBitmap(R.id.widget_artwork, artwork)
            val playing = state?.playing == true
            setImageViewResource(R.id.widget_play, if (playing) R.drawable.widget_pause else R.drawable.widget_play)
            setContentDescription(R.id.widget_play, context.getString(if (playing) R.string.pause else R.string.play))
            setOnClickPendingIntent(R.id.widget_root, open)
            // With no saved queue there is nothing to resume, so the buttons lead to the library.
            fun action(command: PlaybackCommand) = if (state == null) open else PlaybackWidget.command(context, command)
            setOnClickPendingIntent(R.id.widget_play, action(PlaybackCommand.TOGGLE))
            setOnClickPendingIntent(R.id.widget_next, action(PlaybackCommand.NEXT))
            setOnClickPendingIntent(R.id.widget_previous, action(PlaybackCommand.PREVIOUS))
        }
    }
}
