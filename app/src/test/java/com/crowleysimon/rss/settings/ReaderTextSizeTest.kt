package com.crowleysimon.rss.settings

import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReaderTextSizeTest {
    @Test
    fun `missing or unknown preference defaults to standard`() {
        assertEquals(ReaderTextSize.STANDARD, ReaderTextSize.fromPreference(null))
        assertEquals(ReaderTextSize.STANDARD, ReaderTextSize.fromPreference("STANDARD"))
        assertEquals(ReaderTextSize.STANDARD, ReaderTextSize.fromPreference("unexpected"))
    }

    @Test
    fun `known preferences map to their matching sizes`() {
        assertEquals(ReaderTextSize.SMALL, ReaderTextSize.fromPreference("SMALL"))
        assertEquals(ReaderTextSize.LARGE, ReaderTextSize.fromPreference("LARGE"))
    }
}
