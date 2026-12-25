package com.crowleysimon.rss

import android.Manifest
import android.app.Application
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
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
import com.crowleysimon.rss.testing.robots.*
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
    val robot = activityRobot()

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
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Source"), timeoutMillis = 5_000)

        // Options are All feeds, then the folders in order, then the feeds. News is second.
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.awaitAny(textMatcher("News", substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        // Back on the timeline, and only the chosen folder's articles are on it. The
        // count in the header is the narrowed one, which is the number the user reads to
        // decide whether they picked the right source.
        robot.awaitNone(textMatcher("Source"), timeoutMillis = 5_000)
        robot.await(textMatcher("1 unread", substring = true), timeoutMillis = 5_000)
        robot.text("Market falls").requireDisplayed()
        robot.text("Compiler released").refutePresent()
        // The filter bar names the source the user chose, so the state is visible even
        // once the list has scrolled away from it.
        robot.text("Source: News", substring = true).requireDisplayed()
    }

    @Test
    fun choosingAllFeedsAgainWidensTheTimelineBackToEverything() {
        chooseSource("News")
        robot.await(textMatcher("1 unread", substring = true), timeoutMillis = 5_000)

        // Reopening the picker starts on the current source, so the way back to
        // "All feeds" is Up rather than Down. Getting this wrong would leave the user
        // stuck in a folder they can only leave by restarting the app.
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Source"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        robot.awaitNone(textMatcher("Source"), timeoutMillis = 5_000)
        robot.await(textMatcher("2 unread", substring = true), timeoutMillis = 5_000)
        robot.text("Market falls").requireDisplayed()
        robot.text("Compiler released").requireDisplayed()
    }

    // ---------------------------------------------------------------- folders

    @Test
    fun reorderingFoldersChangesTheOrderTheFeedsScreenListsThemIn() {
        openFolders()
        // The cursor starts on the first folder, and Right moves it down the list.
        robot.root().keyEvents { pressKey(Key.DirectionRight) }

        // The rows renumber, so "1" now names the folder the user moved up. Waiting on
        // that row is also what lets the move finish: the write is queued on the main
        // looper, so a node query here is what drains it. The old wait pumped the looper
        // from *inside* a database read, which put the read and the write in each other's
        // way. The swap itself is a single transaction, so a reader cannot catch it
        // half-applied even now.
        robot.await(textMatcher("1 Tech"), timeoutMillis = 5_000)
        robot.text("1 Tech").requireDisplayed()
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
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.select(editableMatcher()).clear()
        robot.select(editableMatcher()).enterText("World")
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        // Wait on the rendered row: a node query idles the compose clock and the main
        // looper, so it drains the write. The old wait read the database from inside the
        // predicate, which pumps nothing, so the assertions below could race it.
        robot.await(textMatcher("1 World"), timeoutMillis = 5_000)
        // The list renames in place, and the other folder is left exactly where it was:
        // a rename is not a re-add, which would have changed the order as a side effect.
        robot.text("1 World").requireDisplayed()
        robot.text("2 Tech").requireDisplayed()
        // And the rename is stored, not merely redrawn.
        assertEquals(
            "the renamed folder should be the stored one",
            listOf("World", "Tech"),
            runBlocking { folderNames() },
        )

        openFeeds()
        // And it is the same name on the screen that groups feeds by it, which is the
        // only place a user ever reads a folder name back.
        robot.text("WORLD").requireDisplayed()
        robot.text("NEWS").refutePresent()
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
        robot.text("Subscribe", substring = true).requireDisplayed()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        // The prompt was requested, which is what the screen does instead of quietly
        // subscribing: the user is told, and the feed is still stored either way.
        robot.waitUntil(timeoutMillis = 5_000) {
            lastRequestedPermission() == Manifest.permission.POST_NOTIFICATIONS
        }
        assertEquals(
            "the screen should ask for notifications when subscribing without them",
            Manifest.permission.POST_NOTIFICATIONS,
            lastRequestedPermission(),
        )
        // Robolectric never answers the prompt, so the preview must still be waiting —
        // and the subscription must not be lost because the user has not answered yet.
        robot.text("Feed preview").requireDisplayed()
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
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        // No prompt this time, so the preview completes: back to Add feed, where the
        // preview was opened from. That is the whole point of remembering the prompt.
        // The URL stays in the field, so the header marks the screen, not the
        // placeholder (which only shows while the field is empty).
        robot.await(textMatcher("Add feed"), timeoutMillis = 10_000)
        assertNull(
            "a second subscription must not ask again once the user has been prompted",
            lastRequestedPermission(),
        )
        assertNotNull(runBlocking { repository.getFeedByUrl(network.feedUrl()) })
    }

    // ---------------------------------------------------------------- helpers

    private fun openAddFeed() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher(
                ApplicationProvider.getApplicationContext<Application>()
                    .getString(R.string.addfeed_search_or_url_label),
            ), timeoutMillis = 5_000)
    }

    /** Types the served URL and previews it through the real fetcher and parser. */
    private fun typeUrlAndFetchPreview() {
        robot.select(editableMatcher()).enterText(network.feedUrl())
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Subscribe", substring = true), timeoutMillis = 10_000)
    }

    private fun denyNotificationPermission() {
        Shadows.shadowOf(ApplicationProvider.getApplicationContext<Application>())
            .denyPermissions(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun lastRequestedPermission(): String? =
        Shadows.shadowOf(robot.host).lastRequestedPermission?.requestedPermissions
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
        robot.awaitAny(textMatcher(name, substring = true), timeoutMillis = 5_000)
    }

    private fun awaitTimeline() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("Market falls"), timeoutMillis = 5_000)
    }

    /** The source picker starts on the current source, so Down once is the second option. */
    private fun chooseSource(name: String) {
        awaitTimeline()
        robot.root().keyEvents { pressKey(Key.DirectionRight) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Source"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.awaitAny(textMatcher(name, substring = true), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
    }

    private companion object {
        val RFC_1123: DateTimeFormatter = DateTimeFormatter.RFC_1123_DATE_TIME
    }

    private fun openFolders() {
        openMore()
        // Folders is row 3 of More.
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("Name: ", substring = true), timeoutMillis = 5_000)
        // Wait for the rows before pressing Down: the focus assertion below names the
        // first row, so it has to be composed before the handoff.
        awaitFolderRow("News")
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        awaitFolderListFocused()
    }

    /**
     * The folder rows only respond once the list owns focus, and that is the state the
     * user has to reach before Right reorders or OK renames. Asserting it here is what
     * makes a swallowed Down a failure here rather than a mysterious "nothing happened".
     */
    private fun awaitFolderListFocused() {
        val focused = matcher("focused") {
            it.config.getOrElse(SemanticsProperties.Focused) { false }
        }
        robot.waitUntil(timeoutMillis = 5_000) {
            robot.all(
                focused.and(containing(textMatcher("1 News", substring = true))),
                useUnmergedTree = true,
            ).fetch().isNotEmpty()
        }
    }

    /**
     * Leaves Folders and lands on Feeds. The More screen remembers its cursor, so
     * returning from row 3 means one Up rather than a re-count from the top.
     */
    private fun openFeeds() {
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
        robot.await(textMatcher("More"), timeoutMillis = 5_000)
        robot.root().keyEvents { pressKey(Key.DirectionUp) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        // "2 Feeds" is the row we just left; the bare title is the screen itself.
        robot.await(textMatcher("Feeds"), timeoutMillis = 5_000)
    }

    private fun openMore() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.runOnUiThread { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
    }

    /** The first folder section the Feeds screen lists, in the order it lists them. */
    private fun firstSectionHeader(vararg candidates: String): String? =
        robot.all(
            matcher("section header") { node ->
                node.config.getOrElse(SemanticsProperties.Text) { emptyList() }
                    .any { it.text in candidates }
            },
        ).fetch()
            .first()
            .config[SemanticsProperties.Text]
            .first { it.text in candidates }
            .text
}
