package com.crowleysimon.rss.ui.components

import com.crowleysimon.family.ui.input.numberedLabel

import org.junit.Assert.assertEquals
import org.junit.Test

class NumberedLabelTest {
    @Test
    fun `positions up to nine are prefixed and later positions are not`() {
        assertEquals("1 Feeds", numberedLabel(0, "Feeds"))
        assertEquals("9 Settings", numberedLabel(8, "Settings"))
        assertEquals("Source", numberedLabel(9, "Source"))
    }
}
