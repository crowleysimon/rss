package com.crowleysimon.rss.feed

import com.crowleysimon.rss.data.FeedEntity
import com.crowleysimon.rss.data.RssRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first

@Singleton
class OpmlExporter @Inject constructor(
    private val repository: RssRepository,
) {
    suspend fun export(): String {
        val folders = repository.observeFolders().first()
        val feeds = repository.observeFeeds().first()
        val opmlFolders = folders.map { folder ->
            OpmlFolder(
                name = folder.name,
                feeds = feeds.filter { it.folderId == folder.id }.map { it.toOpmlFeed() },
            )
        }
        val ungrouped = feeds.filter { it.folderId == null }.map { it.toOpmlFeed() }
        return OpmlCodec.write(OpmlDocument(opmlFolders, ungrouped))
    }

    private fun FeedEntity.toOpmlFeed(): OpmlFeed =
        OpmlFeed(title = title, xmlUrl = feedUrl, htmlUrl = siteUrl)
}
