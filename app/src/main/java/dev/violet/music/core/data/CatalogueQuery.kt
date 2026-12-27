package dev.violet.music.core.data

import androidx.sqlite.db.SimpleSQLiteQuery
import dev.violet.music.core.database.EFFECTIVE_CREDIT
import dev.violet.music.core.model.ListeningFilter
import dev.violet.music.core.model.SummarySort
import dev.violet.music.core.model.TrackFilter
import dev.violet.music.core.model.TrackSort
import dev.violet.music.core.model.catalogueSearchKey

private const val TRACK_PROJECTION =
    "t.id, t.title, t.artistName, t.albumTitle, t.albumKey, t.durationMs, t.artworkUri, t.availability, t.dateAdded, (SELECT COALESCE(MAX(a.lastModified),0) FROM media_assets a WHERE a.trackId=t.id) AS artworkVersion, EXISTS(SELECT 1 FROM favourites f WHERE f.trackId=t.id) AS isFavourite"

private val trackSearch = listOf("t.searchTitle", "t.searchArtist", "t.searchAlbum", "t.searchAlbumArtist")
private val albumSearch = listOf("t.searchAlbum", "t.searchAlbumArtist")
private val artistSearch = listOf("a.searchName")
private val playlistSearch = listOf("p.searchName")
private const val creditBase =
    "EXISTS(SELECT 1 FROM artist_credits c JOIN artists a ON a.id=c.artistId WHERE c.trackId=t.id AND $EFFECTIVE_CREDIT AND a.searchName "
private const val creditSearch = "$creditBase LIKE ? ESCAPE '!')"
private const val creditExact = "$creditBase = ?)"

fun usesHistory(filter: TrackFilter) =
    filter.qualifiedOnly || filter.listening != ListeningFilter.ANY ||
        (!filter.recentlyAddedFirst &&
            filter.sort in
                listOf(TrackSort.MOST_PLAYED, TrackSort.LEAST_PLAYED, TrackSort.RECENTLY_PLAYED))

fun trackQuery(
    filter: TrackFilter,
    idsOnly: Boolean = false,
    availableOnly: Boolean = false,
    limit: Int? = filter.limit,
    offset: Int = 0,
    selection: Boolean = false,
): SimpleSQLiteQuery {
    val history = usesHistory(filter)
    val args = mutableListOf<Any>()
    if (history) args += filter.periodStart
    val where = mutableListOf<String>()
    val search = SearchTerms(filter.query)
    search.match(trackSearch, args, creditSearch)?.let(where::add)
    filter.albumKey?.let {
        where += "t.albumKey=?"
        args += it
    }
    filter.artistId?.let {
        where +=
            "EXISTS(SELECT 1 FROM artist_credits c WHERE c.trackId=t.id AND c.artistId=? AND c.role='TRACK' AND $EFFECTIVE_CREDIT)"
        args += it
    }
    filter.artistName?.let {
        where += "t.artistName=? COLLATE NOCASE"
        args += it
    }
    if (filter.favouritesOnly) where += "EXISTS(SELECT 1 FROM favourites f WHERE f.trackId=t.id)"
    if (filter.qualifiedOnly) where += "COALESCE(h.plays,0)>0"
    filter.genreKey?.let {
        where += "COALESCE(t.genreKey,'')=?"
        args += it
    }
    filter.folderVolume?.let {
        val path = filter.folderPath.orEmpty()
        where += "EXISTS(SELECT 1 FROM media_assets m WHERE m.trackId=t.id AND m.available=1 " +
            "AND m.volumeName=? AND substr(COALESCE(m.relativePath,''),1,length(?))=?)"
        args.addAll(listOf(it, path, path))
    }
    filter.artistKey?.let {
        where += "EXISTS(SELECT 1 FROM artist_credits c JOIN artists a ON a.id=c.artistId " +
            "WHERE c.trackId=t.id AND c.role='TRACK' AND $EFFECTIVE_CREDIT AND a.normalizedName=?)"
        args += it
    }
    when (filter.listening) {
        ListeningFilter.ANY -> Unit
        ListeningFilter.PLAYED -> where += "h.plays IS NOT NULL"
        ListeningFilter.UNPLAYED -> where += "h.plays IS NULL"
        ListeningFilter.FORGOTTEN -> {
            where += "h.plays IS NULL AND EXISTS(SELECT 1 FROM playback_events e " +
                "WHERE e.trackId=t.id AND e.qualified=1 AND e.startedAt<?)"
            args += filter.periodStart
        }
    }
    if (availableOnly || filter.localOnly) where += "t.availability='LOCAL'"
    val order =
        when (if (filter.recentlyAddedFirst) TrackSort.NEWEST else filter.sort) {
            TrackSort.TITLE_ASC -> "t.title COLLATE NOCASE ASC"
            TrackSort.TITLE_DESC -> "t.title COLLATE NOCASE DESC"
            TrackSort.NEWEST -> "t.dateAdded DESC, t.title COLLATE NOCASE"
            TrackSort.OLDEST -> "t.dateAdded ASC, t.title COLLATE NOCASE"
            TrackSort.MOST_PLAYED ->
                "COALESCE(h.plays,0) DESC, h.lastPlayed DESC, t.title COLLATE NOCASE"
            TrackSort.LEAST_PLAYED -> "COALESCE(h.plays,0) ASC, t.title COLLATE NOCASE"
            TrackSort.RECENTLY_PLAYED -> "h.lastPlayed DESC, t.title COLLATE NOCASE"
        }
    val ordering = when {
        filter.relevance && search.active -> "${search.rank(trackSearch, args, creditExact, creditSearch)}, $order"
        filter.albumKey != null -> "COALESCE(t.discNumber, 1), t.trackNumber IS NULL, t.trackNumber, $order"
        else -> order
    }
    val projection =
        if (selection) "t.id AS `key`,t.id AS trackId,(t.availability='LOCAL') AS available"
        else if (idsOnly) "t.id" else TRACK_PROJECTION
    val sql =
        "SELECT $projection FROM tracks t" +
            (if (history)
                " LEFT JOIN (SELECT trackId, COUNT(*) AS plays, MAX(startedAt) AS lastPlayed FROM playback_events WHERE qualified=1 AND startedAt>=? GROUP BY trackId) h ON h.trackId=t.id"
            else "") +
            (if (where.isEmpty()) "" else " WHERE " + where.joinToString(" AND ")) +
            " ORDER BY $ordering, t.id" +
            page(limit, offset)
    return SimpleSQLiteQuery(sql, args.toTypedArray())
}

fun albumQuery(
    query: String,
    sort: SummarySort,
    artistId: String? = null,
    relevance: Boolean = false,
    limit: Int? = null,
    offset: Int = 0,
): SimpleSQLiteQuery {
    val conditions = mutableListOf<String>()
    val args = mutableListOf<Any>()
    artistId?.let {
        conditions +=
            "EXISTS(SELECT 1 FROM artist_credits c WHERE c.trackId=t.id AND c.artistId=? AND $EFFECTIVE_CREDIT)"
        args += it
    }
    val search = SearchTerms(query)
    val having = search.match(albumSearch, args)?.let { " HAVING MAX(CASE WHEN $it THEN 1 ELSE 0 END)=1" }.orEmpty()
    val rank = if (relevance && search.active) "MIN(${search.rank(albumSearch, args)}), " else ""
    val order = summaryOrder(sort, "title", "MAX(t.dateAdded)", "MIN(t.dateAdded)")
    return SimpleSQLiteQuery(
        "SELECT t.albumKey, MIN(t.albumTitle) AS title, COALESCE(MIN(t.albumArtistName), CASE WHEN COUNT(DISTINCT t.artistName)>1 THEN 'Various artists' ELSE MIN(t.artistName) END) AS artistName, MAX(t.artworkUri) AS artworkUri, COUNT(*) AS trackCount FROM tracks t" +
            (if (conditions.isEmpty()) "" else " WHERE " + conditions.joinToString(" AND ")) +
            " GROUP BY t.albumKey$having ORDER BY $rank$order, t.albumKey" + page(limit, offset),
        args.toTypedArray(),
    )
}

fun artistQuery(
    query: String,
    sort: SummarySort,
    relevance: Boolean = false,
    limit: Int? = null,
    offset: Int = 0,
): SimpleSQLiteQuery {
    val search = SearchTerms(query)
    val args = mutableListOf<Any>()
    val match = search.match(artistSearch, args)?.let { " AND $it" }.orEmpty()
    val rank = if (relevance && search.active) "${search.rank(artistSearch, args)}, " else ""
    val order = summaryOrder(sort, "a.name", "MAX(t.dateAdded)", "MIN(t.dateAdded)")
    return SimpleSQLiteQuery(
        "SELECT a.id, a.name, COUNT(DISTINCT t.id) AS trackCount, COUNT(DISTINCT t.albumKey) AS albumCount, MAX(t.artworkUri) AS artworkUri FROM artists a JOIN artist_credits c ON c.artistId=a.id JOIN tracks t ON t.id=c.trackId WHERE c.role='TRACK' AND $EFFECTIVE_CREDIT$match GROUP BY a.id ORDER BY $rank$order, a.id" + page(limit, offset),
        args.toTypedArray(),
    )
}

fun playlistSearchQuery(
    query: String,
    sort: SummarySort,
    relevance: Boolean = false,
    limit: Int? = null,
    offset: Int = 0,
): SimpleSQLiteQuery {
    val search = SearchTerms(query)
    val args = mutableListOf<Any>()
    val match = search.match(playlistSearch, args)?.let { " WHERE $it" }.orEmpty()
    val rank = if (relevance && search.active) "${search.rank(playlistSearch, args)}, " else ""
    val order = summaryOrder(sort, "p.name", "p.updatedAt", "p.createdAt")
    return SimpleSQLiteQuery(
        "SELECT p.id, p.name, p.coverFileName, COUNT(e.id) AS trackCount, MAX(t.artworkUri) AS artworkUri " +
            "FROM playlists p LEFT JOIN playlist_entries e ON e.playlistId=p.id " +
            "LEFT JOIN tracks t ON t.id=e.trackId$match GROUP BY p.id ORDER BY $rank$order, p.id" + page(limit, offset),
        args.toTypedArray(),
    )
}

private fun page(limit: Int?, offset: Int) =
    limit?.let { " LIMIT ${it.coerceAtLeast(0)} OFFSET ${offset.coerceAtLeast(0)}" }.orEmpty()

private class SearchTerms(query: String) {
    private val value = catalogueSearchKey(query)
    val active = value.isNotEmpty()

    fun match(fields: List<String>, args: MutableList<Any>, extra: String? = null): String? {
        if (!active) return null
        // Bound SQLite bindings while retaining the rest of long queries as a literal phrase.
        return value.split(' ', limit = 32).distinct().joinToString(" AND ") { token ->
            val conditions = fields.map { "$it LIKE ? ESCAPE '!'" } + listOfNotNull(extra)
            repeat(conditions.size) { args.add("%${escaped(token)}%") }
            conditions.joinToString(" OR ", prefix = "(", postfix = ")")
        }
    }

    fun rank(
        fields: List<String>,
        args: MutableList<Any>,
        extraExact: String? = null,
        extraPrefix: String? = null,
    ): String {
        val primary = fields.first()
        val secondary = fields.drop(1)
        val prefix = "${escaped(value)}%"
        val exactConditions = secondary.map { "$it = ?" } + listOfNotNull(extraExact)
        val prefixConditions = secondary.map { "$it LIKE ? ESCAPE '!'" } + listOfNotNull(extraPrefix)
        val clauses = buildList {
            args.add(value)
            add("WHEN $primary = ? THEN 0")
            if (exactConditions.isNotEmpty()) {
                repeat(exactConditions.size) { args.add(value) }
                add("WHEN ${exactConditions.joinToString(" OR ")} THEN 1")
            }
            args.add(prefix)
            add("WHEN $primary LIKE ? ESCAPE '!' THEN 2")
            if (prefixConditions.isNotEmpty()) {
                repeat(prefixConditions.size) { args.add(prefix) }
                add("WHEN ${prefixConditions.joinToString(" OR ")} THEN 3")
            }
        }
        return "CASE ${clauses.joinToString(" ")} ELSE 4 END"
    }

    private fun escaped(token: String) =
        token.replace("!", "!!").replace("%", "!%").replace("_", "!_")
}

fun summaryOrder(sort: SummarySort, name: String, newest: String, oldest: String) =
    when (sort) {
        SummarySort.NAME_ASC -> "$name COLLATE NOCASE ASC"
        SummarySort.NAME_DESC -> "$name COLLATE NOCASE DESC"
        SummarySort.NEWEST -> "$newest DESC, $name COLLATE NOCASE"
        SummarySort.OLDEST -> "$oldest ASC, $name COLLATE NOCASE"
    }
