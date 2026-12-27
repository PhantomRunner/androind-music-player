package dev.violet.music.core.model

import java.time.LocalDate

enum class DailyMixKind { FAMILIAR, ARTIST, DISCOVER, REDISCOVER }

data class DailyMix(
    val kind: DailyMixKind,
    val ids: List<String>,
    val artist: RankedListening? = null,
) {
    /** Stable for the whole day, so a car display can request the same mix again. */
    val key get() = kind.name + artist?.let { ":${it.id}" }.orEmpty()
}

internal const val MIX_SIZE = 30

/** Multiplier for the pseudo-random order. It changes daily and never repeats a zero step. */
internal fun mixSeed(date: LocalDate): Long = Math.floorMod(date.toEpochDay() * 7_919L, 999_982L) + 1

/** Alternate both lists so that a mix does not begin with a block from one artist. */
internal fun interleave(first: List<String>, second: List<String>, limit: Int = MIX_SIZE): List<String> =
    (0 until maxOf(first.size, second.size))
        .flatMap { listOfNotNull(first.getOrNull(it), second.getOrNull(it)) }
        .distinct()
        .take(limit)
