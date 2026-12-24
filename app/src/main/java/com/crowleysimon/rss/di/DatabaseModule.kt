package com.crowleysimon.rss.di

import android.content.Context
import androidx.room.Room
import com.crowleysimon.rss.data.RssDao
import com.crowleysimon.rss.data.RssDatabase
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {
    @Provides
    @Singleton
    fun provideDatabase(@ApplicationContext context: Context): RssDatabase =
        Room.databaseBuilder(context, RssDatabase::class.java, "rss.db")
            .addMigrations(com.crowleysimon.rss.data.DatabaseMigrations.MIGRATION_1_2)
            .build()

    @Provides
    fun provideDao(database: RssDatabase): RssDao = database.rssDao()
}
