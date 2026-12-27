package dev.violet.music.core.playback

import android.Manifest
import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.violet.music.core.data.CalendarClock
import dev.violet.music.core.data.DailyMixRepository
import dev.violet.music.core.data.artistKey
import dev.violet.music.core.database.ArtistCreditEntity
import dev.violet.music.core.database.ArtistEntity
import dev.violet.music.core.database.MediaAssetEntity
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.database.PlaybackEventEntity
import dev.violet.music.core.database.TrackEntity
import org.robolectric.Shadows.shadowOf

/** An in-memory catalogue for JVM tests that need real SQL. */
internal class LibraryFixture(
    val context: Application = ApplicationProvider.getApplicationContext(),
    val database: MusicDatabase =
        Room.inMemoryDatabaseBuilder(context, MusicDatabase::class.java).allowMainThreadQueries().build(),
) {
    val resolver = LocalPlayableSourceResolver(context, database)
    val mixes = DailyMixRepository(database, CalendarClock(context))
    val library = PlaybackLibrary(context, database, resolver, mixes)
    private var events = 0

    init {
        shadowOf(context).grantPermissions(Manifest.permission.READ_MEDIA_AUDIO)
    }

    suspend fun track(
        id: String,
        title: String = id,
        artist: String = "Artist",
        album: String = "Album",
        genre: String? = null,
        available: Boolean = true,
        number: Int? = null,
    ) {
        val dao = database.libraryDao()
        dao.upsertTrack(
            TrackEntity(
                id = id, title = title, artistName = artist, albumTitle = album, albumKey = "key:$album",
                durationMs = 180_000, artworkUri = "content://media/external_primary/audio/albumart/7",
                availability = if (available) "LOCAL" else "UNAVAILABLE", dateAdded = 1,
                genre = genre, genreKey = genre?.lowercase(), trackNumber = number,
            )
        )
        dao.upsertAsset(
            MediaAssetEntity(
                id, id, "external_primary", id.hashCode().toLong(), "content://media/external/audio/media/${id.hashCode()}",
                available, "scan", 1024, "audio/mpeg", 1,
            )
        )
        val key = artistKey(artist)
        database.experienceDao().insertArtist(ArtistEntity("artist:$key", artist, key))
        database.experienceDao().credit(ArtistCreditEntity(id, "artist:$key", "TRACK", "METADATA", 0))
    }

    suspend fun played(track: String, at: Long) {
        database.experienceDao().event(PlaybackEventEntity("event-${events++}", track, at, 100_000, true, true, true, at))
    }
}
