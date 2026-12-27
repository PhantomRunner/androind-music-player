package dev.violet.music.feature.stats

import android.content.Context
import dev.violet.music.R
import dev.violet.music.core.model.RankedListening
import dev.violet.music.core.ui.formatDuration
import dev.violet.music.core.ui.label

private const val RECAP_LINES = 5

/** Plain text for the system share sheet. Nothing leaves the device unless the listener sends it. */
internal fun listeningRecap(context: Context, state: StatsUiState): String {
    fun section(title: Int, rows: List<RankedListening>) =
        if (rows.isEmpty()) emptyList()
        else listOf("", context.getString(title)) +
            rows.take(RECAP_LINES).mapIndexed { index, row -> "${index + 1}. ${row.name}" }
    val stats = state.stats
    return buildList {
        add("${context.getString(R.string.app_name)} · ${context.getString(state.period.label())}")
        add(context.getString(R.string.total_plays, stats.totals.plays))
        add(context.getString(R.string.total_listening, formatDuration(stats.totals.listenedMs)))
        addAll(section(R.string.top_artists, stats.artists))
        addAll(section(R.string.most_played_tracks, stats.tracks))
        addAll(section(R.string.top_albums, stats.albums))
    }.joinToString("\n")
}
