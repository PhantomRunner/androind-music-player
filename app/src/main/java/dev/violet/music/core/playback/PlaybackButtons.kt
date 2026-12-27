package dev.violet.music.core.playback

import android.content.Context
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import dev.violet.music.R
import dev.violet.music.core.data.CollectionRepository
import dev.violet.music.core.database.MusicDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** Favourite and shuffle controls in the notification, on the lock screen and in the car. */
@androidx.annotation.OptIn(UnstableApi::class)
internal class PlaybackButtons(
    private val context: Context,
    private val player: Player,
    private val database: MusicDatabase,
    private val collections: CollectionRepository,
) : Player.Listener {
    private val track = MutableStateFlow(player.currentMediaItem?.mediaId)
    private val shuffle = MutableStateFlow(player.shuffleModeEnabled)

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        track.value = mediaItem?.mediaId
    }

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
        shuffle.value = shuffleModeEnabled
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun attach(session: MediaSession, scope: CoroutineScope) {
        player.addListener(this)
        val favourite = track.flatMapLatest { id ->
            if (id == null) flowOf(null) else database.collectionDao().observeFavourite(id)
        }
        scope.launch {
            combine(favourite, shuffle, ::buttons).collect(session::setMediaButtonPreferences)
        }
    }

    suspend fun perform(command: SessionCommand): Boolean {
        when (command) {
            ShuffleCommand -> player.shuffleModeEnabled = !player.shuffleModeEnabled
            FavouriteCommand -> {
                val id = player.currentMediaItem?.mediaId ?: return false
                collections.setFavourite(id, !database.collectionDao().observeFavourite(id).first())
            }
            else -> return false
        }
        return true
    }

    private fun buttons(favourite: Boolean?, shuffle: Boolean): List<CommandButton> = listOf(
        CommandButton.Builder(if (favourite == true) CommandButton.ICON_HEART_FILLED else CommandButton.ICON_HEART_UNFILLED)
            .setSessionCommand(FavouriteCommand)
            .setDisplayName(context.getString(if (favourite == true) R.string.remove_favourite else R.string.add_favourite))
            .setEnabled(favourite != null)
            .setSlots(CommandButton.SLOT_FORWARD_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build(),
        CommandButton.Builder(if (shuffle) CommandButton.ICON_SHUFFLE_ON else CommandButton.ICON_SHUFFLE_OFF)
            .setSessionCommand(ShuffleCommand)
            .setDisplayName(context.getString(R.string.shuffle))
            .setSlots(CommandButton.SLOT_BACK_SECONDARY, CommandButton.SLOT_OVERFLOW)
            .build(),
    )

    companion object {
        val FavouriteCommand = SessionCommand("violet.favourite.toggle", Bundle.EMPTY)
        val ShuffleCommand = SessionCommand("violet.shuffle.toggle", Bundle.EMPTY)
    }
}
