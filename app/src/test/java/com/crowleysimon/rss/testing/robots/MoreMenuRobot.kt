package com.crowleysimon.rss.testing.robots

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasText
import com.crowleysimon.rss.testing.robots.RssAppRobot.Companion.DEFAULT_TIMEOUT_MILLIS

@OptIn(ExperimentalTestApi::class)
class MoreMenuRobot(private val app: RssAppRobot) {
    fun awaitShown(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.composeRule.waitUntilExactlyOneExists(
            hasText("1 Add feed"),
            timeoutMillis = timeoutMillis,
        )
    }

    fun awaitRowFocused(label: String, timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        app.awaitFocused(hasAnyDescendant(hasText(label, substring = true)), timeoutMillis)
    }

    fun pressRow(rowNumber: Int) {
        app.pressKeys(Key.DirectionDown, rowNumber - 1)
        app.pressKey(Key.DirectionCenter)
    }

    fun openAddFeed(): AddFeedRobot {
        app.pressKey(Key.DirectionCenter)
        return app.addFeed.apply { awaitShown() }
    }

    fun openFeeds(
        sectionHeader: String? = null,
        feedTitle: String? = null,
    ): FeedsRobot {
        app.pressKey(Key.DirectionDown)
        app.pressKey(Key.DirectionCenter)
        return app.feeds.apply {
            if (sectionHeader != null || feedTitle != null) {
                awaitFeedsShown(sectionHeader = sectionHeader, feedTitle = feedTitle)
            }
        }
    }

    fun openFolders(
        firstFolderName: String? = null,
        focusList: Boolean = false,
    ): FeedsRobot {
        app.pressKeys(Key.DirectionDown, 2)
        app.pressKey(Key.DirectionCenter)
        return app.feeds.apply {
            awaitFoldersShown(firstFolderName)
            if (focusList && firstFolderName != null) {
                focusFolderList(firstFolderName)
            }
        }
    }

    fun markAllRead(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        pressRow(4)
        app.composeRule.waitUntilAtLeastOneExists(
            hasText("Undo mark all read", substring = true),
            timeoutMillis = timeoutMillis,
        )
    }

    fun undoMarkAllRead(timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS) {
        // Selection stays on row 3 (0-based) when Undo is inserted at row 0.
        app.pressKeys(Key.DirectionUp, 3)
        app.pressKey(Key.DirectionCenter)
        app.composeRule.waitUntilDoesNotExist(
            hasText("Undo mark all read", substring = true),
            timeoutMillis = timeoutMillis,
        )
    }

    fun openSettings(): SettingsRobot {
        app.pressKeys(Key.DirectionDown, 6)
        app.pressKey(Key.DirectionCenter)
        return app.settings.apply { awaitShown() }
    }
}
