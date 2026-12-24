package com.crowleysimon.rss.reader

import com.crowleysimon.rss.data.OfflineState
import com.crowleysimon.rss.data.RssRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reconciles states left by process death without treating partial files as a complete save. */
@Singleton
class OfflineSaveRecovery @Inject constructor(
    private val repository: RssRepository,
    private val pinnedImages: PinnedImageStore,
) {
    suspend fun recoverInterruptedSaves() = withContext(Dispatchers.IO) {
        // A process/coroutine interruption cannot prove every network image finished.
        // Leave both saving operators and missing-file evidence retryable as partial.
        repository.unfinishedOfflineArticles().forEach { article ->
            if (article.offlineState == OfflineState.SAVING) {
                repository.setOfflineState(article.id, OfflineState.PARTIAL, false)
            }
        }
        // Never delete an in-progress/partial pin set: those files are needed by retry.
        pinnedImages.sweep(repository.offlineArticleIds().toSet())
    }
}
