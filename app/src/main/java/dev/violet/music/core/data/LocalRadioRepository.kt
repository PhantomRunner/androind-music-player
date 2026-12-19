package dev.violet.music.core.data

import dev.violet.music.core.model.TrackFilter
import dev.violet.music.core.model.TrackSort
import javax.inject.Inject
import kotlinx.coroutines.flow.first

class LocalRadioRepository @Inject constructor(
    private val library: LibraryRepository,
    private val artists: ArtistRepository,
) {
    suspend fun forTrack(id: String): List<String> {
        val track = library.observeTrack(id).first() ?: return emptyList()
        val credit = artists.credits(id).first().firstOrNull { it.role == "TRACK" }
        return select(
            seed = id.takeIf { track.availability == "LOCAL" },
            related = if (credit == null) TrackFilter(artistName = track.artistName)
            else TrackFilter(artistId = credit.id),
        )
    }

    suspend fun forArtist(id: String): List<String> =
        select(seed = null, related = TrackFilter(artistId = id))

    /** Prefer the seed artist, then familiar tracks, then the rest of the library, in bounded pages. */
    suspend fun continuation(seed: String, excluded: Set<String>): List<String> {
        val suggestions = forTrack(seed).filterNot(excluded::contains).take(12)
        if (suggestions.isNotEmpty()) return suggestions
        // Walk the primary key once. Repeating ORDER BY with growing offsets would
        // sort the entire catalogue hundreds of times at the end of a large queue.
        var after = ""
        val fresh = ArrayList<String>(12)
        while (fresh.size < 12) {
            val page = library.availableAfter(after, 512)
            for (id in page) {
                if (id !in excluded) fresh += id
                if (fresh.size == 12) break
            }
            if (page.size < 512) break
            after = page.last()
        }
        return fresh
    }

    private suspend fun select(seed: String?, related: TrackFilter): List<String> {
        val associated = library.ids(related.copy(sort = TrackSort.MOST_PLAYED), availableOnly = true, limit = 18)
        val favourites = library.ids(TrackFilter(favouritesOnly = true), availableOnly = true, limit = 12)
        val familiar = library.ids(
            TrackFilter(sort = TrackSort.RECENTLY_PLAYED, qualifiedOnly = true),
            availableOnly = true,
            limit = 12,
        )
        val fallback = library.ids(TrackFilter(sort = TrackSort.NEWEST), availableOnly = true, limit = 32)
        return localRadioOrder(seed, associated, favourites, familiar, fallback)
    }
}

internal fun localRadioOrder(seed: String?, vararg groups: List<String>): List<String> =
    (listOfNotNull(seed) + groups.flatMap { it }).distinct().take(32)
