package com.crowleysimon.rss

import android.Manifest
import android.app.Application
import androidx.compose.ui.test.hasText
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.testing.FakeFeedSearchClient
import com.crowleysimon.rss.testing.TestFeedNetwork
import com.crowleysimon.rss.testing.robots.RssAppRobot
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
 * list with the row now marked Subscribed.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class FeedSearchFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    private val client = FakeFeedSearchClient()

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking { database.clearAllTables() }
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
        app.timeline.awaitLoaded()
        app.timeline.openMore().openAddFeed()
        app.addFeed.submitQuery("verge")

        app.composeRule.waitUntilExactlyOneExists(hasText("The Verge", substring = true), timeoutMillis = 5_000)
        assertEquals(listOf("verge"), client.queries)

        app.addFeed.openSelectedResult()
        app.addFeed.awaitPreviewShown()
        // The default fetcher answers 304, so the live verification fails and the
        // preview says so without blocking the subscribe action.
        app.composeRule.waitUntilExactlyOneExists(
            hasText("Couldn't reach feed"),
            timeoutMillis = 10_000,
        )
        app.composeRule.waitUntilExactlyOneExists(hasText("Subscribe", substring = true), timeoutMillis = 5_000)

        app.addFeed.openSelectedResult()

        app.composeRule.waitUntilExactlyOneExists(hasText("Add feed"), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("Subscribed"), timeoutMillis = 5_000)
        val feeds = runBlocking { repository.observeFeeds().first() }
        assertEquals(1, feeds.size)
        assertEquals("https://theverge.example/rss", feeds.single().feedUrl)
        assertEquals("The Verge", feeds.single().title)
    }
}
