package dev.violet.music.core.database

import androidx.room.Dao
import androidx.room.Query
import dev.violet.music.core.model.RankedListening
import kotlinx.coroutines.flow.Flow

// Spreads neighbouring rows apart without loading the whole catalogue to shuffle it.
private const val DAILY_ORDER = " ORDER BY (t.rowid * :seed) % 1000003, t.id LIMIT :limit"
private const val PLAYABLE = "t.availability='LOCAL' AND t.durationMs >= 45000"
private const val BY_ARTIST =
    "EXISTS(SELECT 1 FROM artist_credits c WHERE c.trackId=t.id AND c.artistId=:artist AND c.role='TRACK' AND $EFFECTIVE_CREDIT)"

@Dao
interface MixDao {
    @Query("SELECT COUNT(*) FROM tracks WHERE availability='LOCAL'") fun playableCount(): Flow<Int>

    @Query(
        "SELECT a.id, a.name, COUNT(*) AS plays, COALESCE(SUM(e.listenedMs),0) AS listenedMs FROM playback_events e " +
            "JOIN artist_credits c ON c.trackId=e.trackId JOIN artists a ON a.id=c.artistId " +
            "WHERE e.qualified=1 AND e.startedAt>=:since AND e.startedAt<:until AND c.role='TRACK' AND $EFFECTIVE_CREDIT " +
            "GROUP BY a.id ORDER BY plays DESC, listenedMs DESC, a.id LIMIT :limit"
    )
    suspend fun topArtists(since: Long, until: Long, limit: Int): List<RankedListening>

    @Query("SELECT t.id FROM tracks t WHERE $PLAYABLE AND $BY_ARTIST$DAILY_ORDER")
    suspend fun byArtist(artist: String, seed: Long, limit: Int): List<String>

    @Query(
        "SELECT t.id FROM tracks t WHERE $PLAYABLE AND NOT $BY_ARTIST AND t.genreKey IN " +
            "(SELECT g.genreKey FROM tracks g JOIN artist_credits c ON c.trackId=g.id " +
            "WHERE c.artistId=:artist AND c.role='TRACK' AND $EFFECTIVE_CREDIT AND COALESCE(g.genreKey,'') != '')" +
            DAILY_ORDER
    )
    suspend fun nearArtist(artist: String, seed: Long, limit: Int): List<String>

    @Query(
        "SELECT t.id FROM tracks t WHERE $PLAYABLE AND (EXISTS(SELECT 1 FROM favourites f WHERE f.trackId=t.id) OR " +
            "(SELECT COUNT(*) FROM playback_events e WHERE e.trackId=t.id AND e.qualified=1 " +
            "AND e.startedAt>=:since AND e.startedAt<:until) >= 2)$DAILY_ORDER"
    )
    suspend fun familiar(since: Long, until: Long, seed: Long, limit: Int): List<String>

    @Query(
        "SELECT t.id FROM tracks t WHERE $PLAYABLE AND NOT EXISTS" +
            "(SELECT 1 FROM playback_events e WHERE e.trackId=t.id AND e.qualified=1 AND e.startedAt<:until)$DAILY_ORDER"
    )
    suspend fun unheard(until: Long, seed: Long, limit: Int): List<String>

    @Query(
        "SELECT t.id FROM tracks t WHERE $PLAYABLE AND t.id IN (SELECT e.trackId FROM playback_events e " +
            "WHERE e.qualified=1 AND e.startedAt<:until GROUP BY e.trackId HAVING MAX(e.startedAt)<:since)$DAILY_ORDER"
    )
    suspend fun forgotten(since: Long, until: Long, seed: Long, limit: Int): List<String>
}
