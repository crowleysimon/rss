package com.crowleysimon.rss

import android.Manifest
import android.app.Application
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.testing.MockFeedNetworkRule
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.first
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
 * The organising features — choosing what the timeline shows, and the folders that
 * grouping depends on — plus the notification prompt that stands between a user and a
 * finished subscription.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class SourceAndFolderFlowTest {
    @get:Rule(order = -1)
    val network = MockFeedNetworkRule()

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Inject
    lateinit var settings: SettingsStore

    @Inject
    lateinit var clock: Clock

    private var newsId: String = ""
    private var techId: String = ""

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val news = repository.addFolder("News")
            val tech = repository.addFolder("Tech")
            newsId = repository.addFeed(
                title = "Daily News",
                feedUrl = "https://news.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = news,
            )
            techId = repository.addFeed(
                title = "Deep Tech",
                feedUrl = "https://tech.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = tech,
            )
            addArticle(newsId, "news-one", "Market falls", hoursAgo = 1)
            addArticle(techId, "tech-one", "Compiler released", hoursAgo = 2)
        }
    }

    // ----------------------------------------------------------- source picker

    @Test
    fun choosingAFolderInTheSourcePickerNarrowsTheTimelineAndTheUnreadCount() {
        awaitTimeline()
        app.timeline.openSourcePicker()

        app.pressKey(Key.DirectionDown)
        app.composeRule.waitUntilAtLeastOneExists(hasText("News", substring = true), timeoutMillis = 5_000)
        app.pressKey(Key.DirectionCenter)

        app.composeRule.waitUntilDoesNotExist(hasText("Source"), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(
            hasText("1 unread", substring = true),
            timeoutMillis = 5_000,
        )
        app.composeRule.onNodeWithText("Market falls").assertIsDisplayed()
        app.composeRule.onNodeWithText("Compiler released").assertDoesNotExist()
        app.composeRule.onNodeWithText("Source: News", substring = true).assertIsDisplayed()
    }

    @Test
    fun choosingAllFeedsAgainWidensTheTimelineBackToEverything() {
        chooseSource("News")
        app.composeRule.waitUntilExactlyOneExists(
            hasText("1 unread", substring = true),
            timeoutMillis = 5_000,
        )

        app.timeline.openSourcePicker()
        app.pressKey(Key.DirectionUp)
        app.pressKey(Key.DirectionCenter)

        app.composeRule.waitUntilDoesNotExist(hasText("Source"), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(
            hasText("2 unread", substring = true),
            timeoutMillis = 5_000,
        )
        app.composeRule.onNodeWithText("Market falls").assertIsDisplayed()
        app.composeRule.onNodeWithText("Compiler released").assertIsDisplayed()
    }

    // ---------------------------------------------------------------- folders

    @Test
    fun reorderingFoldersChangesTheOrderTheFeedsScreenListsThemIn() {
        openFolders()
        app.pressKey(Key.DirectionRight)

        app.composeRule.waitUntilExactlyOneExists(hasText("1 Tech"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("1 Tech").assertIsDisplayed()
        assertEquals(
            "the order the user arranged should be the stored order",
            listOf("Tech", "News"),
            runBlocking { folderNames() },
        )

        openFeeds()
        assertEquals(
            "the first section listed should be the folder the user moved up",
            "TECH",
            firstSectionHeader("TECH", "NEWS"),
        )
    }

    @Test
    fun renamingAFolderChangesTheNameEverywhereItIsShown() {
        openFolders()
        app.pressKey(Key.DirectionCenter)
        app.feeds.enterFolderName("World", clearFirst = true)
        app.pressKey(Key.DirectionCenter)

        app.composeRule.waitUntilExactlyOneExists(hasText("1 World"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("1 World").assertIsDisplayed()
        app.composeRule.onNodeWithText("2 Tech").assertIsDisplayed()
        assertEquals(
            "the renamed folder should be the stored one",
            listOf("World", "Tech"),
            runBlocking { folderNames() },
        )

        openFeeds()
        app.composeRule.onNodeWithText("WORLD").assertIsDisplayed()
        app.composeRule.onNodeWithText("NEWS").assertDoesNotExist()
    }

    // --------------------------------------------------- subscription + prompt

    @Test
    fun subscribingWithTheNotificationPermissionMissingStoresTheFeedAndAsks() {
        network.enqueueFeed(
            title = "Prompted Feed",
            items = listOf(item("prompted-1", "Prompted article", hoursAgo = 1)),
        )
        runBlocking { database.clearAllTables() }
        denyNotificationPermission()

        openAddFeed()
        typeUrlAndFetchPreview()
        app.composeRule.onNodeWithText("Subscribe", substring = true).assertIsDisplayed()
        app.pressKey(Key.DirectionCenter)

        app.await { lastRequestedPermission() == Manifest.permission.POST_NOTIFICATIONS }
        assertEquals(
            "the screen should ask for notifications when subscribing without them",
            Manifest.permission.POST_NOTIFICATIONS,
            lastRequestedPermission(),
        )
        app.composeRule.onNodeWithText("Feed preview").assertIsDisplayed()
        val feed = runBlocking { repository.getFeedByUrl(network.feedUrl()) }
        assertNotNull("the subscription must be stored even though the prompt is unanswered", feed)
        assertEquals("Prompted Feed", feed!!.title)
    }

    @Test
    fun aSecondSubscriptionAfterThePromptWasAnsweredDoesNotAskAgain() {
        network.enqueueFeed(
            title = "Quiet Feed",
            items = listOf(item("quiet-1", "Quiet article", hoursAgo = 1)),
        )
        denyNotificationPermission()
        runBlocking {
            settings.setNotificationsPrompted(true)
            settings.setNotificationsEnabled(true)
        }

        openAddFeed()
        typeUrlAndFetchPreview()
        app.pressKey(Key.DirectionCenter)

        app.composeRule.waitUntilExactlyOneExists(hasText("Add feed"), timeoutMillis = 10_000)
        assertNull(
            "a second subscription must not ask again once the user has been prompted",
            lastRequestedPermission(),
        )
        assertNotNull(runBlocking { repository.getFeedByUrl(network.feedUrl()) })
    }

    // ---------------------------------------------------------------- helpers

    private fun openAddFeed() {
        app.timeline.awaitLoaded()
        app.timeline.openMore().openAddFeed()
        app.composeRule.waitUntilExactlyOneExists(
            hasText(
                ApplicationProvider.getApplicationContext<Application>()
                    .getString(R.string.addfeed_search_or_url_label),
            ),
            timeoutMillis = 5_000,
        )
    }

    private fun typeUrlAndFetchPreview() {
        app.composeRule.onNode(hasSetTextAction()).performTextInput(network.feedUrl())
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(
            hasText("Subscribe", substring = true),
            timeoutMillis = 10_000,
        )
    }

    private fun denyNotificationPermission() {
        Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun lastRequestedPermission(): String? =
        Shadows.shadowOf(app.activity).lastRequestedPermission?.requestedPermissions
            ?.singleOrNull()

    private suspend fun folderNames(): List<String> =
        repository.observeFolders().first().map { it.name }

    private suspend fun addArticle(feedId: String, id: String, title: String, hoursAgo: Long) {
        repository.upsertArticle(
            ArticleEntity(
                id = id,
                feedId = feedId,
                guid = id,
                title = title,
                author = null,
                link = null,
                publishedAt = clock.millis() - hoursAgo * 3_600_000L,
                feedHtml = "<p>Body for $title.</p>",
                extractedText = null,
                imageUrl = null,
                read = false,
                starred = false,
                savedOffline = false,
                firstSeenAt = clock.millis() - hoursAgo * 3_600_000L,
                updatedAt = clock.millis(),
            ),
        )
    }

    private fun item(guid: String, title: String, hoursAgo: Long) =
        MockFeedNetworkRule.FeedItem(
            title = title,
            link = "https://served.example/$guid",
            guid = guid,
            pubDate = RFC_1123.format(
                Instant.ofEpochMilli(clock.millis()).minus(hoursAgo, ChronoUnit.HOURS)
                    .atZone(ZoneOffset.UTC),
            ),
        )

    private fun awaitTimeline() {
        app.timeline.awaitLoaded()
        app.timeline.awaitArticle("Market falls")
    }

    private fun chooseSource(name: String) {
        awaitTimeline()
        app.timeline.openSourcePicker()
        app.pressKey(Key.DirectionDown)
        app.composeRule.waitUntilAtLeastOneExists(hasText(name, substring = true), timeoutMillis = 5_000)
        app.pressKey(Key.DirectionCenter)
    }

    private companion object {
        val RFC_1123: DateTimeFormatter = DateTimeFormatter.RFC_1123_DATE_TIME
    }

    private fun openFolders() {
        app.timeline.awaitLoaded()
        app.timeline.openMore().openFolders(firstFolderName = "News")
        app.feeds.releaseFolderNameField()
        app.feeds.awaitFolderListFocused("1 News")
    }

    private fun openFeeds() {
        app.goBack()
        app.composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)
        app.pressKey(Key.DirectionUp)
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilExactlyOneExists(hasText("Feeds"), timeoutMillis = 5_000)
    }

    private fun firstSectionHeader(vararg candidates: String): String? =
        app.composeRule.onAllNodes(
            SemanticsMatcher("section header") { node ->
                node.config.getOrElse(SemanticsProperties.Text) { emptyList() }
                    .any { it.text in candidates }
            },
        ).fetchSemanticsNodes()
            .first()
            .config[SemanticsProperties.Text]
            .first { it.text in candidates }
            .text
}
