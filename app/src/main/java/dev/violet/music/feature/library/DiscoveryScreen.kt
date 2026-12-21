package dev.violet.music.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.violet.music.R
import dev.violet.music.core.model.*
import dev.violet.music.core.ui.*

enum class BrowseSection(val title: Int) {
    FOLDERS(R.string.folders), GENRES(R.string.genres), SMART(R.string.smart_lists)
}

@Composable
internal fun folderName(volume: String, path: String, full: Boolean = false): String {
    val storage = if (volume == "external_primary" || volume == "external")
        stringResource(R.string.storage_device) else volume
    return when {
        path.isEmpty() -> storage
        full -> "$storage / " + path.trimEnd('/')
        else -> path.trimEnd('/').substringAfterLast('/')
    }
}

@Composable
fun DiscoveryScreen(
    section: BrowseSection,
    library: LibraryViewModel,
    state: LibraryUiState,
    onPermission: () -> Unit,
    onSettings: () -> Unit,
    onFolder: (Folder) -> Unit,
    onGenre: (Genre) -> Unit,
    onSmart: (String) -> Unit,
    onEdit: (String) -> Unit,
) {
    val folders = if (section == BrowseSection.FOLDERS) library.folders.collectAsStateWithLifecycle().value else emptyList()
    val genres = if (section == BrowseSection.GENRES) library.genres.collectAsStateWithLifecycle().value else emptyList()
    val lists = if (section == BrowseSection.SMART) library.smartLists.collectAsStateWithLifecycle().value else emptyList()
    var deleting by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val key = catalogueSearchKey(query)
    val noGenre = stringResource(R.string.no_genre)
    val matches = remember(key, genres, noGenre) {
        if (key.isBlank()) genres else genres.filter { catalogueSearchKey(it.label ?: noGenre).contains(key) }
    }
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { SectionTitle(stringResource(section.title)) }
        libraryNotices(state, onPermission, onSettings, library::refresh)
        when (section) {
            BrowseSection.FOLDERS -> folderRows(folders.filter { it.path.isEmpty() }, onFolder)
            BrowseSection.GENRES -> {
                item { CatalogueSearchField(query, { query = it }, stringResource(R.string.smart_genre)) }
                items(matches, key = { it.key }) { genre ->
                    BrowseRow(genre.label ?: noGenre, trackCountLabel(genre.count), { onGenre(genre) })
                }
                if (matches.isEmpty() && genres.isNotEmpty()) item { Text(stringResource(R.string.search_empty)) }
            }
            BrowseSection.SMART -> {
                item { Text(stringResource(R.string.smart_list_intro), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                item { Button(colors = dev.violet.music.core.ui.theme.actionButtonColors(), onClick = { onEdit("new") }) { Text(stringResource(R.string.smart_new)) } }
                items(lists, key = { it.id }) { rule ->
                    BrowseRow(rule.name, stringResource(rule.sort.label()), { onSmart(rule.id) }) {
                        IconButton({ library.pinSmart(rule) }) {
                            Icon(VioletIcons.Pin,
                                stringResource(if (rule.pinned) R.string.unpin_collection else R.string.pin_collection, rule.name),
                                tint = if (rule.pinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Box {
                            var menu by remember { mutableStateOf(false) }
                            IconButton({ menu = true }) { Icon(PlaybackIcons.More, stringResource(R.string.smart_edit)) }
                            DropdownMenu(menu, { menu = false }) {
                                DropdownMenuItem({ Text(stringResource(R.string.smart_edit)) }, { menu = false; onEdit(rule.id) })
                                DropdownMenuItem({ Text(stringResource(R.string.delete)) }, { menu = false; deleting = rule.id })
                            }
                        }
                    }
                }
            }
        }
        if (section != BrowseSection.SMART && state.hasPermission && state.stats.trackCount == 0)
            item { Text(stringResource(R.string.empty_description)) }
    }
    deleting?.let { id ->
        AlertDialog(onDismissRequest = { deleting = null },
            text = { Text(stringResource(R.string.smart_remove)) },
            confirmButton = { TextButton({ library.removeSmart(id); deleting = null }) { Text(stringResource(R.string.delete)) } },
            dismissButton = { TextButton({ deleting = null }) { Text(stringResource(R.string.cancel)) } })
    }
}

internal fun LazyListScope.folderRows(folders: List<Folder>, open: (Folder) -> Unit) {
    items(folders, key = { "folder:${it.volume}/${it.path}" }) { folder ->
        BrowseRow(folderName(folder.volume, folder.path), trackCountLabel(folder.count), { open(folder) })
    }
}

@Composable
internal fun BrowseRow(
    title: String, subtitle: String, onClick: () -> Unit, actions: @Composable RowScope.() -> Unit = {},
) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            actions()
        }
    }
}
