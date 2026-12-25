package com.crowleysimon.rss.ui.components

import com.crowleysimon.family.ui.components.ScreenHeader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import org.junit.Assert.assertTrue
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenHeaderTest {
    @get:Rule
    val robot = componentRobot()

    @Test
    fun aLongTitleAndSubtitleEachStayOnOneLineAtTheBindingWidth() {
        robot.show {
            MaterialTheme {
                Box(modifier = Modifier.width(200.dp)) {
                    ScreenHeader(
                        title = "Hacker News: Front Page",
                        subtitle = "https://example.com/feeds/a-very-long-feed-url-that-would-wrap-onto-multiple-lines",
                    )
                }
            }
        }

        val title = robot.select(textMatcher("Hacker News: Front Page")).boundsInRoot()
        assertTrue("title wrapped to ${title.height}", title.height < 40.dp)
        val subtitle = robot.select(textMatcher("https://example.com/feeds/a-very-long-feed-url-that-would-wrap-onto-multiple-lines", substring = true))
            .boundsInRoot()
        assertTrue("subtitle wrapped to ${subtitle.height}", subtitle.height < 24.dp)
    }

    @Test
    fun aTitleOnlyHeaderStaysOnOneLineAtTheBindingWidth() {
        robot.show {
            MaterialTheme {
                Box(modifier = Modifier.width(200.dp)) { ScreenHeader(title = "Hacker News: Front Page") }
            }
        }

        val title = robot.select(textMatcher("Hacker News: Front Page")).boundsInRoot()
        assertTrue("title wrapped to ${title.height}", title.height < 40.dp)
    }

    @Test
    fun aShortTitleLetsTheSubtitleUseTheRestOfTheRow() {
        robot.show {
            MaterialTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    ScreenHeader(
                        title = "Actions",
                        subtitle = "https://example.com/feeds/a-very-long-feed-url-that-would-wrap-onto-multiple-lines",
                    )
                }
            }
        }

        val subtitle = robot.select(textMatcher("https://example.com/feeds/a-very-long-feed-url-that-would-wrap-onto-multiple-lines", substring = true))
            .boundsInRoot()
        // 360 dp row, 12 dp side padding = 336 dp content; half of it is 168 dp.
        assertTrue("subtitle stayed capped at ${subtitle.width}", subtitle.width > 200.dp)
    }

    @Test
    fun aShortSubtitleLetsTheTitleUseTheRestOfTheRow() {
        val longTitle = "Hacker News: Front Page - more stories than half of this row can hold"
        robot.show {
            MaterialTheme {
                Box(modifier = Modifier.width(360.dp)) {
                    ScreenHeader(title = longTitle, subtitle = "★")
                }
            }
        }

        val title = robot.select(textMatcher(longTitle)).boundsInRoot()
        // 360 dp row, 12 dp side padding = 336 dp content; half of it is 168 dp.
        assertTrue("title stayed capped at ${title.width}", title.width > 200.dp)
        assertTrue("title wrapped to ${title.height}", title.height < 40.dp)
        val subtitle = robot.select(textMatcher("★", substring = true)).boundsInRoot()
        assertTrue("subtitle wrapped to ${subtitle.height}", subtitle.height < 24.dp)
    }
}
