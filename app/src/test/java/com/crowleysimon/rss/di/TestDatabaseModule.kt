package com.crowleysimon.rss.di

import android.content.Context
import androidx.room.Room
import com.crowleysimon.rss.data.RssDao
import com.crowleysimon.rss.data.RssDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.hilt.testing.TestInstallIn
import javax.inject.Singleton

@Module
@TestInstallIn(components = [SingletonComponent::class], replaces = [DatabaseModule::class])
object TestDatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): RssDatabase =
        Room.inMemoryDatabaseBuilder(context, RssDatabase::class.java)
            .allowMainThreadQueries()
            .build()

    @Provides
    fun provideDao(database: RssDatabase): RssDao = database.rssDao()
}
