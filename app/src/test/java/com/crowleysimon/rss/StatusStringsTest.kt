package com.crowleysimon.rss

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.junit4.createComposeRule
import com.crowleysimon.rss.ui.UiText
import com.crowleysimon.rss.ui.resolve
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/**
 * The status messages the ViewModels emit used to be Kotlin string literals formatted in
 * place, which put them outside `strings.xml` entirely: a non-English locale showed
 * English status text on More, Add feed, Feeds, the reader and Settings, and the counts
 * were interpolated rather than pluralised.
 *
 * These pin the two properties that fix has to hold, and neither is visible from a
 * ViewModel test alone, because a ViewModel test sees the `UiText` and never resolves it:
 *
 *  * the message is assembled from the resource table, so a change to the copy is a change
 *    to `strings.xml` and a missing or wrong resource id fails here;
 *  * a count picks a plural form, so one is not "1 images".
 *
 * The whole table is resolved in one composition. `setContent` may only be called once
 * per rule, and resolving in a loop would fail on the second message rather than on the
 * one that is wrong.
 */
@RunWith(RobolectricTestRunner::class)
class StatusStringsTest {
    @get:Rule
    val composeRule = createComposeRule()

    /**
     * Every message a ViewModel can emit, each with the text the resource table says it
     * should resolve to. The expectation is written out rather than recomputed from the
     * same resource the code under test names, so a wrong resource id fails instead of
     * agreeing with itself.
     */
    private val table: List<Pair<UiText, String>> = listOf(
        UiText.Label(R.string.status_no_unread_articles) to "No unread articles",
        UiText.Label(R.string.status_all_marked_read) to "All articles marked read",
        UiText.Label(R.string.status_read_restored) to "Read state restored",
        UiText.Label(R.string.status_import_failed) to "Import failed",
        UiText.Label(R.string.status_exported) to "Exported subscriptions",
        UiText.Label(R.string.status_export_failed) to "Export failed",
        UiText.Label(R.string.status_fetching) to "Fetching…",
        UiText.Label(R.string.status_load_feed_failed) to "Could not load feed",
        UiText.Label(R.string.status_refreshing) to "Refreshing…",
        UiText.Label(R.string.status_saved_offline) to "Saved offline",
        UiText.Label(R.string.status_retry_failed) to "Retry failed",
        UiText.Label(R.string.status_images_saved) to "Images saved",
        UiText.Label(R.string.status_keeping_newest, listOf(100)) to "Keeping 100 newest per feed",
    )

    /** The counts, with both quantities, because the singular is the half that was wrong. */
    private val counts: List<Pair<UiText, String>> = listOf(
        UiText.Count(R.plurals.status_imported, 1, listOf(1)) to "1 imported",
        UiText.Count(R.plurals.status_imported, 3, listOf(3)) to "3 imported",
        UiText.Count(R.plurals.status_skipped, 1, listOf(1)) to "1 skipped",
        UiText.Count(R.plurals.status_skipped, 0, listOf(0)) to "0 skipped",
        UiText.Count(R.plurals.status_new, 1, listOf(1)) to "1 new",
        UiText.Count(R.plurals.status_failed, 2, listOf(2)) to "2 failed",
        // The interpolated literal produced "1 images failed" on screen, which is the
        // user-visible half of the rule and the reason a count is a plural at all.
        UiText.Count(R.plurals.status_images_failed, 1, listOf(1)) to "1 image failed",
        UiText.Count(R.plurals.status_images_failed, 2, listOf(2)) to "2 images failed",
        UiText.Count(R.plurals.status_images_missing, 1, listOf(1)) to "1 image missing",
        UiText.Count(R.plurals.status_images_missing, 3, listOf(3)) to "3 images missing",
    )

    /** Two counts in one sentence; each has to pick its own plural form. */
    private val summaries: List<Pair<UiText, String>> = listOf(
        UiText.Label(
            R.string.status_imported_summary,
            listOf(
                UiText.Count(R.plurals.status_imported, 3, listOf(3)),
                UiText.Count(R.plurals.status_skipped, 1, listOf(1)),
            ),
        ) to "3 imported, 1 skipped",
        UiText.Label(
            R.string.status_refresh_summary,
            listOf(
                UiText.Count(R.plurals.status_new, 2, listOf(2)),
                UiText.Count(R.plurals.status_failed, 0, listOf(0)),
            ),
        ) to "2 new · 0 failed",
        UiText.Label(
            R.string.status_saved_offline_summary,
            listOf(
                UiText.Label(R.string.status_saved_offline),
                UiText.Count(R.plurals.status_images_failed, 1, listOf(1)),
            ),
        ) to "Saved offline · 1 image failed",
    )

    /** What each message actually resolved to, captured from inside the composition. */
    private val resolved = mutableMapOf<UiText, String>()

    @Before
    fun resolveEverything() {
        val all = table + counts + summaries
        composeRule.setContent {
            Column {
                all.forEach { (message, _) ->
                    // Resolution has to happen here: stringResource and
                    // pluralStringResource are Composable-only, which is the whole reason
                    // the ViewModel emits a UiText instead of formatted copy.
                    val text = message.resolve()
                    resolved[message] = text
                    Text(text = text)
                }
            }
        }
    }

    @Test
    fun `a plain status resolves to the resource's own text`() {
        // A resource id that does not exist resolves to the raw id rather than failing
        // loudly, so asserting on the resolved text is what catches a wrong one.
        assertAllResolve()
    }

    @Test
    fun `a count picks its plural form`() {
        // One is the quantity the interpolation got wrong; two is the control that the
        // plural is not simply always singular.
        assertAllResolve()
    }

    @Test
    fun `a summary resolves both of its counts before substituting them`() {
        // If the nesting were dropped the summary would print a UiText's toString in
        // place of the number, which is what these two arguments exist to prevent.
        assertAllResolve()
    }

    @Test
    fun `the failure flag travels with the message rather than the wording`() {
        // Add feed used to decide the status colour by sniffing the English text, so a
        // translated message would silently render in the neutral colour.
        val failure = UiText.Label(R.string.status_load_feed_failed, isError = true)
        val success = UiText.Label(R.string.status_fetching)
        assertEquals(true, failure.isError)
        assertEquals(false, success.isError)
    }

    /**
     * The comparison is against the string the composition produced, not against a node
     * query: one Column holding every message is taller than the test viewport, so an
     * `assertIsDisplayed` here would fail on layout rather than on the copy. The resolved
     * value is the same string the screen goes on to render.
     */
    private fun assertAllResolve() {
        (table + counts + summaries).forEach { (message, expected) ->
            assertEquals("resource ${message.resId} resolved to the wrong text", expected, resolved[message])
        }
    }

}
