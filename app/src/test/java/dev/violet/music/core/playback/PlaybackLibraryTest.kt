package dev.violet.music.core.playback

import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.violet.music.BuildConfig
import dev.violet.music.core.database.FavouriteEntity
import dev.violet.music.core.database.PlaylistEntity
import dev.violet.music.core.database.PlaylistEntryEntity
import dev.violet.music.core.model.DailyMixKind
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaybackLibraryTest {
    private val fixture = LibraryFixture()
    private val library = fixture.library

    @After fun close() = fixture.database.close()

    @Test
    fun playsAnAlbumFromTheChosenTrackInDiscOrder() = runBlocking {
        fixture.track("b", number = 2)
        fixture.track("a", number = 3)
        fixture.track("c", number = 1)
        fixture.track("gone", number = 4, available = false)
        val album = library.children(LibraryId.ALBUMS, 0, 50).orEmpty().single()
        assertTrue(album.mediaMetadata.isBrowsable == true)
        val tracks = library.children(album.mediaId, 0, 50).orEmpty()
        assertEquals(listOf("c", "b", "a"), tracks.map { it.mediaMetadata.title.toString() })
        assertTrue(tracks.all { it.localConfiguration == null && it.mediaMetadata.artworkUri?.authority == "${BuildConfig.APPLICATION_ID}.artwork" })
        assertEquals(LibraryQueue(listOf("c", "b", "a"), 1), library.queue(tracks[1].mediaId))
        assertEquals("b", library.item(tracks[1].mediaId)?.mediaMetadata?.title.toString())
        assertEquals(listOf("b"), library.children(album.mediaId, 1, 1).orEmpty().map { it.mediaMetadata.title.toString() })
        assertNull(library.children("nonsense", 0, 50))
    }

    @Test
    fun everyRootSectionOpensEvenInAnEmptyLibrary() = runBlocking {
        val root = library.children(LibraryId.ROOT, 0, 50).orEmpty()
        assertEquals(4, root.size)
        for (section in root) for (item in requireNotNull(library.children(section.mediaId, 0, 50)))
            if (item.mediaMetadata.isBrowsable == true) assertEquals(0, library.children(item.mediaId, 0, 50)?.size)
        assertTrue(library.spoken("").ids.isEmpty())
    }

    @Test
    fun voiceRequestPrefersAPlaylistWithThatExactName() = runBlocking {
        fixture.track("one", "Вечер")
        fixture.track("two", "Другое", artist = "Кино")
        fixture.database.collectionDao().insertPlaylist(PlaylistEntity("p", null, "Вечер", 1, 1))
        fixture.database.collectionDao().insertEntries(listOf(PlaylistEntryEntity("e", "p", "two", 0, 1)))
        assertEquals(listOf("two"), library.spoken("вечер").ids)
        assertEquals(listOf("two"), library.spoken("кино").ids)
        assertTrue(library.spoken("нет такого").ids.isEmpty())
        assertTrue(library.spoken(" ").shuffle)
        assertEquals(1, library.search("кино", 0, 10).size)
    }

    @Test
    fun identifiersKeepAnyCharactersOfBothParts() {
        for (parent in listOf("album:1|2:3", "playlist:", "search:a|b")) for (id in listOf("x", "track|3|abc"))
            assertEquals(parent to id, LibraryId.trackIn(LibraryId.track(parent, id)))
        for (broken in listOf("track|", "track|9|ab", "track|-1|ab", "track|x|ab", "plain")) assertNull(LibraryId.trackIn(broken))
    }

    @Test
    fun mixesStayTheSameDuringTheDayAndChangeTomorrow() = runBlocking {
        val zone = ZoneId.of("UTC")
        val today = LocalDate.of(2026, 5, 10)
        fun at(daysAgo: Long) = today.minusDays(daysAgo).atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        for (n in 0 until 60) fixture.track("n$n", artist = if (n < 20) "Main" else "Other $n", genre = if (n < 40) "Rock" else "Jazz")
        for (n in 0 until 6) repeat(3) { fixture.played("n$n", at(3)) }
        for (n in 45 until 52) fixture.played("n$n", at(80))
        fixture.database.collectionDao().insertFavourite(FavouriteEntity("n1", 1))
        val mixes = fixture.mixes.forDate(today, zone)
        val byKind = mixes.groupBy { it.kind }
        assertEquals((0 until 6).map { "n$it" }.toSet(), byKind.getValue(DailyMixKind.FAMILIAR).single().ids.toSet())
        assertEquals((45 until 52).map { "n$it" }.toSet(), byKind.getValue(DailyMixKind.REDISCOVER).single().ids.toSet())
        val unheard = byKind.getValue(DailyMixKind.DISCOVER).single().ids
        assertEquals(30, unheard.size)
        assertTrue(unheard.none { it in (0 until 6).map { n -> "n$n" } })
        val artist = byKind.getValue(DailyMixKind.ARTIST).first { it.artist?.name == "Main" }
        assertEquals(30, artist.ids.toSet().size)
        assertFalse(artist.ids.any { it.drop(1).toInt() >= 40 })
        // Listening today does not reshuffle a mix that is already on screen.
        fixture.played("n30", at(0))
        assertEquals(mixes, fixture.mixes.forDate(today, zone))
        val tomorrow = fixture.mixes.forDate(today.plusDays(1), zone).first { it.kind == DailyMixKind.DISCOVER }
        assertNotEquals(unheard, tomorrow.ids)
    }
}
