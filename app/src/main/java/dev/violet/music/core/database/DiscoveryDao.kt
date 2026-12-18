package dev.violet.music.core.database

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import dev.violet.music.core.model.ArtistOption
import dev.violet.music.core.model.Folder
import dev.violet.music.core.model.Genre
import dev.violet.music.core.model.SmartPlaylist
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "smart_playlists", primaryKeys = ["id"])
data class SmartPlaylistEntity(@Embedded val playlist: SmartPlaylist)

@Dao
interface DiscoveryDao {
    @Query("SELECT COALESCE(genreKey, '') AS `key`, MIN(genre) AS label, COUNT(*) AS count " +
        "FROM tracks WHERE availability='LOCAL' GROUP BY COALESCE(genreKey,'') ORDER BY genreKey")
    fun genres(): Flow<List<Genre>>

    @Query("SELECT volumeName AS volume, COALESCE(relativePath,'') AS path, COUNT(DISTINCT trackId) AS count " +
        "FROM media_assets WHERE available=1 GROUP BY volumeName, COALESCE(relativePath,'')")
    fun folders(): Flow<List<Folder>>

    @Query("SELECT DISTINCT a.normalizedName AS `key`, a.name AS label FROM artists a " +
        "JOIN artist_credits c ON c.artistId=a.id JOIN tracks t ON t.id=c.trackId " +
        "WHERE c.role='TRACK' AND t.availability='LOCAL' AND $EFFECTIVE_CREDIT ORDER BY a.searchName")
    fun artists(): Flow<List<ArtistOption>>

    @Query("SELECT * FROM smart_playlists ORDER BY pinned DESC, name COLLATE NOCASE, id")
    fun playlists(): Flow<List<SmartPlaylistEntity>>

    @Upsert suspend fun save(row: SmartPlaylistEntity)
    @Query("DELETE FROM smart_playlists WHERE id=:id") suspend fun delete(id: String)
    @Query("UPDATE smart_playlists SET pinned=:pinned WHERE id=:id") suspend fun pin(id: String, pinned: Boolean)
    @Query("SELECT * FROM smart_playlists") suspend fun snapshot(): List<SmartPlaylistEntity>
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun restore(rows: List<SmartPlaylistEntity>)
}
