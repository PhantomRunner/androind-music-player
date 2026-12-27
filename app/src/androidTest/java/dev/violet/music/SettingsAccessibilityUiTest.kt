package dev.violet.music

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.violet.music.core.ui.theme.VioletTheme
import dev.violet.music.core.model.AppTheme
import dev.violet.music.core.model.LibraryPreferences
import dev.violet.music.feature.library.LibraryUiState
import dev.violet.music.feature.settings.SettingsScreen
import java.util.concurrent.atomic.AtomicBoolean
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsAccessibilityUiTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun themeSelectionUpdatesTheSelectedRadioRow() {
        val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.theme_copper_dusk)
        compose.setContent {
            var theme by remember { mutableStateOf(AppTheme.MIDNIGHT_VIOLET) }
            VioletTheme(theme) {
                SettingsScreen(
                    state = LibraryUiState(preferences = LibraryPreferences(theme = theme)),
                    onPermission = {},
                    onSettings = {},
                    onRefresh = {},
                    onTheme = { theme = it },
                )
            }
        }
        val option = hasText(label) and hasClickAction()
        open(R.string.theme_title)
        compose.onNode(option and isSelectable()).performScrollTo().performClick().assertIsSelected()
    }

    @Test
    fun softTransitionsCanBeSwitchedOnAndOffAtTwoHundredPercent() {
        val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.soft_transitions)
        compose.setContent {
            var enabled by remember { mutableStateOf(false) }
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                VioletTheme {
                    SettingsScreen(
                        state = LibraryUiState(preferences = LibraryPreferences(softTransitionsEnabled = enabled)),
                        onPermission = {},
                        onSettings = {},
                        onRefresh = {},
                        onSoftTransitionsEnabled = { enabled = it },
                    )
                }
            }
        }
        val option = hasText(label) and hasClickAction()
        open(R.string.playback_settings)
        val row = compose.onNode(option and isToggleable()).performScrollTo().assertIsDisplayed().assertIsOff()
        val minimumHeight = with(compose.density) { 48.dp.toPx() }
        assertTrue(row.fetchSemanticsNode().boundsInRoot.height >= minimumHeight)
        row.performClick().assertIsOn().performClick().assertIsOff()
    }

    @Test
    fun backupActionStaysDiscoverableAndSelectableAtTwoHundredPercent() {
        val backupOpened = AtomicBoolean()
        val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(R.string.backup_title)
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, fontScale = 2f)) {
                VioletTheme {
                    SettingsScreen(
                        state = LibraryUiState(),
                        onPermission = {},
                        onSettings = {},
                        onRefresh = {},
                        onBackup = { backupOpened.set(true) },
                    )
                }
            }
        }
        val backupAction = hasText(label) and hasClickAction()
        open(R.string.collection_settings)
        val button = compose.onNode(backupAction).performScrollTo().assertIsDisplayed()
        val minimumHeight = with(compose.density) { 48.dp.toPx() }
        assertTrue(button.fetchSemanticsNode().boundsInRoot.height >= minimumHeight)
        button.performClick()
        assertTrue(backupOpened.get())
    }

    private fun open(title: Int) {
        val label = InstrumentationRegistry.getInstrumentation().targetContext.getString(title)
        compose.onNode(hasText(label) and hasClickAction()).performScrollTo().performClick()
    }
}
