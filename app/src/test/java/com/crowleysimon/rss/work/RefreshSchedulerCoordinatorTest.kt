package com.crowleysimon.rss.work

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.work.Configuration
import androidx.work.NetworkType
import androidx.work.WorkManager
import androidx.work.testing.SynchronousExecutor
import androidx.work.testing.WorkManagerTestInitHelper
import com.crowleysimon.rss.testing.testSettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class RefreshSchedulerCoordinatorTest {
    @Test fun `rapid scheduling applies latest coherent policy and wifi constraint`() = runTest {
        val context = ApplicationProvider.getApplicationContext<Context>()
        WorkManagerTestInitHelper.initializeTestWorkManager(
            context, Configuration.Builder().setExecutor(SynchronousExecutor()).build(),
        )
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        try {
            val settings = testSettingsStore(context, scope)
            val scheduler = WorkManagerRefreshScheduler(context, settings, scope)
            settings.setRefreshIntervalMinutes(120)
            settings.setWifiOnly(true)
            settings.setRefreshIntervalMinutes(180)
            advanceUntilIdle()
            val info = WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(WorkManagerRefreshScheduler.WORK_NAME).get().single()
            assertEquals("scheduler error: ${scheduler.schedulingErrors.value}",
                180L, info.periodicityInfo?.repeatIntervalMillis?.div(60_000))
            assertEquals(NetworkType.UNMETERED, info.constraints.requiredNetworkType)
        } finally {
            scope.cancel()
        }
    }

    @Test fun `removed manual scheduler API cannot bypass the constrained worker`() {
        assertTrue(RefreshScheduler::class.java.declaredMethods.none { it.name == "refreshNow" })
    }
}
