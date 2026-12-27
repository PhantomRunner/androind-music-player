package dev.violet.music.core.data

import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.model.DailyMix
import dev.violet.music.core.model.DailyMixKind
import dev.violet.music.core.model.HistoryPeriod
import dev.violet.music.core.model.MIX_SIZE
import dev.violet.music.core.model.interleave
import dev.violet.music.core.model.mixSeed
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest

private const val ARTIST_MIXES = 3
private const val MIN_MIX_SIZE = 5
private const val FORGOTTEN_DAYS = 60L

/** Mixes are built only from history before today, so they stay the same until midnight. */
class DailyMixRepository @Inject constructor(database: MusicDatabase, clock: CalendarClock) {
    private val dao = database.mixDao()

    @OptIn(ExperimentalCoroutinesApi::class)
    val today: Flow<List<DailyMix>> =
        combine(clock.changes.map { LocalDate.now() }, dao.playableCount(), ::Pair)
            .distinctUntilChanged()
            .mapLatest { (date, _) -> forDate(date) }

    suspend fun forDate(date: LocalDate = LocalDate.now(), zone: ZoneId = ZoneId.systemDefault()): List<DailyMix> {
        val start = date.atStartOfDay(zone)
        val until = start.toInstant().toEpochMilli()
        val recent = HistoryPeriod.QUARTER.start(start.toInstant(), zone)
        val old = start.minusDays(FORGOTTEN_DAYS).toInstant().toEpochMilli()
        val seed = mixSeed(date)
        return buildList {
            add(DailyMix(DailyMixKind.FAMILIAR, dao.familiar(recent, until, seed, MIX_SIZE)))
            for (artist in dao.topArtists(recent, until, ARTIST_MIXES)) {
                val own = dao.byArtist(artist.id, seed, MIX_SIZE)
                val near = dao.nearArtist(artist.id, seed, MIX_SIZE)
                add(DailyMix(DailyMixKind.ARTIST, interleave(own, near), artist))
            }
            add(DailyMix(DailyMixKind.DISCOVER, dao.unheard(until, seed, MIX_SIZE)))
            add(DailyMix(DailyMixKind.REDISCOVER, dao.forgotten(old, until, seed, MIX_SIZE)))
        }.filter { it.ids.size >= MIN_MIX_SIZE }
    }
}
