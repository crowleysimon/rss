package com.crowleysimon.rss.ui.screens.reader

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import com.crowleysimon.rss.settings.ReaderTextSize
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class ReaderTextStyleTest {
    private val base = TextStyle(fontSize = 20.sp, lineHeight = 30.sp)

    @Test
    fun `standard keeps the current body style`() {
        assertEquals(base, readerBodyStyle(base, ReaderTextSize.STANDARD))
    }

    @Test
    fun `small scales font size and line height from the supplied style`() {
        val style = readerBodyStyle(base, ReaderTextSize.SMALL)

        assertEquals(17.sp, style.fontSize)
        assertEquals(25.5.sp, style.lineHeight)
    }

    @Test
    fun `large scales font size and line height from the supplied style`() {
        val style = readerBodyStyle(base, ReaderTextSize.LARGE)

        assertEquals(24.sp, style.fontSize)
        assertEquals(36.sp, style.lineHeight)
    }
}
