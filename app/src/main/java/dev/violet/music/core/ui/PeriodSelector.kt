package dev.violet.music.core.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.violet.music.R
import dev.violet.music.core.model.HistoryPeriod

fun HistoryPeriod.label() =
    when (this) {
        HistoryPeriod.WEEK -> R.string.period_week
        HistoryPeriod.MONTH -> R.string.period_month
        HistoryPeriod.QUARTER -> R.string.period_quarter
        HistoryPeriod.ALL -> R.string.period_all
    }

@Composable
fun PeriodSelector(selected: HistoryPeriod, onSelect: (HistoryPeriod) -> Unit) =
    PeriodSelector(selected, true, onSelect)

@Composable
fun PeriodSelector(selected: HistoryPeriod, includeAll: Boolean, onSelect: (HistoryPeriod) -> Unit) {
    Row(
        Modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (value in HistoryPeriod.entries) if (includeAll || value != HistoryPeriod.ALL) PeriodChip(value, selected, onSelect)
    }
}

/** Every period at once, on as many lines as it takes. */
@Composable
fun PeriodPicker(selected: HistoryPeriod, modifier: Modifier = Modifier, onSelect: (HistoryPeriod) -> Unit) {
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (value in HistoryPeriod.entries) PeriodChip(value, selected, onSelect)
    }
}

@Composable
private fun PeriodChip(value: HistoryPeriod, selected: HistoryPeriod, onSelect: (HistoryPeriod) -> Unit) {
    FilterChip(
        selected == value,
        { onSelect(value) },
        label = { Text(stringResource(value.label())) },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}
