package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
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
import com.crowleysimon.rss.testing.robots.*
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
    val robot = activityRobot()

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
        robot.await(textMatcher("Search: ", substring = true), timeoutMillis = 5_000)

        // Search is pushed on top of the reader: one Back returns to the reader, not
        // the timeline.
        goBack()
        robot.await(textMatcher("Previous"), timeoutMillis = 5_000)
        robot.text(ARTICLE_ONE).requireDisplayed()
    }

    @Test
    fun starInTheReaderPushesArticleActionsAndStarPopsBack() {
        openReader(ARTICLE_ONE)

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_STAR), "* in the reader")
        robot.await(textMatcher("1 Star"), timeoutMillis = 5_000)

        // ArticleActions is pushed on top of the reader: * pops back to it (GL-8's
        // behaviour is what makes the popped-to screen assertable).
        assertConsumed(keyConsumed(KeyEvent.KEYCODE_STAR), "* on ArticleActions")
        robot.await(textMatcher("Previous"), timeoutMillis = 5_000)
        robot.text(ARTICLE_ONE).requireDisplayed()
    }

    @Test
    fun poundOnMorePushesSearchAndBackReturnsToMore() {
        openMore()

        assertConsumed(keyConsumed(KeyEvent.KEYCODE_POUND), "# on More")
        robot.await(textMatcher("Search: ", substring = true), timeoutMillis = 5_000)

        // More stays underneath: one Back returns to it.
        goBack()
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
    }

    @Test
    fun readerNeighbourWalksReplaceTheTopEntryInsteadOfGrowingTheStack() {
        openAllFilter()
        openFirstRow(ARTICLE_ONE)

        // Left walks towards older articles; two Lefts land on the oldest, where the
        // Next hint is disabled. That pins where the walk ended.
        robot.await(textMatcher("Previous") and enabledMatcher(), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        robot.await(textMatcher(ARTICLE_TWO), timeoutMillis = 5_000)
        robot.await(textMatcher("Previous") and enabledMatcher(), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionLeft) }
        robot.await(textMatcher(ARTICLE_THREE), timeoutMillis = 5_000)
        robot.text("Previous").requireDisabled()

        // One Back reaches the timeline. If the walk had pushed instead of replaced,
        // this Back would land on article two's reader, where Previous is enabled and
        // the filter bar is absent.
        goBack()
        robot.await(textMatcher("State: All", substring = true), timeoutMillis = 5_000)
        robot.text(ARTICLE_THREE).requireDisplayed()
        robot.text("Previous").refutePresent()
    }

    // --- helpers -------------------------------------------------------------------

    private fun goBack() {
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    /** The timeline's first filter field cycles Unread -> All, so OK is the whole switch. */
    private fun openAllFilter() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("State: All", substring = true), timeoutMillis = 5_000)
    }

    private fun openFirstRow(title: String) {
        robot.await(textMatcher(title), timeoutMillis = 5_000)
        // The timeline autofocuses the filter bar; the first Down enters the list.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.awaitNone(textMatcher("State: All", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("Read aloud"), timeoutMillis = 5_000)
        robot.await(textMatcher(title), timeoutMillis = 5_000)
    }

    private fun openReader(title: String) {
        openAllFilter()
        openFirstRow(title)
    }

    private fun openMore() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
    }

    private fun keyConsumed(keyCode: Int): Boolean {
        var consumed = false
        robot.runOnUiThread { consumed = robot.host.dispatchKey(keyCode) }
        robot.idle()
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
