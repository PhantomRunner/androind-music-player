package dev.violet.music.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import dev.violet.music.R

@Composable
fun trackCountLabel(count: Int): String = pluralStringResource(R.plurals.track_count, count, count)
