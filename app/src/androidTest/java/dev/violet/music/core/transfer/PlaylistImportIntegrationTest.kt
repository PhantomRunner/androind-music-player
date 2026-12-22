package dev.violet.music.core.transfer

import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.database.PlaylistEntryRow
import dev.violet.music.core.database.TrackEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistImportIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var database: MusicDatabase
    private lateinit var repository: PlaylistImportRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).build()
        repository = PlaylistImportRepository(context, database)
    }

    @After fun close() = database.close()

    @Test
    fun missingImportEntriesRemainAtTheirOriginalPositionAndCanBeReconnected() = runBlocking {
        localTrack("first", "First")
        val files = listOf(PlaylistImportFile("Import.csv", "title,artist\nFirst,Band\nLater,Band\nFirst,Band"))
        val previews = repository.preview(PlaylistImportParser.parse(files))
        assertEquals(2, previews.single().matchedCount)
        assertEquals(1, previews.single().missingCount)
        val playlistId = repository.commit(previews).single()
        val collection = database.collectionDao()
        assertEquals(listOf(playlistId), repository.commit(previews))
        assertEquals(listOf("first", "first"), collection.queue(playlistId).map { it.trackId })
        val original = entries(playlistId)
        assertEquals(listOf(0, 1, 2), original.map { it.position })
        val missing = original.single { it.isUnlinked }
        assertEquals(1, missing.position)
        assertFalse(repository.reconnect(playlistId, missing.entryId, "later"))
        localTrack("later", "Later")
        assertTrue(repository.reconnect(playlistId, missing.entryId, "later"))
        assertEquals(listOf("first", "later", "first"), collection.queue(playlistId).map { it.trackId })
        assertEquals(original.map { it.entryId }, entries(playlistId).map { it.entryId })
    }

    @Test
    fun failedCommitRollsBackEveryPlaylistInTheImport() = runBlocking {
        val valid = ImportedPlaylist("Rollback fixture", listOf(ImportedTrack("unknown")))
        val invalid = ImportedPlaylist("", emptyList())
        val previews = repository.preview(listOf(valid, invalid))
        assertTrue(runCatching { repository.commit(previews) }.isFailure)
        assertEquals(null, database.collectionDao().importedPlaylistId(valid.importKey()))
    }

    @Test
    fun retriesOnlyBindNewUniqueMatches() = runBlocking {
        val source = ImportedPlaylist("Retry fixture", listOf(
            ImportedTrack("First", "Band"), ImportedTrack("Second", "Band"),
        ))
        val playlistId = repository.commit(repository.preview(listOf(source))).single()
        localTrack("one", "First")
        localTrack("two_a", "Second")
        localTrack("two_b", "Second")
        assertEquals(1, repository.matchMissingEntries(playlistId))
        assertEquals(0, repository.matchMissingEntries(playlistId))
        assertEquals(listOf("one"), database.collectionDao().queue(playlistId).map { it.trackId })
        assertEquals(listOf(1), entries(playlistId).filter { it.isUnlinked }.map { it.position })
    }

    private suspend fun localTrack(id: String, title: String) = database.libraryDao().upsertTrack(
        TrackEntity(
            id = id, title = title, artistName = "Band", albumTitle = "Album", albumKey = "album",
            durationMs = 120_000L, artworkUri = null, dateAdded = 1L,
        )
    )

    private suspend fun entries(id: String): List<PlaylistEntryRow> {
        val loaded = database.collectionDao().entries(id)
            .load(PagingSource.LoadParams.Refresh(null, 50, false))
        return (loaded as PagingSource.LoadResult.Page).data
    }
}
