package dev.violet.music.core.database

import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.violet.music.core.data.FAVOURITES_PIN
import dev.violet.music.core.data.LibraryPinsRepository
import dev.violet.music.core.data.albumQuery
import dev.violet.music.core.data.artistQuery
import dev.violet.music.core.data.playlistSearchQuery
import dev.violet.music.core.data.trackQuery
import dev.violet.music.core.data.DiscoveryRepository
import dev.violet.music.core.data.RoomCollectionRepository
import dev.violet.music.core.media.DeviceAudio
import dev.violet.music.core.model.*
import dev.violet.music.core.model.TrackFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DailyCatalogueIntegrationTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test
    fun searchMatchesUnicodeTokensAndEscapesWildcardsInEveryCategory() = runBlocking {
        withCatalogue { db ->
            val dao = db.libraryDao()
            dao.upsertTrack(track("exact", "Beyoncé", artist = "КИНО", album = "100%_ Hits"))
            dao.upsertTrack(track("prefix", "Beyoncé Live"))
            dao.upsertTrack(track("other", "A song from Beyoncé"))
            dao.upsertTrack(track("ordinary", "100AA Hits"))
            db.experienceDao().insertArtist(ArtistEntity("artist", "КИНО", "кино"))
            db.experienceDao().credit(ArtistCreditEntity("exact", "artist", "TRACK", "METADATA", 0))
            db.collectionDao().insertPlaylist(PlaylistEntity("playlist", name = "Beyoncé 100%_ Hits", createdAt = 1, updatedAt = 1))

            val filter = TrackFilter(query = "beyonce", relevance = true)
            assertEquals(listOf("exact", "prefix", "other"), dao.selectIds(trackQuery(filter, idsOnly = true)))
            assertEquals(listOf("exact"), dao.selectIds(trackQuery(filter.copy(query = "кино beyonce"), idsOnly = true)))
            assertEquals(listOf("exact"), dao.selectIds(trackQuery(filter.copy(query = "%_"), idsOnly = true)))
            assertEquals(listOf("КИНО"), load(dao.queryArtists(artistQuery("кино", SummarySort.NAME_ASC, true))).map { it.name })
            assertEquals(listOf("100%_ Hits"), load(dao.queryAlbums(albumQuery("hits %_", SummarySort.NAME_ASC, relevance = true))).map { it.title })
            assertEquals(listOf("playlist"), load(db.collectionDao().queryPlaylists(playlistSearchQuery("%_ beyonce", SummarySort.NAME_ASC, true))).map { it.id })
        }
    }

    @Test
    fun albumOrderIsSharedByVisibleRowsAndQueueIds() = runBlocking {
        withCatalogue { db ->
            val dao = db.libraryDao()
            dao.upsertTrack(track("untagged", "A Untagged"))
            dao.upsertTrack(track("disc2", "A Second Disc", disc = 2, number = 1))
            dao.upsertTrack(track("second", "Y Second", disc = 1, number = 2))
            dao.upsertTrack(track("first", "Z First", number = 1))
            val filter = TrackFilter(albumKey = "album")
            val order = listOf("first", "second", "untagged", "disc2")
            assertEquals(order, load(dao.queryCatalogue(trackQuery(filter))).map { it.id })
            assertEquals(order, dao.selectIds(trackQuery(filter, idsOnly = true, availableOnly = true)))
        }
    }

    @Test
    fun collectionPinsKeepTheirInsertionOrderAndCanBeRemoved() = runBlocking {
        withCatalogue { db ->
            db.collectionDao().insertPlaylist(PlaylistEntity("mix", name = "My Mix", createdAt = 1, updatedAt = 1))
            val repository = LibraryPinsRepository(db)
            repository.setPinned("mix", true)
            repository.setPinned(FAVOURITES_PIN, true)
            repository.setPinned("mix", true)
            val saved = LibraryPinsRepository(db).pins.first()
            assertEquals(listOf("mix", FAVOURITES_PIN), saved.ids)
            assertEquals("My Mix", saved.playlists["mix"]?.name)
            repository.setPinned("mix", false)
            assertEquals(listOf(FAVOURITES_PIN), repository.pins.first().ids)
        }
    }

    @Test
    fun smartRulesCombineFolderArtistHistoryGenreAndFavouritesAcrossRescans() = runBlocking {
        withCatalogue { db ->
            val writer = RoomCatalogueWriter(db)
            val catalogue = DiscoveryRepository(db)
            val records = listOf("Music/100%_Rock/Live/", "Music/100AArock/", "Music/100%_Rock/Live/")
                .mapIndexed { i, path ->
                    DeviceAudio(if (i == 2) "card" else "primary", i.toLong(), "content://media/test/$i",
                        "Трек $i", "КИНО", "Альбом", "a", null, 30000, 1, 1, 42, "audio/mpeg",
                        genre = if (i == 1) null else "РОК", relativePath = path)
                }
            writer.importBatch(records, "one")
            writer.completeScan("one", 1)
            val dao = db.libraryDao()
            val id = requireNotNull(dao.findAsset("primary", 0)).trackId
            assertEquals(2, catalogue.folders.first().single { it.volume == "primary" && it.path == "Music/" }.count)
            assertEquals(2, catalogue.genres.first().single { it.key == "рок" }.count)
            assertEquals(1, catalogue.genres.first().single { it.key.isEmpty() }.count)
            val rule = SmartPlaylist("s", "Рок", true, "рок", "primary", "Music/100%_Rock/",
                catalogue.artists.first().single().key)
            catalogue.save(rule)
            assertEquals(rule, catalogue.playlists.first().single())
            suspend fun matching(filter: TrackFilter) = dao.selectIds(trackQuery(filter, idsOnly = true))
            val filter = rule.filter()
            assertEquals(listOf(id), matching(filter))
            assertEquals(listOf(id), matching(filter.copy(listening = ListeningFilter.UNPLAYED)))
            assertEquals(emptyList<String>(), matching(filter.copy(favouritesOnly = true)))
            db.collectionDao().insertFavourite(FavouriteEntity(id, 1))
            db.experienceDao().event(PlaybackEventEntity("e", id, 100, 30000, true, true, true, 30100))
            assertEquals(listOf(id), matching(filter.copy(favouritesOnly = true, listening = ListeningFilter.PLAYED)))
            assertEquals(emptyList<String>(), matching(filter.copy(listening = ListeningFilter.UNPLAYED)))
            assertEquals(listOf(id), matching(filter.copy(listening = ListeningFilter.FORGOTTEN, periodStart = 200)))
            writer.importBatch(listOf(records.first().copy(genre = "Jazz", lastModified = 2)), "two")
            assertEquals(emptyList<String>(), matching(filter))
            assertEquals(true, db.collectionDao().isFavourite(id))
            catalogue.pin(rule.id, false)
            assertEquals(false, catalogue.playlists.first().single().pinned)
            catalogue.delete(rule.id)
            assertEquals(0, catalogue.playlists.first().size)
        }
    }

    @Test
    fun queuePlaylistRetainsDuplicatesAndCyrillicSearchMatchesPlayableOrder() = runBlocking {
        withCatalogue { db ->
            val repository = RoomCollectionRepository(db)
            db.libraryDao().upsertTrack(track("a", "Ёлка"))
            db.libraryDao().upsertTrack(track("b", "Свет"))
            assertEquals(listOf("a"), db.libraryDao().availableAfter("", 1))
            assertEquals(listOf("b"), db.libraryDao().availableAfter("a", 1))
            assertEquals(emptyList<String>(), db.libraryDao().availableAfter("b", 1))
            val order = listOf("b", "a", "b")
            val result = repository.createFromQueue("Тест", order.mapIndexed { i, id -> PlaylistAddItem("key$i", id) })
            assertEquals(order.size, result.added)
            val playlist = repository.recentPlaylists().first().single().id
            assertEquals(order, repository.queue(playlist, PlaylistFilter()).map { it.trackId })
            assertEquals(listOf("b", "b"), repository.queue(playlist, PlaylistFilter("СВЕТ")).map { it.trackId })
            assertEquals(listOf("a"), repository.queue(playlist, PlaylistFilter("елка")).map { it.trackId })
        }
    }

    private suspend fun withCatalogue(test: suspend (MusicDatabase) -> Unit) {
        val db = Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).build()
        try {
            test(db)
        } finally {
            db.close()
        }
    }

    private suspend fun <T : Any> load(source: PagingSource<Int, T>): List<T> {
        val loaded = source.load(PagingSource.LoadParams.Refresh(key = null, loadSize = 20, placeholdersEnabled = false))
        return (loaded as PagingSource.LoadResult.Page).data
    }

    private fun track(
        id: String,
        title: String,
        artist: String = "An artist",
        album: String = "An album",
        disc: Int? = null,
        number: Int? = null,
    ) = TrackEntity(
        id = id,
        title = title,
        artistName = artist,
        albumTitle = album,
        albumKey = if (album == "An album") "album" else album,
        durationMs = 60_000,
        artworkUri = null,
        dateAdded = 1,
        discNumber = disc,
        trackNumber = number,
    )
}
