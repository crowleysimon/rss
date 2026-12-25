package com.crowleysimon.rss.work

import android.content.Context
import androidx.compose.ui.input.key.Key
import androidx.test.core.app.ApplicationProvider
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import com.crowleysimon.rss.MainActivity
import com.crowleysimon.rss.RssApplication
import com.crowleysimon.rss.testing.dispatchKey
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import com.crowleysimon.rss.testing.robots.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The app's real cold start on the *production* Hilt graph: `RssApplication` is
 * instantiated by Robolectric (no `HiltTestApplication`, no `TestInstallIn`), so
 * `BindingsModule`'s production `RefreshScheduler` install is the code under test, and
 * `TimelineViewModel.init` must schedule through it. This closes the two rows the
 * replaced-binding suite could not: BG-1 (app entry -> `schedulePeriodic`) and BG-2
 * (the production binding join, not just the graph function).
 *
 * The test WorkManager is initialised from the application's own configuration before
 * the compose rule launches the activity, because with the production scheduler bound
 * the schedule call runs during composition.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = RssApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class BackgroundStartupFlowTest {
    private val app: RssApplication
        get() = ApplicationProvider.getApplicationContext()

    private val context: Context
        get() = app

    @get:Rule(order = 0)
    val workManagerRule = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                WorkManagerTestInitHelper.initializeTestWorkManager(
                    context,
                    app.workManagerConfiguration,
                )
                base.evaluate()
            }
        }
    }

    @get:Rule(order = 1)
    val robot = activityRobot()

    @After
    fun tearDown() {
        runBlocking {
            app.applicationScope.coroutineContext[Job]?.children?.toList()?.forEach { it.cancelAndJoin() }
        }
        app.applicationScope.cancel()
    }

    @Test
    fun coldLaunchSchedulesThePeriodicRefreshThroughTheProductionGraph() {
        val info = awaitUniqueWork("the cold-launch schedule") { it.periodicityInfo != null }

        assertTrue(
            "the app entry must schedule a periodic refresh through the production scheduler",
            info.periodicityInfo!!.repeatIntervalMillis > 0L,
        )
    }

    @Test
    fun choosingANewIntervalReschedulesTheSameUniqueWork() {
        val before = awaitUniqueWork("the cold-launch schedule") { it.periodicityInfo != null }

        openSettings()
        val startMinutes = refreshRowMinutes()
        // Refresh is row 3 of Settings; the next value is computed from the row so
        // leaked state cannot matter.
        pressRow(3)
        val nextMinutes = nextInterval(startMinutes)
        robot.await(textMatcher("3 Refresh: $nextMinutes min"), timeoutMillis = 5_000)

        val updated = awaitUniqueWork("the re-scheduled interval") {
            it.periodicityInfo?.repeatIntervalMillis == nextMinutes * 60_000L
        }
        assertEquals(
            "the interval change must update the one unique item in place",
            before.id,
            updated.id,
        )
    }

    // --- helpers -------------------------------------------------------------------

    private fun refreshRowMinutes(): Int {
        val node = robot.text("3 Refresh:", substring = true).fetch()
        val label = node.config[androidx.compose.ui.semantics.SemanticsProperties.Text].first().text
        return Regex("(\\d+) min").find(label)!!.groupValues[1].toInt()
    }

    private fun nextInterval(current: Int): Int {
        val values = listOf(15, 30, 60, 180, 360, 720, 1440)
        return values[(values.indexOf(current).coerceAtLeast(0) + 1) % values.size]
    }

    private fun pressRow(row: Int) {
        robot.await(textMatcher("1 Theme:", substring = true), timeoutMillis = 5_000)
        repeat(row - 1) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
    }

    private fun openSettings() {
        robot.await(textMatcher("RSS"), timeoutMillis = 5_000)
        robot.runOnUiThread {
            robot.host.dispatchKey(android.view.KeyEvent.KEYCODE_STAR)
        }
        robot.await(textMatcher("1 Add feed"), timeoutMillis = 5_000)
        // Settings is row 7 of More.
        repeat(6) { robot.root().keyEvents { pressKey(Key.DirectionDown) } }
        robot.root().keyEvents { pressKey(Key.DirectionCenter) }
        robot.await(textMatcher("1 Theme:", substring = true), timeoutMillis = 5_000)
    }

    private fun awaitUniqueWork(what: String, condition: (WorkInfo) -> Boolean): WorkInfo {
        val deadline = System.nanoTime() + 15_000_000_000L
        var last: List<WorkInfo> = emptyList()
        while (System.nanoTime() < deadline) {
            last = WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(WorkManagerRefreshScheduler.WORK_NAME)
                .get()
            val info = last.singleOrNull()
            if (info != null && condition(info)) return info
            robot.idle()
            Thread.sleep(10)
        }
        fail(
            "timed out waiting for $what under '${WorkManagerRefreshScheduler.WORK_NAME}'; " +
                "unique work was $last",
        )
        error("unreachable")
    }
}
