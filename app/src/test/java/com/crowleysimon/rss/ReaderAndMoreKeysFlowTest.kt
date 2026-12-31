package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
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
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Reader's `#` (Search) and `*` (ArticleActions) global keys, `#` on More, and the
 * reader's neighbour-walk stack contract — all through the real `MainActivity`.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ReaderAndMoreKeysFlowTest {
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

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val feedId = repository.addFeed(
                title = "Keys Feed",
                feedUrl = "https://keys.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.upsertArticle(article("keys-one", feedId, ARTICLE_ONE, clock.millis()))
            repository.upsertArticle(article("keys-two", feedId, ARTICLE_TWO, clock.millis() - 3_600_000L))
            repository.upsertArticle(article("keys-three", feedId, ARTICLE_THREE, clock.millis() - 7_200_000L))
        }
    }

    @Test
    fun poundInTheReaderPushesSearchAndBackReturnsToTheReader() {
        openReader(ARTICLE_ONE)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_POUND), "# in the reader")
        app.search.awaitShown()

        app.goBack()
        app.reader.awaitShown()
        app.composeRule.onNodeWithText(ARTICLE_ONE).assertIsDisplayed()
    }

    @Test
    fun starInTheReaderPushesArticleActionsAndStarPopsBack() {
        openReader(ARTICLE_ONE)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_STAR), "* in the reader")
        app.reader.awaitActionLabel("1 Star")

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_STAR), "* on ArticleActions")
        app.reader.awaitShown()
        app.composeRule.onNodeWithText(ARTICLE_ONE).assertIsDisplayed()
    }

    @Test
    fun poundOnMorePushesSearchAndBackReturnsToMore() {
        openMore()

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_POUND), "# on More")
        app.search.awaitShown()

        app.goBack()
        app.more.awaitShown()
    }

    @Test
    fun readerNeighbourWalksReplaceTheTopEntryInsteadOfGrowingTheStack() {
        openReader(ARTICLE_ONE)

        app.composeRule.waitUntilExactlyOneExists(hasText("Actions"), timeoutMillis = 5_000)
        app.reader.previousArticle()
        app.reader.awaitArticle(ARTICLE_TWO)
        app.composeRule.waitUntilExactlyOneExists(hasText("Actions"), timeoutMillis = 5_000)
        app.reader.previousArticle()
        app.reader.awaitArticle(ARTICLE_THREE)
        app.composeRule.onNodeWithText("Previous").assertDoesNotExist()

        // One Back reaches the timeline (walk replaced rather than pushed).
        app.goBack()
        app.composeRule.waitUntilExactlyOneExists(hasText("State: All", substring = true), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText(ARTICLE_THREE).assertIsDisplayed()
        app.composeRule.onNodeWithText("Actions").assertDoesNotExist()
    }

    private fun openReader(title: String) {
        app.timeline.awaitLoaded()
        app.timeline.openAllFilter()
        app.timeline.awaitArticle(title)
        app.timeline.openFirstArticle()
        app.composeRule.waitUntilDoesNotExist(hasText("State: All", substring = true), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("Read aloud"), timeoutMillis = 5_000)
        app.reader.awaitArticle(title)
    }

    private fun openMore() {
        app.timeline.awaitHeader()
        app.timeline.openMore()
    }

    private fun keyConsumed(keyCode: Int): Boolean {
        val consumed = app.dispatchKey(keyCode)
        app.waitForIdle()
        return consumed
    }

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
        link = "https://keys.example/$id",
        publishedAt = publishedAt,
        feedHtml = "<p>Readable body for the reader keys test.</p>",
        extractedText = null,
        imageUrl = null,
        read = false,
        starred = false,
        savedOffline = false,
        firstSeenAt = publishedAt,
        updatedAt = publishedAt,
    )

    private companion object {
        const val ARTICLE_ONE = "Keys article one"
        const val ARTICLE_TWO = "Keys article two"
        const val ARTICLE_THREE = "Keys article three"
    }
}
