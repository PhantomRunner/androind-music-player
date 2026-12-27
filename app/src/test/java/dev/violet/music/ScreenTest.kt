package dev.violet.music

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.violet.music.core.model.EqualizerPreset
import dev.violet.music.core.model.HistoryPeriod
import dev.violet.music.core.model.ListeningStats
import dev.violet.music.core.model.ListeningTotals
import dev.violet.music.core.model.RankedListening
import dev.violet.music.core.model.SoundSettings
import dev.violet.music.core.ui.theme.VioletTheme
import dev.violet.music.core.update.UpdateState
import dev.violet.music.core.update.UpdateStep
import dev.violet.music.feature.library.LibraryUiState
import dev.violet.music.feature.settings.SettingsScreen
import dev.violet.music.feature.update.UpdateSection
import dev.violet.music.feature.update.updateStatus
import dev.violet.music.feature.sound.BAND_SLIDER_TAG
import dev.violet.music.feature.sound.SoundSettingsContent
import dev.violet.music.feature.stats.StatsUiState
import dev.violet.music.feature.stats.listeningRecap
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "ru-w400dp-h860dp-xhdpi")
class ScreenTest {
    @get:Rule val compose = createComposeRule()
    private val context: Context = ApplicationProvider.getApplicationContext<Application>()

    @Test
    fun presetTurnsTheEqualizerOnAndSlidersFollow() {
        var sound by mutableStateOf(SoundSettings())
        compose.setContent {
            VioletTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    Box(Modifier.fillMaxSize()) { SoundSettingsContent(sound) { change -> sound = change(sound) } }
                }
            }
        }
        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasTestTag(BAND_SLIDER_TAG + 0))
        compose.onNodeWithTag(BAND_SLIDER_TAG + 0).assertIsNotEnabled()
        compose.onNodeWithText(context.getString(R.string.preset_rock)).performClick()
        assertEquals(EqualizerPreset.ROCK, sound.preset)
        assertTrue(sound.equalizerEnabled)
        save("sound-top", screen())
        compose.onNodeWithTag(BAND_SLIDER_TAG + 0).performSemanticsAction(SemanticsActions.SetProgress) { it(-6.2f) }
        assertEquals(-6f, sound.bands[0])
        list.performScrollToNode(hasText(context.getString(R.string.sound_reset)))
        save("sound-bottom", screen())
        compose.onNodeWithText(context.getString(R.string.sound_reset)).performClick()
        assertEquals(SoundSettings(), sound)
    }

    @Test
    fun waitingUpdateIsOfferedFirstInSettings() {
        var pressed = 0
        compose.setContent {
            VioletTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SettingsScreen(LibraryUiState(), {}, {}, {}, updateReady = true, updates = {
                        UpdateSection(UpdateState(UpdateStep.READY, "1.1.0"), true, {}) { pressed++ }
                    }, updateStatus = updateStatus(UpdateState(UpdateStep.READY, "1.1.0")))
                }
            }
        }
        save("updates", screen())
        compose.onNodeWithText(context.getString(R.string.update_install)).performClick()
        assertEquals(1, pressed)
    }

    @Test
    fun settingsFitOneScreenAndOpenInPlace() {
        compose.setContent {
            VioletTheme {
                Surface(color = MaterialTheme.colorScheme.background) {
                    SettingsScreen(LibraryUiState(hasPermission = true), {}, {}, {}, updateStatus = updateStatus(UpdateState()),
                        updates = { UpdateSection(UpdateState(), true, {}) {} })
                }
            }
        }
        val about = compose.onNodeWithText(context.getString(R.string.about_app))
        assertTrue(about.fetchSemanticsNode().boundsInRoot.bottom < compose.onRoot().fetchSemanticsNode().size.height)
        save("settings", screen())
        compose.onNodeWithText(context.getString(R.string.theme_title)).performClick()
        save("settings-theme", screen())
        compose.mainClock.autoAdvance = false
        compose.onNodeWithText(context.getString(R.string.playback_settings)).performClick()
        for (frame in 1..6) {
            compose.mainClock.advanceTimeBy(64)
            save("settings-motion-$frame", capture())
        }
        compose.mainClock.autoAdvance = true
        for ((name, title) in listOf("library" to R.string.collection_settings, "history" to R.string.history_settings,
            "updates" to R.string.updates, "about" to R.string.about_app)) {
            compose.onNodeWithText(context.getString(title)).performClick()
            save("settings-$name", screen())
        }
    }

    @Test
    fun widgetLayoutUsesOnlyViewsThatLaunchersAccept() {
        val views = android.widget.RemoteViews(context.packageName, R.layout.playback_widget)
        views.setTextViewText(R.id.widget_title, "Группа крови")
        views.setTextViewText(R.id.widget_artist, "Кино")
        val density = context.resources.displayMetrics.density
        val root = views.apply(context, FrameLayout(context))
        root.measure(
            View.MeasureSpec.makeMeasureSpec((340 * density).toInt(), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec((72 * density).toInt(), View.MeasureSpec.EXACTLY),
        )
        root.layout(0, 0, root.measuredWidth, root.measuredHeight)
        assertTrue(root.findViewById<TextView>(R.id.widget_title).width > 80 * density)
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        root.draw(android.graphics.Canvas(bitmap))
        save("widget", bitmap)
    }

    @Test
    fun recapListsTheTopOfEachRanking() {
        val rows = (1..8).map { RankedListening("$it", "Имя $it", 9L - it, 60_000) }
        val state = StatsUiState(false, period = HistoryPeriod.WEEK,
            stats = ListeningStats(ListeningTotals(36, 480_000), tracks = rows, artists = rows))
        val text = listeningRecap(context, state)
        assertTrue(text.contains("1. Имя 1") && text.contains("5. Имя 5") && !text.contains("Имя 6"))
        assertTrue(!text.contains(context.getString(R.string.top_albums)))
    }

    // The test library's own capture waits for a hardware frame that never comes on the JVM.
    private fun screen(): Bitmap {
        compose.waitForIdle()
        return capture()
    }

    private fun capture(): Bitmap {
        val view = (compose.onRoot().fetchSemanticsNode().root as ViewRootForTest).view
        return Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
            .also { bitmap -> compose.runOnUiThread { view.draw(android.graphics.Canvas(bitmap)) } }
    }

    private fun save(name: String, bitmap: Bitmap) {
        val directory = File("build/outputs/screens").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
