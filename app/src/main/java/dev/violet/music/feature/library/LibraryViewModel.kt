package dev.violet.music.feature.library

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.violet.music.core.data.*
import dev.violet.music.core.media.ScanStatus
import dev.violet.music.core.model.*
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

data class LibraryUiState(
    val stats: LibraryStats = LibraryStats(),
    val recentTracks: List<Track> = emptyList(),
    val lastScan: Long? = null,
    val scanStatus: ScanStatus = ScanStatus.Idle,
    val hasPermission: Boolean = false,
    val loading: Boolean = true,
    val catalogueError: Boolean = false,
    val recentSort: Boolean = false,
    val libraryQuery: String = "",
    val libraryFilter: TrackFilter = TrackFilter(),
    val category: LibraryCategory = LibraryCategory.ALL,
    val preferences: LibraryPreferences = LibraryPreferences(),
)

@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class LibraryViewModel
@Inject
constructor(
    private val repository: LibraryRepository,
    private val collections: CollectionRepository,
    private val settings: SettingsRepository,
    private val saved: SavedStateHandle,
    private val clock: CalendarClock,
    private val artistRepository: ArtistRepository,
    private val libraryPins: LibraryPinsRepository,
    private val discovery: DiscoveryRepository,
) : ViewModel() {
    private val mutablePreferenceErrors = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val preferenceErrors = mutablePreferenceErrors.asSharedFlow()
    val pins = libraryPins.pins
        .catch {
            mutablePreferenceErrors.tryEmit(Unit)
            emit(LibraryPins())
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryPins())

    private fun <T> Flow<List<T>>.options() = catch {
        mutablePreferenceErrors.tryEmit(Unit)
        emit(emptyList())
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val folders = discovery.folders.options()
    val genres = discovery.genres.options()
    val artistOptions = discovery.artists.options()
    val smartLists = discovery.playlists.options()
    val calendar = clock.changes
    fun smartPreview(rule: SmartPlaylist) = clock.changes.flatMapLatest {
        repository.preview(rule.filter().copy(limit = 5))
    }
    fun saveSmart(rule: SmartPlaylist, saved: () -> Unit) = updatePreference {
        discovery.save(rule)
        saved()
    }
    fun pinSmart(rule: SmartPlaylist) = updatePreference { discovery.pin(rule.id, !rule.pinned) }
    fun removeSmart(id: String) = updatePreference { discovery.delete(id) }

    fun pin(id: String, pinned: Boolean) = updatePreference { libraryPins.setPinned(id, pinned) }

    private fun updatePreference(action: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                action()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                mutablePreferenceErrors.tryEmit(Unit)
            }
        }
    }

    private val permission = MutableStateFlow(false)
    private var checkedOnEntry = false
    private val libraryQuery = saved.getStateFlow("library.query", "")
    private val appliedQuery = libraryQuery.map(String::trim).distinctUntilChanged().debounce {
        if (it.isEmpty()) 0L else 300L
    }
    private val category = saved.getStateFlow("library.category", LibraryCategory.ALL.name)
    val preferences =
        combine(settings.preferences, clock.changes) { prefs, _ -> prefs }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryPreferences())
    private val catalogue =
        combine(
                repository.observeStats(),
                repository.observeRecentlyAdded(),
                repository.observeLastScan(),
                repository.scanStatus,
            ) { stats, recent, lastScan, scan ->
                LibraryUiState(stats, recent, lastScan, scan, loading = false)
            }
            .catch { emit(LibraryUiState(loading = false, catalogueError = true)) }
    private val browse =
        combine(preferences, libraryQuery, appliedQuery, category, clock.changes) {
                prefs, text, applied, section, now ->
            val sort = prefs.trackSort()
            LibraryUiState(
                recentSort = sort == TrackSort.NEWEST,
                libraryQuery = text,
                libraryFilter = TrackFilter(query = applied, sort = sort, periodStart = prefs.period.start(Instant.ofEpochMilli(now))),
                category = LibraryCategory.valueOf(section),
                preferences = prefs,
            )
        }
    val uiState =
        combine(catalogue, permission, browse) { state, granted, filters ->
            state.copy(
                hasPermission = granted,
                recentSort = filters.recentSort,
                libraryQuery = filters.libraryQuery,
                libraryFilter = filters.libraryFilter,
                category = filters.category,
                preferences = filters.preferences,
            )
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryUiState())

    private val trackPage = CurrentPage(viewModelScope, repository::tracks)
    private val albumPage = CurrentPage(viewModelScope) { (query, sort): Pair<String, SummarySort> ->
        repository.albums(query, sort)
    }
    private val artistPage = CurrentPage(viewModelScope) { (query, sort): Pair<String, SummarySort> ->
        repository.artists(query, sort)
    }
    private val playlistPage = CurrentPage(viewModelScope) { (query, sort): Pair<String, SummarySort> ->
        collections.filteredPlaylists(query, sort)
    }

    fun tracks(filter: TrackFilter) = trackPage.load(filter)

    fun albums(query: String, sort: SummarySort) = albumPage.load(query to sort)

    fun artists(query: String, sort: SummarySort) = artistPage.load(query to sort)

    fun playlists(query: String, sort: SummarySort) = playlistPage.load(query to sort)

    fun updateLibraryQuery(value: String) {
        saved["library.query"] = value
    }

    fun category(value: LibraryCategory) {
        saved["library.category"] = value.name
    }

    fun sortByRecent(value: Boolean) =
        sort(LibraryCategory.TRACKS, if (value) TrackSort.NEWEST.name else TrackSort.TITLE_ASC.name)

    fun sort(category: LibraryCategory, value: String) {
        updatePreference { settings.sort(category, value) }
    }

    fun mode(category: LibraryCategory, value: DisplayMode) {
        updatePreference { settings.mode(category, value) }
    }

    fun period(value: HistoryPeriod) {
        updatePreference { settings.period(value) }
    }

    fun collectionFilter(kind: String): TrackFilter =
        when (kind) {
            "quick" ->
                TrackFilter(
                    sort = TrackSort.MOST_PLAYED,
                    qualifiedOnly = true,
                    periodStart = preferences.value.period.start(),
                )
            "most" ->
                TrackFilter(
                    sort = TrackSort.MOST_PLAYED,
                    qualifiedOnly = true,
                    periodStart = preferences.value.period.start(),
                    limit = 50,
                )
            "recent" -> TrackFilter(sort = TrackSort.RECENTLY_PLAYED, qualifiedOnly = true)
            "added" -> TrackFilter(sort = TrackSort.NEWEST)
            else -> TrackFilter(favouritesOnly = true)
        }

    fun collectionTracks(kind: String) =
        combine(preferences, clock.changes) { _, _ -> collectionFilter(kind) }
            .flatMapLatest(repository::tracks)
            .cachedIn(viewModelScope)

    fun permissionChecked(granted: Boolean) {
        val shouldScan = granted && (!checkedOnEntry || !permission.value)
        checkedOnEntry = true
        permission.value = granted
        if (shouldScan) refresh()
    }

    fun refresh() {
        if (permission.value) viewModelScope.launch { repository.refresh() }
    }

    suspend fun reconcileMediaChange() {
        repository.scanStatus.first { it !is ScanStatus.Running }
        if (permission.value) repository.refresh()
    }

    fun autoplay(enabled: Boolean) = updatePreference { settings.autoplay(enabled) }

    fun normalizeLoudness(enabled: Boolean) =
        updatePreference { settings.normalizeLoudness(enabled) }

    fun setSoftTransitionsEnabled(enabled: Boolean) =
        updatePreference { settings.setSoftTransitionsEnabled(enabled) }

    fun theme(value: AppTheme) = updatePreference { settings.theme(value) }

    fun albumTracks(key: String) = repository.tracks(TrackFilter(albumKey = key))

    fun artistTracks(id: String) = repository.tracks(TrackFilter(artistId = id))

    fun artistAlbums(id: String) = repository.albums(artistId = id)

    fun artistName(id: String) = artistRepository.name(id)
}

/** Keep the currently displayed page cache across navigation while discarding superseded queries. */
private class CurrentPage<Key, Value : Any>(
    private val scope: CoroutineScope,
    private val query: (Key) -> Flow<PagingData<Value>>,
) {
    private var cached: Pair<Key, Flow<PagingData<Value>>>? = null
    private var pageScope: CoroutineScope? = null

    fun load(key: Key): Flow<PagingData<Value>> {
        cached?.let { if (it.first == key) return it.second }
        pageScope?.cancel()
        val nextScope = CoroutineScope(scope.coroutineContext + SupervisorJob(scope.coroutineContext[Job]))
        pageScope = nextScope
        return query(key).cachedIn(nextScope).also { cached = key to it }
    }
}
