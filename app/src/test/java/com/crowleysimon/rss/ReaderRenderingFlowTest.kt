package com.crowleysimon.rss

import android.content.Context
import android.util.Base64
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.reader.PinnedImageStore
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.testing.robots.RssAppRobot
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import java.io.File
import java.time.Clock
import javax.inject.Inject
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * The Settings effects that reach the reader's render: Images Off dropping remote
 * images (ST-10/RD-14), pinned offline files surviving that toggle (RD-13), and
 * Reader text size scaling the composed body (ST-14/RD-15).
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderRenderingFlowTest {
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
    lateinit var pinnedImages: PinnedImageStore

    @Inject
    lateinit var clock: Clock

    private lateinit var server: MockWebServer
    private var serverStarted = false

    @Before
    fun setUp() {
        hiltRule.inject()
        server = MockWebServer().apply { start() }
        serverStarted = true
        File(pinnedRoot()).deleteRecursively()
        runBlocking {
            database.clearAllTables()
            val feedId = repository.addFeed(
                title = "Render Feed",
                feedUrl = "https://render.example/feed.xml",
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = null,
            )
            repository.upsertArticle(
                ArticleEntity(
                    id = ARTICLE_ID,
                    feedId = feedId,
                    guid = ARTICLE_ID,
                    title = ARTICLE_TITLE,
                    author = null,
                    link = null,
                    publishedAt = clock.millis(),
                    feedHtml = "",
                    extractedText = null,
                    imageUrl = null,
                    read = false,
                    starred = false,
                    savedOffline = false,
                    firstSeenAt = clock.millis(),
                    updatedAt = clock.millis(),
                ),
            )
        }
    }

    @After
    fun tearDown() {
        if (serverStarted) server.shutdown()
        File(pinnedRoot()).deleteRecursively()
    }

    @Test
    fun turningImagesOffStopsTheReaderComposingRemoteImages() {
        seedBody("<p>$BODY</p><img src=\"https://images.example/photo.png\" alt=\"A photo\">")

        openArticleUnread()
        app.composeRule.waitUntilExactlyOneExists(hasContentDescription("A photo"), timeoutMillis = 5_000)
        app.composeRule.onNodeWithText(BODY, substring = true).assertIsDisplayed()

        app.goBack()
        openSettings()
        app.settings.pressRow(6)
        app.settings.awaitRow("6 Images: Off")
        app.goBack()
        app.goBack()

        openArticleUnderAll()
        app.composeRule.waitUntilExactlyOneExists(hasText(BODY, substring = true), timeoutMillis = 5_000)
        app.composeRule.waitUntilDoesNotExist(hasContentDescription("A photo"), timeoutMillis = 5_000)
    }

    @Test
    fun aPinnedImageStillRendersWhenImagesAreOff() {
        val imageUrl = server.url("/pinned.png").toString()
        server.enqueue(MockResponse().setBody(Buffer().write(redPng())))
        seedBody("<p>$BODY</p><img src=\"$imageUrl\" alt=\"Pinned photo\">")
        runBlocking { pinnedImages.pin(ARTICLE_ID, listOf(imageUrl)) }
        assertNotNull(
            "the real store must have pinned the image",
            pinnedImages.localFile(ARTICLE_ID, imageUrl),
        )
        server.shutdown()
        serverStarted = false

        runBlocking { settings.setLoadImages(false) }
        openArticleUnread()

        app.composeRule.waitUntilExactlyOneExists(hasContentDescription("Pinned photo"), timeoutMillis = 5_000)
        app.await(timeoutMillis = 10_000) { pinnedImageIsRed() }
    }

    @Test
    fun readerTextSizeSettingScalesTheComposedBodyAndLineHeight() {
        seedBody("<p>$BODY</p>")
        openArticleUnread()
        val standard = bodyMetrics()

        app.goBack()
        openSettings()
        app.settings.pressRow(9)
        app.settings.awaitRow("9 Reader text size: Large")
        app.goBack()
        app.goBack()

        openArticleUnderAll()
        val large = bodyMetrics()

        assertEquals(
            "body font size must scale with the Large setting",
            1.2f,
            large.fontSize / standard.fontSize,
            0.01f,
        )
        assertEquals(
            "body line height must scale with the Large setting",
            1.2f,
            large.lineHeight / standard.lineHeight,
            0.01f,
        )
    }

    private data class BodyMetrics(val fontSize: Float, val lineHeight: Float)

    private fun bodyMetrics(): BodyMetrics {
        var layout: TextLayoutResult? = null
        app.composeRule.onNodeWithText(BODY, substring = true).performSemanticsAction(
            SemanticsActions.GetTextLayoutResult,
        ) { action ->
            val results = mutableListOf<TextLayoutResult>()
            action(results)
            layout = results.firstOrNull()
        }
        val style = requireNotNull(layout) { "the body paragraph must have a text layout" }
            .layoutInput.style
        return BodyMetrics(style.fontSize.value, style.lineHeight.value)
    }

    private fun pinnedImageIsRed(): Boolean = runCatching {
        val pixels = app.composeRule.onNodeWithContentDescription("Pinned photo")
            .captureToImage()
            .toPixelMap()
        val centre = pixels[pixels.width / 2, pixels.height / 2]
        centre.red > 0.9f && centre.green < 0.1f && centre.blue < 0.1f
    }.getOrDefault(false)

    private fun seedBody(html: String) {
        runBlocking {
            repository.upsertArticle(
                repository.getArticle(ARTICLE_ID)!!.copy(feedHtml = html),
            )
        }
    }

    private fun openArticleUnread() {
        app.timeline.awaitLoaded()
        app.timeline.awaitArticle(ARTICLE_TITLE)
        app.timeline.openFirstArticle()
        app.composeRule.waitUntilDoesNotExist(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("Read aloud"), timeoutMillis = 5_000)
        app.reader.awaitArticle(ARTICLE_TITLE)
    }

    private fun openArticleUnderAll() {
        app.timeline.awaitLoaded()
        app.timeline.returnToFilterBar()
        app.pressKey(Key.DirectionLeft)
        app.timeline.openAllFilter()
        app.timeline.awaitArticle(ARTICLE_TITLE)
        app.timeline.openFirstArticle()
        app.composeRule.waitUntilDoesNotExist(hasText("State: All", substring = true), timeoutMillis = 5_000)
        app.composeRule.waitUntilExactlyOneExists(hasText("Read aloud"), timeoutMillis = 5_000)
        app.reader.awaitArticle(ARTICLE_TITLE)
    }

    private fun openSettings() {
        app.timeline.awaitHeader()
        app.timeline.openMore().openSettings()
    }

    private fun pinnedRoot(): String =
        "${ApplicationProvider.getApplicationContext<Context>().filesDir}/pinned"

    private fun redPng(): ByteArray = Base64.decode(RED_PNG_BASE64, Base64.DEFAULT)

    private companion object {
        const val ARTICLE_ID = "render-article"
        const val ARTICLE_TITLE = "Render article"
        const val BODY = "Readable body for the rendering test."
        const val RED_PNG_BASE64 =
            "iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAIAAAAmkwkpAAAAEUlEQVR4nGP4z8AARwgWXg4ArpMP8aaUSCMAAAAASUVORK5CYII="
    }
}
