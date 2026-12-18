package dev.violet.music.core.database

import androidx.room.withTransaction
import dev.violet.music.core.data.ArtistRepository
import dev.violet.music.core.data.resolveArtistCredit
import dev.violet.music.core.media.AudioCreditReader
import dev.violet.music.core.media.CatalogueWriter
import dev.violet.music.core.media.DeviceAudio
import dev.violet.music.core.model.ArtistRole
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class RoomCatalogueWriter
@Inject
constructor(private val database: MusicDatabase, private val creditReader: AudioCreditReader) :
    CatalogueWriter {
    constructor(database: MusicDatabase) : this(database, AudioCreditReader { null })

    override suspend fun importBatch(records: List<DeviceAudio>, scanId: String) {
        if (records.isEmpty()) return
        val batch = records.associateBy { it.volume to it.mediaId }.values.toList()
        val initial = database.libraryDao().assetsFor(batch)
        val enrichment =
            batch.associateWith { record ->
                val asset = initial[record.volume to record.mediaId]
                if (
                    asset == null ||
                    (asset.metadataVersion < AUDIO_METADATA_VERSION &&
                        (asset.metadataVersion < 2 || record.genre == null)) ||
                        asset.lastModified != record.lastModified ||
                        asset.sizeBytes != record.sizeBytes
                )
                    creditReader.read(record.contentUri)
                else null
            }
        database.withTransaction {
            val dao = database.libraryDao()
            val assets = dao.assetsFor(batch)
            val existingTracks = assets.values.map { it.trackId }.distinct().chunked(256)
                .flatMap { dao.findTracks(it) }.associateBy { it.id }
            val artists = ArtistRepository(database)
            var names: Set<String>? = null
            suspend fun known() = names ?: database.experienceDao().knownNames().toSet().also { names = it }
            for (record in batch) {
                val asset = assets[record.volume to record.mediaId]
                val existing = asset?.let { existingTracks[it.trackId] }
                val trackId = existing?.id ?: UUID.randomUUID().toString()
                val embedded = enrichment[record]
                val metadataStillCurrent =
                    asset?.lastModified == record.lastModified && asset.sizeBytes == record.sizeBytes
                val track = TrackEntity(
                        id = trackId,
                        serverId = existing?.serverId,
                        title = record.title,
                        genre = record.genre ?: embedded?.genre
                            ?: existing?.genre?.takeIf { metadataStillCurrent && embedded == null },
                        artistName = record.artist,
                        albumTitle = record.album,
                        albumKey = record.albumKey,
                        durationMs = record.durationMs,
                        artworkUri = record.artworkUri,
                        dateAdded = record.dateAdded,
                        albumArtistName =
                            record.albumArtistName
                                ?: if (embedded != null)
                                    embedded.albumArtists
                                        .takeIf { it.isNotEmpty() }
                                        ?.joinToString(", ")
                                else existing?.albumArtistName,
                        discNumber = record.discNumber,
                        trackNumber = record.trackNumber,
                        replayGainDb = when {
                            embedded != null -> embedded.replayGainDb
                            metadataStillCurrent -> existing?.replayGainDb
                            else -> null
                        },
                        replayGainPeak = when {
                            embedded != null -> embedded.replayGainPeak
                            metadataStillCurrent -> existing?.replayGainPeak
                            else -> null
                        },
                    )
                if (track != existing) dao.upsertTrack(track)
                dao.upsertAsset(
                    MediaAssetEntity(
                        id = asset?.id ?: UUID.randomUUID().toString(),
                        trackId = trackId,
                        volumeName = record.volume,
                        relativePath = record.relativePath?.let { dev.violet.music.core.model.relativeFolder(it) }
                            ?: asset?.relativePath,
                        mediaStoreId = record.mediaId,
                        uri = record.contentUri,
                        available = true,
                        lastSeenScanId = scanId,
                        sizeBytes = record.sizeBytes,
                        mimeType = record.mimeType,
                        lastModified = record.lastModified,
                        metadataVersion =
                            if (embedded != null) AUDIO_METADATA_VERSION
                            else if (metadataStillCurrent) asset?.metadataVersion ?: 0
                            else 0,
                    )
                )
                if (embedded != null || existing == null || existing.artistName != record.artist) {
                    artists.automatic(
                        trackId,
                        ArtistRole.TRACK,
                        resolveArtistCredit(record.artist, embedded?.trackArtists.orEmpty(), known()),
                    )
                }
                if (
                    embedded != null ||
                        (record.albumArtistName != null &&
                            record.albumArtistName != existing?.albumArtistName)
                ) {
                    artists.automatic(
                        trackId,
                        ArtistRole.ALBUM,
                        resolveArtistCredit(
                            record.albumArtistName,
                            embedded?.albumArtists.orEmpty(),
                            known(),
                        ),
                    )
                }
            }
        }
    }

    private suspend fun LibraryDao.assetsFor(records: List<DeviceAudio>) =
        records.groupBy { it.volume }.flatMap { (volume, batch) ->
            batch.map { it.mediaId }.distinct().chunked(256).flatMap { ids -> findAssets(volume, ids) }
        }.associateBy { it.volumeName to it.mediaStoreId }

    override suspend fun completeScan(scanId: String, completedAt: Long): Unit =
        withContext(Dispatchers.IO) {
            val artistRepository = ArtistRepository(database)
            val known = database.experienceDao().knownNames().toSet()
            var after = ""
            while (true) {
                val candidates = database.experienceDao().ambiguousTracks(after)
                if (candidates.isEmpty()) break
                for (track in candidates) {
                    val resolved = resolveArtistCredit(track.artistName, emptyList(), known)
                    if (resolved.source == dev.violet.music.core.model.CreditSource.INFERRED)
                        artistRepository.automatic(track.id, ArtistRole.TRACK, resolved)
                }
                after = candidates.last().id
            }
            database.withTransaction {
                database.libraryDao().apply {
                    reconcileAssets(scanId)
                    reconcileAvailability()
                    upsertScanState(ScanStateEntity("last_success", completedAt))
                }
            }
            Unit
        }
}

private const val AUDIO_METADATA_VERSION = 3
