package dev.violet.music.core.ui

import android.net.Uri
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import dev.violet.music.R
import dev.violet.music.core.model.*
import dev.violet.music.feature.backup.BackupScreen
import dev.violet.music.feature.backup.BackupViewModel
import dev.violet.music.feature.collection.*
import dev.violet.music.feature.download.DownloadScreen
import dev.violet.music.feature.download.DownloadViewModel
import dev.violet.music.feature.home.*
import dev.violet.music.feature.library.*
import dev.violet.music.feature.player.*
import dev.violet.music.feature.search.SearchScreen
import dev.violet.music.feature.search.SearchViewModel
import dev.violet.music.feature.settings.SettingsScreen
import dev.violet.music.feature.sound.SoundScreen
import dev.violet.music.feature.sound.SoundViewModel
import dev.violet.music.feature.update.UpdateSection
import dev.violet.music.feature.update.updateStatus
import dev.violet.music.feature.update.UpdateViewModel
import dev.violet.music.core.update.UpdateStep
import dev.violet.music.feature.stats.*
import dev.violet.music.feature.transfer.PlaylistImportScreen
import dev.violet.music.feature.transfer.PlaylistImportViewModel
import kotlinx.coroutines.delay

@Composable
fun AppNavigation(
    nav: NavHostController,
    library: LibraryViewModel,
    search: SearchViewModel,
    player: PlayerViewModel,
    artworkTint: Int,
    collections: CollectionViewModel,
    home: HomeViewModel,
    stats: StatsViewModel,
    selection: dev.violet.music.feature.selection.SelectionViewModel,
    playlistImport: PlaylistImportViewModel,
    backup: BackupViewModel,
    lyrics: LyricsViewModel,
    sound: SoundViewModel,
    updates: UpdateViewModel,
    downloads: DownloadViewModel,
    onPermission: () -> Unit,
    onAndroidSettings: () -> Unit,
    onTrackMenu: (Track, TrackFilter?, String?) -> Unit,
    onPlaylistTrackMenu: (PlaylistMenuContext) -> Unit,
) {
    val state by library.uiState.collectAsStateWithLifecycle()
    val playback by player.uiState.collectAsStateWithLifecycle()
    val currentTrack by player.currentTrack.collectAsStateWithLifecycle()
    val coverBusy by collections.coverBusy.collectAsStateWithLifecycle()
    fun album(key: String, title: String) {
        nav.navigate("album/${Uri.encode(key)}/${Uri.encode(title)}") { launchSingleTop = true }
    }
    fun artist(id: String) {
        nav.navigate("artist/${Uri.encode(id)}") { launchSingleTop = true }
    }
    fun collection(kind: String) {
        if (kind == "playlists") {
            library.category(LibraryCategory.PLAYLISTS)
            nav.openMainTab("library")
        } else nav.navigate("collection/$kind") { launchSingleTop = true }
    }
    NavHost(
        nav,
        startDestination = "home",
        // The screen under the player must be there by the time the player has slid away.
        popEnterTransition = { fadeIn(tween(if (initialState.destination.route == "now-playing") 180 else 700)) },
    ) {
        composable("home") {
            val homeState by home.uiState.collectAsStateWithLifecycle()
            val pins by library.pins.collectAsStateWithLifecycle()
            val smartLists by library.smartLists.collectAsStateWithLifecycle()
            HomeScreen(
                homeState,
                state,
                ::collection,
                { nav.navigate("playlist/$it") },
                onPermission,
                onAndroidSettings,
                library::refresh,
                onImport = { nav.navigate("playlist-import") { launchSingleTop = true } },
                onBackup = { nav.navigate("collection-backup") { launchSingleTop = true } },
                current = playback.current,
                onContinue = {
                    if (!playback.playWhenReady) player.controller.togglePlay()
                    nav.navigate("now-playing") { launchSingleTop = true }
                },
                pins = pins, smartLists = smartLists, onSmart = { nav.browse("smart", it) },
                onPlayMix = player::playTrackIds,
                onPlay = { track, kind -> player.play(track.id, library.collectionFilter(kind)) },
                onMenu = { track, kind -> onTrackMenu(track, library.collectionFilter(kind), null) },
            )
        }
        composable("search") {
            SearchScreen(
                search,
                state,
                onPermission,
                onAndroidSettings,
                library::refresh,
                onPlay = { track, filter -> player.play(track.id, filter) },
                onMenu = { track, filter -> onTrackMenu(track, filter, null) },
                onAlbum = { album(it.albumKey, it.title) },
                onArtist = { artist(it.id) },
                onPlaylist = { nav.navigate("playlist/${it.id}") },
                selection = selection,
                collections = collections,
            )
        }
        composable("library") {
            LibraryScreen(
                state,
                library,
                onAlbum = { album(it.albumKey, it.title) },
                onArtist = { artist(it.id) },
                onPlaylist = { nav.navigate("playlist/${it.id}") },
                onCollection = ::collection,
                onPermission,
                onAndroidSettings,
                library::refresh,
                onPlay = { track, filter -> player.play(track.id, filter) },
                onPlayAll = { shuffle, filter -> player.play(null, filter, shuffle) },
                onMenu = { track, filter -> onTrackMenu(track, filter, null) },
                onExplore = { nav.browse(it) },
                onCategory = library::category,
                onQuery = library::updateLibraryQuery,
                onMode = { library.mode(state.category, it) },
                onSort = { library.sort(state.category, it) },
                selection = selection,
                collections = collections,
            )
        }
        composable("browse/{section}/{key}/{path}") { entry ->
            val args = requireNotNull(entry.arguments)
            DiscoveryNavigation(
                requireNotNull(args.getString("section")), args.getString("key").orEmpty().drop(1),
                args.getString("path").orEmpty().drop(1), nav, library, player, selection, collections,
                onPermission, onAndroidSettings, onTrackMenu,
            )
        }
        composable("settings") {
            val update by updates.state.collectAsStateWithLifecycle()
            val automatic by updates.automatic.collectAsStateWithLifecycle()
            SettingsScreen(
                state,
                onPermission,
                onAndroidSettings,
                library::refresh,
                library::period,
                onBackup = { nav.navigate("collection-backup") { launchSingleTop = true } },
                onNormalizeLoudness = library::normalizeLoudness,
                onAutoplay = library::autoplay,
                onImport = { nav.navigate("playlist-import") { launchSingleTop = true } },
                onTheme = library::theme,
                onSoftTransitionsEnabled = library::setSoftTransitionsEnabled,
                onSound = { nav.navigate("sound") { launchSingleTop = true } },
                onDownloads = { nav.navigate("downloads") { launchSingleTop = true } },
                updateReady = update.step == UpdateStep.READY,
                updateStatus = updateStatus(update),
                updates = { UpdateSection(update, automatic, updates::automatic, updates::checkOrInstall) },
            ) {
                nav.navigate("stats")
            }
        }
        composable("sound") { SoundScreen(sound) }
        composable("downloads") { DownloadScreen(downloads) }
        composable("playlist-import") {
            PlaylistImportScreen(
                viewModel = playlistImport,
                onOpenPlaylist = { id ->
                    nav.navigate("playlist/$id") { popUpTo("playlist-import") { inclusive = true } }
                },
                onBack = { nav.popBackStack() },
            )
        }
        composable("collection-backup") {
            BackupScreen(backup) { nav.popBackStack() }
        }
        composable("stats") {
            val statsState by stats.uiState.collectAsStateWithLifecycle()
            StatsScreen(
                statsState,
                stats::period,
                stats::page,
                { player.play(it) },
                ::artist,
                ::album,
            )
        }
        composable("collection/{kind}") { entry ->
            val kind = requireNotNull(entry.arguments?.getString("kind"))
            val tracks = remember(kind) { library.collectionTracks(kind) }
            val title =
                stringResource(
                    when (kind) {
                        "quick" -> R.string.quick_picks
                        "most" -> R.string.most_played
                        "recent" -> R.string.recently_played
                        "added" -> R.string.recently_added
                        else -> R.string.favourites
                    }
                )
            CollectionScreen(
                title,
                state,
                tracks,
                onPermission,
                onAndroidSettings,
                library::refresh,
                onPlay = { player.play(it.id, library.collectionFilter(kind)) },
                onPlayAll = { player.play(null, library.collectionFilter(kind), it) },
                onMenu = { onTrackMenu(it, library.collectionFilter(kind), null) },
                selection = selection,
                collections = collections,
                selectionSource =
                    SelectionSource("collection:$kind", library.collectionFilter(kind)),
                generated = kind == "most",
                subtitle =
                    if (kind == "quick" || kind == "most")
                        stringResource(state.preferences.period.label())
                    else null,
            )
        }
        composable(
            "album/{key}/{title}",
            arguments =
                listOf(
                    navArgument("key") { type = NavType.StringType },
                    navArgument("title") { type = NavType.StringType },
                ),
        ) { entry ->
            val key = requireNotNull(entry.arguments?.getString("key"))
            val title = requireNotNull(entry.arguments?.getString("title"))
            val tracks = remember(key) { library.albumTracks(key) }
            CollectionScreen(
                title,
                state,
                tracks,
                onPermission,
                onAndroidSettings,
                library::refresh,
                onPlay = { player.play(it.id, TrackFilter(albumKey = key)) },
                onPlayAll = { player.play(null, TrackFilter(albumKey = key), it) },
                onMenu = { onTrackMenu(it, TrackFilter(albumKey = key), null) },
                selection = selection,
                collections = collections,
                selectionSource = SelectionSource("album:$key", TrackFilter(albumKey = key)),
            )
        }
        composable(
            "artist/{id}",
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            val id = requireNotNull(entry.arguments?.getString("id"))
            val name by remember(id) { library.artistName(id) }.collectAsStateWithLifecycle(null)
            val tracks = remember(id) { library.artistTracks(id) }
            val albums = remember(id) { library.artistAlbums(id) }
            CollectionScreen(
                name.orEmpty(),
                state,
                tracks,
                onPermission,
                onAndroidSettings,
                library::refresh,
                onPlay = { player.play(it.id, TrackFilter(artistId = id)) },
                onPlayAll = { player.play(null, TrackFilter(artistId = id), it) },
                onMenu = { onTrackMenu(it, TrackFilter(artistId = id), null) },
                albums = albums,
                onAlbum = { album(it.albumKey, it.title) },
                selection = selection,
                collections = collections,
                selectionSource = SelectionSource("artist:$id", TrackFilter(artistId = id)),
                onRadio = { player.playRadioFromArtist(id) },
            )
        }
        composable(
            "playlist/{id}",
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            val id = requireNotNull(entry.arguments?.getString("id"))
            val header by
                remember(id) { collections.playlist(id) }
                    .collectAsStateWithLifecycle(PlaylistUiState())
            var query by rememberSaveable(id) { mutableStateOf("") }
            var sort by rememberSaveable(id) { mutableStateOf(PlaylistSort.POSITION) }
            val applied by produceState(query.trim(), query) {
                if (query.isNotBlank()) delay(300)
                value = query.trim()
            }
            val filter = PlaylistFilter(applied, sort)
            val tracks = remember(id, filter) { collections.entries(id, filter) }
            val playable by remember(id, applied) { collections.hasPlayableTracks(id, applied) }
                .collectAsStateWithLifecycle(false)
            PlaylistScreen(
                id,
                header,
                tracks,
                query,
                filter,
                canPlay = state.hasPermission && playable,
                onQuery = { query = it },
                onSort = { sort = it },
                onPlay = { player.playPlaylist(id, it, filter = filter) },
                onPlayAll = { player.playPlaylist(id, shuffle = it, filter = filter) },
                onEntryMenu = { item ->
                    onPlaylistTrackMenu(PlaylistMenuContext(id, item, filter, header.playlist?.trackCount ?: 0))
                },
                onRename = { collections.rename(id, it) },
                onDelete = { collections.delete(id) { nav.popBackStack() } },
                onAddTracks = {
                    collections.updateAddTracksQuery("")
                    nav.navigate("playlist/$id/add-tracks") { launchSingleTop = true }
                },
                onApplyCover = { collections.applyCover(id, it) },
                onRemoveCover = { collections.removeCover(id) },
                coverBusy = coverBusy,
                selection = selection,
                collections = collections,
                transfer = playlistImport,
            )
        }
        composable(
            "playlist/{id}/add-tracks",
            arguments = listOf(navArgument("id") { type = NavType.StringType }),
        ) { entry ->
            val id = requireNotNull(entry.arguments?.getString("id"))
            val header by
                remember(id) { collections.playlist(id) }
                    .collectAsStateWithLifecycle(PlaylistUiState())
            val query by collections.addTracksQuery.collectAsStateWithLifecycle()
            val filter by collections.addTracksFilter.collectAsStateWithLifecycle()
            val candidates = remember(filter) { collections.addTrackCandidates(filter) }
            PlaylistTrackPickerScreen(
                id,
                header,
                state,
                query,
                filter,
                candidates,
                selection,
                collections,
                entry.id,
                collections::updateAddTracksQuery,
                onPermission,
                onAndroidSettings,
                library::refresh,
            ) {
                nav.popBackStack()
            }
        }
        composable(
            "now-playing",
            enterTransition = { slideInVertically(tween(220)) { it / 5 } + fadeIn(tween(180)) },
            exitTransition = { fadeOut(tween(140)) },
            popExitTransition = { slideOutVertically(tween(220)) { it / 5 } + fadeOut(tween(180)) },
        ) {
            NowPlayingScreen(
                playback,
                player.controller,
                currentTrack,
                { onTrackMenu(it, null, playback.current?.occurrenceId) },
                onFavourite = { collections.favourite(it.id, !it.isFavourite) },
                // A second tap or swipe during the exit animation must not close the next screen too.
                onBack = { if (nav.currentDestination?.route == "now-playing") nav.popBackStack() },
                onArtist = ::artist,
                credits = player.credits,
                tint = artworkTint,
                onLyrics = { nav.navigate("lyrics") { launchSingleTop = true } },
                onSound = { nav.navigate("sound") { launchSingleTop = true } },
            ) {
                nav.navigate("queue") { launchSingleTop = true }
            }
        }
        composable("lyrics") {
            LyricsScreen(
                state = playback,
                lyrics = lyrics,
                onBack = { nav.popBackStack() },
                onSeek = player.controller::seekTo,
            )
        }
        composable("queue") {
            QueueScreen(
                playback,
                player.controller,
                collections = collections,
                autoplay = state.preferences.autoplay,
                onAutoplay = library::autoplay,
                onBack = { nav.popBackStack() },
                onMenu = { item ->
                    player.trackMenu(item.id) { onTrackMenu(it, null, item.occurrenceId) }
                },
            )
        }
    }
}
