package dev.violet.music.feature.search

import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import dev.violet.music.R
import dev.violet.music.core.model.AlbumSummary
import dev.violet.music.core.model.ArtistSummary
import dev.violet.music.core.model.PlaylistSummary
import dev.violet.music.core.model.SelectedTrack
import dev.violet.music.core.model.SelectionSource
import dev.violet.music.core.model.Track
import dev.violet.music.core.model.TrackFilter
import dev.violet.music.core.model.catalogueNameMatch
import dev.violet.music.core.model.catalogueSearchKey
import dev.violet.music.core.ui.AlbumRow
import dev.violet.music.core.ui.ArtistRow
import dev.violet.music.core.ui.LoadingState
import dev.violet.music.core.ui.MessageCard
import dev.violet.music.core.ui.SectionHeader
import dev.violet.music.core.ui.SectionTitle
import dev.violet.music.core.ui.TrackRow
import dev.violet.music.feature.collection.CollectionViewModel
import dev.violet.music.feature.collection.PlaylistRow
import dev.violet.music.feature.selection.SelectionToolbar
import dev.violet.music.feature.selection.SelectionViewModel

private const val GROUP_PREVIEW = 4

@Composable
internal fun groupedSearchResults(
    search: SearchViewModel,
    query: String,
    source: SelectionSource,
    selection: SelectionViewModel,
    collections: CollectionViewModel,
    onPlay: (Track, TrackFilter) -> Unit,
    onMenu: (Track, TrackFilter) -> Unit,
    onAlbum: (AlbumSummary) -> Unit,
    onArtist: (ArtistSummary) -> Unit,
    onPlaylist: (PlaylistSummary) -> Unit,
): LazyListScope.() -> Unit {
    val filter = requireNotNull(source.filter)
    val tracks = remember(query) { search.tracks(query) }.collectAsLazyPagingItems()
    val albums = remember(query) { search.albums(query) }.collectAsLazyPagingItems()
    val artists = remember(query) { search.artists(query) }.collectAsLazyPagingItems()
    val playlists = remember(query) { search.playlists(query) }.collectAsLazyPagingItems()
    val selected by selection.uiState.collectAsStateWithLifecycle()
    val trackRow: @Composable (Track) -> Unit = { track ->
        val selecting = selected.active && selected.source == source
        fun toggle() = selection.toggle(SelectedTrack(track.id, track.id, track.availability == "LOCAL"), source)
        TrackRow(
            track,
            onMenu = { onMenu(track, filter) },
            onLongClick = { toggle() },
            selected = track.id in selected.selected,
            selecting = selecting,
            onPlay = {
                if (selecting) toggle()
                else {
                    search.submit(query)
                    onPlay(track, filter)
                }
            },
        )
    }
    val albumRow: @Composable (AlbumSummary) -> Unit = { album ->
        AlbumRow(album) {
            search.submit(query)
            onAlbum(album)
        }
    }
    val artistRow: @Composable (ArtistSummary) -> Unit = { artist ->
        ArtistRow(artist) {
            search.submit(query)
            onArtist(artist)
        }
    }
    val playlistRow: @Composable (PlaylistSummary) -> Unit = { playlist ->
        PlaylistRow(playlist) {
            search.submit(query)
            onPlaylist(playlist)
        }
    }

    val pages = listOf(tracks, albums, artists, playlists)
    val loading = pages.any { it.loadState.refresh is LoadState.Loading }
    val failed = pages.filter { it.loadState.hasError }
    val normalized = remember(query) { catalogueSearchKey(query) }
    val best = if (loading || normalized.isEmpty()) null else listOfNotNull(
        tracks.itemSnapshotList.items.firstOrNull()?.let { SearchCategory.TRACKS to it.title },
        albums.itemSnapshotList.items.firstOrNull()?.let { SearchCategory.ALBUMS to it.title },
        artists.itemSnapshotList.items.firstOrNull()?.let { SearchCategory.ARTISTS to it.name },
        playlists.itemSnapshotList.items.firstOrNull()?.let { SearchCategory.PLAYLISTS to it.name },
    ).minByOrNull { (_, name) -> catalogueNameMatch(normalized, name) }?.first
    return {
        if (selected.source == source && (tracks.itemCount > 0 || selected.active)) {
            item("all-selection") { SelectionToolbar(selection, source, collections, managesSource = false) }
        }
        if (best != null) {
            item("best-title") { SectionTitle(stringResource(R.string.search_best_match)) }
            item("best-match") {
                when (best) {
                    SearchCategory.TRACKS -> tracks.peek(0)?.let { trackRow(it) }
                    SearchCategory.ALBUMS -> albums.peek(0)?.let { albumRow(it) }
                    SearchCategory.ARTISTS -> artists.peek(0)?.let { artistRow(it) }
                    SearchCategory.PLAYLISTS -> playlists.peek(0)?.let { playlistRow(it) }
                    SearchCategory.ALL -> Unit
                }
            }
        }
        groupedSection(SearchCategory.TRACKS, tracks, best, Track::id, search::select, trackRow)
        groupedSection(SearchCategory.ALBUMS, albums, best, AlbumSummary::albumKey, search::select, albumRow)
        groupedSection(SearchCategory.ARTISTS, artists, best, ArtistSummary::id, search::select, artistRow)
        groupedSection(SearchCategory.PLAYLISTS, playlists, best, PlaylistSummary::id, search::select, playlistRow)
        if (loading) item("all-loading") { LoadingState() }
        if (failed.isNotEmpty()) {
            item("all-error") {
                MessageCard(
                    stringResource(R.string.search),
                    stringResource(R.string.load_error),
                    stringResource(R.string.retry),
                ) { failed.forEach { it.retry() } }
            }
        } else if (!loading && pages.all { it.itemCount == 0 }) {
            item("all-empty") {
                MessageCard(
                    stringResource(if (query.isEmpty()) R.string.empty_title else R.string.search_empty),
                    stringResource(if (query.isEmpty()) R.string.empty_description else R.string.search_empty_description),
                )
            }
        }
    }
}

private fun <T : Any> LazyListScope.groupedSection(
    category: SearchCategory,
    results: LazyPagingItems<T>,
    best: SearchCategory?,
    id: (T) -> String,
    open: (SearchCategory) -> Unit,
    row: @Composable (T) -> Unit,
) {
    val start = if (best == category) 1 else 0
    val size = minOf(results.itemCount, GROUP_PREVIEW) - start
    if (size <= 0) return
    item("group-${category.name}") { SectionHeader(stringResource(category.label)) { open(category) } }
    items(
        size,
        key = { index -> "group-${category.name}-${results.peek(start + index)?.let(id) ?: index}" },
    ) { index -> results[start + index]?.let { row(it) } }
}
