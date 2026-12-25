package com.crowleysimon.rss

import android.content.Intent
import android.text.SpannableString
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * A shared feed URL now resolves through discovery and lands on the preview screen
 * rather than filling an inline card. Sharing must never subscribe on its own, and a
 * second share while the preview is open must replace it instead of stacking.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class FeedShareFlowTest {
    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    @Suppress("DEPRECATION")
    val robot = feedShareRobot()
    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var database: RssDatabase

    @Before
    fun setUp() {
        hiltRule.inject()
        runBlocking { database.clearAllTables() }
    }

    @Test
    fun coldLaunchShareOpensThePreviewWithoutSubscribing() {
        assertSharedUrlPreview()
        assertNoFeedsSubscribed()
    }

    @Test
    fun newIntentShareReplacesTheOpenPreviewWithTheNewFeed() {
        assertSharedUrlPreview()

        robot.share("https://share.example/other.xml")

        // One preview, not two: the controller returns to Add feed before the new
        // share is resolved, and Back from the preview reaches the form rather than
        // a stale preview underneath it.
        robot.await(textMatcher("Feed preview"), timeoutMillis = 5_000)
        assertEquals(
            1,
            robot.texts("Feed preview").fetch().size,
        )
        robot.text("Subscribe", substring = true).requireDisplayed()
        robot.back()
        // The shared URL remains in the field, so the header identifies the form; the
        // prompt is a placeholder and is gone once the field has text.
        robot.await(textMatcher("Add feed"), timeoutMillis = 5_000)
        assertNoFeedsSubscribed()
    }

    @Test
    fun shareWithParameterizedPlainTextMimeAndCharSequenceIsAccepted() {
        val url = "https://share.example/charsequence.xml"
        val intent = Intent(Intent.ACTION_SEND)
            .setType("text/plain; charset=utf-8")
            .putExtra(Intent.EXTRA_TEXT, SpannableString(url))
        robot.receive(intent)

        assertSharedUrlPreview()
        assertNoFeedsSubscribed()
    }

    @Test
    fun invalidAndAmbiguousSharesShowErrorsWithoutFetchingOrSubscribing() {
        robot.share("http://example.com/feed")
        robot.await(textMatcher("Share one HTTPS feed URL to add it."), timeoutMillis = 5_000)

        robot.share("https://one.example/feed https://two.example/feed")
        robot.await(textMatcher("Share only one feed URL at a time."), timeoutMillis = 5_000)
        assertNoFeedsSubscribed()
    }

    /**
     * The test graph serves a shared URL as `<rss/>` and the fallback parser returns
     * an empty title, so the preview shows the host and the action list rather than a
     * feed name. That is enough to prove discovery resolved and the preview opened.
     */
    private fun assertSharedUrlPreview() {
        robot.await(textMatcher("Feed preview"), timeoutMillis = 10_000)
        // Wait for the outgoing Add feed screen so the assertions only see the preview.
        robot.awaitNone(textMatcher("Add feed"), timeoutMillis = 5_000)
        robot.text("share.example").requireDisplayed()
        robot.text("Subscribe", substring = true).requireDisplayed()
    }

    private fun assertNoFeedsSubscribed() {
        runBlocking { assertTrue(repository.observeFeeds().first().isEmpty()) }
    }






}
