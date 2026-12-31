package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.assertConsumed
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The key-repeat contract, end to end through the real `MainActivity`.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class KeyRepeatFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Inject
    lateinit var clock: Clock

    private var feedId: String = ""

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            feedId = repository.addFeed(
                title = FEED_TITLE,
                feedUrl = "https://repeat.example/feed.xml",
                siteUrl = "https://repeat.example",
                description = null,
                iconUrl = null,
                folderId = null,
            )
            val publishedAt = clock.millis()
            repository.upsertArticle(
                article(
                    id = ARTICLE_ID,
                    feedId = feedId,
                    title = ARTICLE_TITLE,
                    publishedAt = publishedAt,
                ),
            )
        }
    }

    @Test
    fun theGlobalKeysAreConsumedAndBackAtTheRootFinishesTheApp() {
        openTimeline()

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_CALL), "Call at the root")

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_STAR), "* at the root")
        app.more.awaitShown()
        app.goBack()
        app.timeline.awaitArticle(ARTICLE_TITLE)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_POUND), "# at the root")
        app.search.awaitShown()
        app.goBack()
        app.timeline.awaitArticle(ARTICLE_TITLE)

        app.dispatchKey(KeyEvent.KEYCODE_BACK)
        assertTrue(
            "Back at the root has nothing to pop, so it finishes the app",
            app.activity.isFinishing,
        )
    }

    @Test
    fun heldOkOnTheStarRowStarsTheArticleOnceAndOnlyOnce() {
        openArticleActions()
        app.composeRule.onNodeWithText("1 Star").assertIsDisplayed()

        app.holdKey(KeyEvent.KEYCODE_DPAD_CENTER)
        app.await { articleIsStarred() }

        assertTrue("held OK should have starred the article exactly once", articleIsStarred())
        app.reader.awaitActionLabel("1 Unstar")

        app.pressKey(Key.DirectionCenter)
        app.await { !articleIsStarred() }
        assertFalse(articleIsStarred())
        app.reader.awaitActionLabel("1 Star")
    }

    @Test
    fun heldOkOnSaveOfflineSavesTheArticleAndDoesNotSaveItTwice() {
        openArticleActions()
        app.pressKeys(Key.DirectionDown, 4)
        app.composeRule.onNodeWithText("5 Save offline").assertIsDisplayed()

        app.holdKey(KeyEvent.KEYCODE_DPAD_CENTER)
        app.await { articleIsSavedOffline() }

        assertTrue("held OK should have saved the article offline exactly once", articleIsSavedOffline())
        app.reader.awaitActionLabel("5 Remove offline")

        app.pressKey(Key.DirectionCenter)
        app.await { !articleIsSavedOffline() }
        assertFalse(articleIsSavedOffline())
    }

    @Test
    fun heldCallInTheReaderTogglesTheStarOnceAndOnlyOnce() {
        openReader()

        app.holdKey(KeyEvent.KEYCODE_CALL)
        app.await { articleIsStarred() }
        assertTrue("held Call should have starred the article exactly once", articleIsStarred())

        app.holdKey(KeyEvent.KEYCODE_CALL)
        app.await { !articleIsStarred() }
        assertFalse("a second held Call should unstar exactly once", articleIsStarred())
    }

    @Test
    fun heldStarOpensMoreExactlyOnceSoBackLandsOnTheTimeline() {
        openTimeline()

        app.holdKey(KeyEvent.KEYCODE_STAR)
        app.more.awaitShown()

        app.goBack()
        app.timeline.awaitLoaded()
        app.composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    @Test
    fun heldPoundOpensSearchExactlyOnceSoBackLandsOnTheTimeline() {
        openTimeline()

        app.holdKey(KeyEvent.KEYCODE_POUND)
        app.composeRule.waitUntilExactlyOneExists(hasText("Results"), timeoutMillis = 5_000)

        app.goBack()
        app.timeline.awaitLoaded()
        app.composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    @Test
    fun heldNumberShortcutRunsTheRowExactlyOnce() {
        openMore()
        app.holdKey(KeyEvent.KEYCODE_2)
        app.composeRule.waitUntilDoesNotExist(hasText("1 Add feed"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Unfiled", substring = true).assertIsDisplayed()

        app.goBack()
        app.more.awaitShown()
    }

    @Test
    fun aHeldDirectionMovesFocusOncePerRepeatBecauseDirectionsAreNotGuarded() {
        openMore()

        app.pressKey(Key.DirectionDown)
        app.waitForIdle()

        app.holdKey(KeyEvent.KEYCODE_DPAD_DOWN)
        app.pressKey(Key.DirectionDown)
        app.pressKey(Key.DirectionCenter)
        app.settings.awaitShown()
    }

    @Test
    fun aHeldOkOpensTheReaderExactlyOnceSoBackReturnsToTheTimeline() {
        openTimeline()
        app.timeline.focusList()

        app.holdKey(KeyEvent.KEYCODE_DPAD_CENTER)
        app.composeRule.waitUntilDoesNotExist(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()

        app.goBack()
        app.timeline.awaitLoaded()

        assertTrue(articleIsRead())
        app.composeRule.onNodeWithText("No articles here yet").assertIsDisplayed()
    }

    @Test
    fun aHeldOkInTheReaderOpensActionsExactlyOnceSoStarReturnsToTheReader() {
        openReader()

        app.holdKey(KeyEvent.KEYCODE_DPAD_CENTER)
        app.composeRule.waitUntilDoesNotExist(hasText("Read aloud"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("1 Star").assertIsDisplayed()

        app.dispatchKey(KeyEvent.KEYCODE_STAR)
        app.reader.awaitShown()
        app.composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    @Test
    fun aHeldOkOnTheFilterBarCyclesTheStateFilterOnceAndOnlyOnce() {
        openTimeline()
        app.composeRule.onNodeWithText("State: Unread", substring = true).assertIsDisplayed()

        app.holdKey(KeyEvent.KEYCODE_DPAD_CENTER)

        app.composeRule.waitUntilExactlyOneExists(hasText("State: All", substring = true), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("State: Unread", substring = true).assertDoesNotExist()
        app.composeRule.onNodeWithText(ARTICLE_TITLE).assertIsDisplayed()
    }

    @Test
    fun aHeldDownOnTheFilterBarWalksIntoTheListOncePerRepeatBecauseDirectionsAreNotGuarded() {
        seedArticles()
        openTimeline()

        app.holdKey(KeyEvent.KEYCODE_DPAD_DOWN)
        app.dispatchKey(KeyEvent.KEYCODE_DPAD_CENTER)

        app.composeRule.onNodeWithText(ARTICLE_SEED_TITLES.last()).assertIsDisplayed()
    }

    @Test
    fun aHeldOkOnAFolderRowOpensItForRenamingAndDoesNotCommitTheRename() {
        seedFolders()
        openFolders()

        app.holdKey(KeyEvent.KEYCODE_DPAD_CENTER)

        app.composeRule.onNode(hasSetTextAction()).assertTextEquals(FOLDER_NAMES.first())

        app.composeRule.onNode(hasSetTextAction()).performTextClearance()
        app.composeRule.onNode(hasSetTextAction()).performTextInput(RENAMED_FOLDER)
        app.dispatchKey(KeyEvent.KEYCODE_DPAD_CENTER)
        app.composeRule.waitUntilExactlyOneExists(hasText("1 $RENAMED_FOLDER"), timeoutMillis = 5_000)
    }

    @Test
    fun aHeldOkOnTheFeedNameRowOpensTheRenameEditorAndDoesNotCommitIt() {
        openFeedDetail()

        app.pressKey(Key.DirectionDown)
        app.holdKey(KeyEvent.KEYCODE_DPAD_CENTER)

        app.composeRule.onNode(hasSetTextAction()).assertTextEquals(FEED_TITLE)

        app.composeRule.onNode(hasSetTextAction()).performTextClearance()
        app.composeRule.onNode(hasSetTextAction()).performTextInput(RENAMED_FEED)
        app.dispatchKey(KeyEvent.KEYCODE_DPAD_CENTER)
        app.composeRule.waitUntilExactlyOneExists(hasText("2 Name: $RENAMED_FEED"), timeoutMillis = 5_000)
        app.await { storedFeedTitle() == RENAMED_FEED }
        assertEquals(RENAMED_FEED, storedFeedTitle())
    }

    @Test
    fun aHeldDownWalksTheFolderRowsOncePerRepeatBecauseDirectionsAreNotGuarded() {
        seedFolders()
        openFolders()

        app.holdKey(KeyEvent.KEYCODE_DPAD_DOWN)
        app.dispatchKey(KeyEvent.KEYCODE_DPAD_CENTER)

        app.composeRule.onNode(hasSetTextAction()).assertTextEquals(FOLDER_NAMES.last())
    }

    @Test
    fun aHeldRightCarriesTheSelectedFolderDownOneRowPerRepeat() {
        seedFolders()
        openFolders()

        app.holdKey(KeyEvent.KEYCODE_DPAD_RIGHT)

        app.composeRule.waitUntilExactlyOneExists(hasText("1 ${FOLDER_NAMES[1]}"), timeoutMillis = 5_000)
        assertEquals(
            "a held Right should carry the selected folder to the bottom, not swap one pair back and forth",
            FOLDER_NAMES.drop(1) + FOLDER_NAMES.first(),
            runBlocking { folderNames() },
        )

        app.dispatchKey(KeyEvent.KEYCODE_DPAD_CENTER)
        app.composeRule.onNode(hasSetTextAction()).assertTextEquals(FOLDER_NAMES.first())
    }

    @Test
    fun aHeldLeftCarriesTheSelectedFolderUpOneRowPerRepeat() {
        seedFolders()
        openFolders()
        app.holdKey(KeyEvent.KEYCODE_DPAD_DOWN)

        app.holdKey(KeyEvent.KEYCODE_DPAD_LEFT)

        app.composeRule.waitUntilExactlyOneExists(hasText("1 ${FOLDER_NAMES.last()}"), timeoutMillis = 5_000)
        assertEquals(
            "a held Left should carry the selected folder to the top, not swap one pair back and forth",
            listOf(FOLDER_NAMES.last()) + FOLDER_NAMES.dropLast(1),
            runBlocking { folderNames() },
        )
    }

    private fun keyConsumed(keyCode: Int, repeatCount: Int = 0): Boolean {
        val consumed = app.dispatchKey(keyCode, repeatCount)
        app.waitForIdle()
        return consumed
    }

    private fun seedArticles() {
        runBlocking {
            ARTICLE_SEED_TITLES.forEachIndexed { index, title ->
                repository.upsertArticle(
                    article(
                        id = "seed-article-$index",
                        feedId = feedId,
                        title = title,
                        publishedAt = clock.millis() - (index + 1) * 60_000L,
                    ),
                )
            }
        }
    }

    private fun seedFolders() {
        runBlocking { FOLDER_NAMES.forEach { repository.addFolder(it) } }
    }

    private fun openFolders() {
        openMore()
        app.more.openFolders(firstFolderName = "1 ${FOLDER_NAMES.first()}")
        app.feeds.releaseFolderNameField()
        app.await { listHasFocus("1 ${FOLDER_NAMES.first()}") }
    }

    private fun openFeedDetail() {
        openMore()
        app.more.openFeeds(feedTitle = "1 $FEED_TITLE")
        app.await { listHasFocus("1 $FEED_TITLE") }
        app.feeds.openSelectedFeed()
        app.composeRule.waitUntilExactlyOneExists(hasText("1 Folder: None", substring = true), timeoutMillis = 5_000)
        app.feeds.awaitDetailShown(FEED_TITLE)
        app.await { listHasFocus("Refresh now") }
    }

    private fun listHasFocus(label: String): Boolean {
        val focused = SemanticsMatcher("focused") {
            it.config.getOrElse(SemanticsProperties.Focused) { false }
        }
        return app.composeRule.onAllNodes(
            focused.and(hasAnyDescendant(hasText(label, substring = true))),
            useUnmergedTree = true,
        ).fetchSemanticsNodes().isNotEmpty()
    }

    private fun folderNames(): List<String> =
        runBlocking { repository.observeFolders().first().map { it.name } }

    private fun storedFeedTitle(): String? =
        runBlocking { repository.getFeed(feedId)?.title }

    private fun openTimeline() {
        app.timeline.awaitLoaded()
        app.timeline.awaitArticle(ARTICLE_TITLE)
    }

    private fun openMore() {
        openTimeline()
        app.timeline.openMore()
    }

    private fun openReader() {
        openTimeline()
        app.timeline.openFirstArticle()
        app.reader.awaitShown()
    }

    private fun openArticleActions() {
        openReader()
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilDoesNotExist(hasText("Read aloud"), timeoutMillis = 5_000)
        app.reader.awaitActionLabel("1 Star")
    }

    private fun articleIsStarred(): Boolean =
        runBlocking { repository.getArticle(ARTICLE_ID)!!.starred }

    private fun articleIsSavedOffline(): Boolean =
        runBlocking { repository.getArticle(ARTICLE_ID)!!.savedOffline }

    private fun articleIsRead(): Boolean =
        runBlocking { repository.getArticle(ARTICLE_ID)!!.read }

    private fun article(
        id: String,
        feedId: String,
        title: String,
        publishedAt: Long,
    ) = ArticleEntity(
        id = id,
        feedId = feedId,
        guid = id,
        title = title,
        author = null,
        link = "https://repeat.example/articles/$id",
        publishedAt = publishedAt,
        feedHtml = "<p>Readable body for the repeat test.</p>",
        extractedText = null,
        imageUrl = null,
        read = false,
        starred = false,
        savedOffline = false,
        firstSeenAt = publishedAt,
        updatedAt = publishedAt,
    )

    private companion object {
        const val ARTICLE_ID = "repeat-article"
        const val ARTICLE_TITLE = "Held key article"
        const val FEED_TITLE = "Repeat Feed"
        const val RENAMED_FEED = "Renamed Repeat Feed"
        const val RENAMED_FOLDER = "Foxtrot"
        val ARTICLE_SEED_TITLES = listOf("Second article", "Third article", "Fourth article")
        val FOLDER_NAMES = listOf("Alpha", "Bravo", "Charlie", "Delta", "Echo")
    }
}
