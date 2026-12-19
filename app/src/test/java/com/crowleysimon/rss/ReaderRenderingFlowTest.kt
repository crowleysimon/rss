package com.crowleysimon.rss

import android.content.Context
import android.util.Base64
import android.view.KeyEvent
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.text.TextLayoutResult
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.reader.PinnedImageStore
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.testing.dispatchKey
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
 * The Settings effects that only exist once they reach the reader's render: Images Off
 * dropping remote images (ST-10/RD-14), the saved-offline local file surviving that
 * toggle (RD-13), and Reader text size scaling the composed body (ST-14/RD-15).
 *
 * The pixel proof for RD-13 is a NATIVE-graphics capture: the article's only *renderable*
 * image is the pinned file (the server is shut down before the reader opens), so a red
 * centre pixel can only come from the local model. If the reader chose the URL, or did
 * not compose the image at all, the capture stays blank and the test fails.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ReaderRenderingFlowTest {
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

        // Control first: with the default Images On, the image node is composed with its
        // alt text, so the negative assertion below is about the toggle and not a reader
        // that never renders images at all.
        openArticleUnread()
        composeRule.waitUntilExactlyOneExists(hasContentDescription("A photo"), timeoutMillis = 5_000)
        composeRule.onNodeWithText(BODY, substring = true).assertIsDisplayed()

        goBack()
        openSettings()
        // Images is row 6; fresh state is On.
        pressRow(6)
        composeRule.waitUntilExactlyOneExists(hasText("6 Images: Off"), timeoutMillis = 5_000)
        goBack()
        goBack()

        // The visit marked the article read, so the second open is under the All filter.
        openArticleUnderAll()
        composeRule.waitUntilExactlyOneExists(hasText(BODY, substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilDoesNotExist(hasContentDescription("A photo"), timeoutMillis = 5_000)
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
        // Only the pinned file can render now: the remote fetch would fail.
        server.shutdown()
        serverStarted = false

        runBlocking { settings.setLoadImages(false) }
        openArticleUnread()

        // The conditional composed image: Images Off, but the local file exists.
        composeRule.waitUntilExactlyOneExists(hasContentDescription("Pinned photo"), timeoutMillis = 5_000)
        composeRule.waitUntil(timeoutMillis = 10_000) { pinnedImageIsRed() }
    }

    @Test
    fun readerTextSizeSettingScalesTheComposedBodyAndLineHeight() {
        seedBody("<p>$BODY</p>")
        openArticleUnread()
        val standard = bodyMetrics()

        goBack()
        openSettings()
        // Reader text size is row 9; Standard -> Large.
        pressRow(9)
        composeRule.waitUntilExactlyOneExists(hasText("9 Reader text size: Large"), timeoutMillis = 5_000)
        goBack()
        goBack()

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

    // --- helpers -------------------------------------------------------------------

    private data class BodyMetrics(val fontSize: Float, val lineHeight: Float)

    /** The composed paragraph's own text layout, read through the Text semantics action. */
    private fun bodyMetrics(): BodyMetrics {
        var layout: TextLayoutResult? = null
        composeRule.onNodeWithText(BODY, substring = true).performSemanticsAction(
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
        val pixels = composeRule.onNodeWithContentDescription("Pinned photo")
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

    private fun openTimeline() {
        composeRule.waitUntilExactlyOneExists(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
    }

    /** The default Unread filter, first row. */
    private fun openArticleUnread() {
        openTimeline()
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilDoesNotExist(hasText("State: Unread", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Read aloud"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
    }

    /** The All filter (the article is read by then), first row. */
    private fun openArticleUnderAll() {
        openTimeline()
        // The timeline restores list focus on return; hand it back to the State field
        // before cycling the filter.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("State: All", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilDoesNotExist(hasText("State: All", substring = true), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText("Read aloud"), timeoutMillis = 5_000)
        composeRule.waitUntilExactlyOneExists(hasText(ARTICLE_TITLE), timeoutMillis = 5_000)
    }

    private fun openSettings() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        repeat(6) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Theme:", substring = true), timeoutMillis = 5_000)
    }

    /** Moves to Settings row [row] (1-based) and presses OK. */
    private fun pressRow(row: Int) {
        composeRule.waitUntilExactlyOneExists(hasText("1 Theme:", substring = true), timeoutMillis = 5_000)
        repeat(row - 1) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
    }

    private fun goBack() {
        composeRule.activityRule.scenario.onActivity { it.onBackPressedDispatcher.onBackPressed() }
    }

    private fun pinnedRoot(): String =
        "${ApplicationProvider.getApplicationContext<Context>().filesDir}/pinned"

    /** A 4x4 solid-red PNG, so a captured centre pixel proves the local file rendered. */
    private fun redPng(): ByteArray = Base64.decode(RED_PNG_BASE64, Base64.DEFAULT)

    private companion object {
        const val ARTICLE_ID = "render-article"
        const val ARTICLE_TITLE = "Render article"
        const val BODY = "Readable body for the rendering test."
        const val RED_PNG_BASE64 =
            "iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAIAAAAmkwkpAAAAEUlEQVR4nGP4z8AARwgWXg4ArpMP8aaUSCMAAAAASUVORK5CYII="
    }
}
