package com.crowleysimon.rss

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class UpReachesFieldTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val app = RssAppRobot()

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking {
            database.clearAllTables()
            val feedId = repository.addFeed(
                title = "Rainfeed",
                feedUrl = "https://rain.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.addFolder("News")
            repository.upsertArticle(
                ArticleEntity(
                    id = "rain-1",
                    feedId = feedId,
                    guid = "rain-1",
                    title = "Raincheck Article",
                    author = null,
                    link = "https://rain.example/a",
                    publishedAt = 1_000L,
                    feedHtml = "<p>Body</p>",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = 1_000L,
                    updatedAt = 1_000L,
                ),
            )
        }
    }

    @Test
    fun searchUpFromTheFirstResultReachesTheQueryField() {
        app.timeline.awaitHeader()
        app.timeline.openSearch()

        app.search.focusQueryField()
        app.search.typeQuery("Rain")
        app.composeRule.waitUntilExactlyOneExists(
            androidx.compose.ui.test.hasText("Raincheck Article"),
            timeoutMillis = 5_000,
        )

        // Field Down enters the results list (family text-entry recipe).
        app.search.enterResultsList()
        app.search.awaitResultsListFocused("Raincheck Article")

        // Up from the first result must hand focus back to the query field, not wrap.
        app.pressKey(Key.DirectionUp)
        app.search.awaitFieldFocused()
        app.composeRule.onNode(hasSetTextAction()).assertIsDisplayed()
    }

    @Test
    fun foldersUpFromTheFirstRowReachesTheNameField() {
        app.timeline.awaitHeader()
        app.timeline.openMore()
        app.more.awaitRowFocused("Add feed")
        app.more.openFolders(firstFolderName = "News", focusList = true)

        // Up from the first folder must hand focus to the name field, not wrap.
        app.pressKey(Key.DirectionUp)
        app.feeds.awaitFolderFieldFocused()
    }
}
