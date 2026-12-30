package com.crowleysimon.rss

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithText
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.settings.HintBarStyle
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.settings.ThemeMode
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Search and Settings through the real graph, driven by the same key path a remote uses.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class SearchAndSettingsFlowTest {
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

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val feedId = repository.addFeed(
                title = "Kotlin Weekly",
                feedUrl = "https://kotlin.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            val now = clock.millis()
            repository.upsertArticle(
                article("search-hit", feedId, "Coroutines explained", "https://kotlin.example/c", now),
            )
            repository.upsertArticle(
                article("search-miss", feedId, "Gardening in June", "https://kotlin.example/g", now - 3_600_000L),
            )
        }
    }

    // --- search --------------------------------------------------------------------

    @Test
    fun aTypedQueryFindsTheMatchingArticleAndExcludesTheRest() {
        openSearch()

        app.search.typeQuery("coroutines")
        app.composeRule.waitUntilExactlyOneExists(hasText("Coroutines explained"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Gardening in June").assertDoesNotExist()
        app.composeRule.onNodeWithText("Coroutines explained").assertIsDisplayed()
        app.composeRule.onNodeWithText("Kotlin Weekly").assertIsDisplayed()
    }

    @Test
    fun searchMatchesTheBodyWhenTheTitleDoesNot() {
        runBlocking {
            repository.upsertArticle(
                article("body-hit", feedId(), "Untitled changelog", "https://kotlin.example/b", clock.millis())
                    .copy(feedHtml = "<p>Released the structured concurrency rewrite.</p>"),
            )
        }
        openSearch()

        app.search.typeQuery("structured concurrency")
        app.composeRule.waitUntilExactlyOneExists(hasText("Untitled changelog"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Untitled changelog").assertIsDisplayed()
    }

    @Test
    fun openingASearchResultShowsTheArticleAndReturnsToTheTimeline() {
        openSearch()
        app.search.typeQuery("coroutines")
        app.composeRule.waitUntilExactlyOneExists(hasText("Coroutines explained"), timeoutMillis = 5_000)

        app.search.openFirstResult()

        // Settle in the order screens are torn down: search first, then the timeline.
        app.composeRule.waitUntilDoesNotExist(hasText("Search: ", substring = true), timeoutMillis = 5_000)
        app.composeRule.waitUntilDoesNotExist(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        app.reader.awaitArticle("Coroutines explained")
        app.composeRule.onNodeWithText("Coroutines explained").assertIsDisplayed()
        app.composeRule.onNodeWithText("Read aloud").assertIsDisplayed()

        app.goBack()
        app.timeline.awaitLoaded()
        app.composeRule.waitUntilExactlyOneExists(hasText("1 unread", substring = true), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Coroutines explained").assertDoesNotExist()
        app.composeRule.onNodeWithText("Gardening in June").assertIsDisplayed()
    }

    @Test
    fun aQueryThatMatchesNothingDropsTheResultsAndKeepsTheQueryInTheField() {
        openSearch()
        app.search.typeQuery("coroutines")
        app.composeRule.waitUntilExactlyOneExists(hasText("Coroutines explained"), timeoutMillis = 5_000)

        app.search.typeQuery(" zzz")
        app.composeRule.waitUntilDoesNotExist(hasText("Coroutines explained"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("coroutines zzz").assertIsDisplayed()
    }

    @Test
    fun poundFromTheTimelineOpensSearchWithAnEmptyField() {
        openTimeline()
        app.timeline.openSearch()

        app.composeRule.onNodeWithText("Coroutines explained").assertDoesNotExist()
        app.goBack()
        app.timeline.awaitLoaded()
    }

    // --- settings ------------------------------------------------------------------

    @Test
    fun theRefreshIntervalRowCyclesAndPersistsTheNewValue() {
        openSettings()
        app.composeRule.onNodeWithText("3 Refresh: 60 min").assertIsDisplayed()

        app.pressKeys(Key.DirectionDown, 2)
        app.settings.cycleCurrentRowUntil("3 Refresh: 180 min")
        assertEquals(180, runBlocking { settings.refreshIntervalMinutes.first() })

        cycleRefreshInterval(360)
        cycleRefreshInterval(720)
        cycleRefreshInterval(1440)
        cycleRefreshInterval(15)
    }

    @Test
    fun theToggleRowsFlipTheStoredBooleans() {
        openSettings()

        // Wi-Fi only is row 4; fresh state is Off.
        app.pressKeys(Key.DirectionDown, 3)
        app.composeRule.onNodeWithText("4 Wi-Fi only: Off").assertIsDisplayed()
        app.settings.cycleCurrentRowUntil("4 Wi-Fi only: On")
        assertEquals(true, runBlocking { settings.wifiOnly.first() })

        // Images is row 6; fresh state is On.
        app.pressKeys(Key.DirectionDown, 2)
        app.composeRule.onNodeWithText("6 Images: On").assertIsDisplayed()
        app.settings.cycleCurrentRowUntil("6 Images: Off")
        assertEquals(false, runBlocking { settings.loadImages.first() })
    }

    @Test
    fun changingAReachableSettingOnTheSettingsScreenTakesEffectOnTheTimeline() {
        runBlocking { settings.setHintBarStyle(HintBarStyle.OFF) }
        app.timeline.awaitLoaded()
        app.composeRule.waitUntilDoesNotExist(hasText("Refresh"), timeoutMillis = 5_000)

        openSettings()
        app.settings.awaitRow("2 Hint bar: Off")
        app.composeRule.onNodeWithText("2 Hint bar: Off").assertIsDisplayed()
        app.pressKey(Key.DirectionDown)
        app.settings.cycleCurrentRowUntil("2 Hint bar: Default")

        app.goBack()
        app.goBack()
        app.timeline.awaitLoaded()
        app.composeRule.waitUntilExactlyOneExists(hasText("Refresh"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText("Refresh").assertIsDisplayed()
    }

    @Test
    fun theThemeRowCyclesThroughEveryModeAndPersistsTheLastOne() {
        openSettings()
        cycleTheme("1 Theme: Light", ThemeMode.LIGHT)
        cycleTheme("1 Theme: Dark", ThemeMode.DARK)
        cycleTheme("1 Theme: System", ThemeMode.SYSTEM)
    }

    @Test
    fun theKeepArticlesRowPrunesTheSurplusAndProtectsStarredArticles() {
        runBlocking {
            repeat(105) { index ->
                repository.upsertArticle(
                    article(
                        "prune-$index",
                        feedId(),
                        "Prunable $index",
                        "https://kotlin.example/p$index",
                        clock.millis() - (104 - index) * 60_000L,
                    ),
                )
            }
        }
        openSettings()
        app.pressKeys(Key.DirectionDown, 6)
        app.composeRule.onNodeWithText("7 Keep articles: 500").assertIsDisplayed()

        runBlocking { repository.setStarred("prune-0", true) }
        assertEquals(107, runBlocking { allArticleCount() })

        cycleRetention(1_000)
        cycleRetention(5_000)
        cycleRetention(100)

        assertEquals(101, runBlocking { allArticleCount() })
        assertTrue("the starred article must survive the prune", articleSurvives("prune-0"))
        assertFalse("the oldest unstarred article must be pruned", articleSurvives("prune-1"))
        assertTrue("the newest article must survive the prune", articleSurvives("prune-104"))
    }

    // --- helpers -------------------------------------------------------------------

    private fun feedId(): String = runBlocking { repository.activeFeeds().single().id }

    private fun allArticleCount(): Int = runBlocking {
        repository.observeTimeline(ArticleFilter.ALL, null, null).first().size
    }

    private fun articleSurvives(id: String): Boolean = runBlocking { repository.getArticle(id) != null }

    private fun cycleTheme(expectedLabel: String, expectedMode: ThemeMode) {
        app.settings.cycleCurrentRowUntil(expectedLabel)
        assertEquals(expectedMode, runBlocking { settings.themeMode.first() })
    }

    private fun cycleRefreshInterval(expected: Int) {
        app.settings.cycleCurrentRowUntil("3 Refresh: $expected min")
        assertEquals(expected, runBlocking { settings.refreshIntervalMinutes.first() })
    }

    private fun cycleRetention(expectedCap: Int) {
        app.settings.cycleCurrentRowUntil("7 Keep articles: $expectedCap")
        app.composeRule.waitUntilExactlyOneExists(
            hasText("Keeping $expectedCap newest per feed"),
            timeoutMillis = 5_000,
        )
        assertEquals(expectedCap, runBlocking { settings.retentionCap.first() })
    }

    private fun openTimeline() {
        app.timeline.awaitLoaded()
        app.timeline.awaitArticle("Coroutines explained")
    }

    private fun openSearch() {
        openTimeline()
        app.timeline.openSearch()
    }

    private fun openSettings() {
        openTimeline()
        app.timeline.openMore().openSettings()
        app.settings.awaitRow("1 Theme: System")
    }

    private fun article(
        id: String,
        feedId: String,
        title: String,
        link: String,
        publishedAt: Long,
    ) = ArticleEntity(
        id = id,
        feedId = feedId,
        guid = id,
        title = title,
        author = null,
        link = link,
        publishedAt = publishedAt,
        feedHtml = "<p>Readable body for ${"the search and settings flow test. ".repeat(20)}</p>",
        extractedText = null,
        imageUrl = null,
        read = false,
        starred = false,
        savedOffline = false,
        firstSeenAt = publishedAt,
        updatedAt = publishedAt,
    )
}
