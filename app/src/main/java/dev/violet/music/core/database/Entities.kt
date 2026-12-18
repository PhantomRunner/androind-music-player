package dev.violet.music.core.database

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import dev.violet.music.core.model.catalogueSearchKey

@Entity(
    tableName = "tracks",
    indices = [Index("title"), Index("artistName"), Index("albumTitle"), Index("albumKey")],
)
data class TrackEntity(
    @PrimaryKey val id: String,
    val serverId: String? = null,
    val title: String,
    val artistName: String,
    val albumTitle: String,
    val albumKey: String,
    val durationMs: Long,
    val artworkUri: String?,
    val origin: String = "DEVICE",
    val availability: String = "LOCAL",
    val dateAdded: Long,
    val albumArtistName: String? = null,
    val discNumber: Int? = null,
    val trackNumber: Int? = null,
    val replayGainDb: Double? = null,
    val replayGainPeak: Double? = null,
    @ColumnInfo(defaultValue = "''") val searchTitle: String = catalogueSearchKey(title),
    @ColumnInfo(defaultValue = "''") val searchArtist: String = catalogueSearchKey(artistName),
    @ColumnInfo(defaultValue = "''") val searchAlbum: String = catalogueSearchKey(albumTitle),
    @ColumnInfo(defaultValue = "''")
    val searchAlbumArtist: String = catalogueSearchKey(albumArtistName ?: artistName),
    val genre: String? = null,
    val genreKey: String? = genre?.let(::catalogueSearchKey),
)

@Entity(
    tableName = "media_assets",
    foreignKeys =
        [
            ForeignKey(
                entity = TrackEntity::class,
                parentColumns = ["id"],
                childColumns = ["trackId"],
                onDelete = ForeignKey.RESTRICT,
            )
        ],
    indices = [Index("trackId"), Index(value = ["volumeName", "mediaStoreId"], unique = true)],
)
data class MediaAssetEntity(
    @PrimaryKey val id: String,
    val trackId: String,
    val volumeName: String,
    val mediaStoreId: Long,
    val uri: String,
    val available: Boolean,
    val lastSeenScanId: String,
    val sizeBytes: Long,
    val mimeType: String?,
    val lastModified: Long,
    @ColumnInfo(defaultValue = "0") val metadataVersion: Int = 0,
    val relativePath: String? = null,
)

@Entity(tableName = "scan_state")
data class ScanStateEntity(@PrimaryKey val key: String, val value: Long)
