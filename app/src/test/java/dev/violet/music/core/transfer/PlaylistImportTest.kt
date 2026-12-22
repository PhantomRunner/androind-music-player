package dev.violet.music.core.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaylistImportTest {
    @Test
    fun portableCsvPreservesQuotedUnicodeAndOrder() {
        val csv = "\uFEFFplaylist,title,artist,album,duration_ms\r\n" +
            "\"Избранное, 2026\",\"Песня \"\"один\"\"\",КИНО,Альбом,125000\r\n" +
            "\"Избранное, 2026\",Вторая песня,КИНО,,\r\n" +
            "\"Избранное, 2026\",\"Песня \"\"один\"\"\",КИНО,Альбом,125000\r\n"
        val playlist = parse("input.csv", csv)
        assertEquals("Избранное, 2026", playlist.name)
        assertEquals(listOf("Песня \"один\"", "Вторая песня", "Песня \"один\""), playlist.tracks.map { it.title })
        assertEquals(125_000L, playlist.tracks.first().durationMs)
        assertEquals(playlist.tracks.first(), playlist.tracks.last())
    }

    @Test
    fun malformedCsvFailsAndMultilineQuotedFieldsAreRead() {
        assertThrows(IllegalArgumentException::class.java) { parse("source.csv", "title,artist\n\"broken") }
        val track = parse("source.csv", "title,artist\n\"Song,\ncontinued\",Artist").tracks.single()
        assertEquals("Song,\ncontinued", track.title)
    }

    @Test
    fun m3uKeepsFileHintsWithoutSavingDevicePaths() {
        val playlist = parse(
            "Collection.m3u8",
            """
            #EXTM3U
            #EXTINF:142,Band - First
            C:\Archive\first.flac
            ../unavailable/second.mp3
            #EXTINF:-1,Third
            https://example.invalid/third.m4a?secret=discard
            """.trimIndent(),
        )
        assertEquals("Collection", playlist.name)
        assertEquals(listOf("First", "second", "Third"), playlist.tracks.map { it.title })
        assertEquals(listOf("first.flac", "second.mp3", "third.m4a"), playlist.tracks.map { it.reference })
        assertEquals("Band", playlist.tracks.first().artist)
        assertEquals(142_000L, playlist.tracks.first().durationMs)
        assertNull(playlist.tracks.last().durationMs)
    }

    @Test
    fun spotifyAccountDataPreservesMissingRowsAndOrder() {
        val spotify = """
            {"playlists":[{"name":"Archive","items":[
                {"track":{"trackName":"Studio","artistName":"Band","albumName":"Album","trackUri":"spotify:track:s1"}},
                {"track":null,"localTrack":"Demo"},
                {"track":null,"episode":null,"localTrack":null},
                {"track":{"trackUri":"spotify:track:s2"}}
            ]}]}
        """.trimIndent()
        val playlist = parse("Playlist1.json", spotify)
        assertEquals("Archive", playlist.name)
        assertEquals(listOf("Studio", "Demo", null, null), playlist.tracks.map { it.title })
        assertEquals("spotify:track:s2", playlist.tracks.last().reference)
    }

    @Test
    fun takeoutCompanionEnrichesOnlyMatchingVideoIds() {
        val playlist = PlaylistImportFile(
            "Personal collection-videos.csv",
            "Video ID,Playlist Video Creation Timestamp\nfirst,2026-01-01\nmissing,2026-01-02\nfirst,2026-01-03",
        )
        val library = PlaylistImportFile(
            "music-library-songs.csv",
            "Video ID,Song Title,Album Title,Artist Name\nfirst,First,Album,Artist\nelsewhere,Elsewhere,Album,Artist",
        )
        val withoutLibrary = PlaylistImportParser.parse(listOf(playlist)).single()
        val result = PlaylistImportParser.parse(listOf(library, playlist)).single()
        assertEquals("Personal collection", result.name)
        assertEquals(listOf("first", "missing", "first"), result.tracks.map { it.reference })
        assertEquals(listOf("First", null, "First"), result.tracks.map { it.title })
        assertEquals(withoutLibrary.importKey(), result.importKey())
        assertNotEquals(withoutLibrary.importKey(), result.copy(tracks = result.tracks.dropLast(1)).importKey())
    }

    @Test
    fun matcherRequiresConfidenceBeforeBindingAndKeepsDistinctVersions() {
        val studio = ImportCandidate("studio", "The Song", "КИНО", "Original Album", 151_000L)
        val reissue = studio.copy(id = "reissue", albumTitle = "Remaster", durationMs = 160_000L)
        val cover = studio.copy(id = "cover", artistName = "Other band")
        val matcher = PlaylistMatcher(listOf(studio, reissue, cover))
        assertTrue(matcher.match(ImportedTrack("THE SONG", "кино")) is ImportMatch.Review)
        assertTrue(matcher.match(ImportedTrack("The Song", "КИНО", "Live")) is ImportMatch.Review)
        assertTrue(matcher.match(ImportedTrack("The Song")) is ImportMatch.Review)
        assertEquals(ImportMatch.Matched(studio), matcher.match(ImportedTrack("THE SONG", "кино", "Original Album", 152_000L)))
        assertEquals(ImportMatch.Missing, matcher.match(ImportedTrack(null, reference = "youtube-id")))
    }

    private fun parse(name: String, text: String) =
        PlaylistImportParser.parse(listOf(PlaylistImportFile(name, text))).single()
}
