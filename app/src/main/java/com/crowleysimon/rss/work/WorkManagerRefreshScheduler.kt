package com.crowleysimon.rss.work

import android.content.Context
import android.util.Log
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.crowleysimon.rss.settings.SettingsStore
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

@Singleton
class WorkManagerRefreshScheduler @Inject constructor(
    @ApplicationContext private val context: Context,
    settings: SettingsStore,
    scope: CoroutineScope,
) : RefreshScheduler {
    private data class Policy(val intervalMinutes: Long, val wifiOnly: Boolean)

    private val _schedulingErrors = MutableStateFlow<String?>(null)
    val schedulingErrors = _schedulingErrors.asStateFlow()

    init {
        // One collector owns every WorkManager update. Coherent settings pairs are
        // conflated, so a burst cannot finish with an older interval or Wi-Fi policy.
        scope.launch {
            combine(settings.refreshIntervalMinutes, settings.wifiOnly) { interval, wifiOnly ->
                Policy(interval.coerceAtLeast(15).toLong(), wifiOnly)
            }
                .distinctUntilChanged()
                .conflate()
                .collect { policy ->
                    try {
                        val constraints = Constraints.Builder()
                            .setRequiredNetworkType(
                                if (policy.wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED,
                            )
                            .build()
                        val request = PeriodicWorkRequestBuilder<RefreshWorker>(
                            policy.intervalMinutes, TimeUnit.MINUTES,
                        ).setConstraints(constraints).build()
                        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                            WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request,
                        )
                        _schedulingErrors.value = null
                    } catch (error: Exception) {
                        _schedulingErrors.value = error.message ?: error::class.java.simpleName
                        Log.e(TAG, "Unable to schedule periodic refresh", error)
                    }
                }
        }
    }

    override fun schedulePeriodic() = Unit

    companion object {
        const val WORK_NAME = "rss-refresh"
        private const val TAG = "RefreshScheduler"
    }
}
