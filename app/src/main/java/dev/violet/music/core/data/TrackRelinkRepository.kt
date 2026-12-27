package dev.violet.music.core.data

import androidx.room.withTransaction
import dev.violet.music.core.database.MusicDatabase
import javax.inject.Inject

class TrackRelinkRepository @Inject constructor(
    private val database: MusicDatabase,
    private val lyrics: LyricsFiles,
) {
    suspend fun relink(originalId: String, candidateId: String) {
        mergeTracks(originalId, candidateId)
        lyrics.move(from = candidateId, to = originalId)
    }

    private suspend fun mergeTracks(originalId: String, candidateId: String): Unit = database.withTransaction {
        require(originalId != candidateId)
        val library = database.libraryDao()
        val original = requireNotNull(library.findTrack(originalId))
        val candidate = requireNotNull(library.findTrack(candidateId))
        require(original.availability == "UNAVAILABLE" && candidate.availability == "LOCAL")
        require(library.playableTracks(listOf(candidateId)).isNotEmpty())

        val collection = database.collectionDao()
        val rows = database.portableCollectionDao()
        library.upsertTrack(
            candidate.copy(
                id = originalId,
                serverId = original.serverId ?: candidate.serverId,
                dateAdded = minOf(original.dateAdded, candidate.dateAdded),
            )
        )
        rows.moveAssets(candidateId, originalId)
        rows.movePlaylistEntries(candidateId, originalId)
        rows.moveHistory(candidateId, originalId)
        rows.mergeFavourite(candidateId, originalId)
        rows.copyCredits(candidateId, originalId)
        rows.copyOverrides(candidateId, originalId)
        collection.removeFavourite(candidateId)
        rows.deleteCredits(candidateId)
        rows.deleteOverrides(candidateId)
        rows.deleteMergedTrack(candidateId)
    }
}
