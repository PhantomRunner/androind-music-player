package dev.violet.music.core.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import dev.violet.music.BuildConfig
import dev.violet.music.core.model.AppTheme
import dev.violet.music.core.ui.theme.appPalette
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeContrastTest {
    @Test
    fun eachEditionStartsWithItsOwnTheme() {
        val expected = if (BuildConfig.FLAVOR == "observer") AppTheme.CRIMSON else AppTheme.MIDNIGHT_VIOLET
        org.junit.Assert.assertEquals(expected, dev.violet.music.core.model.LibraryPreferences().theme)
    }

    @Test
    fun everyThemeIsReadableAndDistinct() {
        // The brightest cover tint that ArtworkColorRepository lets through, mixed as the player does.
        val coverTint = Color(0xFF282828)
        for (theme in AppTheme.entries) with(appPalette(theme)) {
            val player = lerp(surface, coverTint, 0.32f)
            for ((name, pair) in mapOf(
                "text" to (onBackground to background),
                "text on card" to (onSurface to surface),
                "secondary text on background" to (onSurfaceVariant to background),
                "secondary text on card" to (onSurfaceVariant to surface),
                "secondary text in player" to (onSurfaceVariant to player),
                "accent on background" to (primary to background),
                "accent on card" to (primary to surface),
                "accent in player" to (primary to player),
                "button" to (onPrimaryContainer to primaryContainer),
                "accent button" to (onPrimary to primary),
                "selection" to (onSecondaryContainer to secondaryContainer),
                "error" to (error to surface),
            )) {
                val (low, high) = listOf(pair.first.luminance(), pair.second.luminance()).sorted()
                val contrast = (high + 0.05f) / (low + 0.05f)
                assertTrue("$theme, $name: $contrast", contrast >= 4.5f)
            }
        }
        val looks = AppTheme.entries.map { appPalette(it).primary to appPalette(it).surfaceVariant }
        org.junit.Assert.assertEquals(looks.size, looks.toSet().size)
    }

    @Test
    fun crimsonTextAndLinksRemainReadable() {
        val crimson = appPalette(AppTheme.CRIMSON)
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
