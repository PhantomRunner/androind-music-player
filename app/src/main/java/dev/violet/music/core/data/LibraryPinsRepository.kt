package dev.violet.music.core.data

import androidx.room.withTransaction
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.database.PreferenceEntity
import dev.violet.music.core.model.PlaylistSummary
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import org.json.JSONArray

internal const val COLLECTION_PINS = "collection.pins"
internal const val FAVOURITES_PIN = "favourites"

data class LibraryPins(
    val ids: List<String> = emptyList(),
    val playlists: Map<String, PlaylistSummary> = emptyMap(),
)

@OptIn(ExperimentalCoroutinesApi::class)
@Singleton
class LibraryPinsRepository @Inject constructor(private val database: MusicDatabase) {
    val pins = database.experienceDao().observePreference(COLLECTION_PINS)
        .map(::decodePins)
        .distinctUntilChanged()
        .flatMapLatest { keys ->
            val ids = keys.filterNot { it == FAVOURITES_PIN }
            if (ids.isEmpty()) flowOf(LibraryPins(keys))
            else combine(ids.chunked(400).map(database.libraryDao()::pinnedPlaylists)) { rows ->
                LibraryPins(keys, rows.asList().flatten().associateBy(PlaylistSummary::id))
            }
        }

    suspend fun setPinned(id: String, pinned: Boolean) {
        database.withTransaction {
            val dao = database.experienceDao()
            val current = decodePins(dao.readPreference(COLLECTION_PINS))
            val updated = if (pinned) (current + id).distinct() else current.filterNot { it == id }
            if (current != updated) dao.preference(PreferenceEntity(COLLECTION_PINS, JSONArray(updated).toString()))
        }
    }

    private fun decodePins(encoded: String?): List<String> {
        val array = encoded?.let { runCatching { JSONArray(it) }.getOrNull() } ?: return emptyList()
        return List(array.length()) { array.optString(it) }.filter(String::isNotBlank).distinct()
    }
}
