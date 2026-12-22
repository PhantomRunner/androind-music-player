package dev.violet.music.core.ui

import androidx.compose.ui.graphics.luminance
import dev.violet.music.core.model.AppTheme
import dev.violet.music.core.ui.theme.appPalette
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    @Test
    fun crimsonIsDefaultAndTextAndLinksRemainReadable() {
        val theme = dev.violet.music.core.model.LibraryPreferences().theme
        org.junit.Assert.assertEquals(AppTheme.CRIMSON, theme)
        val crimson = appPalette(theme)
        org.junit.Assert.assertEquals(androidx.compose.ui.graphics.Color(0xFF090402), crimson.background)
        org.junit.Assert.assertEquals(androidx.compose.ui.graphics.Color(0xFF940217), crimson.primaryContainer)
        for ((foreground, background) in listOf(
            crimson.onBackground to crimson.background,
            crimson.onSurfaceVariant to crimson.surface,
            crimson.onSurfaceVariant to crimson.surfaceVariant,
            crimson.primary to crimson.surfaceVariant,
            crimson.onPrimaryContainer to crimson.primaryContainer,
        )) {
            val (low, high) = listOf(foreground.luminance(), background.luminance()).sorted()
            assertTrue((high + 0.05f) / (low + 0.05f) >= 4.5f)
        }
    }

    @Test
    fun copperDuskIsDistinctAndPrimaryTextPairsAreReadable() {
        val dark = appPalette(AppTheme.COPPER_DUSK)
        val violet = appPalette(AppTheme.MIDNIGHT_VIOLET)
        assertNotEquals(violet.primary, dark.primary)
        assertNotEquals(violet.background, dark.background)
        val pairs = listOf(
            dark.onBackground to dark.background,
            dark.onSurface to dark.surface,
            dark.onSurfaceVariant to dark.surfaceVariant,
            dark.onPrimary to dark.primary,
            dark.onSecondary to dark.secondary,
            dark.onError to dark.error,
            dark.onPrimaryContainer to dark.primaryContainer,
            violet.onPrimaryContainer to violet.primaryContainer,
        )
        for ((foreground, background) in pairs) {
            val levels = listOf(foreground.luminance(), background.luminance()).sorted()
            assertTrue((levels[1] + 0.05f) / (levels[0] + 0.05f) >= 4.5f)
        }
    }
}
