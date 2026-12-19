package com.crowleysimon.rss

import android.app.Application
import android.content.pm.ApplicationInfo
import androidx.hilt.work.HiltWorkerFactory
import androidx.work.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.reader.PinnedImageStore
import dagger.hilt.android.HiltAndroidApp
import io.sentry.android.core.SentryAndroid
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@HiltAndroidApp
class RssApplication : Application(), Configuration.Provider, SingletonImageLoader.Factory {
    @Inject
    lateinit var workerFactory: HiltWorkerFactory

    @Inject
    lateinit var imageLoader: ImageLoader

    @Inject
    lateinit var repository: RssRepository

    @Inject
    lateinit var pinnedImages: PinnedImageStore

    @Inject
    lateinit var applicationScope: CoroutineScope

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(workerFactory)
            .build()

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader

    override fun onCreate() {
        // Ahead of super.onCreate(), which is where Hilt injects: if the DI
        // graph blows up at startup we still want that crash. Release builds
        // only, so day to day debugging never spends the error quota.
        val isDebuggable = (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!isDebuggable) {
            SentryAndroid.init(this) { options ->
                // App start is measured as a span on the first transaction, so
                // tracing has to be on for it. That is all it is here for: the
                // Gradle plugin's bytecode instrumentation is disabled, so no
                // database, file I/O, OkHttp or Compose spans come with it.
                options.tracesSampleRate = 1.0

                // Crash, ANR and app-start only - no session envelopes. Session
                // tracking is on by default and reports every launch as a session
                // (release health), which is quota and telemetry this app doesn't
                // need. Cost: Sentry's ANR rate card is derived from sessions.
                options.isEnableAutoSessionTracking = false
            }
        }
        super.onCreate()
        applicationScope.launch {
            pinnedImages.sweep(repository.liveArticleIds().toSet())
        }
    }
}
