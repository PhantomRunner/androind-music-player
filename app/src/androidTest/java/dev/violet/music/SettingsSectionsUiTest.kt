package dev.violet.music

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.MotionDurationScale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.InputModeManager
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.violet.music.core.ui.theme.VioletTheme
import dev.violet.music.core.update.UpdateState
import dev.violet.music.core.update.UpdateStep
import dev.violet.music.feature.library.LibraryUiState
import dev.violet.music.feature.settings.SettingsScreen
import dev.violet.music.feature.update.UpdateSection
import dev.violet.music.feature.update.updateStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

private val expandable = SemanticsMatcher.keyIsDefined(SemanticsActions.Expand)
private val collapsible = SemanticsMatcher.keyIsDefined(SemanticsActions.Collapse)

private fun text(id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

@RunWith(AndroidJUnit4::class)
class SettingsSectionsUiTest {
    @get:Rule val compose = createComposeRule()
    private var update by mutableStateOf(UpdateState())
    private lateinit var inputMode: InputModeManager

    @Test
    fun touchOpensOneSectionAndClosesThePreviousOne() {
        show()
        compose.onAllNodes(collapsible).fetchSemanticsNodes().let { assertEquals(0, it.size) }
        header(R.string.theme_title).performClick()
        compose.onNode(hasText(text(R.string.theme_copper_dusk))).assertIsDisplayed()
        header(R.string.playback_settings).performClick()
        compose.onNode(hasText(text(R.string.theme_copper_dusk))).assertDoesNotExist()
        assertEquals(1, compose.onAllNodes(collapsible).fetchSemanticsNodes().size)
        header(R.string.playback_settings).performClick()
        compose.onAllNodes(collapsible).fetchSemanticsNodes().let { assertEquals(0, it.size) }
    }

    @Test
    fun openedHeaderStaysOnAShortScreen() {
        show(height = 420.dp)
        for (title in listOf(R.string.playback_settings, R.string.collection_settings, R.string.history_settings, R.string.theme_title)) {
            header(title).performScrollTo().performClick()
            header(title).assertIsDisplayed()
            val bounds = header(title).fetchSemanticsNode().boundsInRoot
            assertTrue("Header is cut off", bounds.height >= with(compose.density) { 71.dp.toPx() })
        }
    }

    @Test
    fun sectionReversesHalfway() {
        show()
        fun next() = header(R.string.playback_settings).fetchSemanticsNode().positionInRoot.y
        // Frame by frame: a single long step would skip the layout passes in between.
        fun frames(count: Int) = List(count) {
            compose.mainClock.advanceTimeByFrame()
            compose.waitForIdle()
            next()
        }
        val closed = next()
        compose.mainClock.autoAdvance = false
        header(R.string.theme_title).performClick()
        val opening = frames(10)
        assertTrue("Did not open: $opening", opening.last() > closed)
        header(R.string.theme_title).performClick()
        val closing = frames(60)
        assertEquals("Did not close: $closing", closed, closing.last(), 1f)
        // It turns around where it is instead of jumping to an end first.
        val largestStep = (listOf(opening.last()) + closing).zipWithNext { one, two -> kotlin.math.abs(two - one) }.max()
        assertTrue("Jumped by $largestStep", largestStep < with(compose.density) { 60.dp.toPx() })
        assertEquals(0, compose.onAllNodes(collapsible).fetchSemanticsNodes().size)
    }

    @Test
    fun dragDuringOpeningWinsOverFollowing() {
        show(height = 420.dp)
        fun top() = header(R.string.playback_settings).fetchSemanticsNode().positionInRoot.y
        compose.mainClock.autoAdvance = false
        header(R.string.playback_settings).performClick()
        repeat(4) { compose.mainClock.advanceTimeByFrame(); compose.waitForIdle() }
        val start = top()
        val root = compose.onNode(hasScrollAction())
        root.performTouchInput { down(center) }
        repeat(18) {
            root.performTouchInput { moveBy(Offset(0f, -12.dp.toPx())) }
            compose.waitForIdle()
        }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        // Following alone would keep the whole header on screen.
        assertTrue("Header stayed at ${top()}, began at $start", top() < 0f)
        root.performTouchInput { up() }
    }

    @Test
    @OptIn(ExperimentalTestApi::class, ExperimentalComposeUiApi::class)
    fun keyboardOpensSectionAndReachesItsContent() {
        show()
        compose.runOnIdle { inputMode.requestInputMode(InputMode.Keyboard) }
        header(R.string.theme_title).requestFocus().assertIsFocused().performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        val first = compose.onNode(hasText(text(R.string.theme_crimson)) and isSelectable())
        header(R.string.theme_title).assertIsFocused().performKeyInput { pressKey(Key.Tab) }
        first.assertIsFocused()
        header(R.string.theme_title).requestFocus().performKeyInput { pressKey(Key.Enter) }
        compose.waitForIdle()
        first.assertDoesNotExist()
        // Closed content is skipped: the next stop is the next header.
        header(R.string.theme_title).assertIsFocused().performKeyInput { pressKey(Key.Tab) }
        header(R.string.playback_settings).assertIsFocused()
    }

    @Test
    fun waitingUpdateOpensOnTopUntilTheListenerChooses() {
        show()
        header(R.string.theme_title).performClick()
        val top = header(R.string.updates).fetchSemanticsNode().positionInRoot.y
        compose.runOnIdle { update = UpdateState(UpdateStep.READY, "9.9.9") }
        compose.onNode(hasText(text(R.string.update_install))).assertDoesNotExist()
        assertEquals(top, header(R.string.updates).fetchSemanticsNode().positionInRoot.y, 1f)
    }

    @Test
    fun wideScreenKeepsRowsReadable() {
        show(width = 900.dp)
        val row = header(R.string.theme_title).fetchSemanticsNode().boundsInRoot
        assertTrue(row.width <= with(compose.density) { 641.dp.toPx() })
    }

    private fun header(title: Int) = compose.onNode(hasText(text(title)) and hasClickAction() and (expandable or collapsible))

    private fun show(height: Dp = 800.dp, width: Dp = 360.dp) = compose.setContent {
        inputMode = LocalInputModeManager.current
        VioletTheme {
            Box(Modifier.requiredHeight(height).requiredWidth(width)) {
                SettingsScreen(LibraryUiState(hasPermission = true), {}, {}, {},
                    updateReady = update.step == UpdateStep.READY, updateStatus = updateStatus(update),
                    updates = { UpdateSection(update, true, {}) {} })
            }
        }
    }
}

/** Android's "Remove animations" sets the duration scale to zero. */
@OptIn(ExperimentalTestApi::class)
@RunWith(AndroidJUnit4::class)
class SettingsReducedMotionUiTest {
    @get:Rule val compose = createComposeRule(object : MotionDurationScale { override val scaleFactor = 0f })

    @Test
    fun sectionOpensAtOnceWithoutMovement() {
        compose.setContent {
            VioletTheme { Box(Modifier.requiredHeight(800.dp)) { SettingsScreen(LibraryUiState(hasPermission = true), {}, {}, {}) } }
        }
        fun next() = compose.onNode(hasText(text(R.string.playback_settings)) and expandable).fetchSemanticsNode().positionInRoot.y
        val closed = next()
        compose.mainClock.autoAdvance = false
        compose.onNode(hasText(text(R.string.theme_title)) and expandable).performClick()
        val positions = (1..20).map { compose.mainClock.advanceTimeByFrame(); next() }.distinct()
        assertTrue("Moved through $positions", positions.size <= 2 && positions.last() > closed)
        compose.onNode(hasText(text(R.string.theme_copper_dusk))).assertIsDisplayed()
    }
}
