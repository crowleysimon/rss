package com.crowleysimon.rss.testing

import android.content.Context
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.reader.FullTextExtractor
import com.crowleysimon.rss.reader.PinnedImageStore
import com.crowleysimon.rss.settings.SettingsStore
import com.crowleysimon.rss.ui.nav.AppController
import com.crowleysimon.rss.ui.nav.Navigator
import com.crowleysimon.rss.ui.screens.reader.ReaderViewModel
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient

/**
 * The data layer every screen render test needs: an in-memory database, a real
 * [RssRepository] over it, a real [SettingsStore], and the [AppController] the
 * screens take as a parameter.
 *
 * The clock is fixed so relative timestamps ("3h") are the same on every run.
 * Seed [addArticle] times relative to [nowMillis] rather than to wall time.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class ScreenFixture {
    val clock: Clock = Clock.fixed(Instant.parse("2026-09-14T10:00:00Z"), ZoneId.of("UTC"))
    val nowMillis: Long = clock.millis()

    val context: Context = ApplicationProvider.getApplicationContext()
    val testScope: CoroutineScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
    val database: RssDatabase = Room.inMemoryDatabaseBuilder(context, RssDatabase::class.java)
        .allowMainThreadQueries()
        .setQueryExecutor { it.run() }
        .build()
    val repository: RssRepository = RssRepository(database.rssDao(), clock)
    val settings: SettingsStore = testSettingsStore(context, testScope)
    val controller: AppController = AppController(Navigator())

    private val viewModels = mutableListOf<ViewModel>()

    /**
     * Registers a hand-built ViewModel so [close] can cancel its scope before the
     * database closes. A collector still inside a Room query when the pool closes
     * throws on a worker thread and fails the NEXT test.
     */
    fun <T : ViewModel> tracked(viewModel: T): T = viewModel.also(viewModels::add)

    /**
     * Resolves a string resource the way the screen under test does. Asserting
     * against this rather than a pasted literal is what makes a change to
     * strings.xml fail the test instead of silently drifting.
     */
    fun str(@StringRes id: Int, vararg args: Any): String =
        if (args.isEmpty()) context.getString(id) else context.getString(id, *args)

    /** The same for a plural, which is how link and unread counts are rendered. */
    fun plural(@PluralsRes id: Int, quantity: Int, vararg args: Any): String =
        context.resources.getQuantityString(id, quantity, *args)

    fun close() {
        val jobs = viewModels.map { it.viewModelScope.coroutineContext.job } +
            listOf(testScope.coroutineContext.job)
        viewModels.forEach { it.viewModelScope.cancel() }
        testScope.cancel()
        runBlocking {
            jobs.forEach { job -> withTimeoutOrNull(1_000) { job.join() } }
        }
        database.close()
    }

    /**
     * The screens that share [com.crowleysimon.rss.ui.screens.reader.ReaderViewModel]
     * build it the same way. The real extractor and image store are safe here: the
     * default [addArticle] body is long enough that the reader never auto-extracts,
     * and nothing in a render test pins an image.
     */
    fun readerViewModel(): ReaderViewModel = tracked(
        ReaderViewModel(
            repository = repository,
            extractor = FullTextExtractor(OkHttpClient()),
            settings = settings,
            pinnedImages = PinnedImageStore(context, OkHttpClient()),
            speakerFactory = FakeArticleSpeakerFactory(),
        ),
    )

    suspend fun addFolder(name: String): String = repository.addFolder(name)

    suspend fun addFeed(
        title: String,
        feedUrl: String = "https://${title.filter(Char::isLetterOrDigit).lowercase()}.example/feed.xml",
        folderId: String? = null,
        description: String? = null,
        errorMessage: String? = null,
    ): String {
        val id = repository.addFeed(
            title = title,
            feedUrl = feedUrl,
            siteUrl = null,
            description = description,
            iconUrl = null,
            folderId = folderId,
        )
        if (errorMessage != null) {
            repository.upsertFeed(
                repository.getFeed(id)!!.copy(lastResult = "error", errorMessage = errorMessage),
            )
        }
        return id
    }

    suspend fun addArticle(
        id: String,
        feedId: String,
        title: String = "Story $id",
        link: String? = null,
        html: String = longBody(id),
        read: Boolean = false,
        starred: Boolean = false,
        savedOffline: Boolean = false,
        publishedAt: Long? = nowMillis,
    ) {
        repository.upsertArticle(
            ArticleEntity(
                id = id,
                feedId = feedId,
                guid = id,
                title = title,
                author = null,
                link = link,
                publishedAt = publishedAt,
                feedHtml = html,
                extractedText = null,
                imageUrl = null,
                read = read,
                starred = starred,
                savedOffline = savedOffline,
                firstSeenAt = publishedAt ?: nowMillis,
                updatedAt = publishedAt ?: nowMillis,
            ),
        )
    }

    private fun longBody(id: String): String =
        "<p>${"Readable body for $id. ".repeat(30)}</p>"
}
