package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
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
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ConfirmDialogFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            repository.addFeed(
                title = "Test Feed",
                feedUrl = "https://example.com/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.addFolder("News")
        }
    }

    @Test
    fun unsubscribeAsksAndOnlyConfirmedRemovesTheFeed() {
        openFeedDetail()
        app.feeds.openUnsubscribeDialog()

        app.confirmDialog.awaitShown("Unsubscribe from Test Feed?")

        // Cancel first: the feed and the screen survive.
        app.confirmDialog.cancel()
        app.confirmDialog.awaitDismissed("Unsubscribe from Test Feed?")
        app.composeRule.onNodeWithText("Test Feed").assertIsDisplayed()

        // Reopen (list focus survived the dialog), then press the dialog's confirm button.
        app.pressKey(androidx.compose.ui.input.key.Key.DirectionCenter)
        app.confirmDialog.awaitShown("Unsubscribe from Test Feed?")
        app.confirmDialog.confirm("Unsubscribe")
        app.confirmDialog.awaitDismissed("Unsubscribe from Test Feed?")
        app.composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("More").assertIsDisplayed()
    }

    @Test
    fun folderDeleteAsksAndOnlyConfirmedRemovesTheFolder() {
        openFolders()
        app.feeds.openDeleteFolderDialogByKey()
        app.confirmDialog.awaitShown("Delete folder News?")

        app.confirmDialog.cancel()
        app.confirmDialog.awaitDismissed("Delete folder News?")
        app.composeRule.onNodeWithText("News", substring = true).assertIsDisplayed()

        app.feeds.openDeleteFolderDialogByKey()
        app.confirmDialog.awaitShown("Delete folder News?")
        app.confirmDialog.confirm("Delete")
        app.composeRule.waitUntilDoesNotExist(hasText("News", substring = true), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Folders").assertIsDisplayed()
    }

    @Test
    fun digitsTypeIntoTheRenameFieldInsteadOfRunningMenuRows() {
        openFeedDetail()
        app.feeds.startRename()

        app.pressDigit(5)

        // The digit must reach the text field — not select/run row 5 (Unsubscribe).
        app.await {
            app.composeRule.onAllNodes(hasSetTextAction())
                .fetchSemanticsNodes()
                .any { it.config[SemanticsProperties.EditableText].text.contains("5") }
        }
        app.composeRule.onNodeWithText("Unsubscribe from Test Feed?").assertDoesNotExist()
        assertEquals(1, app.composeRule.onAllNodesWithText("Save").fetchSemanticsNodes().size)
    }

    @Test
    fun hardwareKeysAreInertWhileAConfirmDialogIsShowing() {
        openFolders()

        // Put a name in the field but leave the LIST focused so the dialog gate (not the IME
        // gate) is what blocks Call.
        app.feeds.focusFolderNameField()
        app.feeds.enterFolderName("Uninvited")
        app.feeds.releaseFolderNameField()
        app.feeds.awaitFolderListFocused("News")

        app.feeds.openDeleteFolderDialogByKey()
        app.confirmDialog.awaitShown("Delete folder News?")

        // A second * must not stack a dialog; Call must not run the commit action.
        app.feeds.openDeleteFolderDialogByKey()
        app.feeds.commitFolderByCall()
        app.waitForIdle()

        assertEquals(
            1,
            app.composeRule.onAllNodesWithText("Delete folder News?").fetchSemanticsNodes().size,
        )
        assertNull(
            "Call must not have committed the pending folder name while the dialog was up",
            runBlocking { repository.getFolderByName("Uninvited") },
        )
        assertNotNull(
            "the folder the dialog targets must still exist",
            runBlocking { repository.getFolderByName("News") },
        )
    }

    @Test
    fun hardwareShortcutGateFollowsFieldFocusAcrossDialogDismissal() {
        app.timeline.awaitHeader()
        app.timeline.openMore()
        app.more.awaitRowFocused("Add feed")
        app.more.openFolders(firstFolderName = "News")

        // Field focus gates hardware keys: * must not open the dialog.
        app.feeds.focusFolderNameField()
        app.feeds.openDeleteFolderDialogByKey()
        app.waitForIdle()
        app.composeRule.onNodeWithText("Delete folder News?").assertDoesNotExist()

        app.feeds.releaseFolderNameField()
        app.feeds.awaitFolderListFocused("News")
        app.feeds.openDeleteFolderDialogByHint()
        app.confirmDialog.awaitShown("Delete folder News?")
        app.confirmDialog.cancel()
        app.confirmDialog.awaitDismissed("Delete folder News?")

        // Re-entering the field gates shortcuts again after the dismissal.
        app.feeds.focusFolderNameField()
        app.feeds.openDeleteFolderDialogByKey()
        app.waitForIdle()
        app.composeRule.onNodeWithText("Delete folder News?").assertDoesNotExist()

        // Positive control: with the list focused, * works again.
        app.feeds.focusFolderList("News")
        app.feeds.openDeleteFolderDialogByKey()
        app.confirmDialog.awaitShown("Delete folder News?")
    }

    @Test
    fun starAndTheDeleteHintShowNoDialogWhenThereAreNoFolders() {
        runBlocking { repository.getFolderByName("News")?.let { repository.deleteFolder(it.id) } }
        app.timeline.awaitHeader()
        app.timeline.openMore().openFolders()

        app.feeds.focusFolderList()

        // Both entry points are guarded: no folder to delete, no dialog to show.
        app.dispatchKey(KeyEvent.KEYCODE_STAR)
        app.waitForIdle()
        app.composeRule.onNodeWithText("Delete folder ").assertDoesNotExist()
        app.feeds.openDeleteFolderDialogByHint()
        app.waitForIdle()
        app.composeRule.onNodeWithText("Delete folder ").assertDoesNotExist()
        app.composeRule.onNodeWithText("Name: ").assertIsDisplayed()
    }

    @Test
    fun unsubscribeOpensFromRowFiveAndDismissesOnCancel() {
        openFeedDetail()
        app.feeds.openUnsubscribeDialog()
        app.confirmDialog.awaitShown("Unsubscribe from Test Feed?")
        app.confirmDialog.cancel()
        app.confirmDialog.awaitDismissed("Unsubscribe from Test Feed?")
    }

    private fun openFeedDetail() {
        app.timeline.awaitHeader()
        app.timeline.openMore()
        app.more.awaitRowFocused("Add feed")
        app.more.openFeeds(feedTitle = "Test Feed")
        app.feeds.awaitFeedFocused("Test Feed")
        app.feeds.openSelectedFeed()
        app.composeRule.waitUntilDoesNotExist(hasText("Unfiled", ignoreCase = true), timeoutMillis = 5_000)
        app.feeds.awaitDetailShown("Test Feed")
        app.feeds.awaitDetailListFocused()
    }

    private fun openFolders() {
        app.timeline.awaitHeader()
        app.timeline.openMore()
        app.more.awaitRowFocused("Add feed")
        app.more.openFolders(firstFolderName = "News", focusList = true)
        app.composeRule.onNodeWithText("News", substring = true).assertIsDisplayed()
    }
}
