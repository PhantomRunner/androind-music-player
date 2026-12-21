package dev.violet.music.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dev.violet.music.core.data.CalendarClock
import dev.violet.music.core.data.CollectionRepository
import dev.violet.music.core.data.LibraryRepository
import dev.violet.music.core.data.SettingsRepository
import dev.violet.music.core.model.*
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*

data class HomeUiState(
    val loading: Boolean = true,
    val error: Boolean = false,
    val period: HistoryPeriod = HistoryPeriod.MONTH,
    val quickPicks: List<Track> = emptyList(),
    val recentlyPlayed: List<Track> = emptyList(),
    val recentlyAdded: List<Track> = emptyList(),
    val playlists: List<PlaylistSummary> = emptyList(),
    val mixes: List<HomeMix> = emptyList(),
)

enum class HomeMixKind { FAMILIAR, REDISCOVER }

data class HomeMix(val kind: HomeMixKind, val ids: List<String>)

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class)
class HomeViewModel
@Inject
constructor(
    library: LibraryRepository,
    collections: CollectionRepository,
    settings: SettingsRepository,
    clock: CalendarClock,
) : ViewModel() {
    val uiState =
        combine(settings.preferences, clock.changes) { prefs, _ -> prefs.period }
            .flatMapLatest { period ->
                combine(
                    library.preview(
                        TrackFilter(
                            sort = TrackSort.MOST_PLAYED,
                            periodStart = period.start(),
                            qualifiedOnly = true,
                            limit = 8,
                        )
                    ),
                    library.preview(
                        TrackFilter(
                            sort = TrackSort.RECENTLY_PLAYED,
                            qualifiedOnly = true,
                            limit = 8,
                        )
                    ),
                    library.preview(TrackFilter(sort = TrackSort.NEWEST, limit = 8)),
                    collections.recentPlaylists(),
                    library.preview(TrackFilter(favouritesOnly = true, limit = 16)),
                ) { quick, recent, added, playlists, favourites ->
                    fun candidates(vararg sections: List<Track>) =
                        sections.flatMap { it }.filter { it.availability == "LOCAL" }
                            .map { it.id }.distinct()
                    val familiar = candidates(favourites, quick, recent, added)
                    val rediscover = candidates(added, recent.asReversed(), quick.asReversed())
                    val mixes = buildList {
                        if (familiar.isNotEmpty()) add(HomeMix(HomeMixKind.FAMILIAR, familiar))
                        if (recent.isNotEmpty() && rediscover.isNotEmpty() && rediscover != familiar)
                            add(HomeMix(HomeMixKind.REDISCOVER, rediscover))
                    }
                    HomeUiState(false, false, period, quick, recent, added, playlists, mixes)
                }
            }
            .catch { emit(HomeUiState(loading = false, error = true)) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HomeUiState())

}
