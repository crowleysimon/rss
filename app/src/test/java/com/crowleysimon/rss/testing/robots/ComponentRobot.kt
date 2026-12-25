package com.crowleysimon.rss.testing.robots

import androidx.compose.runtime.Composable
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.v2.createComposeRule

/** Shared app-local host for isolated family-ui component probes. */
fun componentRobot() = ComponentRobot(createComposeRule())
class ComponentRobot(rule: ComposeContentTestRule) : IsolatedScreenRobot(rule) {
    fun show(content: @Composable () -> Unit) = render(content)
}
