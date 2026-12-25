package com.crowleysimon.rss

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.assertConsumed
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * The global keys assigned to the Feeds and Folders screens, driven through the real
 * `MainActivity` key path, plus the Activity-level Call swallow while a text field owns
 * the IME.
 *
 * `FeedsScreen` and `FoldersScreen` install a `setKeyOverride` handler, so the app's
 * `AppController` routes Call/`*`/`#` to their own actions before the generic branch.
 * The screens' own tests covered the hints and the row paths; this pins the key
 * handlers themselves — the half a user on the target handset actually has.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class GlobalKeysFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val robot = activityRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    private lateinit var feedId: String

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val folderId = repository.addFolder(FOLDER)
            feedId = repository.addFeed(
                title = FEED,
                feedUrl = "https://zebra.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = folderId,
            )
        }
    }

    @Test
    fun callOnFeedsOpensAddFeed() {
        openFeeds()

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call on Feeds")
        robot.await(textMatcher("URL: ", substring = true), timeoutMillis = 5_000)

        // A push, not a replace: one Back returns to the Feeds screen.
        goBack()
        robot.await(textMatcher("NEWS"), timeoutMillis = 5_000)
    }

    @Test
    fun starOnFeedsOpensFolders() {
        openFeeds()

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_STAR), "* on Feeds")
        robot.await(textMatcher("Name: ", substring = true), timeoutMillis = 5_000)
        robot.text(FOLDER, substring = true).requireDisplayed()

        goBack()
        robot.await(textMatcher("NEWS"), timeoutMillis = 5_000)
    }

    @Test
    fun poundOnFeedsOpensSearch() {
        openFeeds()

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_POUND), "# on Feeds")
        robot.await(textMatcher("Search: ", substring = true), timeoutMillis = 5_000)

        goBack()
        robot.await(textMatcher("NEWS"), timeoutMillis = 5_000)
    }

    @Test
    fun callOnFoldersCommitsANewFolderWhenTheListOwnsFocus() {
        openFolders()

        val field = robot.select(editableMatcher())
        field.performAction(SemanticsActions.RequestFocus)
        awaitFocused(editableMatcher())
        field.enterText(NEW_FOLDER)

        // Down hands focus to the list without committing, so the draft stays in the
        // field — the state Call's commit branch exists for.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitFocused(containing(textMatcher(FOLDER, substring = true)))

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call on Folders")
        robot.await(textMatcher("2 $NEW_FOLDER"), timeoutMillis = 5_000)
        assertNotNull(
            "Call must have committed the draft name as a new folder",
            runBlocking { repository.getFolderByName(NEW_FOLDER) },
        )
    }

    @Test
    fun callOnFoldersCommitsARenameWhenTheListOwnsFocus() {
        openFolders()

        // OK on the selected row loads its name into the field and starts the edit.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        awaitFocused(editableMatcher())
        robot.select(editableMatcher()).clear()
        robot.select(editableMatcher()).enterText(RENAMED_FOLDER)

        // Down hands focus back to the list with the draft still in the field.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitFocused(containing(textMatcher(FOLDER, substring = true)))

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call on Folders")
        robot.await(textMatcher("1 $RENAMED_FOLDER"), timeoutMillis = 5_000)
        assertNotNull(
            "Call must have committed the draft as a rename",
            runBlocking { repository.getFolderByName(RENAMED_FOLDER) },
        )
    }

    @Test
    fun callOnFoldersCommitsADraftAfterDownEscapesTheEmptyNameField() {
        runBlocking { repository.getFolderByName(FOLDER)?.let { repository.deleteFolder(it.id) } }
        openEmptyFolders()
        focusTheNameField()
        robot.select(editableMatcher()).enterText(NEW_FOLDER)
        // Sanity: zero rows is what made the old handoff a no-op.
        robot.text("1 $NEW_FOLDER").refutePresent()

        // Down must reach the DpadList Box even though it is empty: the field
        // consumed the key while the isNotEmpty guard was the only handoff,
        // which left the IME owning Call as well as Back.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitNoFieldFocus()

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call on Folders")
        robot.await(textMatcher("1 $NEW_FOLDER"), timeoutMillis = 5_000)
        assertNotNull(
            "Call must have committed the draft as a new folder",
            runBlocking { repository.getFolderByName(NEW_FOLDER) },
        )
    }

    @Test
    fun backClosesFoldersAfterDownEscapesTheEmptyNameField() {
        runBlocking { repository.getFolderByName(FOLDER)?.let { repository.deleteFolder(it.id) } }
        openEmptyFolders()
        focusTheNameField()
        robot.select(editableMatcher()).enterText(NEW_FOLDER)

        // The Down escape drops the IME, so Back reaches the app and closes Folders.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitNoFieldFocus()

        goBack()
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.awaitNone(textMatcher("Name: ", substring = true), timeoutMillis = 5_000)
    }

    @Test
    fun callWhileATextFieldHasFocusIsConsumedAndKeepsTheDraft() {
        openFolders()
        focusTheNameField()
        robot.select(editableMatcher()).enterText(NEW_FOLDER)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call with the Folders field focused")
        assertEquals(
            "Call with the Folders field focused must not start the platform dialer",
            0,
            startedActivityCount(),
        )
        robot.select(editableMatcher()).requireText(NEW_FOLDER)
        assertNull(
            "Call with the Folders field focused must not commit the draft",
            runBlocking { repository.getFolderByName(NEW_FOLDER) },
        )

        // Down hands the IME back to the list so Back can leave Folders for More.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitFocused(containing(textMatcher(FOLDER, substring = true)))
        goBack()
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.awaitNone(textMatcher("Name: ", substring = true), timeoutMillis = 5_000)

        // More -> Feeds -> the seeded feed's detail, then the Name row's inline editor.
        robot.text("2 Feeds").click()
        robot.await(textMatcher("1 $FEED", substring = true), timeoutMillis = 5_000)
        awaitFocused(containing(textMatcher("1 $FEED", substring = true)))
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("2 Name: $FEED", substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        awaitFocused(editableMatcher())
        robot.select(editableMatcher()).clear()
        robot.select(editableMatcher()).enterText(RENAMED_FEED)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call with the feed rename field focused")
        assertEquals(
            "Call with the feed rename field focused must not start the platform dialer",
            0,
            startedActivityCount(),
        )
        robot.select(editableMatcher()).requireText(RENAMED_FEED)
        assertEquals(
            "Call with the feed rename field focused must not commit the draft",
            FEED,
            runBlocking { repository.getFeed(feedId)?.title },
        )
    }

    // --- helpers -------------------------------------------------------------------

    private val focusedNodes = matcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    /** Waits until a node matching [inside] actually owns focus. */
    private fun awaitFocused(inside: RobotSelector) {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(inside)).fetch().isNotEmpty()
        }
    }

    /** Feeds is the only screen with the NEWS section header and the feed row. */
    private fun openFeeds() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        awaitFocused(containing(textMatcher("1 Add feed")))
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("NEWS"), timeoutMillis = 5_000)
        robot.await(textMatcher("1 $FEED"), timeoutMillis = 5_000)
    }

    /** Folders, with the LIST focused so the Call override's hardware gate is open. */
    private fun openFolders() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        awaitFocused(containing(textMatcher("1 Add feed")))
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: ", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("1 $FOLDER"), timeoutMillis = 5_000)

        // The field autofocus races the screen transition under Robolectric; hand the
        // list focus explicitly (the focusable, non-clickable container without text).
        val lists = robot.all(
            matcher("focusable list") { n ->
                n.config.contains(SemanticsActions.RequestFocus) &&
                    !n.config.contains(SemanticsProperties.Text) &&
                    !n.config.contains(SemanticsActions.OnClick)
            }.and(containing(textMatcher(FOLDER, substring = true))),
            useUnmergedTree = true,
        )
        assertEquals(1, lists.fetch().size)
        lists[0].performAction(SemanticsActions.RequestFocus)
        awaitFocused(containing(textMatcher(FOLDER, substring = true)))
    }

    /** Folders with no folders at all, the name field holding the IME (the probe state). */
    private fun openEmptyFolders() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        awaitFocused(containing(textMatcher("1 Add feed")))
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: ", substring = true), timeoutMillis = 5_000)
    }

    /** The arrival autofocus races the screen transition; put focus there explicitly. */
    private fun focusTheNameField() {
        robot.select(editableMatcher()).performAction(SemanticsActions.RequestFocus)
        awaitFocused(editableMatcher())
    }

    private fun awaitNoFieldFocus() {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(editableMatcher())).fetch().isEmpty()
        }
    }

    private fun keyConsumed(keyCode: Int): Boolean {
        var consumed = false
        robot.runOnUiThread { consumed = robot.host.dispatchKey(keyCode) }
        robot.idle()
        return consumed
    }

    private fun startedActivityCount(): Int {
        val shadow = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        return shadow.peekNextStartedActivity()?.let { 1 } ?: 0
    }

    private fun goBack() {
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private companion object {
        const val FOLDER = "News"
        const val FEED = "Zebra Feed"
        const val NEW_FOLDER = "Reading List"
        const val RENAMED_FOLDER = "Renamed"
        const val RENAMED_FEED = "Renamed Zebra Feed"
    }
}
