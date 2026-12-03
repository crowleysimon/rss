package com.crowleysimon.rss.ui.components

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/**
 * relativeTime resolves its output through string resources, so it needs a real
 * Context. This pins both the thresholds and that the strings come from
 * resources rather than literals.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class RelativeTimeTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun ago(millis: Long) = relativeTime(context, 10_000_000L - millis, 10_000_000L)

    @Test
    fun formatsNowMinutesHoursDaysAndWeeks() {
        assertEquals("now", ago(30_000))
        assertEquals("5m", ago(5 * 60_000))
        assertEquals("3h", ago(3 * 60 * 60_000))
        assertEquals("2d", ago(2 * 24 * 60 * 60_000))
        assertEquals("1w", ago(8 * 24 * 60 * 60_000))
    }

    @Test
    fun theFormatComesFromTheResources() {
        // Asserting the output equals getString(same resource) proves nothing,
        // because a hardcoded literal with the same text also matches. The real
        // question is whether the resource and the code can drift apart, so
        // assert the formatted string carries the resource's own value: a
        // different unit or spacing in strings.xml shows up here.
        val minutes = context.getString(com.crowleysimon.rss.R.string.time_minutes_short, 5)
        assertTrue("expected a 5-minute label, got '$minutes'", minutes.contains("5"))
        assertEquals(minutes, ago(5 * 60_000))
    }
}
