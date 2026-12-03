package com.crowleysimon.rss.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [FolderEntity::class, FeedEntity::class, ArticleEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class RssDatabase : RoomDatabase() {
    abstract fun rssDao(): RssDao
}
