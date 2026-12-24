package com.crowleysimon.rss.work

import android.content.Context
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.hilt.work.HiltWorkerFactory
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.crowleysimon.rss.MainActivity
import com.crowleysimon.rss.di.TestSchedulerBinding
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.testing.dispatchKey
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TestRule
import org.junit.runner.RunWith
import org.junit.runners.model.Statement
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The Settings write joining the *production* scheduler and a real [WorkManager], with
 * the running activity on top.
 *
 * `RefreshSchedulerGraphTest` resolves the production scheduler but drives it by hand and
 * never launches an activity; this test puts the graph back on the production scheduler
 * ([TestSchedulerBinding]), cold-launches `MainActivity` into a test WorkManager built
 * with the graph's own [HiltWorkerFactory], and reads the real `WorkInfo` the app
 * enqueued. Turning Wi-Fi only on must reach WorkManager as an `UNMETERED` constraint
 * and turning it off must restore `CONNECTED` (ST-7).
 *
 * WorkManager must be live *before* the activity launches: with the production scheduler
 * bound, `TimelineViewModel.init` calls `schedulePeriodic` during composition, and the
 * compose rule launches before `@Before`. Hence [workManagerRule] at order 1.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34], qualifiers = "w360dp-h800dp")
class RefreshConstraintFlowTest {
    init {
        // Before the Hilt component is created, which happens in `workManagerRule`.
        TestSchedulerBinding.useProduction = true
    }

    @get:Rule(order = 0)
    val hiltRule = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val workManagerRule = TestRule { base, _ ->
        object : Statement() {
            override fun evaluate() {
                // Injection resolves the graph's own worker factory; the test
                // WorkManager then gets the configuration production uses.
                hiltRule.inject()
                WorkManagerTestInitHelper.initializeTestWorkManager(
                    context,
                    Configuration.Builder()
                        .setExecutor(SynchronousExecutor())
                        .setWorkerFactory(workerFactory)
                        .build(),
                )
                base.evaluate()
            }
        }
    }

    @get:Rule(order = 2)
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var settings: SettingsStore

    @Inject
    lateinit var applicationScope: CoroutineScope

    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun tearDown() {
        TestSchedulerBinding.useProduction = false
        runBlocking {
            applicationScope.coroutineContext[Job]?.children?.toList()?.forEach { it.cancelAndJoin() }
        }
        applicationScope.cancel()
    }

    @Test
    fun turningWifiOnlyOnReachesTheRealWorkManagerConstraint() {
        // The cold launch already scheduled the default (CONNECTED) work.
        awaitUniqueRefreshWork("the cold-launch schedule") { it.periodicityInfo != null }

        openSettings()
        // Wi-Fi only is row 4; fresh state is Off.
        composeRule.onNodeWithText("4 Wi-Fi only: Off").assertIsDisplayed()
        pressRow(4)
        composeRule.waitUntilExactlyOneExists(hasText("4 Wi-Fi only: On"), timeoutMillis = 5_000)

        val constrained = awaitUniqueRefreshWork("the UNMETERED constraint") {
            it.constraints.requiredNetworkType == NetworkType.UNMETERED
        }
        assertEquals(NetworkType.UNMETERED, constrained.constraints.requiredNetworkType)
        assertTrue(runBlocking { settings.wifiOnly.first() })

        // Turning it back off returns the real constraint to any connection. The cursor
        // is still on row 4, so this is the same row's OK and not another Down walk.
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("4 Wi-Fi only: Off"), timeoutMillis = 5_000)
        val unconstrained = awaitUniqueRefreshWork("the CONNECTED constraint") {
            it.constraints.requiredNetworkType == NetworkType.CONNECTED
        }
        assertEquals(NetworkType.CONNECTED, unconstrained.constraints.requiredNetworkType)
        assertEquals(
            "the toggle must update the one unique item, not stack a second",
            constrained.id,
            unconstrained.id,
        )
    }

    // --- helpers -------------------------------------------------------------------

    private fun pressRow(row: Int) {
        repeat(row - 1) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
    }

    private fun openSettings() {
        composeRule.waitUntilExactlyOneExists(hasText("RSS"), timeoutMillis = 5_000)
        composeRule.runOnUiThread { composeRule.activity.dispatchKey(android.view.KeyEvent.KEYCODE_STAR) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Add feed"), timeoutMillis = 5_000)
        // Settings is row 7 of More.
        repeat(6) { composeRule.onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        composeRule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        composeRule.waitUntilExactlyOneExists(hasText("1 Theme:", substring = true), timeoutMillis = 5_000)
    }

    private fun awaitUniqueRefreshWork(what: String, condition: (WorkInfo) -> Boolean): WorkInfo {
        val deadline = System.nanoTime() + 15_000_000_000L
        var last: List<WorkInfo> = emptyList()
        while (System.nanoTime() < deadline) {
            last = WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(WorkManagerRefreshScheduler.WORK_NAME)
                .get()
            val info = last.singleOrNull()
            if (info != null && condition(info)) return info
            composeRule.waitForIdle()
            Thread.sleep(10)
        }
        fail(
            "timed out waiting for $what under '${WorkManagerRefreshScheduler.WORK_NAME}'; " +
                "unique work was $last",
        )
        error("unreachable")
    }
}
