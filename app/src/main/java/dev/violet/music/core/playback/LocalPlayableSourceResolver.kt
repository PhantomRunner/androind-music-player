package dev.violet.music.core.playback

import android.content.Context
import android.os.Bundle
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.violet.music.core.data.trackQuery
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.media.AudioPermission
import dev.violet.music.core.model.TrackFilter
import java.io.FileNotFoundException
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

private const val RESOLVE_BATCH_SIZE = 750

/** One resolver for UI requests and service callbacks. Never trusts an incoming URI. */
class LocalPlayableSourceResolver
@Inject
constructor(
    @param:ApplicationContext private val context: Context,
    private val database: MusicDatabase,
) {
    suspend fun queueIds(filter: TrackFilter): List<String> {
        val dao = database.libraryDao()
        val ids =
            dao.selectIds(trackQuery(filter, idsOnly = true, availableOnly = filter.limit == null))
        if (filter.limit == null) return ids
        val available = ids.chunked(RESOLVE_BATCH_SIZE).flatMap { dao.availableIds(it) }.toSet()
        return ids.filter { it in available }
    }

    suspend fun resolve(ids: List<String>, skipUnavailable: Boolean = false): List<MediaItem> {
        val items = ArrayList<MediaItem>(ids.size)
        readTracks(ids) { _, track ->
            val item = track?.toMediaItem()
            if (item != null) items += item
            else if (!skipUnavailable) {
                val reason = if (track == null) "Track is unavailable" else "Invalid local source"
                throw FileNotFoundException(reason)
            }
        }
        return items
    }

    /** Preserve logical indices and create distinct MediaItems directly for each occurrence. */
    internal suspend fun resolveOccurrences(
        ids: List<String>,
        occurrenceAt: (Int) -> String,
    ): List<MediaItem?> {
        val items = arrayOfNulls<MediaItem>(ids.size)
        readTracks(ids) { index, track ->
            items[index] = track?.toMediaItem(occurrenceAt(index))
        }
        return items.asList()
    }

    private suspend fun readTracks(ids: List<String>, read: (Int, PlayableTrack?) -> Unit) =
        withContext(Dispatchers.IO) {
            if (!AudioPermission.isGranted(context)) throw SecurityException("Audio permission required")
            val dao = database.libraryDao()
            for (start in ids.indices step RESOLVE_BATCH_SIZE) {
                currentCoroutineContext().ensureActive()
                val end = minOf(start + RESOLVE_BATCH_SIZE, ids.size)
                val rows = dao.playableTracks(ids.subList(start, end)).associateBy(PlayableTrack::id)
                for (index in start until end) read(index, rows[ids[index]])
            }
        }

    private fun PlayableTrack.toMediaItem(occurrenceId: String? = null): MediaItem? {
        val contentUri = uri.toUri()
        if (contentUri.scheme != "content" || contentUri.authority != "media") return null
        val metadata = MediaMetadata.Builder()
            .setExtras(Bundle().apply {
                putLong("artwork.version", artworkVersion)
                replayGainDb?.let { putDouble(REPLAY_GAIN_DB, it) }
                replayGainPeak?.let { putDouble(REPLAY_GAIN_PEAK, it) }
                albumKey?.let { putString(PLAYBACK_ALBUM_KEY, it) }
                occurrenceId?.let { putString(QUEUE_OCCURRENCE, it) }
            })
            .setTitle(title)
            .setArtist(artistName)
            .setAlbumTitle(albumTitle)
            .setArtworkUri(artworkUri?.toUri())
            .setDurationMs(durationMs)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .build()
        return MediaItem.Builder()
            .setMediaId(id)
            .setUri(contentUri)
            .setMimeType(mimeType)
            .setMediaMetadata(metadata)
            .build()
    }

    suspend fun verifyReadable(item: MediaItem) =
        withContext(Dispatchers.IO) {
            val uri = item.localConfiguration?.uri ?: throw FileNotFoundException("No local source")
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use {}
                ?: throw FileNotFoundException("Track is unavailable")
        }
}
