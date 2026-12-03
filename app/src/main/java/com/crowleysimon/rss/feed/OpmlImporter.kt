package com.crowleysimon.rss.feed

import com.crowleysimon.rss.data.RssRepository
import javax.inject.Inject
import javax.inject.Singleton

data class ImportSummary(val added: Int, val skipped: Int)

@Singleton
class OpmlImporter @Inject constructor(
    private val repository: RssRepository,
) {
    suspend fun import(document: OpmlDocument): ImportSummary {
        var added = 0
        var skipped = 0

        suspend fun add(title: String, url: String, folderId: String?) {
            val addedFeed = repository.addFeedIfAbsent(
                title = title,
                feedUrl = url,
                siteUrl = null,
                description = null,
                iconUrl = null,
                folderId = folderId,
            )
            if (addedFeed) added++ else skipped++
        }

        document.ungrouped.forEach { add(it.title, it.xmlUrl, null) }
        document.folders.forEach { folder ->
            val folderId = repository.getFolderByName(folder.name)?.id
                ?: repository.addFolder(folder.name)
            folder.feeds.forEach { add(it.title, it.xmlUrl, folderId) }
        }
        return ImportSummary(added, skipped)
    }
}
