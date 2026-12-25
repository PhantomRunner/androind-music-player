package dev.violet.music.core.transfer

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

data class ImportedTrack(
    val title: String?,
    val artist: String? = null,
    val album: String? = null,
    val durationMs: Long? = null,
    val reference: String? = null,
)

data class ImportedPlaylist(val name: String, val tracks: List<ImportedTrack>)

data class ImportCandidate(
    val id: String,
    val title: String,
    val artistName: String,
    val albumTitle: String,
    val durationMs: Long,
)

sealed interface ImportMatch {
    data class Matched(val candidate: ImportCandidate) : ImportMatch
    data class Review(val candidates: List<ImportCandidate>) : ImportMatch
    data object Missing : ImportMatch
}

data class PlaylistImportPreview(
    val playlist: ImportedPlaylist,
    val matches: List<ImportMatch>,
    val selections: Map<Int, ImportCandidate> = emptyMap(),
) {
    val matchedCount = matches.count { it is ImportMatch.Matched } + selections.size
    val reviewCount = matches.count { it is ImportMatch.Review } - selections.size
    val missingCount = matches.size - matchedCount - reviewCount

    fun chosenAt(position: Int): ImportCandidate? =
        selections[position] ?: (matches[position] as? ImportMatch.Matched)?.candidate
}

class PlaylistMatcher(candidates: List<ImportCandidate>) {
    private val byTitle = candidates.groupBy { matchKey(it.title) }

    fun match(track: ImportedTrack): ImportMatch {
        val title = matchKey(track.title)
        if (title.isEmpty()) return ImportMatch.Missing
        val possibilities = byTitle[title].orEmpty()
        if (possibilities.isEmpty()) return ImportMatch.Missing
        val artist = matchKey(track.artist)
        val album = matchKey(track.album)
        val sameArtist = possibilities.filter { artist.isNotEmpty() && matchKey(it.artistName) == artist }
        val exact = sameArtist.filter { candidate ->
            (album.isEmpty() || matchKey(candidate.albumTitle) == album) &&
                (track.durationMs == null || candidate.durationMs > 0 &&
                    abs(candidate.durationMs - track.durationMs) <= 3_000)
        }
        exact.singleOrNull()?.let { return ImportMatch.Matched(it) }
        return ImportMatch.Review(
            exact.ifEmpty { sameArtist.ifEmpty { possibilities } }
                .sortedWith(compareBy({ it.artistName }, { it.albumTitle }, { it.durationMs }, { it.id }))
                .take(8)
        )
    }
}

private val separators = Regex("[^\\p{L}\\p{N}]+")
private val accents = Regex("\\p{M}+")

private fun matchKey(value: String?): String {
    val unfolded = Normalizer.normalize(value.orEmpty().lowercase(Locale.ROOT), Normalizer.Form.NFKD)
    return accents.replace(unfolded, "").replace(separators, " ").trim()
}

internal fun ImportedPlaylist.importKey(): String {
    val digest = MessageDigest.getInstance("SHA-256")
    fun field(value: String?) {
        val bytes = value?.toByteArray(StandardCharsets.UTF_8)
        val size = bytes?.size ?: -1
        for (shift in 24 downTo 0 step 8) digest.update((size shr shift).toByte())
        if (bytes != null) digest.update(bytes)
    }
    field(name)
    for (track in tracks) {
        field(track.reference)
        if (track.reference == null) {
            field(track.title)
            field(track.artist)
            field(track.album)
            field(track.durationMs?.toString())
        }
    }
    return digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it.toInt() and 0xff) }
}
