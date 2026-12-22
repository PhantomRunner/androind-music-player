package dev.violet.music

import android.content.ContentUris
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.violet.music.core.database.ALL_MIGRATIONS
import dev.violet.music.core.database.MusicDatabase
import dev.violet.music.core.database.RoomCatalogueWriter
import dev.violet.music.core.media.AudioPermission
import dev.violet.music.core.media.DeviceAudio
import dev.violet.music.feature.library.LibraryViewModel
import dev.violet.music.feature.selection.SelectionViewModel
import java.util.UUID
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistTrackPickerUiTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun emptyPlaylistSelectTracksOpensCatalogueAndPreservesSelectionAcrossRecreation() =
        runBlocking {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val database =
                Room.databaseBuilder(context, MusicDatabase::class.java, "violet-catalogue.db")
                    .addMigrations(*ALL_MIGRATIONS)
                    .build()
            val prefix = "Picker fixture ${UUID.randomUUID().toString().take(8)}"
            var playlistId: String? = null
            val ids = mutableListOf<String>()
            val fixtures = mutableListOf<Uri>()
            try {
                val titles = List(65) { "$prefix ${it.toString().padStart(3, '0')}" }
                // A concurrent scan correctly removes database-only fixtures from the playable queue.
                // Use real, ordered MediaStore items whenever scoped storage is available.
                if (Build.VERSION.SDK_INT >= 29) {
                    InstrumentationRegistry.getInstrumentation().uiAutomation
                        .grantRuntimePermission(context.packageName, AudioPermission.name)
                    for (title in titles) fixtures += TestAudio.create(context, seconds = 1, title = title)
                    compose.activityRule.scenario.recreate()
                    lateinit var library: LibraryViewModel
                    compose.activityRule.scenario.onActivity {
                        library = ViewModelProvider(it)[LibraryViewModel::class.java]
                    }
                    withTimeout(20_000) {
                        library.uiState.first { it.hasPermission }
                        library.reconcileMediaChange()
                    }
                    val mediaIds = fixtures.map(ContentUris::parseId)
                    val rows = database.libraryDao().findAssets(MediaStore.VOLUME_EXTERNAL_PRIMARY, mediaIds)
                        .associateBy { it.mediaStoreId }
                    ids += mediaIds.map { rows.getValue(it).trackId }
                } else {
                    // Legacy Android needs storage write access to publish audio. Keep this test read-only.
                    val volume = "playlist-picker-fixture"
                    val records = titles.mapIndexed { index, title ->
                        DeviceAudio(
                            volume, index.toLong(), "content://media/$volume/audio/media/$index",
                            title, "Picker test artist", "Picker test album", "$volume:album",
                            null, 60_000, index.toLong(), 1, 1024, "audio/mpeg",
                        )
                    }
                    RoomCatalogueWriter(database).importBatch(records, volume)
                    ids += records.map { requireNotNull(database.libraryDao().findAsset(volume, it.mediaId)).trackId }
                }

                compose.onNode(hasText("Library") and hasClickAction()).performClick()
                compose.onNode(hasText("Playlists") and hasClickAction()).performClick()
                compose.onNodeWithContentDescription("New playlist").performClick()
                val name = "Picker test ${UUID.randomUUID().toString().take(8)}"
                compose.onNodeWithText("Playlist name").performTextInput(name)
                compose.onNodeWithText("Save").performClick()
                waitForText(name)
                playlistId =
                    database.collectionDao().recentPlaylists().first().single { it.name == name }.id
                val id = requireNotNull(playlistId)

                scrollTo(hasText("Select tracks"))
                compose.onNodeWithText("Select tracks").performClick()
                waitForText("Search tracks to add")
                compose.onNodeWithText("Search tracks to add").performTextReplacement("$prefix 000")
                compose.onNodeWithText("Search tracks to add").performImeAction()
                waitForSelectionReady("$prefix 000")
                val firstTrack = hasText("$prefix 000") and hasClickAction() and !hasSetTextAction()
                scrollTo(firstTrack)
                compose.onNode(firstTrack).assertIsEnabled().performSemanticsAction(SemanticsActions.OnClick)
                waitForText("Add selected (1)")
                compose.onNodeWithText("Cancel").performClick()
                waitForPickerToClose()
                assertEquals(0, database.collectionDao().entryCount(id))

                scrollTo(hasText("Select tracks"))
                compose.onNodeWithText("Select tracks").performClick()
                waitForText("Search tracks to add")
                compose.onNodeWithText("Search tracks to add").performTextReplacement(prefix)
                compose.onNodeWithText("Search tracks to add").performImeAction()
                waitForSelectionReady(prefix)
                compose.onNodeWithText("Select all").performClick()
                waitForText("Add selected (65)")
                compose.activityRule.scenario.recreate()
                waitForText("Add selected (65)")
                compose.onNodeWithText("Search tracks to add").assertTextContains(prefix)
                compose.onNodeWithText("Add selected (65)").performClick()
                waitForPickerToClose()
                withTimeout(10_000) {
                    while (database.collectionDao().entryCount(id) != 65) delay(50)
                }
                assertEquals(ids, database.collectionDao().queue(id).map { it.trackId })
                compose.activityRule.scenario.recreate()
                waitForText(name)
                assertEquals(ids, database.collectionDao().queue(id).map { it.trackId })
                scrollTo(hasText("Add tracks"))
                compose.onNodeWithText("Add tracks").performClick()
                waitForText("Search tracks to add")
                compose.onNodeWithText("Search tracks to add").performTextReplacement("$prefix 000")
                compose.onNodeWithText("Search tracks to add").performImeAction()
                waitForSelectionReady("$prefix 000")
                compose.onNodeWithText("Select all").performClick()
                waitForText("Add selected (1)")
                compose.onNodeWithText("Add selected (1)").performClick()
                waitForText("Repeated tracks")
                assertEquals(65, database.collectionDao().entryCount(id))
                compose.onNode(hasText("Cancel") and hasAnyAncestor(isDialog())).performClick()
                compose.onNodeWithText("Add selected (1)").assertIsEnabled().performClick()
                waitForText("Skip duplicates")
                compose.onNodeWithText("Skip duplicates").performClick()
                waitForPickerToClose()
                assertEquals(ids, database.collectionDao().queue(id).map { it.trackId })
                scrollTo(hasText("Find in playlist"))
                compose.onNodeWithText("Find in playlist").performTextReplacement("$prefix 042")
                compose.onNodeWithText("Find in playlist").performImeAction()
                lateinit var selection: SelectionViewModel
                compose.activityRule.scenario.onActivity {
                    selection = ViewModelProvider(it)[SelectionViewModel::class.java]
                }
                compose.waitUntil(10_000) {
                    selection.uiState.value.source?.playlistFilter?.query == "$prefix 042"
                }
                scrollTo(hasText("Select playlist tracks"))
                compose.onNodeWithText("Select playlist tracks")
                    .assertIsEnabled()
                    .performSemanticsAction(SemanticsActions.OnClick)
                scrollTo(hasText("0 selected"))
                compose.onNodeWithText("0 selected").assertIsDisplayed()
                scrollTo(hasText("Select all"))
                compose.onNodeWithText("Select all")
                    .assertIsEnabled()
                    .performSemanticsAction(SemanticsActions.OnClick)
                compose.waitUntil(10_000) {
                    val state = selection.uiState.value
                    !state.loading && state.selected.values.singleOrNull()?.trackId == ids[42]
                }
                scrollTo(hasText("1 selected"))
                compose.onNodeWithText("1 selected").assertIsDisplayed()
                scrollTo(hasText("Cancel"))
                compose.onNodeWithText("Cancel").performClick()
                assertEquals(ids, database.collectionDao().queue(id).map { it.trackId })
            } finally {
                fixtures.forEach { context.contentResolver.delete(it, null, null) }
                playlistId?.let { database.collectionDao().deletePlaylist(it) }
                for (id in ids) {
                    database.openHelper.writableDatabase.execSQL(
                        "DELETE FROM artist_credits WHERE trackId=?",
                        arrayOf(id),
                    )
                    database.openHelper.writableDatabase.execSQL(
                        "DELETE FROM media_assets WHERE trackId=?",
                        arrayOf(id),
                    )
                    database.openHelper.writableDatabase.execSQL(
                        "DELETE FROM tracks WHERE id=?",
                        arrayOf(id),
                    )
                }
                database.close()
            }
        }

    private fun scrollTo(matcher: SemanticsMatcher) {
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(matcher)
    }

    private fun waitForText(text: String) {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForSelectionReady(query: String) {
        lateinit var selection: SelectionViewModel
        compose.activityRule.scenario.onActivity {
            selection = ViewModelProvider(it)[SelectionViewModel::class.java]
        }
        compose.waitUntil(10_000) {
            selection.uiState.value.source?.filter?.query == query &&
                compose.onAllNodes(hasText("Select all") and isEnabled()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForPickerToClose() {
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Search tracks to add").fetchSemanticsNodes().isEmpty()
        }
    }
}
