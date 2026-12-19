package dev.violet.music.core.model

data class Track(
    val id: String,
    val title: String,
    val artistName: String,
    val albumTitle: String,
    val albumKey: String,
    val durationMs: Long,
    val artworkUri: String?,
    val availability: String,
    val dateAdded: Long,
    val isFavourite: Boolean = false,
    val artworkVersion: Long = 0,
)

data class AlbumSummary(
    val albumKey: String,
    val title: String,
    val artistName: String,
    val artworkUri: String?,
    val trackCount: Int,
)

data class ArtistSummary(
    val name: String,
    val trackCount: Int,
    val albumCount: Int,
    val id: String,
    val artworkUri: String?,
)

data class LibraryStats(
    val trackCount: Int = 0,
    val albumCount: Int = 0,
    val artistCount: Int = 0,
    val unavailableCount: Int = 0,
)

data class TrackFilter(
    val query: String = "",
    val albumKey: String? = null,
    val artistName: String? = null,
    val recentlyAddedFirst: Boolean = false,
    val favouritesOnly: Boolean = false,
    val artistId: String? = null,
    val sort: TrackSort = TrackSort.TITLE_ASC,
    val periodStart: Long = 0,
    val qualifiedOnly: Boolean = false,
    val limit: Int? = null,
    val relevance: Boolean = false,
    val genreKey: String? = null,
    val folderVolume: String? = null,
    val folderPath: String? = null,
    val artistKey: String? = null,
    val listening: ListeningFilter = ListeningFilter.ANY,
    val localOnly: Boolean = false,
)
