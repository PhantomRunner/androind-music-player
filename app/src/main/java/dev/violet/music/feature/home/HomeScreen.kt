package dev.violet.music.feature.home

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.Image
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import dev.violet.music.core.data.FAVOURITES_PIN
import dev.violet.music.core.data.LibraryPins
import dev.violet.music.core.model.SmartPlaylist
import dev.violet.music.core.playback.QueueItem
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.violet.music.R
import dev.violet.music.core.model.Track
import dev.violet.music.core.ui.*
import dev.violet.music.core.ui.theme.VioletLayout
import dev.violet.music.feature.library.LibraryUiState

private data class HomeTrackSection(val title: Int, val kind: String, val tracks: List<Track>)

@Composable
fun HomeScreen(
    state: HomeUiState,
    catalogue: LibraryUiState,
    onCollection: (String) -> Unit,
    onPlaylist: (String) -> Unit,
    onPermission: () -> Unit,
    onSettings: () -> Unit,
    onRefresh: () -> Unit,
    onImport: () -> Unit,
    onBackup: () -> Unit,
    onPlayMix: (List<String>) -> Unit,
    onPlay: (Track, String) -> Unit,
    onMenu: (Track, String) -> Unit,
    current: QueueItem?,
    onContinue: () -> Unit,
    pins: LibraryPins,
    smartLists: List<SmartPlaylist>,
    onSmart: (String) -> Unit,
) {
    val enlarged = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
    val pinnedWidth = if (enlarged) 290.dp else 184.dp
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(VioletLayout.contentPadding),
        verticalArrangement = Arrangement.spacedBy(VioletLayout.itemSpacing),
    ) {
        if (!catalogue.hasPermission && !catalogue.loading && catalogue.stats.trackCount == 0 &&
            state.playlists.isEmpty() && smartLists.isEmpty() && !catalogue.catalogueError && !state.error) {
            item("welcome") { Welcome(onPermission, onSettings, onImport, onBackup) }
            return@LazyColumn
        }
        // Keep a stable first item while the service restores its checkpoint.
        item("home-header") {
            if (current != null && catalogue.hasPermission) Column {
                SectionTitle(stringResource(R.string.resume_music))
                Surface(onClick = onContinue, shape = MaterialTheme.shapes.large) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Artwork(current.artworkUri, size = 68.dp, revision = current.artworkVersion)
                        Column(Modifier.weight(1f)) {
                            Text(current.title.displayMetadata(), style = MaterialTheme.typography.titleMedium, maxLines = 2)
                            Text(current.artist.displayMetadata(), color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                        Icon(PlaybackIcons.Play, null, tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }
        val smartPins = smartLists.filter { it.pinned }
        if (pins.ids.isNotEmpty() || smartPins.isNotEmpty()) item("pinned") {
            Column {
                SectionTitle(stringResource(R.string.pinned_collections))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(pins.ids) { id ->
                        if (id == FAVOURITES_PIN)
                            CollectionShortcut(stringResource(R.string.favourites), PlaybackIcons.Heart,
                                { onCollection("favourites") }, Modifier.width(pinnedWidth))
                        else pins.playlists[id]?.let {
                            CollectionShortcut(it.name, VioletIcons.Pin, { onPlaylist(id) }, Modifier.width(pinnedWidth))
                        }
                    }
                    items(smartPins) {
                        CollectionShortcut(it.name, VioletIcons.Pin, { onSmart(it.id) }, Modifier.width(pinnedWidth))
                    }
                }
            }
        }
        item("shortcuts") { HomeShortcuts(onCollection) }
        libraryNotices(catalogue, onPermission, onSettings, onRefresh)
        when {
            state.loading -> item("loading") { LoadingState() }
            state.error -> item("error") {
                MessageCard(stringResource(R.string.home), stringResource(R.string.load_error))
            }
            else -> {
                if (state.mixes.isNotEmpty() && catalogue.hasPermission) {
                    item("local-mixes") {
                        Column {
                            SectionTitle(stringResource(R.string.local_mixes))
                            Text(
                                stringResource(R.string.local_mixes_description),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            for (mix in state.mixes) {
                                CollectionShortcut(
                                    mix.title(LocalContext.current), PlaybackIcons.Play, { onPlayMix(mix.ids) },
                                    Modifier.padding(vertical = 3.dp), trackCountLabel(mix.ids.size),
                                )
                            }
                        }
                    }
                }
                val sections = listOf(
                    HomeTrackSection(R.string.recently_played, "recent", state.recentlyPlayed),
                    HomeTrackSection(R.string.quick_picks, "quick", state.quickPicks),
                    HomeTrackSection(R.string.recently_added, "added", state.recentlyAdded),
                )
                for (section in sections.filter { it.tracks.isNotEmpty() }) {
                    item(section.kind) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeader(stringResource(section.title)) {
                                onCollection(section.kind)
                            }
                            if (section.kind == "quick") {
                                Text(
                                    stringResource(state.period.label()),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(section.tracks, key = { it.id }) { track ->
                                    Box(Modifier.width(if (enlarged) 218.dp else VioletLayout.carouselWidth)) {
                                        ArtworkCard(
                                            track.title.displayMetadata(),
                                            track.artistName.displayMetadata(),
                                            track.artworkUri,
                                            onClick = { onPlay(track, section.kind) },
                                            revision = track.artworkVersion,
                                            onMenu = { onMenu(track, section.kind) },
                                            enabled = track.availability == "LOCAL",
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                if (state.playlists.isNotEmpty()) {
                    item("playlists") {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            SectionHeader(stringResource(R.string.your_playlists)) {
                                onCollection("playlists")
                            }
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                items(state.playlists, key = { it.id }) { playlist ->
                                    Box(Modifier.width(if (enlarged) 218.dp else VioletLayout.carouselWidth)) {
                                        PlaylistCard(playlist) { onPlaylist(playlist.id) }
                                    }
                                }
                            }
                        }
                    }
                }
                if (catalogue.hasPermission && !catalogue.loading && catalogue.stats.trackCount == 0) {
                    item("empty") {
                        MessageCard(
                            stringResource(R.string.empty_title),
                            stringResource(R.string.empty_description),
                            stringResource(R.string.home_find_music),
                            onRefresh,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HomeShortcuts(onCollection: (String) -> Unit) {
    FlowRow(
        Modifier.fillMaxWidth(),
        maxItemsInEachRow = 2,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CollectionShortcut(
            stringResource(R.string.favourites),
            PlaybackIcons.Heart,
            { onCollection("favourites") },
            Modifier.weight(1f),
        )
        CollectionShortcut(
            stringResource(R.string.recently_played),
            VioletIcons.History,
            { onCollection("recent") },
            Modifier.weight(1f),
        )
        CollectionShortcut(
            stringResource(R.string.playlists),
            VioletIcons.Library,
            { onCollection("playlists") },
            Modifier.weight(1f),
        )
        CollectionShortcut(
            stringResource(R.string.recently_added),
            VioletIcons.Add,
            { onCollection("added") },
            Modifier.weight(1f),
        )
    }
}


@Composable
private fun Welcome(grant: () -> Unit, settings: () -> Unit, onImport: () -> Unit, backup: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Image(painterResource(R.drawable.ic_app), null, Modifier.size(156.dp))
        Text(stringResource(R.string.observer_edition), style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary, textAlign = TextAlign.Center)
        Text(stringResource(R.string.start_listening), style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center)
        Text(stringResource(R.string.welcome_access), color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center)
        Button(grant, Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = dev.violet.music.core.ui.theme.actionButtonColors()) {
            Text(stringResource(R.string.grant_access))
        }
        TextButton(settings) { Text(stringResource(R.string.android_settings)) }
        HorizontalDivider()
        TextButton(onImport) { Text(stringResource(R.string.home_import_playlists)) }
        TextButton(backup) { Text(stringResource(R.string.home_restore_collection)) }
    }
}
