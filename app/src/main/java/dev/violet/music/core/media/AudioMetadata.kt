package dev.violet.music.core.media

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.Metadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.MetadataRetriever
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Raw tag entries of a local file. Null means that the file could not be read in time. */
@androidx.annotation.OptIn(UnstableApi::class)
internal suspend fun readAudioMetadata(context: Context, uri: String): List<Metadata.Entry>? =
    withContext(Dispatchers.IO) {
        try {
            withTimeoutOrNull(3_000) {
                MetadataRetriever.Builder(context, MediaItem.fromUri(uri.toUri())).build().use { reader ->
                    val groups = reader.retrieveTrackGroups().await()
                    buildList {
                        for (group in 0 until groups.length) for (format in 0 until groups[group].length) {
                            val metadata = groups[group].getFormat(format).metadata ?: continue
                            for (index in 0 until metadata.length()) add(metadata[index])
                        }
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            null
        }
    }
