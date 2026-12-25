package com.crowleysimon.rss

import android.Manifest
import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.testing.FakeFeedSearchClient
import com.crowleysimon.rss.testing.TestFeedNetwork
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config

/**
 * Find a feed by keyword, preview it, subscribe, and land back on the same result
 * list with the row now marked Subscribed — the whole point of keeping the query
 * and results alive while the preview is on top.
 *
 * The preview's live verification runs against the default fake fetcher (304), so
 * it reports the feed as unreachable. That is the real "offline Feedly result"
 * case the preview was built for: subscribing must still work.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class FeedSearchFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val robot = activityRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    private val client = FakeFeedSearchClient()

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking { database.clearAllTables() }
        // Subscribing pops the preview once the notification prompt is settled.
        // Robolectric denies the permission by default and the request would never
        // be answered, so grant it: this test is about search -> preview -> subscribe.
        Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .grantPermissions(Manifest.permission.POST_NOTIFICATIONS)
        client.results = listOf(
            FeedSearchResult(
                feedUrl = "https://theverge.example/rss",
                title = "The Verge",
                description = "Tech, science and culture",
                website = "https://theverge.example",
                iconUrl = null,
                subscribers = 1_400_000,
            ),
        )
        TestFeedNetwork.installSearchClient(client)
    }

    @After
    fun tearDown() {
        TestFeedNetwork.uninstall()
    }

    @Test
    fun searchingThenSubscribingReturnsToTheResultListWithTheFeedMarkedSubscribed() {
        openAddFeed()
        robot.select(editableMatcher())
            .performAction(SemanticsActions.RequestFocus)
        robot.select(editableMatcher()).enterText("verge")

        // Down submits the draft and hands the keypad to the results.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.await(textMatcher("The Verge", substring = true), timeoutMillis = 5_000)
        assertEquals(listOf("verge"), client.queries)

        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Feed preview"), timeoutMillis = 5_000)
        // Wait for the outgoing Add feed screen to leave before reading the preview:
        // AnimatedContent keeps both composed for the length of the slide.
        robot.awaitNone(textMatcher("Add feed"), timeoutMillis = 5_000)
        // The default fetcher answers 304, so the live verification fails and the
        // preview says so without blocking the subscribe action.
        robot.await(textMatcher("Couldn't reach feed"), timeoutMillis = 10_000)
        robot.await(textMatcher("Subscribe", substring = true), timeoutMillis = 5_000)

        // Subscribe is row 1 and the preview's list owns focus on arrival.
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.await(textMatcher("Add feed"), timeoutMillis = 5_000)
        robot.await(textMatcher("Subscribed"), timeoutMillis = 5_000)
        val feeds = runBlocking { repository.observeFeeds().first() }
        assertEquals(1, feeds.size)
        assertEquals("https://theverge.example/rss", feeds.single().feedUrl)
        assertEquals("The Verge", feeds.single().title)
    }

    private fun openAddFeed() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Search or URL: "), timeoutMillis = 5_000)
    }
}
