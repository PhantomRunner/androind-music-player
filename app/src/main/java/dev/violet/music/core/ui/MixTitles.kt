package dev.violet.music.core.ui

import android.content.Context
import dev.violet.music.R
import dev.violet.music.core.model.DailyMix
import dev.violet.music.core.model.DailyMixKind

/** Shared by the home screen and the media browser, which has no composition. */
fun DailyMix.title(context: Context): String = when (kind) {
    DailyMixKind.FAMILIAR -> context.getString(R.string.local_mix_familiar)
    DailyMixKind.ARTIST -> context.getString(R.string.local_mix_artist, artist?.name.orEmpty())
    DailyMixKind.DISCOVER -> context.getString(R.string.local_mix_discover)
    DailyMixKind.REDISCOVER -> context.getString(R.string.local_mix_rediscover)
}
