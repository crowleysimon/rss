package com.crowleysimon.rss.work

import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.crowleysimon.rss.di.TestSchedulerBinding
import com.crowleysimon.rss.settings.SettingsStore
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The `RefreshScheduler` binding itself, resolved from the real Hilt graph.
 *
 * Every tier-4 test injects the graph's
 * [com.crowleysimon.rss.testing.FakeRefreshScheduler] (`TestBindingsModule` replaces
 * `BindingsModule` wholesale), so the `BindingsModule.provideRefreshScheduler` join — the
 * one line that decides the app actually schedules background refresh through WorkManager
 * — was never exercised: a mis-wired binding would leave the app refreshing only when the
 * user pressed Call, with every screen green. This test puts the production scheduler back
 * on the graph ([TestSchedulerBinding]), resolves it through `@Inject`, and drives the
 * resolved instance so the assertion is about the app's real scheduling, not about a
 * hand-constructed object.
 *
 * It deliberately does not launch `MainActivity`: `TimelineViewModel.init` calls
 * `schedulePeriodic()` during composition, which runs before `@Before` can initialise
 * WorkManager, so the production scheduler has to be driven from the test itself.
 *
 * The one thing this cannot show — that the platform honours the period on a real device
 * — is a WorkManager contract, not the app's, and stays on the device checklist.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, sdk = [34])
class RefreshSchedulerGraphTest {
    @get:Rule
    val hiltRule = HiltAndroidRule(this)

    @Inject
    lateinit var scheduler: RefreshScheduler

    @Inject
    lateinit var settings: SettingsStore

    @Inject
    lateinit var applicationScope: CoroutineScope

    private lateinit var context: Context

    init {
        // Dagger resolves the binding when the component is created, at
        // `hiltRule.inject()` below; the flag has to be set before that.
        TestSchedulerBinding.useProduction = true
    }

    @Before
    fun setUp() {
        hiltRule.inject()
        context = ApplicationProvider.getApplicationContext()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context,
            Configuration.Builder()
                .setExecutor(SynchronousExecutor())
                .build(),
        )
    }

    @After
    fun tearDown() {
        TestSchedulerBinding.useProduction = false
        runBlocking {
            applicationScope.coroutineContext[Job]?.children?.toList()?.forEach { it.cancelAndJoin() }
        }
        applicationScope.cancel()
    }

    @Test
    fun theGraphBindsTheProductionSchedulerWhichEnqueuesUniquePeriodicWork() {
        assertTrue(
            "the graph must bind the production scheduler, was ${scheduler::class.java.name}",
            scheduler is WorkManagerRefreshScheduler,
        )

        runBlocking { settings.setRefreshIntervalMinutes(180) }
        scheduler.schedulePeriodic()
        val first = awaitPeriodic(180)

        assertEquals("one unique work item under the app's name", 1, first.size)
        assertNotNull("the scheduled work must be periodic", first.single().periodicityInfo)
        assertEquals(
            "the chosen interval must reach WorkManager",
            180 * 60 * 1000L,
            first.single().periodicityInfo!!.repeatIntervalMillis,
        )

        // Re-scheduling updates the same unique work rather than stacking a second.
        runBlocking { settings.setRefreshIntervalMinutes(30) }
        scheduler.schedulePeriodic()
        val second = awaitPeriodic(30)
        assertEquals("still one unique work item after re-scheduling", 1, second.size)
        assertEquals(30 * 60 * 1000L, second.single().periodicityInfo!!.repeatIntervalMillis)
    }

    /**
     * Polls the unique work until its interval matches [intervalMinutes]. `schedulePeriodic`
     * launches on the injected application scope (`Dispatchers.Default`), so the enqueue is
     * asynchronous; this is a condition wait with a deadline, not a fixed sleep.
     */
    private fun awaitPeriodic(intervalMinutes: Int): List<WorkInfo> {
        val expected = intervalMinutes * 60 * 1000L
        val deadline = SystemClock.uptimeMillis() + 10_000
        while (SystemClock.uptimeMillis() < deadline) {
            val infos = WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(WorkManagerRefreshScheduler.WORK_NAME)
                .get()
            if (infos.size == 1 && infos[0].periodicityInfo?.repeatIntervalMillis == expected) {
                return infos
            }
            Thread.sleep(10)
        }
        fail("timed out waiting for unique periodic work at $intervalMinutes minutes")
        error("unreachable")
    }
}
