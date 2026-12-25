package com.crowleysimon.rss.ui.screens.folders

import androidx.compose.ui.semantics.SemanticsActions
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.family.ui.input.numberedLabel
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class FoldersScreenEllipsisTest {
    private val fixture = ScreenFixture()

    @get:Rule(order = 0)
    val robot = foldersScreenEllipsisRobot(fixture)

    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()



    @After
    fun tearDown() {
        fixture.close()
    }



    @Test
    fun folderNameEllipsizesInsteadOfClipping() {
        val longName = "A very long folder name that should be ellipsized on narrow screens instead of clipping"
        runBlocking { fixture.addFolder(longName) }
        robot.show()

        robot.awaitAny(textMatcher(numberedLabel(0, longName)), timeoutMillis = 5_000)

        robot.text(numberedLabel(0, longName)).assertEllipsized()
    }


}
