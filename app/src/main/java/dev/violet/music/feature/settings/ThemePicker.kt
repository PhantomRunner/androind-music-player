package dev.violet.music.feature.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.violet.music.R
import dev.violet.music.core.model.AppTheme
import dev.violet.music.core.ui.theme.appPalette

internal fun AppTheme.label() = when (this) {
    AppTheme.CRIMSON -> R.string.theme_crimson
    AppTheme.MIDNIGHT_VIOLET -> R.string.theme_midnight_violet
    AppTheme.COPPER_DUSK -> R.string.theme_copper_dusk
    AppTheme.OCEAN -> R.string.theme_ocean
    AppTheme.FOREST -> R.string.theme_forest
    AppTheme.ROSE -> R.string.theme_rose
    AppTheme.BLACK -> R.string.theme_black
}

@Composable
internal fun ThemePicker(selected: AppTheme, onSelect: (AppTheme) -> Unit) {
    Column(Modifier.selectableGroup()) {
        for (theme in AppTheme.entries) {
            val palette = appPalette(theme)
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                    .selectable(selected = selected == theme, role = Role.RadioButton) { onSelect(theme) }
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                RadioButton(selected = selected == theme, onClick = null)
                Text(stringResource(theme.label()), Modifier.weight(1f))
                Box(Modifier.size(18.dp).background(palette.primary, CircleShape))
                Box(Modifier.size(18.dp).background(palette.surfaceVariant, CircleShape))
            }
        }
    }
}
