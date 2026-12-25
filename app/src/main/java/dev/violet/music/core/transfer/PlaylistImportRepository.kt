package dev.violet.music.core.transfer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.room.withTransaction
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.violet.music.core.data.searchPattern
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.database.PlaylistEntity
import dev.violet.music.core.database.PlaylistEntryEntity
import dev.violet.music.core.model.catalogueSearchKey
import dev.violet.music.core.model.validatedPlaylistName
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Singleton
class PlaylistImportRepository @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val database: MusicDatabase,
) {
    private val dao get() = database.collectionDao()

    suspend fun readPreview(uris: List<Uri>): List<PlaylistImportPreview> {
        val files = withContext(Dispatchers.IO) { readFiles(uris) }
        val playlists = withContext(Dispatchers.Default) { PlaylistImportParser.parse(files) }
        return preview(playlists)
    }

    suspend fun preview(playlists: List<ImportedPlaylist>): List<PlaylistImportPreview> {
        val candidates = dao.importCandidates()
        return withContext(Dispatchers.Default) {
            require(playlists.sumOf { it.tracks.size } <= MAX_ENTRIES) { "Too many playlist entries" }
            val matcher = PlaylistMatcher(candidates)
            playlists.map { list ->
                currentCoroutineContext().ensureActive()
                PlaylistImportPreview(list, list.tracks.map(matcher::match))
            }
        }
    }

    suspend fun commit(previews: List<PlaylistImportPreview>): List<String> {
        val keys = withContext(Dispatchers.Default) { previews.map { it.playlist.importKey() } }
        return database.withTransaction {
            val now = System.currentTimeMillis()
            previews.mapIndexed { index, preview ->
                currentCoroutineContext().ensureActive()
                val key = keys[index]
                dao.importedPlaylistId(key)?.let { return@mapIndexed it }
                val source = preview.playlist
                require(source.tracks.size == preview.matches.size)
                val id = UUID.randomUUID().toString()
                dao.insertPlaylist(
                    PlaylistEntity(
                        id = id,
                        name = validatedPlaylistName(source.name),
                        createdAt = now,
                        updatedAt = now,
                        importKey = key,
                    )
                )
                source.tracks.indices.chunked(100).forEach { positions ->
                    currentCoroutineContext().ensureActive()
                    val chosenIds = positions.mapNotNull { preview.chosenAt(it)?.id }.distinct()
                    val stillAvailable = if (chosenIds.isEmpty()) emptySet() else
                        database.libraryDao().identities(chosenIds)
                            .filter { it.available }.mapTo(hashSetOf()) { it.trackId }
                    val entries = positions.map { position ->
                        val input = source.tracks[position]
                        val chosen = preview.chosenAt(position)?.id
                        PlaylistEntryEntity(
                            id = UUID.randomUUID().toString(),
                            playlistId = id,
                            trackId = chosen?.takeIf { it in stillAvailable },
                            position = position,
                            addedAt = now,
                            sourceTitle = input.title,
                            sourceArtist = input.artist,
                            sourceAlbum = input.album,
                            sourceDurationMs = input.durationMs,
                            sourceReference = input.reference,
                        )
                    }
                    dao.insertEntries(entries)
                }
                id
            }
        }
    }

    suspend fun reconnectCandidates(query: String): List<ImportCandidate> =
        dao.reconnectCandidates(searchPattern(catalogueSearchKey(query)))

    fun unlinkedEntryCount(playlistId: String) = dao.unlinkedEntryCount(playlistId)

    suspend fun matchMissingEntries(playlistId: String): Int {
        val entries = dao.unlinkedEntries(playlistId)
        if (entries.isEmpty()) return 0
        val candidates = dao.importCandidates()
        val matches = withContext(Dispatchers.Default) {
            val matcher = PlaylistMatcher(candidates)
            entries.mapNotNull { entry ->
                currentCoroutineContext().ensureActive()
                val result = matcher.match(
                    ImportedTrack(
                        entry.sourceTitle, entry.sourceArtist, entry.sourceAlbum,
                        entry.sourceDurationMs, entry.sourceReference,
                    )
                )
                (result as? ImportMatch.Matched)?.let { entry.id to it.candidate.id }
            }
        }
        return database.withTransaction {
            var updated = 0
            for (batch in matches.chunked(100)) {
                currentCoroutineContext().ensureActive()
                val available = database.libraryDao().identities(batch.map { it.second }.distinct())
                    .filter { it.available }.mapTo(hashSetOf()) { it.trackId }
                for ((entryId, trackId) in batch)
                    if (trackId in available) updated += dao.linkImportedEntry(entryId, trackId)
            }
            if (updated > 0) dao.touch(playlistId, System.currentTimeMillis())
            updated
        }
    }

    suspend fun reconnect(playlistId: String, entryId: String, chosenTrackId: String): Boolean =
        database.withTransaction {
            val entry = dao.entry(entryId) ?: return@withTransaction false
            if (entry.playlistId != playlistId || entry.trackId != null) return@withTransaction false
            val candidate = database.libraryDao().findTrack(chosenTrackId)
            if (candidate?.availability != "LOCAL") return@withTransaction false
            val updated = dao.linkImportedEntry(entryId, chosenTrackId) == 1
            if (updated) dao.touch(playlistId, System.currentTimeMillis())
            updated
        }

    private fun readFiles(uris: List<Uri>): List<PlaylistImportFile> {
        require(uris.isNotEmpty() && uris.size <= MAX_FILES) { "Invalid file selection" }
        val resolver = context.contentResolver
        var remaining = MAX_BYTES
        val buffer = ByteArray(8 * 1024)
        return uris.distinct().map { uri ->
            require(uri.scheme == "content") { "Expected a local document" }
            val name = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null }
                ?: error("Unable to read document name")
            val input = resolver.openInputStream(uri) ?: error("Unable to open document")
            val bytes = input.use { stream ->
                val out = ByteArrayOutputStream()
                while (true) {
                    val size = stream.read(buffer)
                    if (size == -1) break
                    remaining -= size
                    require(remaining >= 0) { "Selected documents are too large" }
                    out.write(buffer, 0, size)
                }
                out.toByteArray()
            }
            PlaylistImportFile(name, Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString())
        }
    }

    private companion object {
        const val MAX_FILES = 32
        const val MAX_BYTES = 24 * 1024 * 1024
        const val MAX_ENTRIES = 50_000
    }
}
