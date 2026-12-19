package dev.violet.music.core.media

import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.MetadataRetriever
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import androidx.media3.extractor.metadata.vorbis.VorbisComment
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class EmbeddedCredits(
    val trackArtists: List<String>,
    val albumArtists: List<String>,
    val replayGainDb: Double? = null,
    val replayGainPeak: Double? = null,
    val genre: String? = null,
)

fun interface AudioCreditReader {
    suspend fun read(uri: String): EmbeddedCredits?
}

@androidx.annotation.OptIn(UnstableApi::class)
class Media3AudioCreditReader
@Inject
constructor(@param:ApplicationContext private val context: Context) : AudioCreditReader {
    override suspend fun read(uri: String): EmbeddedCredits? =
        withContext(Dispatchers.IO) {
            try {
                withTimeoutOrNull(3_000) {
                    MetadataRetriever.Builder(context, MediaItem.fromUri(uri.toUri()))
                        .build()
                        .use { reader ->
                            val groups = reader.retrieveTrackGroups().await()
                            val artists = linkedSetOf<String>()
                            val albumArtists = linkedSetOf<String>()
                            var genre: String? = null
                            val gainTags = mutableMapOf<String, String>()
                            for (group in 0 until groups.length) for (format in
                                0 until groups[group].length) {
                                val metadata = groups[group].getFormat(format).metadata ?: continue
                                for (index in 0 until metadata.length()) {
                                    when (val entry = metadata[index]) {
                                        is TextInformationFrame ->
                                            when (entry.id) {
                                                "TCON", "TCO" -> genre = genre ?: entry.values.firstOrNull()
                                                "TPE1",
                                                "TP1" -> artists.addAll(entry.values)
                                                "TPE2",
                                                "TP2" -> albumArtists.addAll(entry.values)
                                                "TXXX",
                                                "TXX" -> entry.description?.let { key ->
                                                    entry.values.firstOrNull()?.let { gainTags.saveGainTag(key, it) }
                                                }
                                            }
                                        is VorbisComment ->
                                            when (entry.key.uppercase(java.util.Locale.ROOT)) {
                                                "GENRE" -> genre = genre ?: entry.value
                                                "ARTIST" -> artists.add(entry.value)
                                                "ALBUMARTIST",
                                                "ALBUM ARTIST" -> albumArtists.add(entry.value)
                                                else -> gainTags.saveGainTag(entry.key, entry.value)
                                            }
                                    }
                                }
                            }
                            val trackGain = parseReplayGain(gainTags["REPLAYGAIN_TRACK_GAIN"])
                            val albumGain = parseReplayGain(gainTags["REPLAYGAIN_ALBUM_GAIN"])
                            val peakKey = if (trackGain != null) "REPLAYGAIN_TRACK_PEAK" else "REPLAYGAIN_ALBUM_PEAK"
                            EmbeddedCredits(
                                artists.toList(),
                                albumArtists.toList(),
                                trackGain ?: albumGain,
                                parseReplayPeak(gainTags[peakKey]),
                                normalizeMetadata(genre),
                            )
                        }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }
}

private fun MutableMap<String, String>.saveGainTag(key: String, value: String) {
    val name = key.trim().uppercase(java.util.Locale.ROOT)
    if (name in setOf("REPLAYGAIN_TRACK_GAIN", "REPLAYGAIN_TRACK_PEAK", "REPLAYGAIN_ALBUM_GAIN", "REPLAYGAIN_ALBUM_PEAK"))
        putIfAbsent(name, value)
}

internal fun parseReplayGain(raw: String?): Double? = raw?.trim()
    ?.replace(Regex("\\s*dB$", RegexOption.IGNORE_CASE), "")?.trim()
    ?.toDoubleOrNull()?.takeIf { it.isFinite() && it in -60.0..60.0 }

internal fun parseReplayPeak(raw: String?): Double? =
    raw?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() && it > 0.0 && it <= 64.0 }
