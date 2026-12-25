package com.crowleysimon.rss.testing.robots

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule

open class IsolatedScreenRobot(private val content: ComposeContentTestRule) : ComposeRobot(content) {
    protected fun render(content: @Composable () -> Unit) = this.content.setContent(content)
}
