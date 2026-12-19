package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isEnabled
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.assertConsumed
import com.crowleysimon.rss.testing.dispatchKey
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
 *
 * `AppController` branches on the current screen for these keys; the existing flow
 * tests opened actions with OK and walked neighbours, but never dispatched `#`/`*` on
 * the reader/More or proved that a walk replaces the top entry rather than stacking
 * readers.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class ReaderAndMoreKeysFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val composeRule = createAndroidComposeRule<MainActivity>()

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
            // Newest first: one, then two, then three.
            repository.upsertArticle(article("keys-one", feedId, ARTICLE_ONE, clock.millis()))
            repository.upsertArticle(article("keys-two", feedId, ARTICLE_TWO, clock.millis() - 3_600_000L))
            repository.upsertArticle(article("keys-three", feedId, ARTICLE_THREE, clock.millis() - 7_200_000L))
        }
    }

    @Test
    fun poundInTheReaderPushesSearchAndBackReturnsToTheReader() {
        openReader(ARTICLE_ONE)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_POUND), "# in the reader")
        composeRule.waitUntilExactlyOneExists(hasText("Search: ", substring = true), timeoutMillis = 5_000)

        // Search is pushed on top of the reader: one Back returns to the reader, not
        // the timeline.
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("Previous"), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_ONE).assertIsDisplayed()
    }

    @Test
    fun starInTheReaderPushesArticleActionsAndStarPopsBack() {
        openReader(ARTICLE_ONE)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_STAR), "* in the reader")
        composeRule.waitUntilExactlyOneExists(hasText("1 Star"), timeoutMillis = 5_000)

        // ArticleActions is pushed on top of the reader: * pops back to it (GL-8's
        // behaviour is what makes the popped-to screen assertable).
        assertConsumed(keyConsumed(KeyEvent.KEYCODE_STAR), "* on ArticleActions")
        composeRule.waitUntilExactlyOneExists(hasText("Previous"), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_ONE).assertIsDisplayed()
    }

    @Test
    fun poundOnMorePushesSearchAndBackReturnsToMore() {
        openMore()

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_POUND), "# on More")
        composeRule.waitUntilExactlyOneExists(hasText("Search: ", substring = true), timeoutMillis = 5_000)

        // More stays underneath: one Back returns to it.
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
    }

    @Test
    fun readerNeighbourWalksReplaceTheTopEntryInsteadOfGrowingTheStack() {
        openAllFilter()
        openFirstRow(ARTICLE_ONE)

        // Left walks towards older articles; two Lefts land on the oldest, where the
        // Next hint is disabled. That pins where the walk ended.
        composeRule.waitUntilExactlyOneExists(hasText("Previous") and isEnabled(), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TWO), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Previous") and isEnabled(), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_THREE), timeoutMillis = 5_000)
        composeRule.onNodeWithText("Previous").assertIsNotEnabled()

        // One Back reaches the timeline. If the walk had pushed instead of replaced,
        // this Back would land on article two's reader, where Previous is enabled and
        // the filter bar is absent.
        goBack()
        composeRule.waitUntilExactlyOneExists(hasText("State: All", substring = true), timeoutMillis = 5_000)
        composeRule.onNodeWithText(ARTICLE_THREE).assertIsDisplayed()
        composeRule.onNodeWithText("Previous").assertDoesNotExist()
    }

    // --- helpers -------------------------------------------------------------------

    private fun goBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    /** The timeline's first filter field cycles Unread -> All, so OK is the whole switch. */
    private fun openAllFilter() {
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("State: All", substring = true), timeoutMillis = 5_000)
    }

    private fun openFirstRow(title: String) {
        composeRule.waitUntilExactlyOneExists(hasText(title), timeoutMillis = 5_000)
        // The timeline autofocuses the filter bar; the first Down enters the list.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilDoesNotExist(hasText("State: All", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Read aloud"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(title), timeoutMillis = 5_000)
    }

    private fun openReader(title: String) {
        openAllFilter()
        openFirstRow(title)
    }

    private fun openMore() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
    }

    private fun keyConsumed(keyCode: Int): Boolean {
        var consumed = false
        composeRule.runOnUiThread { consumed = composeRule.activity.dispatchKey(keyCode) }
        composeRule.waitForIdle()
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
