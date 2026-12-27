package dev.violet.music.core.database

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import dev.violet.music.core.model.PlaylistSummary
import dev.violet.music.core.model.SelectedTrack
import dev.violet.music.core.transfer.ImportCandidate
import kotlinx.coroutines.flow.Flow

private const val PLAYLIST_SUMMARY =
    "SELECT p.id, p.name, p.coverFileName, COUNT(e.id) AS trackCount, MAX(t.artworkUri) AS artworkUri " +
        "FROM playlists p LEFT JOIN playlist_entries e ON e.playlistId = p.id LEFT JOIN tracks t ON t.id = e.trackId "

private const val PLAYLIST_TRACKS =
    " FROM playlist_entries e LEFT JOIN tracks t ON t.id = e.trackId WHERE e.playlistId = :id " +
        "AND (:pattern = '' OR COALESCE(t.searchTitle,e.sourceSearch) LIKE :pattern ESCAPE '!' " +
        "OR t.searchArtist LIKE :pattern ESCAPE '!' " +
        "OR t.searchAlbum LIKE :pattern ESCAPE '!' " +
        "OR EXISTS(SELECT 1 FROM artist_credits c JOIN artists a " +
        "ON a.id = c.artistId WHERE c.trackId = t.id AND $EFFECTIVE_CREDIT AND a.searchName LIKE :pattern ESCAPE '!'))"

private const val PLAYLIST_ORDER =
    " ORDER BY CASE WHEN :sort = 'TITLE' THEN COALESCE(t.searchTitle,e.sourceSearch) END COLLATE NOCASE, " +
        "CASE WHEN :sort = 'ARTIST' THEN COALESCE(t.artistName,e.sourceArtist,'') END COLLATE NOCASE, " +
        "CASE WHEN :sort = 'ADDED' THEN e.addedAt END DESC, e.position, e.id"

@Dao
interface CollectionDao {
    @Query("SELECT * FROM playlists WHERE id=:id")
    suspend fun findPlaylist(id: String): PlaylistEntity?

    @Query("SELECT id FROM playlists WHERE importKey=:key")
    suspend fun importedPlaylistId(key: String): String?

    @Query("SELECT id, title, artistName, albumTitle, durationMs FROM tracks WHERE availability='LOCAL'")
    suspend fun importCandidates(): List<ImportCandidate>

    @Query(
        "SELECT id, title, artistName, albumTitle, durationMs FROM tracks WHERE availability='LOCAL' " +
            "AND (:pattern = '' OR searchTitle LIKE :pattern ESCAPE '!' OR searchArtist LIKE :pattern ESCAPE '!' " +
            "OR searchAlbum LIKE :pattern ESCAPE '!') ORDER BY title COLLATE NOCASE, id LIMIT 50"
    )
    suspend fun reconnectCandidates(pattern: String): List<ImportCandidate>

    @Query("SELECT COUNT(*) FROM playlist_entries WHERE playlistId=:id")
    fun entryChanges(id: String): Flow<Long>

    @Query("SELECT COUNT(*) FROM playlist_entries WHERE playlistId=:id AND trackId IS NULL")
    fun unlinkedEntryCount(id: String): Flow<Int>

    @Query("SELECT * FROM playlist_entries WHERE playlistId=:id AND trackId IS NULL")
    suspend fun unlinkedEntries(id: String): List<PlaylistEntryEntity>

    @Query(
        "UPDATE playlists SET coverFileName=:name,updatedAt=:now,localRevision=localRevision+1 WHERE id=:id"
    )
    suspend fun cover(id: String, name: String?, now: Long)

    @Query(PLAYLIST_SUMMARY + "GROUP BY p.id ORDER BY p.updatedAt DESC, p.id LIMIT 8")
    fun recentPlaylists(): Flow<List<PlaylistSummary>>

    @androidx.room.RawQuery(
        observedEntities = [PlaylistEntity::class, PlaylistEntryEntity::class, TrackEntity::class]
    )
    fun queryPlaylists(
        query: androidx.sqlite.db.SupportSQLiteQuery
    ): PagingSource<Int, PlaylistSummary>

    @Query(PLAYLIST_SUMMARY + "GROUP BY p.id ORDER BY p.updatedAt DESC, p.id")
    fun playlists(): PagingSource<Int, PlaylistSummary>

    @Query(PLAYLIST_SUMMARY + "WHERE p.id = :id GROUP BY p.id")
    fun playlist(id: String): Flow<PlaylistSummary?>

    @Query(
        "SELECT e.id AS entryId, e.position, e.trackId IS NULL AS isUnlinked, e.sourceReference, " +
            "COALESCE(t.id,e.id) AS id, COALESCE(t.title,e.sourceTitle,'') AS title, " +
            "COALESCE(t.artistName,e.sourceArtist,'') AS artistName, " +
            "COALESCE(t.albumTitle,e.sourceAlbum,'') AS albumTitle, COALESCE(t.albumKey,'') AS albumKey, " +
            "COALESCE(t.durationMs,e.sourceDurationMs,0) AS durationMs, t.artworkUri, " +
            "COALESCE(t.availability,'UNAVAILABLE') AS availability, COALESCE(t.dateAdded,e.addedAt) AS dateAdded, " +
            "(SELECT COALESCE(MAX(a.lastModified),0) FROM media_assets a WHERE a.trackId=t.id) AS artworkVersion, " +
            "EXISTS(SELECT 1 FROM favourites f WHERE f.trackId = t.id) AS isFavourite" +
            PLAYLIST_TRACKS + PLAYLIST_ORDER
    )
    fun entries(id: String, pattern: String = "", sort: String = "POSITION"): PagingSource<Int, PlaylistEntryRow>

    @Query(
        "SELECT e.id AS entryId, COALESCE(e.trackId,'') AS trackId" + PLAYLIST_TRACKS +
            " AND t.availability = 'LOCAL'" + PLAYLIST_ORDER
    )
    suspend fun queue(id: String, pattern: String = "", sort: String = "POSITION"): List<PlaylistQueueRow>

    @Query(
        "SELECT e.id AS `key`, COALESCE(e.trackId,'') AS trackId, COALESCE(t.availability = 'LOCAL',0) AS available" +
            PLAYLIST_TRACKS + " AND e.trackId IS NOT NULL" + PLAYLIST_ORDER + " LIMIT :limit OFFSET :offset"
    )
    suspend fun selectedEntries(id: String, pattern: String, sort: String, limit: Int, offset: Int): List<SelectedTrack>

    @Query("SELECT EXISTS(SELECT 1" + PLAYLIST_TRACKS + " AND t.availability = 'LOCAL')")
    fun hasPlayableTracks(id: String, pattern: String): Flow<Boolean>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFavourite(favourite: FavouriteEntity)

    @Query("DELETE FROM favourites WHERE trackId = :id") suspend fun removeFavourite(id: String)

    @Query("SELECT EXISTS(SELECT 1 FROM favourites WHERE trackId = :id)")
    suspend fun isFavourite(id: String): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM favourites WHERE trackId = :id)")
    fun observeFavourite(id: String): Flow<Boolean>

    @androidx.room.RawQuery
    suspend fun playlistPage(query: androidx.sqlite.db.SupportSQLiteQuery): List<PlaylistSummary>

    @Insert suspend fun insertPlaylist(playlist: PlaylistEntity)

    @Query(
        "UPDATE playlists SET name = :name, searchName = :searchName, updatedAt = :now, localRevision = localRevision + 1 WHERE id = :id"
    )
    suspend fun rename(id: String, name: String, searchName: String, now: Long)

    @Query(
        "UPDATE playlists SET updatedAt = :now, localRevision = localRevision + 1 WHERE id = :id"
    )
    suspend fun touch(id: String, now: Long)

    @Query("DELETE FROM playlists WHERE id = :id") suspend fun deletePlaylist(id: String)

    @Insert suspend fun insertEntries(entries: List<PlaylistEntryEntity>)

    @Query("SELECT id FROM playlist_entries WHERE id IN (:ids)")
    suspend fun existingEntryIds(ids: List<String>): List<String>

    @Query(
        "SELECT DISTINCT COALESCE(trackId,'') FROM playlist_entries WHERE playlistId = :id AND trackId IN (:trackIds)"
    )
    suspend fun memberTrackIds(id: String, trackIds: List<String>): List<String>

    @Query("SELECT * FROM playlist_entries WHERE id = :id")
    suspend fun entry(id: String): PlaylistEntryEntity?

    @Query("UPDATE playlist_entries SET trackId=:trackId WHERE id=:entryId AND trackId IS NULL")
    suspend fun linkImportedEntry(entryId: String, trackId: String): Int

    @Query("SELECT COUNT(*) FROM playlist_entries WHERE playlistId = :id")
    suspend fun entryCount(id: String): Int

    @Query("SELECT COALESCE(MAX(position), -1) + 1 FROM playlist_entries WHERE playlistId = :id")
    suspend fun nextPosition(id: String): Int

    @Query("DELETE FROM playlist_entries WHERE id = :id") suspend fun deleteEntry(id: String)

    @Query(
        "UPDATE playlist_entries SET position = position - 1 WHERE playlistId = :playlistId AND position > :removed"
    )
    suspend fun compactAfterRemoval(playlistId: String, removed: Int)

    @Query(
        "UPDATE playlist_entries SET position = CASE WHEN :target < :old THEN position + 1 ELSE position - 1 END " +
            "WHERE playlistId = :playlistId AND id != :entryId AND position BETWEEN MIN(:old, :target) AND MAX(:old, :target)"
    )
    suspend fun shiftRange(playlistId: String, entryId: String, old: Int, target: Int)

    @Query("UPDATE playlist_entries SET position = :position WHERE id = :id")
    suspend fun setPosition(id: String, position: Int)
}
