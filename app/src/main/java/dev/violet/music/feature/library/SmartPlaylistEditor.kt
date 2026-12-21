package dev.violet.music.feature.library

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.violet.music.R
import dev.violet.music.core.model.*
import dev.violet.music.core.ui.*
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class Picker { GENRE, FOLDER, ARTIST, HISTORY, SORT }

@Composable
fun SmartPlaylistEditor(initial: SmartPlaylist, creating: Boolean, library: LibraryViewModel, onDone: () -> Unit) {
    var rule by rememberSaveable(initial.id) { mutableStateOf(initial) }
    var picker by rememberSaveable { mutableStateOf<Picker?>(null) }
    var saving by remember { mutableStateOf(false) }
    LaunchedEffect(library) { library.preferenceErrors.collect { saving = false } }
    val genres by library.genres.collectAsStateWithLifecycle()
    val artists by library.artistOptions.collectAsStateWithLifecycle()
    val noGenre = stringResource(R.string.no_genre)
    val any = stringResource(R.string.smart_any)
    val genre = rule.genreKey?.let { key -> genres.find { it.key == key }?.label ?: key.ifEmpty { noGenre } }
    val artist = rule.artistKey?.let { key -> artists.find { it.key == key }?.label ?: key }
    val folder = rule.volume?.let { folderName(it, rule.folder.orEmpty(), true) }
    val history = ListeningFilter.entries.map { stringResource(it.label()) }
    val sort = TrackSort.entries.map { stringResource(it.label()) }
    val criteria = rule.copy(name = "")
    val preview by remember(criteria) { library.smartPreview(criteria).catch { emit(emptyList()) } }
        .collectAsStateWithLifecycle(initialValue = null)
    LazyColumn(contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { SectionTitle(stringResource(if (creating) R.string.smart_new else R.string.smart_edit)) }
        item {
            OutlinedTextField(rule.name, { rule = rule.copy(name = it.take(120)) }, Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.smart_name)) }, singleLine = true)
        }
        item { BrowseRow(stringResource(R.string.smart_genre), genre ?: any, { picker = Picker.GENRE }) }
        item { BrowseRow(stringResource(R.string.smart_folder), folder ?: any, { picker = Picker.FOLDER }) }
        item { BrowseRow(stringResource(R.string.smart_artist), artist ?: any, { picker = Picker.ARTIST }) }
        item {
            FilterChip(rule.favourites, { rule = rule.copy(favourites = !rule.favourites) },
                label = { Text(stringResource(R.string.smart_favourites)) }, modifier = Modifier.heightIn(min = 48.dp))
        }
        item { BrowseRow(stringResource(R.string.smart_history), history[rule.listening.ordinal], { picker = Picker.HISTORY }) }
        item {
            Text(stringResource(R.string.smart_period), style = MaterialTheme.typography.labelLarge)
            PeriodSelector(rule.period, includeAll = rule.listening != ListeningFilter.FORGOTTEN) {
                rule = rule.copy(period = it)
            }
        }
        item { BrowseRow(stringResource(R.string.sort), sort[rule.sort.ordinal], { picker = Picker.SORT }) }
        item {
            Button(colors = dev.violet.music.core.ui.theme.actionButtonColors(), onClick = { saving = true; library.saveSmart(rule, onDone) },
                enabled = !saving && rule.valid(), modifier = Modifier.fillMaxWidth()) { Text(stringResource(R.string.save)) }
            SectionTitle(stringResource(R.string.smart_preview))
            if (preview?.isEmpty() == true) Text(stringResource(R.string.smart_missing))
        }
        items(preview.orEmpty(), key = { it.id }) { TrackRow(it) }
    }
    when (picker) {
        Picker.GENRE -> PickOption(genres, { it.label ?: noGenre }, { picker = null }) { rule = rule.copy(genreKey = it?.key) }
        Picker.ARTIST -> PickOption(artists, { it.label }, { picker = null }) { rule = rule.copy(artistKey = it?.key) }
        Picker.FOLDER -> {
            val folders by library.folders.collectAsStateWithLifecycle()
            val device = stringResource(R.string.storage_device)
            PickOption(folders, {
                val root = if (it.volume == "external_primary" || it.volume == "external") device else it.volume
                "$root / ${it.path.trimEnd('/')}"
            }, { picker = null }) { rule = rule.copy(volume = it?.volume, folder = it?.path) }
        }
        Picker.HISTORY -> PickOption(ListeningFilter.entries, { history[it.ordinal] }, { picker = null }, false) {
            val selected = it ?: return@PickOption
            val period = if (selected == ListeningFilter.FORGOTTEN && rule.period == HistoryPeriod.ALL)
                HistoryPeriod.MONTH else rule.period
            rule = rule.copy(listening = selected, period = period)
        }
        Picker.SORT -> PickOption(TrackSort.entries, { sort[it.ordinal] }, { picker = null }, false) {
            rule = rule.copy(sort = it ?: TrackSort.TITLE_ASC)
        }
        null -> Unit
    }
}

private fun ListeningFilter.label() = when (this) {
    ListeningFilter.ANY -> R.string.smart_any
    ListeningFilter.PLAYED -> R.string.smart_played
    ListeningFilter.UNPLAYED -> R.string.smart_unplayed
    ListeningFilter.FORGOTTEN -> R.string.smart_forgotten
}

@Composable
private fun <T> PickOption(
    options: List<T>, label: (T) -> String, close: () -> Unit, clearable: Boolean = true, select: (T?) -> Unit,
) {
    var query by rememberSaveable { mutableStateOf("") }
    val key = catalogueSearchKey(query)
    val results by produceState(options, key, options) {
        value = if (key.isEmpty()) options else withContext(Dispatchers.Default) {
            options.filter { catalogueSearchKey(label(it)).contains(key) }
        }
    }
    AlertDialog(
        onDismissRequest = close,
        text = {
            Column {
                if (clearable) CatalogueSearchField(query, { query = it }, stringResource(R.string.smart_pick))
                LazyColumn(Modifier.heightIn(max = 360.dp)) {
                    items(results) { option ->
                        Text(label(option), Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .clickable { select(option); close() }.padding(vertical = 14.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
        dismissButton = { if (clearable) TextButton({ select(null); close() }) { Text(stringResource(R.string.smart_clear)) } },
    )
}
