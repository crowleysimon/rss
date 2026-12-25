package com.crowleysimon.rss

import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.settings.ThemeMode
import com.crowleysimon.rss.testing.dispatchKey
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
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Search and Settings through the real graph, driven by the same key path a remote uses.
 *
 * Search is the one screen whose behaviour depends on elapsed time: [com.crowleysimon.rss.ui.screens.search.SearchViewModel]
 * debounces the query, so the results appear *after* a delay rather than instantly. These
 * tests use the real 250 ms debounce on Robolectric's real clock and wait for the results,
 * which is what a user actually experiences. (The `runTest` recipe in `SearchScreenTest`
 * steps virtual time by hand; that is a different harness and this is not it.)
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class SearchAndSettingsFlowTest {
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

        // The field owns focus on arrival, which is why typing needs no key press first.
        robot.select(editableMatcher()).enterText("coroutines")
        robot.await(textMatcher("Coroutines explained"), timeoutMillis = 5_000)
        robot.text("Gardening in June").refutePresent()
        robot.text("Coroutines explained").requireDisplayed()
        // The row names its feed, so the user can tell where the hit came from.
        robot.text("Kotlin Weekly").requireDisplayed()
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

        robot.select(editableMatcher()).enterText("structured concurrency")
        robot.await(textMatcher("Untitled changelog"), timeoutMillis = 5_000)
        robot.text("Untitled changelog").requireDisplayed()
    }

    @Test
    fun openingASearchResultShowsTheArticleAndReturnsToTheTimeline() {
        openSearch()
        robot.select(editableMatcher()).enterText("coroutines")
        robot.await(textMatcher("Coroutines explained"), timeoutMillis = 5_000)

        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }

        // Three waits, and the order matters. `AnimatedContent` keeps the outgoing screen
        // composed for the length of the slide, so Search and the timeline are both still
        // on the semantics tree while the reader slides in, and the article's title is on
        // the timeline's row as well as the reader's header. Waiting for the reader alone
        // therefore leaves two nodes, one of them mid-transition and not displayed.
        // Settle in the order screens are torn down: search first, then the timeline.
        robot.awaitNone(textMatcher("Search: ", substring = true), timeoutMillis = 5_000)
        robot.awaitNone(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("Coroutines explained"), timeoutMillis = 5_000)
        robot.text("Coroutines explained").requireDisplayed()
        // "Read aloud" is the reader's speech control, so the screen really is the reader.
        robot.text("Read aloud").requireDisplayed()

        // Search replaces its own slot in the stack rather than pushing, so Back from the
        // reader it opened lands on the timeline and not back in Search.
        goBack()
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        // Wait for the positive first: the opened article is read now, so the unread count
        // drops to one and the row leaves the Unread filter. Asserting the row's absence
        // before that has settled would be a race, not a check.
        robot.await(textMatcher("1 unread", substring = true), timeoutMillis = 5_000)
        robot.text("Coroutines explained").refutePresent()
        robot.text("Gardening in June").requireDisplayed()
    }

    @Test
    fun aQueryThatMatchesNothingDropsTheResultsAndKeepsTheQueryInTheField() {
        openSearch()
        robot.select(editableMatcher()).enterText("coroutines")
        robot.await(textMatcher("Coroutines explained"), timeoutMillis = 5_000)

        // performTextInput appends, so this narrows the query to one nothing matches. The
        // field keeps the whole query so the user can see and correct it.
        robot.select(editableMatcher()).enterText(" zzz")
        robot.awaitNone(textMatcher("Coroutines explained"), timeoutMillis = 5_000)
        robot.text("coroutines zzz").requireDisplayed()
    }

    @Test
    fun poundFromTheTimelineOpensSearchWithAnEmptyField() {
        openTimeline()
        robot.root().keyEvents { robot.host.dispatchKey(KeyEvent.KEYCODE_POUND) }
        robot.await(textMatcher("Search: ", substring = true), timeoutMillis = 5_000)

        // Nothing has been typed, so nothing is listed, and Back closes the screen.
        robot.text("Coroutines explained").refutePresent()
        goBack()
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
    }

    // --- settings ------------------------------------------------------------------

    @Test
    fun theRefreshIntervalRowCyclesAndPersistsTheNewValue() {
        openSettings()
        robot.text("3 Refresh: 60 min").requireDisplayed()

        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("3 Refresh: 180 min"), timeoutMillis = 5_000)
        assertEquals(180, runBlocking { settings.refreshIntervalMinutes.first() })

        // And it wraps: from 180 the row cycles 360 -> 720 -> 1440 -> 15, so the last
        // value in the list returns to the first. The focus never leaves row 3, so every
        // press cycles the same row. The old test pressed Down x6 (moving the cursor onto
        // the reader text size row), pressed OK there, and then asserted the refresh value
        // that had not changed anyway.
        cycleRefreshInterval(360)
        cycleRefreshInterval(720)
        cycleRefreshInterval(1440)
        cycleRefreshInterval(15)
    }

    @Test
    fun theToggleRowsFlipTheStoredBooleans() {
        openSettings()

        // Wi-Fi only is row 4; fresh state is Off.
        repeat(3) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.text("4 Wi-Fi only: Off").requireDisplayed()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("4 Wi-Fi only: On"), timeoutMillis = 5_000)
        assertEquals(true, runBlocking { settings.wifiOnly.first() })

        // Images is row 6; fresh state is On.
        repeat(2) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.text("6 Images: On").requireDisplayed()
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("6 Images: Off"), timeoutMillis = 5_000)
        assertEquals(false, runBlocking { settings.loadImages.first() })
    }

    @Test
    fun changingAReachableSettingOnTheSettingsScreenTakesEffectOnTheTimeline() {
        // Hint bar -> Compact hides the numbers but keeps the labels, so the point is the
        // header: MainActivity reads the store and re-provides it to every screen.
        runBlocking { settings.setHintBarStyle(com.crowleysimon.rss.settings.HintBarStyle.OFF) }
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.awaitNone(textMatcher("Refresh"), timeoutMillis = 5_000)

        openSettings()
        robot.await(textMatcher("2 Hint bar: Off"), timeoutMillis = 5_000)
        robot.text("2 Hint bar: Off").requireDisplayed()
        robot.root().keyEvents { pressKey(Key.DirectionDown) }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("2 Hint bar: Default"), timeoutMillis = 5_000)

        goBack()
        goBack()
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("Refresh"), timeoutMillis = 5_000)
        robot.text("Refresh").requireDisplayed()
    }

    @Test
    fun theThemeRowCyclesThroughEveryModeAndPersistsTheLastOne() {
        openSettings()
        // One press, one wait. Pressing twice without waiting would race: each press cycles
        // from the value the store has published, so two in a row can both step off System
        // and land on Light twice.
        cycleTheme("1 Theme: Light", ThemeMode.LIGHT)
        cycleTheme("1 Theme: Dark", ThemeMode.DARK)
        // Dark -> System closes the loop, so the row is genuinely a cycle.
        cycleTheme("1 Theme: System", ThemeMode.SYSTEM)
    }

    @Test
    fun theKeepArticlesRowPrunesTheSurplusAndProtectsStarredArticles() {
        // One feed, 105 articles, oldest last. The cap cycles 500 -> 1000 -> 5000 -> 100, so
        // 100 is three presses away and is the only step that deletes anything.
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
        // "Keep articles" is row 7.
        repeat(6) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.text("7 Keep articles: 500").requireDisplayed()

        // Star the oldest article, which is one a plain prune would delete. Pruning must
        // skip it: a star is a promise the article is kept.
        runBlocking { repository.setStarred("prune-0", true) }
        assertEquals(107, runBlocking { allArticleCount() })

        // Step to the smallest cap. Each press waits for the row to publish the new value,
        // so the three steps are 500 -> 1000 -> 5000 -> 100 and not three jumps from 500.
        cycleRetention(1_000)
        cycleRetention(5_000)
        cycleRetention(100)

        // 100 newest kept, plus the one starred exception: five unstarred gone.
        assertEquals(101, runBlocking { allArticleCount() })
        assertTrue("the starred article must survive the prune", articleSurvives("prune-0"))
        assertFalse("the oldest unstarred article must be pruned", articleSurvives("prune-1"))
        assertTrue("the newest article must survive the prune", articleSurvives("prune-104"))
    }

    // --- helpers -------------------------------------------------------------------

    private fun feedId(): String = runBlocking { repository.activeFeeds().single().id }

    /** Counted over the All filter, which includes read articles, so a prune shows up. */
    private fun allArticleCount(): Int = runBlocking {
        repository.observeTimeline(com.crowleysimon.rss.data.ArticleFilter.ALL, null, null).first().size
    }

    private fun articleSurvives(id: String): Boolean = runBlocking { repository.getArticle(id) != null }

    /**
     * Presses OK on the focused row and waits for the row's own label to change. The wait
     * is load-bearing: each cycle step reads the value the store has published, so two
     * presses without a wait between them can both step off the same starting value.
     */
    private fun cycleTheme(expectedLabel: String, expectedMode: ThemeMode) {
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher(expectedLabel), timeoutMillis = 5_000)
        assertEquals(expectedMode, runBlocking { settings.themeMode.first() })
    }

    /**
     * Presses OK on the focused refresh row and waits for it to publish [expected]. The
     * wait is load-bearing: each cycle reads the value the store has published, so two
     * presses without a wait between them can both step off the same starting value.
     */
    private fun cycleRefreshInterval(expected: Int) {
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("3 Refresh: $expected min"), timeoutMillis = 5_000)
        assertEquals(expected, runBlocking { settings.refreshIntervalMinutes.first() })
    }

    /** The same, for the retention cap, which cycles 500 -> 1000 -> 5000 -> 100. */
    private fun cycleRetention(expectedCap: Int) {
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("7 Keep articles: $expectedCap"), timeoutMillis = 5_000)
        // SettingsViewModel persists the cap before running repository.pruneAll(next), and
        // publishes the status line only once the prune completes. Waiting for it prevents
        // subsequent assertions from racing ahead of the Room prune.
        robot.await(textMatcher("Keeping $expectedCap newest per feed"), timeoutMillis = 5_000)
        assertEquals(expectedCap, runBlocking { settings.retentionCap.first() })
    }

    private fun goBack() {
        robot.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun openTimeline() {
        robot.await(textMatcher("State: Unread", substring = true), timeoutMillis = 5_000)
        robot.await(textMatcher("Coroutines explained"), timeoutMillis = 5_000)
    }

    private fun openSearch() {
        openTimeline()
        robot.root().keyEvents { robot.host.dispatchKey(KeyEvent.KEYCODE_POUND) }
        robot.await(textMatcher("Search: ", substring = true), timeoutMillis = 5_000)
    }

    private fun openSettings() {
        openTimeline()
        robot.root().keyEvents { robot.host.dispatchKey(KeyEvent.KEYCODE_STAR) }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        // Settings is row 7 of More.
        repeat(6) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("1 Theme: System"), timeoutMillis = 5_000)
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
