package com.crowleysimon.rss

import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.assertConsumed
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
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
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class GlobalKeysFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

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

        assertConsumed(app.feeds.openAddFeedByKey(), "Call on Feeds")
        app.addFeed.awaitShown()

        app.goBack()
        app.feeds.awaitFeedsShown(sectionHeader = "NEWS")
    }

    @Test
    fun starOnFeedsOpensFolders() {
        openFeeds()

        assertConsumed(app.feeds.openFoldersByKey(), "* on Feeds")
        app.feeds.awaitFoldersShown()
        app.composeRule.onNodeWithText(FOLDER, substring = true).assertIsDisplayed()

        app.goBack()
        app.feeds.awaitFeedsShown(sectionHeader = "NEWS")
    }

    @Test
    fun poundOnFeedsOpensSearch() {
        openFeeds()

        assertConsumed(app.feeds.openSearchByKey(), "# on Feeds")
        app.search.awaitShown()

        app.goBack()
        app.feeds.awaitFeedsShown(sectionHeader = "NEWS")
    }

    @Test
    fun callOnFoldersCommitsANewFolderWhenTheListOwnsFocus() {
        openFolders()

        app.feeds.focusFolderNameField()
        app.feeds.enterFolderName(NEW_FOLDER)
        app.feeds.releaseFolderNameField()
        app.feeds.awaitFolderListFocused(FOLDER)

        assertConsumed(app.feeds.commitFolderByCall(), "Call on Folders")
        app.composeRule.waitUntilExactlyOneExists(hasText("2 $NEW_FOLDER"), timeoutMillis = 5_000)
        assertNotNull(
            "Call must have committed the draft name as a new folder",
            runBlocking { repository.getFolderByName(NEW_FOLDER) },
        )
    }

    @Test
    fun callOnFoldersCommitsARenameWhenTheListOwnsFocus() {
        openFolders()

        app.feeds.startRenameSelectedFolder()
        app.feeds.enterFolderName(RENAMED_FOLDER, clearFirst = true)
        app.feeds.releaseFolderNameField()
        app.feeds.awaitFolderListFocused(FOLDER)

        assertConsumed(app.feeds.commitFolderByCall(), "Call on Folders")
        app.composeRule.waitUntilExactlyOneExists(hasText("1 $RENAMED_FOLDER"), timeoutMillis = 5_000)
        assertNotNull(
            "Call must have committed the draft as a rename",
            runBlocking { repository.getFolderByName(RENAMED_FOLDER) },
        )
    }

    @Test
    fun callOnFoldersCommitsADraftAfterDownEscapesTheEmptyNameField() {
        runBlocking { repository.getFolderByName(FOLDER)?.let { repository.deleteFolder(it.id) } }
        openEmptyFolders()
        app.feeds.focusFolderNameField()
        app.feeds.enterFolderName(NEW_FOLDER)
        app.composeRule.onNodeWithText("1 $NEW_FOLDER").assertDoesNotExist()

        app.feeds.releaseFolderNameField()
        app.feeds.awaitFolderFieldUnfocused()

        assertConsumed(app.feeds.commitFolderByCall(), "Call on Folders")
        app.composeRule.waitUntilExactlyOneExists(hasText("1 $NEW_FOLDER"), timeoutMillis = 5_000)
        assertNotNull(
            "Call must have committed the draft as a new folder",
            runBlocking { repository.getFolderByName(NEW_FOLDER) },
        )
    }

    @Test
    fun backClosesFoldersAfterDownEscapesTheEmptyNameField() {
        runBlocking { repository.getFolderByName(FOLDER)?.let { repository.deleteFolder(it.id) } }
        openEmptyFolders()
        app.feeds.focusFolderNameField()
        app.feeds.enterFolderName(NEW_FOLDER)

        app.feeds.releaseFolderNameField()
        app.feeds.awaitFolderFieldUnfocused()

        app.goBack()
        app.more.awaitShown()
        app.composeRule.waitUntilDoesNotExist(hasText("Name: ", substring = true), timeoutMillis = 5_000)
    }

    @Test
    fun callWhileATextFieldHasFocusIsConsumedAndKeepsTheDraft() {
        openFolders()
        app.feeds.focusFolderNameField()
        app.feeds.enterFolderName(NEW_FOLDER)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call with the Folders field focused")
        assertEquals(
            "Call with the Folders field focused must not start the platform dialer",
            0,
            startedActivityCount(),
        )
        app.composeRule.onNode(hasSetTextAction()).assertTextEquals(NEW_FOLDER)
        assertNull(
            "Call with the Folders field focused must not commit the draft",
            runBlocking { repository.getFolderByName(NEW_FOLDER) },
        )

        app.feeds.releaseFolderNameField()
        app.feeds.awaitFolderListFocused(FOLDER)
        app.goBack()
        app.more.awaitShown()
        app.composeRule.waitUntilDoesNotExist(hasText("Name: ", substring = true), timeoutMillis = 5_000)

        app.composeRule.onNodeWithText("2 Feeds").performClick()
        app.feeds.awaitFeedsShown(feedTitle = "1 $FEED")
        app.feeds.awaitFeedFocused("1 $FEED")
        app.feeds.openSelectedFeed(FEED)
        app.feeds.startRename()
        app.feeds.replaceRenameDraft(RENAMED_FEED)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call with the feed rename field focused")
        assertEquals(
            "Call with the feed rename field focused must not start the platform dialer",
            0,
            startedActivityCount(),
        )
        app.composeRule.onNode(hasSetTextAction()).assertTextEquals(RENAMED_FEED)
        assertEquals(
            "Call with the feed rename field focused must not commit the draft",
            FEED,
            runBlocking { repository.getFeed(feedId)?.title },
        )
    }

    private fun openFeeds() {
        app.timeline.awaitHeader()
        app.timeline.openMore()
        app.more.awaitRowFocused("1 Add feed")
        app.more.openFeeds(sectionHeader = "NEWS", feedTitle = "1 $FEED")
    }

    private fun openFolders() {
        app.timeline.awaitHeader()
        app.timeline.openMore()
        app.more.awaitRowFocused("1 Add feed")
        app.more.openFolders(firstFolderName = "1 $FOLDER", focusList = true)
    }

    private fun openEmptyFolders() {
        app.timeline.awaitHeader()
        app.timeline.openMore()
        app.more.awaitRowFocused("1 Add feed")
        app.more.openFolders()
    }

    private fun keyConsumed(keyCode: Int): Boolean {
        val consumed = app.dispatchKey(keyCode)
        app.waitForIdle()
        return consumed
    }

    private fun startedActivityCount(): Int {
        val shadow = Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
        return shadow.peekNextStartedActivity()?.let { 1 } ?: 0
    }

    private companion object {
        const val FOLDER = "News"
        const val FEED = "Zebra Feed"
        const val NEW_FOLDER = "Reading List"
        const val RENAMED_FOLDER = "Renamed"
        const val RENAMED_FEED = "Renamed Zebra Feed"
    }
}
