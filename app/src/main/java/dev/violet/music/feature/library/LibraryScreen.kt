package dev.violet.music.feature.library

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemKey
import dev.violet.music.R
import dev.violet.music.core.data.FAVOURITES_PIN
import dev.violet.music.core.model.*
import dev.violet.music.core.model.DisplayMode
import dev.violet.music.core.ui.*
import dev.violet.music.core.ui.theme.VioletLayout
import dev.violet.music.feature.collection.PlaylistRow
import dev.violet.music.feature.selection.SelectionSourceEffect

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    library: LibraryViewModel,
    onAlbum: (AlbumSummary) -> Unit,
    onArtist: (ArtistSummary) -> Unit,
    onPlaylist: (PlaylistSummary) -> Unit,
    onCollection: (String) -> Unit,
    onPermission: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
    onPlay: (Track, TrackFilter) -> Unit,
    onPlayAll: (Boolean, TrackFilter) -> Unit,
    onMenu: (Track, TrackFilter) -> Unit,
    onCategory: (LibraryCategory) -> Unit,
    onQuery: (String) -> Unit,
    onMode: (DisplayMode) -> Unit,
    onSort: (String) -> Unit,
    onExplore: (String) -> Unit,
    selection: dev.violet.music.feature.selection.SelectionViewModel? = null,
    collections: dev.violet.music.feature.collection.CollectionViewModel? = null,
) {
    val filter = state.libraryFilter
    val query = filter.query
    val category = state.category
    val mode = state.preferences.mode(category)
    val pins by library.pins.collectAsStateWithLifecycle()
    val albumSort = state.preferences.summarySort(LibraryCategory.ALBUMS)
    val artistSort = state.preferences.summarySort(LibraryCategory.ARTISTS)
    val playlistSort = state.preferences.summarySort(LibraryCategory.PLAYLISTS)
    val trackItems = remember(category, library, filter) {
        if (category == LibraryCategory.ALL || category == LibraryCategory.TRACKS) library.tracks(filter)
        else kotlinx.coroutines.flow.flowOf(androidx.paging.PagingData.empty())
    }.collectAsLazyPagingItems()
    val albumItems = remember(category, library, query, albumSort) {
        if (category == LibraryCategory.ALL || category == LibraryCategory.ALBUMS) library.albums(query, albumSort)
        else kotlinx.coroutines.flow.flowOf(androidx.paging.PagingData.empty())
    }.collectAsLazyPagingItems()
    val artistItems = remember(category, library, query, artistSort) {
        if (category == LibraryCategory.ALL || category == LibraryCategory.ARTISTS) library.artists(query, artistSort)
        else kotlinx.coroutines.flow.flowOf(androidx.paging.PagingData.empty())
    }.collectAsLazyPagingItems()
    val playlistItems = remember(category, library, query, playlistSort) {
        if (category == LibraryCategory.ALL || category == LibraryCategory.PLAYLISTS) library.playlists(query, playlistSort)
        else kotlinx.coroutines.flow.flowOf(androidx.paging.PagingData.empty())
    }.collectAsLazyPagingItems()
    val favouritesLabel = stringResource(R.string.favourites)
    val mostLabel = stringResource(R.string.most_played)
    val searchKey = remember(query) { catalogueSearchKey(query) }
    val showFavourites = catalogueSearchKey(favouritesLabel).contains(searchKey)
    val showMostPlayed = catalogueSearchKey(mostLabel).contains(searchKey)
    val holder = rememberSaveableStateHolder()
    val selectionSource = SelectionSource("library", filter)
    val selectionState =
        selection?.uiState?.collectAsStateWithLifecycle()?.value
            ?: dev.violet.music.feature.selection.SelectionUiState()
    fun toggle(track: Track) {
        selection?.toggle(
            SelectedTrack(track.id, track.id, track.availability == "LOCAL"),
            expectedSource = selectionSource,
        )
    }
    val canSelect = category == LibraryCategory.ALL || category == LibraryCategory.TRACKS
    if (canSelect && selection != null) {
        SelectionSourceEffect(selection, selectionSource)
    }
    holder.SaveableStateProvider(category.name) {
        val scroll = rememberLazyGridState()
        var previousQuery by rememberSaveable { mutableStateOf(query) }
        LaunchedEffect(query) {
            if (previousQuery != query) {
                previousQuery = query
                scroll.requestScrollToItem(0)
            }
        }
        LazyVerticalGrid(
            columns =
                if (mode == DisplayMode.LIST) GridCells.Fixed(1)
                else GridCells.Adaptive(VioletLayout.gridMinimum),
            state = scroll,
            contentPadding = PaddingValues(VioletLayout.contentPadding),
            horizontalArrangement = Arrangement.spacedBy(VioletLayout.itemSpacing),
            verticalArrangement = Arrangement.spacedBy(VioletLayout.itemSpacing),
        ) {
            item("browse-controls", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LibraryCategory.entries.forEach { value ->
                            FilterChip(
                                selected = category == value,
                                onClick = { onCategory(value) },
                                label = { Text(stringResource(value.label())) },
                                modifier = Modifier.heightIn(min = 48.dp),
                            )
                        }
                    }
                    if (category == LibraryCategory.ALL && query.isEmpty()) {
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            for (section in BrowseSection.entries) {
                                FilledTonalButton(onClick = { onExplore(section.name) }) {
                                    Text(stringResource(section.title))
                                }
                            }
                        }
                    } else if (category == LibraryCategory.PLAYLISTS) {
                        TextButton(onClick = { onExplore(BrowseSection.SMART.name) }) {
                            Text(stringResource(R.string.smart_lists))
                        }
                    }
                    CatalogueSearchField(state.libraryQuery, onQuery, stringResource(R.string.library_search))
                    val nextMode = if (mode == DisplayMode.LIST) DisplayMode.GRID else DisplayMode.LIST
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        LibrarySortMenu(category, state.preferences, onSort)
                        TextButton(onClick = { onMode(nextMode) }) {
                            Icon(if (nextMode == DisplayMode.GRID) VioletIcons.Grid else VioletIcons.List, null)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(
                                    if (nextMode == DisplayMode.GRID) R.string.grid_view else R.string.list_view
                                )
                            )
                        }
                    }
                }
            }
            libraryNotices(state, onPermission, onSettings, onRefresh)
            if (state.libraryQuery.trim() != query) {
                item("query-pending", span = { GridItemSpan(maxLineSpan) }) { LoadingState() }
                return@LazyVerticalGrid
            }
            if (selection != null && collections != null && canSelect && selectionState.source == selectionSource)
                item("selection", span = { GridItemSpan(maxLineSpan) }) {
                    dev.violet.music.feature.selection.SelectionToolbar(
                        selection,
                        selectionSource,
                        collections,
                        managesSource = false,
                    )
                }
            if (category == LibraryCategory.ALL || category == LibraryCategory.PLAYLISTS) {
                val pinnedKeys = pins.ids.filter { it == FAVOURITES_PIN || it in pins.playlists }
                if (query.isBlank() && pinnedKeys.isNotEmpty()) {
                    item("pinned-heading", span = { GridItemSpan(maxLineSpan) }) {
                        SectionTitle(stringResource(R.string.pinned_collections))
                    }
                    items(pinnedKeys, key = { "pinned:$it" }) { id ->
                        val playlist = pins.playlists[id]
                        CollectionPin(
                            playlist?.name ?: favouritesLabel,
                            pinned = true,
                            grid = playlist != null && mode == DisplayMode.GRID,
                            onPin = { library.pin(id, it) },
                        ) {
                            if (playlist == null)
                                CollectionShortcut(favouritesLabel, PlaybackIcons.Heart, { onCollection("favourites") },
                                compact = mode == DisplayMode.GRID)
                            else if (mode == DisplayMode.GRID) PlaylistCard(playlist) { onPlaylist(playlist) }
                            else PlaylistRow(playlist) { onPlaylist(playlist) }
                        }
                    }
                }
                if (showFavourites && (query.isNotEmpty() || FAVOURITES_PIN !in pinnedKeys))
                    item("favourites") {
                        CollectionPin(
                            favouritesLabel,
                            pinned = FAVOURITES_PIN in pinnedKeys,
                            grid = false,
                            onPin = { library.pin(FAVOURITES_PIN, it) },
                        ) {
                            CollectionShortcut(favouritesLabel, PlaybackIcons.Heart, { onCollection("favourites") },
                                compact = mode == DisplayMode.GRID)
                        }
                    }
                if (showMostPlayed)
                    item("most") {
                        CollectionShortcut(
                            mostLabel,
                            PlaybackIcons.Repeat,
                            { onCollection("most") },
                            detail = if (mode == DisplayMode.GRID) null else stringResource(R.string.generated_playlist),
                        )
                    }
                if (category == LibraryCategory.ALL)
                    item("playlist-heading", span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeader(stringResource(R.string.playlists)) {
                            onCategory(LibraryCategory.PLAYLISTS)
                        }
                    }
                val previewIndices = if (category == LibraryCategory.ALL) {
                    val snapshot = playlistItems.itemSnapshotList
                    snapshot.items.indices.asSequence().filter { index ->
                        query.isNotEmpty() || snapshot.items[index].id !in pinnedKeys
                    }.take(4).map { it + snapshot.placeholdersBefore }.toList()
                } else null
                val playlistKey = playlistItems.itemKey { "playlist:${it.id}" }
                items(
                    previewIndices?.size ?: playlistItems.itemCount,
                    key = { playlistKey(previewIndices?.get(it) ?: it) },
                ) { index ->
                    val i = previewIndices?.get(index) ?: index
                    playlistItems[i]?.let { playlist ->
                        if (query.isNotEmpty() || playlist.id !in pins.playlists) {
                            CollectionPin(
                                playlist.name,
                                pinned = playlist.id in pinnedKeys,
                                grid = mode == DisplayMode.GRID,
                                onPin = { library.pin(playlist.id, it) },
                            ) {
                                if (mode == DisplayMode.GRID) PlaylistCard(playlist) { onPlaylist(playlist) }
                                else PlaylistRow(playlist) { onPlaylist(playlist) }
                            }
                        }
                    }
                }
            }
            if (category == LibraryCategory.ALL || category == LibraryCategory.ARTISTS) {
                if (category == LibraryCategory.ALL)
                    item("artist-heading", span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeader(stringResource(R.string.artists)) {
                            onCategory(LibraryCategory.ARTISTS)
                        }
                    }
                items(
                    if (category == LibraryCategory.ALL) minOf(4, artistItems.itemCount)
                    else artistItems.itemCount,
                    key = artistItems.itemKey { "artist:${it.id}" },
                ) { i ->
                    artistItems[i]?.let {
                        if (mode == DisplayMode.GRID) ArtistCard(it) { onArtist(it) }
                        else ArtistRow(it) { onArtist(it) }
                    }
                }
            }
            if (category == LibraryCategory.ALL || category == LibraryCategory.ALBUMS) {
                if (category == LibraryCategory.ALL)
                    item("album-heading", span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeader(stringResource(R.string.albums)) {
                            onCategory(LibraryCategory.ALBUMS)
                        }
                    }
                items(
                    if (category == LibraryCategory.ALL) minOf(4, albumItems.itemCount)
                    else albumItems.itemCount,
                    key = albumItems.itemKey { "album:${it.albumKey}" },
                ) { i ->
                    albumItems[i]?.let {
                        if (mode == DisplayMode.GRID) AlbumCard(it) { onAlbum(it) }
                        else AlbumRow(it) { onAlbum(it) }
                    }
                }
            }
            if (category == LibraryCategory.ALL || category == LibraryCategory.TRACKS) {
                if (category == LibraryCategory.ALL)
                    item("track-heading", span = { GridItemSpan(maxLineSpan) }) {
                        SectionHeader(stringResource(R.string.tracks)) {
                            onCategory(LibraryCategory.TRACKS)
                        }
                    }
                else
                    item("play-actions", span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(VioletLayout.itemSpacing)
                        ) {
                            Button(
                                onClick = { onPlayAll(false, filter) },
                                enabled = state.hasPermission && trackItems.itemCount > 0,
                            ) {
                                Text(stringResource(R.string.play_all))
                            }
                            OutlinedButton(
                                onClick = { onPlayAll(true, filter) },
                                enabled = state.hasPermission && trackItems.itemCount > 0,
                            ) {
                                Text(stringResource(R.string.shuffle))
                            }
                        }
                    }
                items(
                    if (category == LibraryCategory.ALL) minOf(4, trackItems.itemCount)
                    else trackItems.itemCount,
                    key = trackItems.itemKey { "track:${it.id}" },
                ) { i ->
                    trackItems[i]?.let { track ->
                        val selecting = selectionState.active && selectionState.source == selectionSource
                        val play = { if (selecting) toggle(track) else onPlay(track, filter) }
                        if (mode == DisplayMode.GRID)
                            TrackCard(
                                track,
                                { onMenu(track, filter) },
                                play,
                                onLongClick = { toggle(track) },
                                selected = track.id in selectionState.selected,
                                selecting = selecting,
                            )
                        else
                            TrackRow(
                                track,
                                onMenu = { onMenu(track, filter) },
                                onLongClick = { toggle(track) },
                                selected = track.id in selectionState.selected,
                                selecting = selecting,
                                onPlay = play,
                            )
                    }
                }
            }
            val visiblePages =
                when (category) {
                    LibraryCategory.ARTISTS -> listOf(artistItems)
                    LibraryCategory.ALBUMS -> listOf(albumItems)
                    LibraryCategory.PLAYLISTS -> listOf(playlistItems)
                    LibraryCategory.TRACKS -> listOf(trackItems)
                    LibraryCategory.ALL -> listOf(trackItems, albumItems, artistItems, playlistItems)
                }
            val loading = visiblePages.any {
                it.loadState.refresh is LoadState.Loading || it.loadState.append is LoadState.Loading
            }
            val failed = visiblePages.filter { it.loadState.hasError }
            if (loading)
                item("loading", span = { GridItemSpan(maxLineSpan) }) { LoadingState() }
            if (failed.isNotEmpty())
                item("error", span = { GridItemSpan(maxLineSpan) }) {
                    MessageCard(
                        stringResource(R.string.library),
                        stringResource(R.string.load_error),
                        stringResource(R.string.retry),
                    ) {
                        failed.forEach { it.retry() }
                    }
                }
            val collectionShortcutMatches =
                category in listOf(LibraryCategory.ALL, LibraryCategory.PLAYLISTS) &&
                    query.isNotEmpty() && (showFavourites || showMostPlayed)
            val empty = visiblePages.all { it.itemCount == 0 } && !collectionShortcutMatches
            if (empty && !loading && failed.isEmpty() &&
                (category != LibraryCategory.PLAYLISTS || query.isNotEmpty()))
                item("empty", span = { GridItemSpan(maxLineSpan) }) {
                    MessageCard(
                        stringResource(
                            if (query.isBlank()) R.string.empty_title
                            else R.string.search_empty
                        ),
                        stringResource(
                            if (query.isBlank()) R.string.empty_description
                            else R.string.search_empty_description
                        ),
                    )
                }
        }
    }
}

fun LibraryCategory.label() =
    when (this) {
        LibraryCategory.ALL -> R.string.all
        LibraryCategory.PLAYLISTS -> R.string.playlists
        LibraryCategory.ARTISTS -> R.string.artists
        LibraryCategory.ALBUMS -> R.string.albums
        LibraryCategory.TRACKS -> R.string.tracks
    }
