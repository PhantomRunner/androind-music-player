package dev.violet.music.core.ui

import android.net.Uri
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import dev.violet.music.R
import dev.violet.music.core.model.*
import dev.violet.music.feature.collection.CollectionViewModel
import dev.violet.music.feature.library.*
import dev.violet.music.feature.player.PlayerViewModel
import dev.violet.music.feature.selection.SelectionViewModel
import java.util.UUID

// Prefix the two encoded arguments so that a volume root and the unknown genre are valid destinations.
internal fun NavHostController.browse(section: String, key: String = "", path: String = "") {
    // Every path uses the same destination pattern. A single-top navigation would discard the parent.
    navigate("browse/$section/v${Uri.encode(key)}/v${Uri.encode(path)}")
}

@Composable
internal fun DiscoveryNavigation(
    section: String, key: String, path: String, nav: NavHostController, library: LibraryViewModel,
    player: PlayerViewModel, selection: SelectionViewModel, collections: CollectionViewModel,
    permission: () -> Unit, settings: () -> Unit, menu: (Track, TrackFilter?, String?) -> Unit,
) {
    val state by library.uiState.collectAsStateWithLifecycle()
    fun open(folder: Folder) = nav.browse("folder", folder.volume, folder.path)
    val index = BrowseSection.entries.find { it.name == section }
    if (index != null) {
        DiscoveryScreen(index, library, state, permission, settings, ::open,
            { nav.browse("genre", it.key, it.label.orEmpty()) },
            { nav.browse("smart", it) }, { nav.browse("rules", it) })
        return
    }
    val lists by library.smartLists.collectAsStateWithLifecycle()
    val rule = lists.find { it.id == key }
    if (section == "rules") {
        val creating = key == "new"
        val id = rememberSaveable { UUID.randomUUID().toString() }
        val initial = if (creating) SmartPlaylist(id) else rule ?: return
        SmartPlaylistEditor(initial, creating, library) { nav.popBackStack() }
        return
    }
    val title: String
    val filter: TrackFilter
    var children = emptyList<Folder>()
    var folderCount: Int? = null
    when (section) {
        "folder" -> {
            val folders by library.folders.collectAsStateWithLifecycle()
            children = remember(folders, key, path) {
                folders.filter { it.volume == key && it.path != path && it.path.startsWith(path) &&
                    '/' !in it.path.removePrefix(path).trimEnd('/') }
            }
            folderCount = folders.find { it.volume == key && it.path == path }?.count
            title = folderName(key, path)
            filter = TrackFilter(folderVolume = key, folderPath = path, localOnly = true)
        }
        "genre" -> {
            title = path.ifEmpty { stringResource(R.string.no_genre) }
            filter = TrackFilter(genreKey = key, localOnly = true)
        }
        else -> {
            if (rule == null) {
                Text(stringResource(R.string.smart_missing))
                return
            }
            val date by library.calendar.collectAsStateWithLifecycle(0L)
            title = rule.name
            filter = remember(rule, date) { rule.filter() }
        }
    }
    CollectionScreen(
        title, state, remember(filter) { library.tracks(filter) }, permission, settings, library::refresh,
        onPlay = { player.play(it.id, filter) },
        onPlayAll = { player.play(null, filter, it) },
        onMenu = { menu(it, filter, null) },
        selection = selection, collections = collections, selectionSource = SelectionSource("browse:$section:$key:$path", filter),
        subtitle = when (section) {
            "smart" -> stringResource(R.string.smart_lists)
            "folder" -> folderCount?.let { trackCountLabel(it) }
            else -> null
        },
        extraContent = { folderRows(children, ::open) },
    )
}
