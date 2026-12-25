package com.crowleysimon.rss.testing.robots

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.test.ext.junit.rules.ActivityScenarioRule
import com.crowleysimon.rss.MainActivity
import com.crowleysimon.rss.testing.TEST_SHARED_FEED_URL
import androidx.core.net.toUri

/** Owns the exact v2 MainActivity factory used by the original activity flow tests. */
fun activityRobot() = ActivityRobot(createAndroidComposeRule<MainActivity>())

open class ActivityRobot(
    val original: androidx.compose.ui.test.junit4.AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>,
) : ComposeRobot(original) {
    val host: MainActivity get() = original.activity

    fun recreate() = original.activityRule.scenario.recreate()
    fun onActivity(action: (MainActivity) -> Unit) = original.activityRule.scenario.onActivity(action)
    fun window() = host.window
    fun deviceWindowMetrics() = host.resources.displayMetrics
}

/** Owns the original ComponentActivity host used by app-local screen tests. */
fun componentActivityRobot() = ComponentActivityRobot(createAndroidComposeRule<ComponentActivity>())
open class ComponentActivityRobot(
    protected val original: androidx.compose.ui.test.junit4.AndroidComposeTestRule<ActivityScenarioRule<ComponentActivity>, ComponentActivity>,
) : IsolatedScreenRobot(original) {
    val host: ComponentActivity get() = original.activity
    fun show(content: @androidx.compose.runtime.Composable () -> Unit) = render(content)
}

/** Preserve the explicit legacy ActivityScenarioRule and its cold ACTION_SEND intent. */
fun feedShareRobot() = FeedShareRobot(legacyMainActivityRule(shareIntent(TEST_SHARED_FEED_URL)))
class FeedShareRobot(
    original: androidx.compose.ui.test.junit4.AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>,
) : ActivityRobot(original) {
    fun setContent(content: @androidx.compose.runtime.Composable () -> Unit) = original.setContent(content)
    fun share(url: String) = runOnUiThread { host.receiveSharedFeedIntent(shareIntent(url)) }
    fun receive(intent: Intent) = runOnUiThread { host.receiveSharedFeedIntent(intent) }
    fun back() = onActivity { it.onBackPressedDispatcher.onBackPressed() }
}

/** Preserve the explicit legacy cold ACTION_VIEW feed:// intent. */
fun incomingIntentRobot() = IncomingIntentRobot(
    legacyMainActivityRule(Intent(Intent.ACTION_VIEW, "feed://share.example/cold.xml".toUri())),
)
class IncomingIntentRobot(
    original: androidx.compose.ui.test.junit4.AndroidComposeTestRule<ActivityScenarioRule<MainActivity>, MainActivity>,
) : ActivityRobot(original) {
    fun deliver(intent: Intent) = runOnUiThread { host.handleIncomingIntent(intent) }

    fun assertFeedPreview(url: String) {
        await(textMatcher("Feed preview"), timeoutMillis = 5_000)
        await(textMatcher(url), timeoutMillis = 5_000)
        awaitAny(textMatcher("Subscribe", substring = true), timeoutMillis = 5_000)
        text(url).requireDisplayed()
    }
}

@Suppress("DEPRECATION")
private fun legacyMainActivityRule(intent: Intent) = androidx.compose.ui.test.junit4.AndroidComposeTestRule(
    activityRule = ActivityScenarioRule<MainActivity>(intent),
    activityProvider = { rule ->
        var activity: MainActivity? = null
        rule.scenario.onActivity { activity = it }
        requireNotNull(activity)
    },
)

private fun shareIntent(text: String): Intent = Intent(Intent.ACTION_SEND)
    .setType("text/plain")
    .putExtra(Intent.EXTRA_TEXT, text)
