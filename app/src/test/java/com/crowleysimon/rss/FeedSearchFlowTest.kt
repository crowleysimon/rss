package com.crowleysimon.rss

import android.Manifest
import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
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
    val composeRule = createAndroidComposeRule<MainActivity>()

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
        composeRule.onNode(hasSetTextAction())
            .performSemanticsAction(SemanticsActions.RequestFocus)
        composeRule.onNode(hasSetTextAction()).performTextInput("verge")

        // Down submits the draft and hands the keypad to the results.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitUntilExactlyOneExists(hasText("The Verge", substring = true), timeoutMillis = 5_000)
        assertEquals(listOf("verge"), client.queries)

        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Feed preview"), timeoutMillis = 5_000)
        // Wait for the outgoing Add feed screen to leave before reading the preview:
        // AnimatedContent keeps both composed for the length of the slide.
        composeRule.waitUntilDoesNotExist(hasText("Add feed"), timeoutMillis = 5_000)
        // The default fetcher answers 304, so the live verification fails and the
        // preview says so without blocking the subscribe action.
        composeRule.waitUntilExactlyOneExists(
            hasText("Couldn't reach feed"),
            timeoutMillis = 10_000,
        )
        composeRule.waitUntilExactlyOneExists(hasText("Subscribe", substring = true), timeoutMillis = 5_000)

        // Subscribe is row 1 and the preview's list owns focus on arrival.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilExactlyOneExists(hasText("Add feed"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Subscribed"), timeoutMillis = 5_000)
        val feeds = runBlocking { repository.observeFeeds().first() }
        assertEquals(1, feeds.size)
        assertEquals("https://theverge.example/rss", feeds.single().feedUrl)
        assertEquals("The Verge", feeds.single().title)
    }

    private fun openAddFeed() {
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Search or URL: "), timeoutMillis = 5_000)
    }
}
