package com.crowleysimon.rss.ui.screens.reader

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleEntity
import com.crowleysimon.rss.data.OfflineState
import com.crowleysimon.rss.data.RssDatabase
import com.crowleysimon.rss.data.RssRepository
import com.crowleysimon.rss.reader.ArticleBlock
import com.crowleysimon.rss.reader.ArticleSpeaker
import com.crowleysimon.rss.reader.ArticleSpeakerFactory
import com.crowleysimon.rss.reader.FullTextExtractor
import com.crowleysimon.rss.reader.OfflineSaveRecovery
import com.crowleysimon.rss.reader.PinResult
import com.crowleysimon.rss.reader.PinnedImageStore
import com.crowleysimon.rss.reader.SpeechState
import com.crowleysimon.rss.reader.SpeechUnavailableReason
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.FakeArticleSpeaker
import com.crowleysimon.rss.testing.FakeArticleSpeakerFactory
import com.crowleysimon.rss.testing.testSettingsStore
import com.crowleysimon.rss.ui.UiText
import java.io.File
import java.time.Clock
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.yield
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
class ReaderViewModelTest {
    @get:Rule
    val mainDispatcherRule = MainDispatcherRule()

    private lateinit var context: Context
    private lateinit var testScope: CoroutineScope
    private lateinit var database: RssDatabase
    private lateinit var repository: RssRepository
    private val createdViewModels = mutableListOf<ReaderViewModel>()

    private val clock = Clock.fixed(Instant.parse("2026-09-13T10:00:00Z"), ZoneId.of("UTC"))

    private class FakeExtractor : FullTextExtractor(OkHttpClient()) {
        // Written from the thread that resumes after withContext(Dispatchers.IO), read by the
        // test thread — needs a happens-before edge or the count reads stale.
        @Volatile
        var calls = 0
        @Volatile
        var lastUrl: String? = null
        var result: String? = "<p>Full extracted body</p>"

        override suspend fun extract(url: String): String? {
            calls++
            lastUrl = url
            return result
        }
    }

    private class GatedExtractor : FullTextExtractor(OkHttpClient()) {
        val gates = mutableListOf<CompletableDeferred<String?>>()

        override suspend fun extract(url: String): String? {
            val gate = CompletableDeferred<String?>()
            gates += gate
            return gate.await()
        }
    }

    private class FakePinnedImages(context: Context) : PinnedImageStore(context, OkHttpClient()) {
        val files = mutableMapOf<String, File>()
        val removed = mutableListOf<String>()
        var pinCalls = 0
        var result = PinResult(pinned = 1, failed = 0)

        override suspend fun pin(articleId: String, urls: List<String>): PinResult {
            pinCalls++
            return result
        }

        override fun localFile(articleId: String, url: String): File? =
            files[url]?.takeIf { it.exists() }

        override suspend fun remove(articleId: String) {
            removed += articleId
            files.clear()
        }
    }

    private class GatedPinnedImages(context: Context) : PinnedImageStore(context, OkHttpClient()) {
        var started = CompletableDeferred<Unit>()
        val gates = mutableListOf<CompletableDeferred<PinResult>>()
        val removed = mutableListOf<String>()
        var pinCalls = 0

        val recovered = AtomicBoolean(false)

        override suspend fun pin(articleId: String, urls: List<String>): PinResult {
            pinCalls++
            started.complete(Unit)
            val gate = CompletableDeferred<PinResult>()
            gates += gate
            gate.invokeOnCompletion { cause -> if (cause is CancellationException) recovered.set(true) }
            val result = gate.await()
            // Simulate the network work having finished while cancellation was being dispatched.
            return if (recovered.getAndSet(false)) PinResult(pinned = 0, failed = maxOf(1, urls.size)) else result
        }

        override fun localFile(articleId: String, url: String): File? = null

        override suspend fun remove(articleId: String) {
            removed += articleId
        }
    }

    private class ThrowingSpeakerFactory : ArticleSpeakerFactory {
        override fun create(): ArticleSpeaker = error("TTS engine creation failed")
    }

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext<Context>()
        testScope = CoroutineScope(SupervisorJob() + UnconfinedTestDispatcher())
        database = Room.inMemoryDatabaseBuilder(context, RssDatabase::class.java)
            .allowMainThreadQueries()
            .setQueryExecutor { it.run() }
            .build()
        repository = RssRepository(database.rssDao(), clock)
    }

    @After
    fun tearDown() {
        // Cancel AND join ViewModel scopes before closing the database: a collector still
        // inside a Room query when the pool closes throws "connection pool has been closed"
        // on a worker thread, which fails the NEXT test with UncaughtExceptionsBeforeTest
        // (family §13 pitfall). Cancel is a request; join is the quiesce.
        val jobs = createdViewModels.map { it.viewModelScope.coroutineContext.job } +
            listOf(testScope.coroutineContext.job)
        createdViewModels.forEach { it.viewModelScope.cancel() }
        testScope.cancel()
        runBlocking {
            jobs.forEach { job -> withTimeoutOrNull(1_000) { job.join() } }
        }
        database.close()
    }

    private fun viewModel(
        extractor: FullTextExtractor = FakeExtractor(),
        pinnedImages: PinnedImageStore = FakePinnedImages(context),
        speakerFactory: ArticleSpeakerFactory = FakeArticleSpeakerFactory(),
    ): ReaderViewModel = ReaderViewModel(
        repository = repository,
        extractor = extractor,
        settings = testSettingsStore(context, testScope),
        pinnedImages = pinnedImages,
        speakerFactory = speakerFactory,
    ).also { createdViewModels += it }

    private suspend fun addArticle(
        id: String,
        feedHtml: String?,
        link: String? = "https://example.com/$id",
    ): String {
        val feedId = repository.addFeed("Example", "https://example.com/feed", null, null, null, null)
        repository.upsertArticle(
            ArticleEntity(
                id = id,
                feedId = feedId,
                guid = id,
                title = "Story",
                author = null,
                link = link,
                publishedAt = 1_000,
                feedHtml = feedHtml,
                extractedText = null,
                imageUrl = null,
                read = false,
                starred = false,
                savedOffline = false,
                firstSeenAt = 1_000,
                updatedAt = 1_000,
            ),
        )
        return id
    }

    private suspend fun awaitExtractedText(id: String): String? =
        repository.observeArticle(id).first { it?.extractedText != null }?.extractedText

    @Test
    fun `short content auto-extracts and saves the full text`() = runTest {
        val extractor = FakeExtractor()
        val id = addArticle("a1", "<p>Teaser</p>")
        val vm = viewModel(extractor)

        vm.observe(id)
        val saved = awaitExtractedText(id)

        assertEquals("<p>Full extracted body</p>", saved)
        assertEquals(1, extractor.calls)
        assertEquals("https://example.com/a1", extractor.lastUrl)
    }

    @Test
    fun `toggle star flips the star on the article`() = runTest {
        val id = addArticle("a2", "<p>Teaser</p>")
        val vm = viewModel()
        vm.observe(id)
        vm.article.first { it != null }

        vm.toggleStar()
        val starred = vm.article.first { it?.starred == true }!!
        assertTrue(starred.starred)

        vm.toggleStar()
        val unstarred = vm.article.first { it?.starred == false }!!
        assertTrue(!unstarred.starred)
    }

    @Test
    fun `observing another article switches the reader to it`() = runBlocking {
        val idA = addArticle("a4", "<p>${"long body ".repeat(80)}</p>")
        val idB = addArticle("a5", "<p>${"other body ".repeat(80)}</p>")
        val vm = viewModel()

        vm.observe(idA)
        kotlinx.coroutines.withTimeout(15_000) {
            vm.article.first { it?.id == idA }

            vm.observe(idB)
            vm.article.first { it?.id == idB }
        }
        Unit
    }

    @Test
    fun `failed extraction is not retried on every render`() = runTest {
        val extractor = FakeExtractor().apply { result = null }
        val id = addArticle("a6", "<p>Teaser</p>")
        val vm = viewModel(extractor)

        vm.observe(id)
        vm.article.first { it != null }

        vm.toggleStar()
        vm.article.first { it?.starred == true }

        // The extraction is launched from render's post-IO continuation onto the test Main
        // dispatcher, concurrently with the starred emission the test just observed — wait
        // for the condition (draining the scheduler) instead of racing it.
        val deadline = System.currentTimeMillis() + 5_000
        while (extractor.calls == 0 && System.currentTimeMillis() < deadline) {
            testScheduler.advanceUntilIdle()
            Thread.sleep(5)
        }
        testScheduler.advanceUntilIdle()

        assertEquals(1, extractor.calls)
    }

    @Test
    fun `long feed content is not auto-extracted`() = runTest {
        val extractor = FakeExtractor()
        val id = addArticle("a3", "<p>${"long body ".repeat(80)}</p>")
        val vm = viewModel(extractor)

        vm.observe(id)
        vm.blocks.first { it.isNotEmpty() }

        assertEquals(0, extractor.calls)
    }

    @Test
    fun `javascript links in feed html are sanitized before rendering`() = runTest {
        val html = """
            <p><a href="javascript:alert(1)">x</a> <a href="https://example.com/safe">safe</a></p>
            <p>${"long body ".repeat(80)}</p>
        """.trimIndent()
        val id = addArticle("a7", html)
        val vm = viewModel()

        vm.observe(id)
        vm.links.first { links -> links.any { it.url == "https://example.com/safe" } }

        assertTrue(vm.links.value.none { it.url.startsWith("javascript:") })
        assertTrue(
            vm.blocks.value.filterIsInstance<ArticleBlock.Paragraph>()
                .none { it.html.contains("javascript:") },
        )
    }

    @Test
    fun `opening an unread article marks it read`() = runTest {
        val id = addArticle("a8", "<p>${"long body ".repeat(80)}</p>")
        val vm = viewModel()

        vm.observe(id)
        val readArticle = repository.observeArticle(id).first { it?.read == true }
        assertTrue(readArticle!!.read)
    }

    @Test
    fun `overlapping extractions keep the extracting flag until all finish`() = runTest {
        val extractor = GatedExtractor()
        val id = addArticle("a10", "<p>Teaser</p>")
        val vm = viewModel(extractor)

        vm.observe(id)
        vm.extracting.first { it }
        assertTrue(vm.extracting.value)

        vm.extractFullText(force = true)
        assertTrue(vm.extracting.value)

        extractor.gates[0].complete(null)
        assertTrue(vm.extracting.value)

        extractor.gates[1].complete(null)
        vm.extracting.first { !it }
        assertTrue(!vm.extracting.value)
    }

    @Test
    fun `marking unread keeps the article unread`() = runTest {
        val id = addArticle("a9", "<p>${"long body ".repeat(80)}</p>")
        val vm = viewModel()
        vm.observe(id)
        repository.observeArticle(id).first { it?.read == true }

        vm.markUnread()
        val unreadArticle = repository.observeArticle(id).first { it?.read == false }

        assertEquals(false, unreadArticle!!.read)
    }

    @Test
    fun `saving offline pins images and resolves them locally`() = runTest {
        val pinned = FakePinnedImages(context)
        val local = File(context.filesDir, "local.png").apply { writeText("bytes") }
        pinned.files["https://example.com/image.png"] = local
        val html = "<p><img src=\"https://example.com/image.png\"></p><p>${"long body ".repeat(80)}</p>"
        val id = addArticle("a11", html)
        val vm = viewModel(pinnedImages = pinned)

        vm.observe(id)
        vm.article.first { it != null }
        vm.toggleSavedOffline()
        val image = vm.blocks.first { blocks ->
            blocks.filterIsInstance<ArticleBlock.Image>().any { it.localFile == local }
        }.filterIsInstance<ArticleBlock.Image>().single()
        val status = vm.status.first { it != null }!!

        assertEquals(local, image.localFile)
        assertEquals(1, pinned.pinCalls)
        assertEquals(UiText.Label(R.string.status_saved_offline), status.message)
        assertFalse(status.isError)
    }

    @Test
    fun `saving offline reports failed images and keeps the text save`() = runTest {
        val pinned = FakePinnedImages(context).apply { result = PinResult(pinned = 1, failed = 2) }
        val html = "<p><img src=\"https://example.com/image.png\"></p><p>${"long body ".repeat(80)}</p>"
        val id = addArticle("a12", html)
        val vm = viewModel(pinnedImages = pinned)

        vm.observe(id)
        vm.article.first { it != null }
        vm.toggleSavedOffline()
        val status = vm.status.first { it != null }!!

        assertEquals(
            UiText.Label(
                R.string.status_saved_offline_summary,
                listOf(
                    UiText.Label(R.string.status_saved_offline),
                    UiText.Count(R.plurals.status_images_failed, 2, listOf(2)),
                ),
            ),
            status.message,
        )
        assertTrue(status.isError)
        assertTrue(repository.getArticle(id)!!.offlineState == OfflineState.PARTIAL)
    }

    @Test
    fun `removing offline clears the flag and deletes the pinned directory`() = runTest {
        val pinned = FakePinnedImages(context)
        val id = addArticle("a13", "<p>${"long body ".repeat(80)}</p>")
        val vm = viewModel(pinnedImages = pinned)

        vm.observe(id)
        vm.article.first { it != null }
        vm.toggleSavedOffline()
        vm.article.first { it?.savedOffline == true }
        vm.savingOffline.first { !it }
        vm.toggleSavedOffline()
        val cleared = repository.observeArticle(id).first { it?.savedOffline == false }

        assertEquals(false, cleared!!.savedOffline)
        assertEquals(listOf(id), pinned.removed)
    }

    @Test
    fun `a second save while one is running is ignored`() = runTest {
        val gated = GatedPinnedImages(context)
        val id = addArticle("a14", "<p>${"long body ".repeat(80)}</p>")
        val vm = viewModel(pinnedImages = gated)

        vm.observe(id)
        vm.article.first { it != null }
        vm.toggleSavedOffline()
        vm.savingOffline.first { it }
        vm.toggleSavedOffline()
        gated.gates.single().complete(PinResult(pinned = 0, failed = 0))
        vm.article.first { it?.savedOffline == true }
        vm.savingOffline.first { !it }

        assertEquals(1, gated.pinCalls)
        assertTrue(gated.removed.isEmpty())
    }

    @Test
    fun `opening another article clears the previous save status`() = runTest {
        val idA = addArticle("a15", "<p>${"long body ".repeat(80)}</p>")
        val idB = addArticle("a16", "<p>${"other body ".repeat(80)}</p>")
        val vm = viewModel()

        vm.observe(idA)
        vm.article.first { it != null }
        vm.toggleSavedOffline()
        vm.status.first { it != null }

        vm.observe(idB)

        assertNull(vm.status.value)
    }

    @Test
    fun `missing image count reflects images without pinned files`() = runTest {
        val pinned = FakePinnedImages(context)
        val local = File(context.filesDir, "one.png").apply { writeText("bytes") }
        pinned.files["https://example.com/a.png"] = local
        val html = "<p><img src=\"https://example.com/a.png\"><img src=\"https://example.com/b.png\"></p>" +
            "<p>${"long body ".repeat(80)}</p>"
        val id = addArticle("a18", html)
        val vm = viewModel(pinnedImages = pinned)

        vm.observe(id)

        assertEquals(1, vm.missingImages.first { it == 1 })
    }

    @Test
    fun `retry missing images downloads the rest and reports success`() = runTest {
        val pinned = FakePinnedImages(context).apply { result = PinResult(pinned = 1, failed = 1) }
        val html = "<p><img src=\"https://example.com/a.png\"><img src=\"https://example.com/b.png\"></p>" +
            "<p>${"long body ".repeat(80)}</p>"
        val id = addArticle("a17", html)
        val vm = viewModel(pinnedImages = pinned)

        vm.observe(id)
        vm.article.first { it != null }
        vm.toggleSavedOffline()
        val partial = vm.status.first { it != null }!!
        assertTrue(partial.isError)
        vm.article.first { it?.offlineState == OfflineState.PARTIAL }
        vm.savingOffline.first { !it }

        pinned.result = PinResult(pinned = 1, failed = 0)
        vm.retryMissingImages()
        val done = vm.status.first { it?.message == UiText.Label(R.string.status_images_saved) }!!

        assertEquals(2, pinned.pinCalls)
        assertEquals(UiText.Label(R.string.status_images_saved), done.message)
        assertFalse(done.isError)
    }

    @Test
    fun `toggle speech speaks the title followed by sanitized reader blocks`() = runTest {
        val factory = FakeArticleSpeakerFactory()
        val id = addArticle("speech", "<p>${"Long body ".repeat(80)}</p>")
        val vm = viewModel(speakerFactory = factory)
        vm.observe(id)
        vm.blocks.first { it.isNotEmpty() }

        vm.toggleSpeech()
        vm.speechState.first { it == SpeechState.Playing }

        val speech = factory.speakers.single().playedTexts.single()
        assertTrue(speech.startsWith("Story\n"))
        assertTrue(speech.contains("Long body"))
    }

    @Test
    fun `toggle speech pauses and resumes playback`() = runTest {
        val factory = FakeArticleSpeakerFactory()
        val id = addArticle("speech-controls", "<p>${"Long body ".repeat(80)}</p>")
        val vm = viewModel(speakerFactory = factory)
        vm.observe(id)
        vm.blocks.first { it.isNotEmpty() }
        vm.toggleSpeech()
        vm.speechState.first { it == SpeechState.Playing }

        vm.toggleSpeech()
        vm.speechState.first { it == SpeechState.Paused }
        vm.toggleSpeech()
        vm.speechState.first { it == SpeechState.Playing }

        val speaker = factory.speakers.single()
        assertEquals(1, speaker.pauseCalls)
        assertEquals(1, speaker.resumeCalls)
    }

    @Test
    fun `speech is not started when article has no readable blocks`() = runTest {
        val factory = FakeArticleSpeakerFactory()
        // No link, so the reader has nothing to extract and the empty body stays empty.
        val id = addArticle("empty", "<div></div>${" ".repeat(600)}", link = null)
        val vm = viewModel(speakerFactory = factory)
        vm.observe(id)
        vm.article.first { it?.id == id }

        vm.toggleSpeech()

        assertTrue(factory.speakers.isEmpty())
    }

    @Test
    fun `speech is not started while full text extraction is active`() = runTest {
        val extractor = GatedExtractor()
        val factory = FakeArticleSpeakerFactory()
        val id = addArticle("extracting", "<p>Teaser</p>")
        val vm = viewModel(extractor = extractor, speakerFactory = factory)
        vm.observe(id)
        vm.extracting.first { it }

        vm.toggleSpeech()

        assertTrue(factory.speakers.isEmpty())
        extractor.gates.single().complete(null)
    }

    @Test
    fun `observing another article stops current speech`() = runTest {
        val factory = FakeArticleSpeakerFactory()
        val firstId = addArticle("speech-first", "<p>${"First body ".repeat(80)}</p>")
        val secondId = addArticle("speech-second", "<p>${"Second body ".repeat(80)}</p>")
        val vm = viewModel(speakerFactory = factory)
        vm.observe(firstId)
        vm.blocks.first { it.isNotEmpty() }
        vm.toggleSpeech()
        vm.speechState.first { it == SpeechState.Playing }

        vm.observe(secondId)
        vm.article.first { it?.id == secondId }

        assertEquals(1, factory.speakers.single().stopCalls)
    }

    @Test
    fun `releasing speech stops and releases its speaker`() = runTest {
        val factory = FakeArticleSpeakerFactory()
        val id = addArticle("speech-release", "<p>${"Article body ".repeat(80)}</p>")
        val vm = viewModel(speakerFactory = factory)
        vm.observe(id)
        vm.blocks.first { it.isNotEmpty() }
        vm.toggleSpeech()
        vm.speechState.first { it == SpeechState.Playing }

        vm.releaseSpeech()

        assertEquals(1, factory.speakers.single().stopCalls)
        assertEquals(1, factory.speakers.single().releaseCalls)
        assertEquals(SpeechState.Ready, vm.speechState.value)
    }

    @Test
    fun `disposing an older reader does not release speech for the current article`() = runTest {
        val factory = FakeArticleSpeakerFactory()
        val firstId = addArticle("speech-old", "<p>${"Old body ".repeat(80)}</p>")
        val secondId = addArticle("speech-current", "<p>${"Current body ".repeat(80)}</p>")
        val vm = viewModel(speakerFactory = factory)
        vm.observe(firstId)
        vm.article.first { it?.id == firstId }
        vm.blocks.first { it.isNotEmpty() }
        vm.toggleSpeech()
        vm.speechState.first { it == SpeechState.Playing }

        vm.observe(secondId)
        vm.article.first { it?.id == secondId }
        vm.blocks.first { it.isNotEmpty() }
        vm.toggleSpeech()
        vm.speechState.first { it == SpeechState.Playing }

        vm.releaseSpeech(firstId)

        assertEquals(0, factory.speakers.single().releaseCalls)
        assertEquals(SpeechState.Playing, vm.speechState.value)
    }

    @Test
    fun `speaker factory failure marks speech unavailable without blocking reader actions`() = runTest {
        val id = addArticle("speech-factory-failure", "<p>${"Readable body ".repeat(80)}</p>")
        val vm = viewModel(speakerFactory = ThrowingSpeakerFactory())
        vm.observe(id)
        vm.blocks.first { it.isNotEmpty() }

        vm.toggleSpeech()

        assertEquals(
            SpeechState.Unavailable(SpeechUnavailableReason.ENGINE_INITIALIZATION_FAILED),
            vm.speechState.value,
        )
        vm.toggleStar()
        assertTrue(repository.observeArticle(id).first { it?.starred == true }!!.starred)
    }

    @Test fun `interrupted offline save is durable partial and never complete`() = runTest {
        val id = addArticle("offline-recovery", "<p>${"Readable body ".repeat(80)}</p>")
        val pinning = GatedPinnedImages(context)
        val vm = viewModel(pinnedImages = pinning)
        vm.observe(id)
        vm.blocks.first { it.isNotEmpty() }
        vm.toggleSavedOffline()
        pinning.started.await()
        assertEquals(OfflineState.SAVING, database.rssDao().getArticle(id)!!.offlineState)
        assertFalse(database.rssDao().getArticle(id)!!.savedOffline)
        vm.viewModelScope.cancel()
        pinning.gates.single().complete(PinResult(pinned = 0, failed = 1))
        advanceUntilIdle()
        withContext(Dispatchers.Default) {
            withTimeout(5_000) {
                while (database.rssDao().getArticle(id)!!.offlineState != OfflineState.PARTIAL) yield()
            }
        }
        assertEquals(OfflineState.PARTIAL, database.rssDao().getArticle(id)!!.offlineState)
        assertFalse(database.rssDao().getArticle(id)!!.savedOffline)
        database.rssDao().setOfflineState(id, false, OfflineState.SAVING, clock.millis())
        OfflineSaveRecovery(RssRepository(database.rssDao(), clock), pinning).recoverInterruptedSaves()
        pinning.gates.single().complete(PinResult(pinned = 0, failed = 1))
        assertEquals(OfflineState.PARTIAL, database.rssDao().getArticle(id)!!.offlineState)
        assertFalse(database.rssDao().getArticle(id)!!.savedOffline)
    }
}
