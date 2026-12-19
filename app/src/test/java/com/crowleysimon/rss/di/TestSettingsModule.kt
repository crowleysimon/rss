package com.crowleysimon.rss.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import com.crowleysimon.rss.settings.createSettingsDataStore
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import java.util.UUID
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Replaces the production store with a real DataStore on a uniquely named file, so no
 * preference state can leak between tests (Robolectric shares the app data directory
 * across test classes within a run).
 *
 * Uses [Dispatchers.IO] like production `preferencesDataStore` so blocking DataStore
 * file I/O does not starve [Dispatchers.Default] on low-core CI runners.
 */
@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [SettingsModule::class])
object TestSettingsModule {
    @Provides
    @Singleton
    fun provideSettingsDataStore(
        @ApplicationContext context: Context,
    ): DataStore<Preferences> =
        createSettingsDataStore(
            context = context,
            scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
            name = "settings-test-${UUID.randomUUID()}",
        )
}
