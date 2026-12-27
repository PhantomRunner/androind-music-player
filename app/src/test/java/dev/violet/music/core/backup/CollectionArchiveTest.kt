package dev.violet.music.core.backup

import dev.violet.music.core.database.FavouriteEntity
import dev.violet.music.core.database.PlaylistEntity
import dev.violet.music.core.database.PlaylistEntryEntity
import dev.violet.music.core.database.PreferenceEntity
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CollectionArchiveTest {
    @Test
    fun roundTripPreservesOccurrencesAndThemePreference() {
        val playlist = PlaylistEntity("playlist", null, "Зимний микс", 1, 2)
        val track = PortableTrack("track", "Fixture", "Artist", "Album", 60_000, 1)
        val entries = listOf(
            PlaylistEntryEntity("first", playlist.id, track.id, 0, 1),
            PlaylistEntryEntity("missing", playlist.id, null, 1, 1, sourceTitle = "Позже"),
            PlaylistEntryEntity("again", playlist.id, track.id, 2, 1),
        )
        val expected = CollectionArchive(
            listOf(track), listOf(playlist), entries, listOf(FavouriteEntity(track.id, 1)),
            emptyList(), emptyList(), listOf(PreferenceEntity("appearance.theme", "COPPER_DUSK")),
            emptyList(), emptyList(), emptyList(),
            smartLists = listOf(dev.violet.music.core.model.SmartPlaylist("smart", "Рок", true, "рок")),
        )
        val bytes = ByteArrayOutputStream().also { CollectionArchiveCodec.write(expected, it) }.toByteArray()
        assertEquals(expected, CollectionArchiveCodec.read(bytes.inputStream()))
    }

    @Test
    fun importsEveryEarlierFormat() {
        for (version in 1..3) {
            val added = listOf("", ""","smartLists":[]""", ""","smartLists":[],"lyrics":[]""")[version - 1]
            val original = zipEntry("collection.json", """
                {"format":"violet-collection","version":$version,"tracks":[],"playlists":[],"entries":[],
                 "favourites":[],"events":[],"segments":[],"preferences":[{"key":"appearance.theme","value":"COPPER_DUSK"}],
                 "artists":[],"credits":[],"overrides":[]$added}
            """.trimIndent())
            val result = CollectionArchiveCodec.read(original.inputStream())
            assertEquals("COPPER_DUSK", result.preferences.single().value)
            assertEquals(0, result.smartLists.size)
            assertEquals(0, result.lyrics.size)
        }
    }

    @Test
    fun linkedLyricsTravelWithTheirTracks() {
        val ids = listOf("local:1/ü", "local:2")
        val lyrics = ids.associateWith { "[00:01.00]Строка для $it".encodeToByteArray() }
        val expected = CollectionArchive(
            ids.map { PortableTrack(it, "Fixture", "Artist", "Album", 60_000, 1) },
            emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList(),
            emptyList(), emptyList(), emptyList(), lyrics = lyrics,
        )
        val bytes = ByteArrayOutputStream().also { CollectionArchiveCodec.write(expected, it) }.toByteArray()
        val restored = CollectionArchiveCodec.read(bytes.inputStream())
        assertEquals(ids.toSet(), restored.lyrics.keys)
        for (id in ids) assertArrayEquals(lyrics[id], restored.lyrics[id])
        assertEquals(emptySet<String>(), restored.requiredTracks())
        assertThrows(IllegalArgumentException::class.java) {
            CollectionArchiveCodec.write(expected.copy(tracks = emptyList()), ByteArrayOutputStream())
        }
    }

    @Test
    fun rejectsUnknownVersionsAndUnrecognisedZipEntries() {
        val futureVersion = zipEntry("collection.json", """{"format":"violet-collection","version":99}""")
        val outsideDirectory = zipEntry("covers/../outside.jpg", "not an image")
        assertThrows(IllegalArgumentException::class.java) {
            CollectionArchiveCodec.read(futureVersion.inputStream())
        }
        assertThrows(IllegalStateException::class.java) {
            CollectionArchiveCodec.read(outsideDirectory.inputStream())
        }
    }

    private fun zipEntry(name: String, content: String) = ByteArrayOutputStream().apply {
        ZipOutputStream(this).use { zip ->
            zip.putNextEntry(ZipEntry(name))
            zip.write(content.encodeToByteArray())
            zip.closeEntry()
        }
    }.toByteArray()
}
