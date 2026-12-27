package dev.violet.music.core.playback

import android.content.Context
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import dagger.hilt.android.qualifiers.ApplicationContext
import dev.violet.music.R
import dev.violet.music.core.data.DailyMixRepository
import dev.violet.music.core.data.albumQuery
import dev.violet.music.core.data.artistQuery
import dev.violet.music.core.data.playlistSearchQuery
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.model.HistoryPeriod
import dev.violet.music.core.model.PlaylistSummary
import dev.violet.music.core.model.SummarySort
import dev.violet.music.core.model.TrackFilter
import dev.violet.music.core.model.TrackSort
import dev.violet.music.core.model.catalogueSearchKey
import dev.violet.music.core.ui.title
import javax.inject.Inject

private const val MAX_PAGE = 500
private const val COLLECTION_LIMIT = 200

internal data class LibraryQueue(val ids: List<String>, val startIndex: Int? = null, val shuffle: Boolean = false)

/** The catalogue as a browsable tree for cars, watches and assistants. */
@androidx.annotation.OptIn(UnstableApi::class)
class PlaybackLibrary @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val database: MusicDatabase,
    private val resolver: LocalPlayableSourceResolver,
    private val mixes: DailyMixRepository,
) {
    fun root(): MediaItem = folder(LibraryId.ROOT, context.getString(R.string.app_name))

    /** Null means that the parent does not exist. */
    internal suspend fun children(parent: String, page: Int, pageSize: Int): List<MediaItem>? {
        val limit = pageSize.coerceIn(1, MAX_PAGE)
        val offset = page.coerceAtLeast(0).toLong() * limit
        if (offset > Int.MAX_VALUE) return emptyList()
        fun List<MediaItem>.paged() = drop(offset.toInt()).take(limit)
        return when (parent) {
            // Android Auto shows at most four root tabs.
            LibraryId.ROOT -> listOf(
                folder(LibraryId.HOME, context.getString(R.string.home)),
                folder(LibraryId.PLAYLISTS, context.getString(R.string.playlists), MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
                folder(LibraryId.ALBUMS, context.getString(R.string.albums), MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS, grid = true),
                folder(LibraryId.ARTISTS, context.getString(R.string.artists), MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS),
            ).paged()
            LibraryId.HOME -> home().paged()
            LibraryId.PLAYLISTS -> database.collectionDao()
                .playlistPage(playlistSearchQuery("", SummarySort.NEWEST, limit = limit, offset = offset.toInt()))
                .map(::playlist)
            LibraryId.ALBUMS -> database.libraryDao()
                .albumPage(albumQuery("", SummarySort.NAME_ASC, limit = limit, offset = offset.toInt()))
                .map { folder(LibraryId.album(it.albumKey), it.title, MediaMetadata.MEDIA_TYPE_ALBUM, it.artistName, it.artworkUri) }
            LibraryId.ARTISTS -> database.libraryDao()
                .artistPage(artistQuery("", SummarySort.NAME_ASC, limit = limit, offset = offset.toInt()))
                .map { folder(LibraryId.artist(it.id), it.name, MediaMetadata.MEDIA_TYPE_ARTIST, artwork = it.artworkUri) }
            else -> collection(parent)?.let { ids -> tracks(ids.drop(offset.toInt()).take(limit), parent) }
        }
    }

    internal suspend fun item(id: String): MediaItem? {
        if (id == LibraryId.ROOT) return root()
        val track = LibraryId.trackIn(id)?.second ?: id
        return resolver.resolve(listOf(track), skipUnavailable = true).singleOrNull()?.forBrowsing(id)
    }

    internal suspend fun search(query: String, page: Int, pageSize: Int): List<MediaItem> {
        if (query.isBlank()) return emptyList()
        val limit = pageSize.coerceIn(1, MAX_PAGE)
        val offset = page.coerceAtLeast(0).toLong() * limit
        if (offset > COLLECTION_LIMIT) return emptyList()
        return tracks(searchIds(query).drop(offset.toInt()).take(limit), LibraryId.search(query))
    }

    internal suspend fun searchSize(query: String): Int = if (query.isBlank()) 0 else searchIds(query).size

    /** Expands one browsed item into the collection that it was shown in. */
    internal suspend fun queue(id: String): LibraryQueue? {
        if (id == LibraryId.SHUFFLE_ALL) return LibraryQueue(resolver.queueIds(TrackFilter()), shuffle = true)
        val (parent, track) = LibraryId.trackIn(id) ?: return collection(id)?.let(::LibraryQueue)
        val ids = collection(parent).orEmpty()
        val index = ids.indexOf(track)
        // The collection may have changed since it was displayed. Still play what was chosen.
        return if (index < 0) LibraryQueue(listOf(track), 0) else LibraryQueue(ids, index)
    }

    /** "Play …" by voice. Without words it means any music from the library. */
    internal suspend fun spoken(query: String): LibraryQueue {
        val key = catalogueSearchKey(query)
        if (key.isEmpty()) return LibraryQueue(resolver.queueIds(TrackFilter()), shuffle = true)
        val playlist = database.collectionDao()
            .playlistPage(playlistSearchQuery(query, SummarySort.NEWEST, relevance = true, limit = 1)).firstOrNull()
        if (playlist != null && catalogueSearchKey(playlist.name) == key) {
            val ids = playlistIds(playlist.id)
            if (ids.isNotEmpty()) return LibraryQueue(ids)
        }
        return LibraryQueue(searchIds(query))
    }

    private suspend fun home(): List<MediaItem> = buildList {
        add(
            MediaItem.Builder().setMediaId(LibraryId.SHUFFLE_ALL).setMediaMetadata(
                MediaMetadata.Builder().setTitle(context.getString(R.string.shuffle_library))
                    .setIsPlayable(true).setIsBrowsable(false).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC).build()
            ).build()
        )
        for (mix in mixes.forDate())
            add(folder(LibraryId.mix(mix.key), mix.title(context), MediaMetadata.MEDIA_TYPE_PLAYLIST))
        add(folder(LibraryId.FAVOURITES, context.getString(R.string.favourites), MediaMetadata.MEDIA_TYPE_PLAYLIST))
        add(folder(LibraryId.RECENT, context.getString(R.string.recently_played), MediaMetadata.MEDIA_TYPE_PLAYLIST))
        add(folder(LibraryId.MOST, context.getString(R.string.most_played), MediaMetadata.MEDIA_TYPE_PLAYLIST))
        add(folder(LibraryId.ADDED, context.getString(R.string.recently_added), MediaMetadata.MEDIA_TYPE_PLAYLIST))
        for (row in database.discoveryDao().snapshot())
            add(folder(LibraryId.smart(row.playlist.id), row.playlist.name, MediaMetadata.MEDIA_TYPE_PLAYLIST))
    }

    private suspend fun collection(id: String): List<String>? {
        val (kind, value) = LibraryId.parse(id)
        val filter = when (kind) {
            LibraryId.FAVOURITES -> TrackFilter(favouritesOnly = true)
            LibraryId.ADDED -> TrackFilter(sort = TrackSort.NEWEST, limit = COLLECTION_LIMIT)
            LibraryId.RECENT -> TrackFilter(sort = TrackSort.RECENTLY_PLAYED, qualifiedOnly = true, limit = COLLECTION_LIMIT)
            LibraryId.MOST -> TrackFilter(
                sort = TrackSort.MOST_PLAYED, qualifiedOnly = true,
                periodStart = HistoryPeriod.QUARTER.start(), limit = COLLECTION_LIMIT,
            )
            "album" -> TrackFilter(albumKey = value)
            "artist" -> TrackFilter(artistId = value)
            "search" -> return searchIds(value)
            "playlist" -> return playlistIds(value)
            "mix" -> return mixes.forDate().firstOrNull { it.key == value }?.ids
            "smart" -> database.discoveryDao().snapshot().firstOrNull { it.playlist.id == value }?.playlist?.filter()
                ?: return null
            else -> return null
        }
        return resolver.queueIds(filter)
    }

    private suspend fun playlistIds(id: String) = database.collectionDao().queue(id).map { it.trackId }

    private suspend fun searchIds(query: String) =
        resolver.queueIds(TrackFilter(query = query, relevance = true, limit = COLLECTION_LIMIT))

    private suspend fun tracks(ids: List<String>, parent: String): List<MediaItem> =
        resolver.resolve(ids, skipUnavailable = true).map { it.forBrowsing(LibraryId.track(parent, it.mediaId)) }

    /** Browsers receive no media location, and artwork only through this app's own provider. */
    private fun MediaItem.forBrowsing(id: String): MediaItem =
        MediaItem.Builder().setMediaId(id).setMediaMetadata(
            mediaMetadata.buildUpon().setExtras(null).setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                .setArtworkUri(LibraryArtworkProvider.uriFor(context, mediaMetadata.artworkUri)).build()
        ).build()

    private fun playlist(value: PlaylistSummary) =
        folder(LibraryId.playlist(value.id), value.name, MediaMetadata.MEDIA_TYPE_PLAYLIST, artwork = value.artworkUri)

    private fun folder(
        id: String,
        title: String,
        type: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
        subtitle: String? = null,
        artwork: String? = null,
        grid: Boolean = false,
    ): MediaItem = MediaItem.Builder().setMediaId(id).setMediaMetadata(
        MediaMetadata.Builder().setTitle(title).setSubtitle(subtitle).setMediaType(type)
            .setIsBrowsable(true).setIsPlayable(false)
            .setArtworkUri(LibraryArtworkProvider.uriFor(context, artwork?.let(Uri::parse)))
            .apply {
                if (grid) setExtras(Bundle().apply {
                    putInt(
                        MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                        MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                    )
                })
            }
            .build()
    ).build()
}

/** Identifiers must survive being stored by a car display, so they carry no process state. */
internal object LibraryId {
    const val ROOT = "root"
    const val HOME = "home"
    const val PLAYLISTS = "playlists"
    const val ALBUMS = "albums"
    const val ARTISTS = "artists"
    const val FAVOURITES = "favourites"
    const val RECENT = "recent"
    const val MOST = "most"
    const val ADDED = "added"
    const val SHUFFLE_ALL = "shuffle-all"
    private const val TRACK = "track|"

    fun playlist(id: String) = "playlist:$id"
    fun album(key: String) = "album:$key"
    fun artist(id: String) = "artist:$id"
    fun smart(id: String) = "smart:$id"
    fun mix(key: String) = "mix:$key"
    fun search(query: String) = "search:$query"

    // The parent length makes the split unambiguous whatever characters either part contains.
    fun track(parent: String, id: String) = "$TRACK${parent.length}|$parent$id"

    fun parse(id: String): Pair<String, String> = id.substringBefore(':') to id.substringAfter(':', "")

    fun trackIn(id: String): Pair<String, String>? {
        if (!id.startsWith(TRACK)) return null
        val rest = id.removePrefix(TRACK)
        val length = rest.substringBefore('|', "").toIntOrNull() ?: return null
        val body = rest.substringAfter('|')
        return if (length < 0 || length >= body.length) null else body.take(length) to body.drop(length)
    }
}
