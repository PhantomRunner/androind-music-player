package dev.violet.music.core.backup

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.violet.music.core.data.LyricsFiles
import dev.violet.music.core.data.SettingsRepository
import dev.violet.music.core.data.TrackRelinkRepository
import dev.violet.music.core.database.FavouriteEntity
import dev.violet.music.core.database.MediaAssetEntity
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.database.PlaybackEventEntity
import dev.violet.music.core.database.PlaylistEntity
import dev.violet.music.core.database.PlaylistEntryEntity
import dev.violet.music.core.database.PreferenceEntity
import dev.violet.music.core.database.TrackEntity
import dev.violet.music.core.model.AppTheme
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BackupIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun restoresNewDeviceAndKeepsLocalEdits() = runBlocking {
        val database = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).build()
        try {
            val available = track(database, "new-phone-id", "Known")
            val existing = PlaylistEntity("existing", null, "Local edits", 1, 2)
            database.collectionDao().insertPlaylist(existing)
            val imported = PlaylistEntity("imported", null, "Imported", 1, 2)
            val archive = CollectionArchive(
                tracks = listOf(
                    PortableTrack("old-phone-id", "Known", "Artist", "Album", 60_000, 1),
                    PortableTrack("missing", "Missing", "Artist", "Album", 60_000, 1),
                ),
                playlists = listOf(imported, existing.copy(name = "Old backup")),
                entries = listOf(
                    PlaylistEntryEntity("first", imported.id, "old-phone-id", 0, 1),
                    PlaylistEntryEntity("second", imported.id, "missing", 1, 1),
                    PlaylistEntryEntity("again", imported.id, "old-phone-id", 2, 1),
                ),
                favourites = listOf(FavouriteEntity("old-phone-id", 1)),
                events = listOf(PlaybackEventEntity("event", "missing", 100, 30, true, false, true, 200)),
                segments = emptyList(),
                preferences = listOf(
                    PreferenceEntity("appearance.theme", "COPPER_DUSK"),
                    PreferenceEntity("playback.crossfade", "true"),
                ),
                artists = emptyList(),
                credits = emptyList(),
                overrides = emptyList(),
                lyrics = mapOf("missing" to "Words".toByteArray()),
            )
            val lyrics = LyricsFiles(context)
            lyrics.remove("missing")
            lyrics.remove("moved-file")
            val repo = CollectionBackupRepository(context, database, lyrics)
            val preview = BackupPreview(archive, 2, 1, 1)
            val settings = SettingsRepository(database)
            assertFalse(settings.softTransitionsEnabled.first())
            repo.restore(preview)
            repo.restore(preview)
            val rows = database.portableCollectionDao()
            assertEquals("Local edits", database.collectionDao().findPlaylist(existing.id)?.name)
            assertEquals(listOf(available, "missing", available), rows.entries().map { it.trackId })
            assertEquals(available, rows.favourites().single().trackId)
            assertEquals("UNAVAILABLE", database.libraryDao().findTrack("missing")?.availability)
            assertEquals(AppTheme.COPPER_DUSK, settings.preferences.first().theme)
            assertTrue(settings.softTransitionsEnabled.first())
            assertTrue(settings.preferences.first().softTransitionsEnabled)
            assertEquals("Words", lyrics.read("missing")?.decodeToString())
            settings.theme(AppTheme.MIDNIGHT_VIOLET)
            settings.setSoftTransitionsEnabled(false)
            repo.restore(preview)
            assertEquals(AppTheme.MIDNIGHT_VIOLET, settings.preferences.first().theme)
            assertFalse(settings.softTransitionsEnabled.first())

            val candidate = track(database, "moved-file", "Missing")
            database.collectionDao().insertFavourite(FavouriteEntity(candidate, 9))
            TrackRelinkRepository(database, lyrics).relink("missing", candidate)
            assertEquals("missing", rows.entries()[1].trackId)
            assertEquals("missing", rows.events().single().trackId)
            assertEquals(setOf(available, "missing"), rows.favourites().map { it.trackId }.toSet())
            assertEquals("LOCAL", database.libraryDao().findTrack("missing")?.availability)
            assertNull(database.libraryDao().findTrack(candidate))
            assertEquals("Words", lyrics.read("missing")?.decodeToString())
            lyrics.write("moved-file", "Moved".toByteArray())
            lyrics.move(from = "moved-file", to = "missing")
            assertEquals("Words", lyrics.read("missing")?.decodeToString())
            assertNull(lyrics.read("moved-file"))
            lyrics.remove("missing")
        } finally {
            database.close()
        }
    }

    private suspend fun track(database: MusicDatabase, id: String, title: String): String {
        val library = database.libraryDao()
        library.upsertTrack(TrackEntity(id = id, title = title, artistName = "Artist",
            albumTitle = "Album", albumKey = "fixture", durationMs = 60_000, artworkUri = null,
            dateAdded = 1))
        library.upsertAsset(MediaAssetEntity(
            id, id, "fixture", id.hashCode().toLong(), "content://media/fixture/$id",
            true, "fixture-scan", 1024, "audio/mpeg", 1,
        ))
        return id
    }
}
