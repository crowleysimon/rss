package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Before
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The FeedDetail editing paths, driven through the real `MainActivity` and persisted to
 * the real Room database.
 *
 * The screen's folder row cycles an inline picker and the name row hosts an inline
 * editor whose commit/Back behaviour lives in the screen's key handler; the existing
 * tests proved digits reach the field and that the delete dialog works, but never
 * committed an edit or moved the folder. This pins all four outcomes.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class FeedDetailEditingFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val robot = activityRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Inject
    lateinit var clock: Clock

    private lateinit var newsId: String
    private lateinit var techId: String
    private lateinit var feedId: String

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            newsId = repository.addFolder("News")
            techId = repository.addFolder("Tech")
            feedId = repository.addFeed(
                title = FEED,
                feedUrl = "https://editing.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = newsId,
            )
            val now = clock.millis()
            repository.upsertArticle(
                ArticleEntity(
                    id = ARTICLE_ID,
                    feedId = feedId,
                    guid = ARTICLE_ID,
                    title = "Unread article",
                    author = null,
                    link = "https://editing.example/a",
                    publishedAt = now,
                    feedHtml = "<p>Body.</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = now,
                    updatedAt = now,
                ),
            )
        }
    }

    @Test
    fun leftAndRightOnTheFolderRowCycleThroughNoneAndFoldersAndPersist() {
        openFeedDetail()
        robot.text("1 Folder: News").requireDisplayed()

        // Right steps News -> Tech.
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.await(textMatcher("1 Folder: Tech"), timeoutMillis = 5_000)
        robot.waitUntil(timeoutMillis = 5_000) { storedFolderId() == techId }

        // Left steps back.
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        robot.await(textMatcher("1 Folder: News"), timeoutMillis = 5_000)
        robot.waitUntil(timeoutMillis = 5_000) { storedFolderId() == newsId }

        // Left again from the first folder wraps past the front to None.
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        robot.await(textMatcher("1 Folder: None"), timeoutMillis = 5_000)
        robot.waitUntil(timeoutMillis = 5_000) { storedFolderId() == null }
    }

    @Test
    fun renamingFromTheNameRowCommitsOnOkAndPersists() {
        openFeedDetail()

        // Name is row 2; OK starts the inline editor with the current title loaded.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        awaitFocused(editableMatcher())
        robot.select(editableMatcher()).clear()
        robot.select(editableMatcher()).enterText(RENAMED)

        // OK commits the editor.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("2 Name: $RENAMED"), timeoutMillis = 5_000)
        robot.waitUntil(timeoutMillis = 5_000) { storedTitle() == RENAMED }
        robot.text(RENAMED).requireDisplayed()
    }

    @Test
    fun downReleasesTheRenameFieldSoOkCommitsAndTheHintsFlip() {
        openFeedDetail()

        // Name is row 2. Before the editor opens, the normal list omits obvious hints.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.tag("hint-bar").refutePresent()

        // OK starts the inline editor with the field focused and the IME up.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        awaitFocused(editableMatcher())
        robot.select(editableMatcher()).clear()
        robot.select(editableMatcher()).enterText(RENAMED)

        // While the buttonless inline draft is open, OK · Save is shown.
        robot.text("Close").refutePresent()
        robot.texts("Save").requireCount(1)

        // Down releases the field: the IME drops and the keypad reaches the list
        // again, instead of the direction being consumed as a no-op.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitNoFocus(editableMatcher())
        robot.select(editableMatcher()).requireUnfocused()

        // OK on the still-selected Name row commits through the row's own handler.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("2 Name: $RENAMED"), timeoutMillis = 5_000)
        robot.waitUntil(timeoutMillis = 5_000) { storedTitle() == RENAMED }
        robot.text(RENAMED).requireDisplayed()
        robot.tag("hint-bar").refutePresent()
    }

    @Test
    fun backWhileRenamingCancelsTheDraftAndClosesTheEditor() {
        openFeedDetail()

        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        awaitFocused(editableMatcher())
        robot.select(editableMatcher()).clear()
        robot.select(editableMatcher()).enterText(RENAMED)

        // Back is the editor's own handler while renaming: it cancels the draft and
        // stays on the screen rather than overwriting the feed title or popping.
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }

        robot.await(textMatcher("2 Name: $FEED"), timeoutMillis = 5_000)
        robot.waitUntil(timeoutMillis = 5_000) { storedTitle() == FEED }
        robot.select(editableMatcher()).refutePresent()
    }

    @Test
    fun markAllReadShowsTheStatusAndPersists() {
        openFeedDetail()

        // Mark all read is row 4.
        repeat(3) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("All articles marked read"), timeoutMillis = 5_000)
        robot.waitUntil(timeoutMillis = 5_000) { articleIsRead() }
    }

    // --- helpers -------------------------------------------------------------------

    private val focusedNodes = matcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    private fun awaitFocused(inside: RobotSelector) {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(inside)).fetch().isNotEmpty()
        }
    }

    private fun awaitNoFocus(inside: RobotSelector) {
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(focusedNodes.and(inside)).fetch().isEmpty()
        }
    }

    /** More -> Feeds -> the seeded feed's detail screen, with the list focused. */
    private fun openFeedDetail() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        awaitFocused(containing(textMatcher("1 Add feed")))
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("1 $FEED", substring = true), timeoutMillis = 5_000)
        awaitFocused(containing(textMatcher(FEED, substring = true)))
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("1 Folder: News"), timeoutMillis = 5_000)
        awaitFocused(containing(textMatcher("Refresh now", substring = true)))
    }

    private fun storedTitle(): String? = runBlocking { repository.getFeed(feedId)?.title }

    private fun storedFolderId(): String? = runBlocking { repository.getFeed(feedId)?.folderId }

    private fun articleIsRead(): Boolean = runBlocking { repository.getArticle(ARTICLE_ID)!!.read }

    private companion object {
        const val FEED = "Editing Feed"
        const val RENAMED = "Renamed Feed"
        const val ARTICLE_ID = "editing-article"
    }
}
