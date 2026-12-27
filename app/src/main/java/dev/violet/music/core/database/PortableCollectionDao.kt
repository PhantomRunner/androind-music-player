package dev.violet.music.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface PortableCollectionDao {
    @Query("SELECT * FROM playlists ORDER BY createdAt, id")
    suspend fun playlists(): List<PlaylistEntity>

    @Query("SELECT * FROM playlist_entries ORDER BY playlistId, position, id")
    suspend fun entries(): List<PlaylistEntryEntity>

    @Query("SELECT * FROM favourites ORDER BY trackId")
    suspend fun favourites(): List<FavouriteEntity>

    @Query("SELECT * FROM playback_events ORDER BY id")
    suspend fun events(): List<PlaybackEventEntity>

    @Query("SELECT * FROM listening_segments ORDER BY eventId, sequence")
    suspend fun segments(): List<ListeningSegmentEntity>

    @Query("SELECT * FROM preferences ORDER BY `key`")
    suspend fun preferences(): List<PreferenceEntity>

    @Query("SELECT * FROM artist_overrides ORDER BY trackId, role")
    suspend fun overrides(): List<ArtistOverrideEntity>

    @Query(
        "SELECT c.* FROM artist_credits c WHERE c.source = 'MANUAL' ORDER BY c.trackId, c.role, c.position"
    )
    suspend fun manualCredits(): List<ArtistCreditEntity>

    @Query("SELECT * FROM artists WHERE id IN (:ids)")
    suspend fun artists(ids: List<String>): List<ArtistEntity>

    @Query(
        "SELECT * FROM tracks WHERE id IN (SELECT trackId FROM playlist_entries " +
            "UNION SELECT trackId FROM favourites UNION SELECT trackId FROM playback_events " +
            "UNION SELECT trackId FROM artist_overrides) ORDER BY id"
    )
    suspend fun referencedTracks(): List<TrackEntity>

    @Query("SELECT id FROM tracks WHERE id > :after ORDER BY id LIMIT 256")
    suspend fun cataloguePage(after: String): List<String>

    @Query("SELECT * FROM tracks WHERE id IN (:ids) ORDER BY id")
    suspend fun tracks(ids: List<String>): List<TrackEntity>

    @Query("SELECT id FROM playlists WHERE importKey = :key")
    suspend fun playlistByImportKey(key: String): String?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertPreferences(rows: List<PreferenceEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertEvent(event: PlaybackEventEntity): Long

    @Query("UPDATE media_assets SET trackId = :target WHERE trackId = :source")
    suspend fun moveAssets(source: String, target: String)

    @Query("UPDATE playlist_entries SET trackId = :target WHERE trackId = :source")
    suspend fun movePlaylistEntries(source: String, target: String)

    @Query("UPDATE playback_events SET trackId = :target WHERE trackId = :source")
    suspend fun moveHistory(source: String, target: String)

    @Query(
        """
        INSERT OR REPLACE INTO favourites (trackId, createdAt)
        SELECT :target, createdAt FROM favourites WHERE trackId IN (:source, :target)
        ORDER BY createdAt LIMIT 1
        """
    )
    suspend fun mergeFavourite(source: String, target: String)

    @Query(
        """
        INSERT OR IGNORE INTO artist_credits (trackId, artistId, role, source, position)
        SELECT :target, c.artistId, c.role, c.source, c.position
        FROM artist_credits c WHERE c.trackId = :source
        AND (c.source != 'MANUAL' OR NOT EXISTS (
            SELECT 1 FROM artist_overrides o WHERE o.trackId = :target AND o.role = c.role
        ))
        """
    )
    suspend fun copyCredits(source: String, target: String)

    @Query(
        """
        INSERT OR IGNORE INTO artist_overrides (trackId, role)
        SELECT :target, role FROM artist_overrides WHERE trackId = :source
        """
    )
    suspend fun copyOverrides(source: String, target: String)

    @Query("DELETE FROM artist_credits WHERE trackId = :id")
    suspend fun deleteCredits(id: String)

    @Query("DELETE FROM artist_overrides WHERE trackId = :id")
    suspend fun deleteOverrides(id: String)

    @Query("DELETE FROM tracks WHERE id = :id")
    suspend fun deleteMergedTrack(id: String)
}
