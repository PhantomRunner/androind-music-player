package dev.violet.music.core.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import dev.violet.music.core.database.SmartPlaylistEntity
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.violet.music.core.data.COLLECTION_PINS
import dev.violet.music.core.data.LyricsFiles
import dev.violet.music.core.data.artistKey
import dev.violet.music.core.database.ArtistEntity
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.database.TrackEntity
import dev.violet.music.core.transfer.ImportMatch
import dev.violet.music.core.transfer.ImportedTrack
import dev.violet.music.core.transfer.PlaylistMatcher
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive

class BackupPreview internal constructor(
    internal val archive: CollectionArchive,
    val playlists: Int,
    val favourites: Int,
    val missingTracks: Int,
)

@Singleton
class CollectionBackupRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val database: MusicDatabase,
    private val lyricsFiles: LyricsFiles,
) {
    private val rows get() = database.portableCollectionDao()
    private val coverDirectory get() = File(context.filesDir, "playlist-covers")

    suspend fun export(uri: Uri) = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        val lyrics = readLyrics()
        val snapshot = database.withTransaction {
            val playlists = rows.playlists()
            val covers = readCovers(playlists.mapNotNull { it.coverFileName }.toSet())
            val credits = rows.manualCredits()
            CollectionArchive(
                (rows.referencedTracks() + lyrics.keys.toList().chunked(256).flatMap { rows.tracks(it) }).distinctBy { it.id }.map {
                    PortableTrack(it.id, it.title, it.artistName, it.albumTitle, it.durationMs, it.dateAdded)
                },
                playlists.map { it.copy(coverFileName = it.coverFileName?.takeIf(covers::containsKey)) },
                rows.entries().map { entry ->
                    entry.copy(sourceReference = entry.sourceReference?.takeUnless {
                        it.startsWith('/') || it.startsWith("content:") || it.startsWith("file:") ||
                            it.matches(Regex("^[A-Za-z]:.*"))
                    })
                },
                rows.favourites(), rows.events(), rows.segments(), rows.preferences(),
                credits.map { it.artistId }.distinct().chunked(256).flatMap { rows.artists(it) },
                credits, rows.overrides(), covers,
                database.discoveryDao().snapshot().map { it.playlist },
                lyrics,
            )
        }
        currentCoroutineContext().ensureActive()
        requireNotNull(context.contentResolver.openOutputStream(uri, "wt")).use {
            CollectionArchiveCodec.write(snapshot, it)
        }
    }

    suspend fun preview(uri: Uri): BackupPreview = withContext(Dispatchers.IO) {
        require(uri.scheme == "content")
        val archive = requireNotNull(context.contentResolver.openInputStream(uri)).use {
            CollectionArchiveCodec.read(it)
        }
        val mapping = database.withTransaction { matchTracks(archive.tracks) }
        BackupPreview(archive, archive.playlists.size + archive.smartLists.size, archive.favourites.size, archive.requiredTracks().count { mapping[it] == null })
    }

    suspend fun restore(preview: BackupPreview): Unit = withContext(Dispatchers.IO) {
        val archive = preview.archive
        currentCoroutineContext().ensureActive()
        withContext(NonCancellable) {
            val newCovers = mutableListOf<File>()
            val newLyrics = mutableListOf<String>()
            var committed = false
            try {
                database.withTransaction {
                    val mapping = matchTracks(archive.tracks)
                    val required = archive.requiredTracks()
                    val tracks = mutableMapOf<String, String>()
                    for (track in archive.tracks) {
                        val target = mapping[track.id]
                            ?: if (track.id in required) createPlaceholder(track) else continue
                        tracks[track.id] = target
                    }
                    for ((track, bytes) in archive.lyrics) {
                        val target = tracks[track] ?: continue
                        if (lyricsFiles.writeIfAbsent(target, bytes)) newLyrics += target
                    }
                    val collection = database.collectionDao()
                    val experience = database.experienceDao()
                    val restoredPlaylists = mutableSetOf<String>()
                    val remappedPlaylists = mutableMapOf<String, String>()
                    for (playlist in archive.playlists) {
                        if (collection.findPlaylist(playlist.id) != null) continue
                        val existing = playlist.importKey?.let { rows.playlistByImportKey(it) }
                        if (existing != null) {
                            remappedPlaylists[playlist.id] = existing
                            continue
                        }
                        val cover = playlist.coverFileName?.let(archive.covers::get)?.let {
                            writePrivateCover(it, newCovers)
                        }
                        collection.insertPlaylist(playlist.copy(coverFileName = cover))
                        restoredPlaylists += playlist.id
                    }
                    // IDs and source positions are portable. Existing playlists keep their local edits.
                    val entries = archive.entries.filter { it.playlistId in restoredPlaylists }
                    entries.map {
                        it.copy(trackId = it.trackId?.let(tracks::getValue))
                    }.chunked(256).forEach { collection.insertEntries(it) }
                    for (favourite in archive.favourites) {
                        collection.insertFavourite(favourite.copy(trackId = tracks.getValue(favourite.trackId)))
                    }
                    val newEvents = mutableSetOf<String>()
                    for (event in archive.events) {
                        if (rows.insertEvent(event.copy(trackId = tracks.getValue(event.trackId))) != -1L)
                            newEvents += event.id
                    }
                    archive.segments.filter { it.eventId in newEvents }.chunked(256).forEach { experience.segments(it) }
                    val preferences = archive.preferences.map { preference ->
                        if (preference.key != COLLECTION_PINS || remappedPlaylists.isEmpty()) preference
                        else preference.copy(value = remapPins(preference.value, remappedPlaylists))
                    }
                    rows.insertPreferences(preferences)
                    database.discoveryDao().restore(archive.smartLists.map(::SmartPlaylistEntity))
                    val artists = mutableMapOf<String, String>()
                    for (artist in archive.artists) {
                        val key = artistKey(artist.name)
                        val stored = experience.artist(key)
                        artists[artist.id] = stored?.id ?: UUID.randomUUID().toString().also {
                            experience.insertArtist(ArtistEntity(it, artist.name, key))
                        }
                    }
                    val existingOverrides = rows.overrides().toMutableSet()
                    val credits = archive.credits.groupBy { it.trackId to it.role }
                    for (override in archive.overrides) {
                        val mapped = override.copy(trackId = tracks.getValue(override.trackId))
                        if (!existingOverrides.add(mapped)) continue
                        experience.override(mapped)
                        for (credit in credits[override.trackId to override.role].orEmpty()) {
                            experience.credit(credit.copy(trackId = mapped.trackId, artistId = artists.getValue(credit.artistId)))
                        }
                    }
                }
                committed = true
            } finally {
                if (!committed) {
                    newCovers.forEach { it.delete() }
                    newLyrics.forEach { lyricsFiles.remove(it) }
                }
            }
        }
    }

    private fun remapPins(value: String, ids: Map<String, String>): String = runCatching {
        val keys = Json.parseToJsonElement(value).jsonArray.map {
            val id = it.jsonPrimitive.content
            ids[id] ?: id
        }.distinct()
        JsonArray(keys.map(::JsonPrimitive)).toString()
    }.getOrDefault(value)

    private suspend fun readLyrics(): Map<String, ByteArray> {
        val lyrics = linkedMapOf<String, ByteArray>()
        forEachCataloguePage { page ->
            for (track in lyricsFiles.linked(page)) lyricsFiles.read(track)?.let { lyrics[track] = it }
        }
        return lyrics
    }

    private suspend fun forEachCataloguePage(use: suspend (List<String>) -> Unit) {
        var cursor = ""
        while (true) {
            val page = rows.cataloguePage(cursor)
            if (page.isEmpty()) return
            use(page)
            cursor = page.last()
        }
    }

    private suspend fun matchTracks(tracks: List<PortableTrack>): Map<String, String?> {
        val matcher = PlaylistMatcher(database.collectionDao().importCandidates())
        val knownTracks = mutableSetOf<String>()
        forEachCataloguePage(knownTracks::addAll)
        return tracks.associate { track ->
            val match = if (track.id in knownTracks) track.id else {
                val source = ImportedTrack(track.title, track.artist, track.album, track.durationMs.takeIf { it > 0 })
                (matcher.match(source) as? ImportMatch.Matched)?.candidate?.id
            }
            track.id to match
        }
    }

    private suspend fun createPlaceholder(track: PortableTrack): String {
        database.libraryDao().upsertTrack(
            TrackEntity(
                id = track.id,
                title = track.title,
                artistName = track.artist,
                albumTitle = track.album,
                albumKey = "backup:${artistKey(track.artist)}:${artistKey(track.album)}",
                durationMs = track.durationMs,
                artworkUri = null,
                availability = "UNAVAILABLE",
                dateAdded = track.dateAdded,
            )
        )
        return track.id
    }

    private fun readCovers(names: Set<String>): Map<String, ByteArray> {
        val covers = linkedMapOf<String, ByteArray>()
        var remaining = CollectionArchiveCodec.COVERS_LIMIT
        for (name in names) {
            if (!CollectionArchiveCodec.coverName.matches(name)) continue
            val bytes = try {
                File(coverDirectory, name).inputStream().use {
                    val limit = minOf(CollectionArchiveCodec.COVER_LIMIT, remaining)
                    val buffer = java.io.ByteArrayOutputStream()
                    val chunk = ByteArray(8192)
                    while (true) {
                        val size = it.read(chunk)
                        if (size < 0) break
                        require(size <= limit - buffer.size())
                        buffer.write(chunk, 0, size)
                    }
                    buffer.toByteArray()
                }
            } catch (_: FileNotFoundException) {
                continue
            }
            covers[name] = bytes
            remaining -= bytes.size
        }
        return covers
    }

    private fun writePrivateCover(bytes: ByteArray, files: MutableList<File>): String {
        check(coverDirectory.exists() || coverDirectory.mkdirs())
        val target = File(coverDirectory, "${UUID.randomUUID()}.jpg")
        files += target
        target.outputStream().use { it.write(bytes) }
        return target.name
    }
}
