package com.crowleysimon.rss

import android.Manifest
import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.testing.MockFeedNetworkRule
import com.crowleysimon.rss.testing.dispatchKey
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
import org.junit.Assert.assertTrue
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
 *
 * All three are cross-screen: the source picker writes into the timeline's query, folder
 * order and names are what the Feeds screen renders its sections from, and the prompt is
 * only reachable by subscribing. Testing any one of them in isolation would miss the join,
 * which is exactly where these features break.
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
    val composeRule = createAndroidComposeRule<MainActivity>()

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
        // The source field is the second field on the filter bar, so Right then OK.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Source"), timeoutMillis = 5_000)

        // Options are All feeds, then the folders in order, then the feeds. News is second.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitUntilAtLeastOneExists(hasText("News", substring = true), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        // Back on the timeline, and only the chosen folder's articles are on it. The
        // count in the header is the narrowed one, which is the number the user reads to
        // decide whether they picked the right source.
        composeRule.waitUntilDoesNotExist(hasText("Source"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(
            hasText("1 unread", substring = true),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithText("Market falls").assertIsDisplayed()
        composeRule.onNodeWithText("Compiler released").assertDoesNotExist()
        // The filter bar names the source the user chose, so the state is visible even
        // once the list has scrolled away from it.
        composeRule.onNodeWithText("Source: News", substring = true).assertIsDisplayed()
    }

    @Test
    fun choosingAllFeedsAgainWidensTheTimelineBackToEverything() {
        chooseSource("News")
        composeRule.waitUntilExactlyOneExists(
            hasText("1 unread", substring = true),
            timeoutMillis = 5_000,
        )

        // Reopening the picker starts on the current source, so the way back to
        // "All feeds" is Up rather than Down. Getting this wrong would leave the user
        // stuck in a folder they can only leave by restarting the app.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Source"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        composeRule.waitUntilDoesNotExist(hasText("Source"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(
            hasText("2 unread", substring = true),
            timeoutMillis = 5_000,
        )
        composeRule.onNodeWithText("Market falls").assertIsDisplayed()
        composeRule.onNodeWithText("Compiler released").assertIsDisplayed()
    }

    // ---------------------------------------------------------------- folders

    @Test
    fun reorderingFoldersChangesTheOrderTheFeedsScreenListsThemIn() {
        openFolders()
        // The cursor starts on the first folder, and Right moves it down the list.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }

        // The rows renumber, so "1" now names the folder the user moved up. Waiting on
        // that row is also what lets the move finish: the write is queued on the main
        // looper, so a node query here is what drains it. The old wait pumped the looper
        // from *inside* a database read, which put the read and the write in each other's
        // way. The swap itself is a single transaction, so a reader cannot catch it
        // half-applied even now.
        composeRule.waitUntilExactlyOneExists(hasText("1 Tech"), timeoutMillis = 5_000)
        composeRule.onNodeWithText("1 Tech").assertIsDisplayed()
        // And the order is stored, not merely redrawn.
        assertEquals(
            "the order the user arranged should be the stored order",
            listOf("Tech", "News"),
            runBlocking { folderNames() },
        )

        // The order is not decoration: the Feeds screen renders its sections in folder
        // order, so the user's arrangement is what they see when they go there.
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
        // OK on a folder loads its name into the field for editing; a second OK commits.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.onNode(hasSetTextAction()).performTextClearance()
        composeRule.onNode(hasSetTextAction()).performTextInput("World")
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        // Wait on the rendered row: a node query idles the compose clock and the main
        // looper, so it drains the write. The old wait read the database from inside the
        // predicate, which pumps nothing, so the assertions below could race it.
        composeRule.waitUntilExactlyOneExists(hasText("1 World"), timeoutMillis = 5_000)
        // The list renames in place, and the other folder is left exactly where it was:
        // a rename is not a re-add, which would have changed the order as a side effect.
        composeRule.onNodeWithText("1 World").assertIsDisplayed()
        composeRule.onNodeWithText("2 Tech").assertIsDisplayed()
        // And the rename is stored, not merely redrawn.
        assertEquals(
            "the renamed folder should be the stored one",
            listOf("World", "Tech"),
            runBlocking { folderNames() },
        )

        openFeeds()
        // And it is the same name on the screen that groups feeds by it, which is the
        // only place a user ever reads a folder name back.
        composeRule.onNodeWithText("WORLD").assertIsDisplayed()
        composeRule.onNodeWithText("NEWS").assertDoesNotExist()
    }

    // --------------------------------------------------- subscription + prompt

    @Test
    fun subscribingWithTheNotificationPermissionMissingStoresTheFeedAndAsks() {
        // Robolectric denies by default, which is the case under test. The feed document
        // is served for real, so the preview is a real parse and the subscription is a
        // real write.
        network.enqueueFeed(
            title = "Prompted Feed",
            items = listOf(item("prompted-1", "Prompted article", hoursAgo = 1)),
        )
        runBlocking { database.clearAllTables() }
        denyNotificationPermission()

        openAddFeed()
        typeUrlAndFetchPreview()
        composeRule.onNodeWithText("Subscribe", substring = true).assertIsDisplayed()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        // The prompt was requested, which is what the screen does instead of quietly
        // subscribing: the user is told, and the feed is still stored either way.
        composeRule.waitUntil(timeoutMillis = 5_000) {
            lastRequestedPermission() == Manifest.permission.POST_NOTIFICATIONS
        }
        assertEquals(
            "the screen should ask for notifications when subscribing without them",
            Manifest.permission.POST_NOTIFICATIONS,
            lastRequestedPermission(),
        )
        // Robolectric never answers the prompt, so the preview must still be waiting —
        // and the subscription must not be lost because the user has not answered yet.
        composeRule.onNodeWithText("Feed preview").assertIsDisplayed()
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
        // The flag the screen sets when it asks is what stops it asking every time, so
        // this test starts from the state the first subscription left behind.
        runBlocking {
            settings.setNotificationsPrompted(true)
            settings.setNotificationsEnabled(true)
        }

        openAddFeed()
        typeUrlAndFetchPreview()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }

        // No prompt this time, so the preview completes: back to Add feed, where the
        // preview was opened from. That is the whole point of remembering the prompt.
        // The URL stays in the field, so the header marks the screen, not the
        // placeholder (which only shows while the field is empty).
        composeRule.waitUntilExactlyOneExists(
            hasText("Add feed"),
            timeoutMillis = 10_000,
        )
        assertNull(
            "a second subscription must not ask again once the user has been prompted",
            lastRequestedPermission(),
        )
        assertNotNull(runBlocking { repository.getFeedByUrl(network.feedUrl()) })
    }

    // ---------------------------------------------------------------- helpers

    private fun openAddFeed() {
        composeRule.waitUntilExactlyOneExists(
            hasText("State: Unread", substring = true),
            timeoutMillis = 5_000,
        )
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(
            hasText(
                ApplicationProvider.getApplicationContext<Application>()
                    .getString(R.string.addfeed_search_or_url_label),
            ),
            timeoutMillis = 5_000,
        )
    }

    /** Types the served URL and previews it through the real fetcher and parser. */
    private fun typeUrlAndFetchPreview() {
        composeRule.onNode(hasSetTextAction()).performTextInput(network.feedUrl())
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(
            hasText("Subscribe", substring = true),
            timeoutMillis = 10_000,
        )
    }

    private fun denyNotificationPermission() {
        Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun lastRequestedPermission(): String? =
        Shadows.shadowOf(composeRule.activity).lastRequestedPermission?.requestedPermissions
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

    /** A served item whose `pubDate` is a real offset from the *injected* clock. */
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

    /** Folder rows are numbered for the d-pad, so the name is a substring of "1 News". */
    private fun awaitFolderRow(name: String) {
        composeRule.waitUntilAtLeastOneExists(
            hasText(name, substring = true),
            timeoutMillis = 5_000,
        )
    }

    private fun awaitTimeline() {
        composeRule.waitUntilExactlyOneExists(
            hasText("State: Unread", substring = true),
            timeoutMillis = 5_000,
        )
        composeRule.waitUntilExactlyOneExists(hasText("Market falls"), timeoutMillis = 5_000)
    }

    /** The source picker starts on the current source, so Down once is the second option. */
    private fun chooseSource(name: String) {
        awaitTimeline()
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Source"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.waitUntilAtLeastOneExists(hasText(name, substring = true), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
    }

    private companion object {
        val RFC_1123: DateTimeFormatter = DateTimeFormatter.RFC_1123_DATE_TIME
    }

    private fun openFolders() {
        openMore()
        // Folders is row 3 of More.
        repeat(2) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("Name: ", substring = true), timeoutMillis = 5_000)
        // Wait for the rows before pressing Down: the focus assertion below names the
        // first row, so it has to be composed before the handoff.
        awaitFolderRow("News")
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        awaitFolderListFocused()
    }

    /**
     * The folder rows only respond once the list owns focus, and that is the state the
     * user has to reach before Right reorders or OK renames. Asserting it here is what
     * makes a swallowed Down a failure here rather than a mysterious "nothing happened".
     */
    private fun awaitFolderListFocused() {
        val focused = SemanticsMatcher("focused") {
            it.config.getOrElse(SemanticsProperties.Focused) { false }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodes(
                focused.and(hasAnyDescendant(hasText("1 News", substring = true))),
                useUnmergedTree = true,
            ).fetchSemanticsNodes().isNotEmpty()
        }
    }

    /**
     * Leaves Folders and lands on Feeds. The More screen remembers its cursor, so
     * returning from row 3 means one Up rather than a re-count from the top.
     */
    private fun openFeeds() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitUntilExactlyOneExists(hasText("More"), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        // "2 Feeds" is the row we just left; the bare title is the screen itself.
        composeRule.waitUntilExactlyOneExists(hasText("Feeds"), timeoutMillis = 5_000)
    }

    private fun openMore() {
        composeRule.waitUntilExactlyOneExists(
            hasText("State: Unread", substring = true),
            timeoutMillis = 5_000,
        )
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
    }

    /** The first folder section the Feeds screen lists, in the order it lists them. */
    private fun firstSectionHeader(vararg candidates: String): String? =
        composeRule.onAllNodes(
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
