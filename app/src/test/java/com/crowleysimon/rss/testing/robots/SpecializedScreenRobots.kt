package com.crowleysimon.rss.testing.robots

import android.Manifest
import android.app.Application
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule as createV1ComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule as createV2ComposeRule
import coil3.ImageLoader
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.feed.FeedDiscovery
import com.crowleysimon.rss.feed.FeedParser
import com.crowleysimon.rss.feed.OpmlImporter
import com.crowleysimon.rss.feed.ParsedArticle
import com.crowleysimon.rss.feed.ParsedFeed
import com.crowleysimon.rss.feed.RssParserFeedParser
import com.crowleysimon.rss.network.FeedFetcher
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.network.FetchResult
import com.crowleysimon.rss.testing.FakeFeedFetcher
import com.crowleysimon.rss.testing.FakeFeedSearchClient
import com.crowleysimon.rss.testing.FakeRefreshScheduler
import com.crowleysimon.rss.testing.FakeRefresher
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.ui.UiText
import com.crowleysimon.rss.ui.nav.FeedPreviewArgs
import com.crowleysimon.rss.ui.resolve
import com.crowleysimon.rss.ui.screens.addfeed.AddFeedScreen
import com.crowleysimon.rss.ui.screens.addfeed.AddFeedViewModel
import com.crowleysimon.rss.ui.screens.articleactions.ArticleActionsScreen
import com.crowleysimon.rss.ui.screens.articleactions.LinksScreen
import com.crowleysimon.rss.ui.screens.feeds.FeedDetailScreen
import com.crowleysimon.rss.ui.screens.feeds.FeedsViewModel
import com.crowleysimon.rss.ui.screens.preview.FeedPreviewScreen
import com.crowleysimon.rss.ui.screens.preview.FeedPreviewViewModel
import com.crowleysimon.rss.ui.screens.reader.ReaderViewModel
import com.crowleysimon.rss.ui.screens.settings.SettingsScreen
import com.crowleysimon.rss.ui.screens.settings.SettingsViewModel
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.CompletableDeferred
import org.robolectric.Shadows

fun articleActionsScreenRobot(fixture: ScreenFixture) =
    ArticleActionsScreenRobot(createV2ComposeRule(), fixture)

class ArticleActionsScreenRobot(
    rule: ComposeContentTestRule,
    private val fixture: ScreenFixture,
) : IsolatedScreenRobot(rule) {
    lateinit var viewModel: ReaderViewModel

    fun showActions(
        articleId: String,
        onOpenLinks: () -> Unit = {},
        onBack: () -> Unit = {},
    ) {
        viewModel = fixture.readerViewModel()
        render {
            RssTheme {
                ArticleActionsScreen(
                    articleId = articleId,
                    filter = ArticleFilter.ALL,
                    feedId = null,
                    folderId = null,
                    onBack = onBack,
                    onOpenLinks = onOpenLinks,
                    viewModel = viewModel,
                )
            }
        }
    }

    fun showLinks(articleId: String) {
        viewModel = fixture.readerViewModel()
        render {
            RssTheme {
                LinksScreen(articleId = articleId, onBack = {}, viewModel = viewModel)
            }
        }
    }
}

fun feedPreviewScreenRobot(fixture: ScreenFixture) = FeedPreviewScreenRobot(fixture)

class FeedPreviewScreenRobot(fixture: ScreenFixture) : ComponentActivityRobot(
    androidx.compose.ui.test.junit4.v2.createAndroidComposeRule()
) {
    private val fixture = fixture

    class StubFetcher(
        private val status: Int = 200,
        private val body: String? = "<rss/>",
    ) : FeedFetcher {
        override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult =
            FetchResult(status = status, body = body, etag = null, lastModified = null)
    }

    private class StubParser(private val feed: ParsedFeed) : FeedParser {
        override suspend fun parse(xml: String): ParsedFeed = feed
    }

    fun feed(title: String = "Live Title", articles: Int = 2) = ParsedFeed(
        title = title,
        siteUrl = "https://example.com",
        description = "Live description",
        iconUrl = null,
        articles = List(articles) { index ->
            ParsedArticle(
                guid = "guid-$index",
                title = "Article $index",
                author = null,
                link = "https://example.com/$index",
                publishedAt = null,
                contentHtml = null,
                imageUrl = null,
            )
        },
    )

    fun show(
        args: FeedPreviewArgs,
        onSubscribed: () -> Unit = {},
        onOpenFeed: (String) -> Unit = {},
        fetcher: FeedFetcher = StubFetcher(),
        parser: FeedParser = StubParser(feed()),
    ) {
        // Grant the runtime permission so the subscribe row takes the plain
        // "added" path instead of opening the prompt from a render test.
        Shadows.shadowOf(fixture.context as Application).grantPermissions(
            Manifest.permission.POST_NOTIFICATIONS,
        )
        val viewModel = fixture.tracked(
            FeedPreviewViewModel(
                repository = fixture.repository,
                discovery = FeedDiscovery(fetcher, parser),
                refresher = FakeRefresher(),
            ),
        )
        val settingsViewModel = fixture.tracked(
            SettingsViewModel(
                settings = fixture.settings,
                repository = fixture.repository,
                imageLoader = ImageLoader.Builder(fixture.context).build(),
                scheduler = FakeRefreshScheduler(),
            ),
        )
        render {
            RssTheme {
                FeedPreviewScreen(
                    args = args,
                    onSubscribed = onSubscribed,
                    onOpenFeed = onOpenFeed,
                    viewModel = viewModel,
                    settingsViewModel = settingsViewModel,
                )
            }
        }
    }
}

fun settingsScreenRobot(fixture: ScreenFixture) = SettingsScreenRobot(createV2ComposeRule(), fixture)

class SettingsScreenRobot(
    rule: ComposeContentTestRule,
    private val fixture: ScreenFixture,
) : IsolatedScreenRobot(rule) {
    fun show(onClose: () -> Unit = {}) {
        // Grant the runtime permission up front so the Notifications row has a
        // value this test can pin, instead of depending on the environment.
        Shadows.shadowOf(fixture.context as Application).grantPermissions(
            Manifest.permission.POST_NOTIFICATIONS,
        )
        val viewModel = fixture.tracked(
            SettingsViewModel(
                settings = fixture.settings,
                repository = fixture.repository,
                imageLoader = ImageLoader.Builder(fixture.context).build(),
                scheduler = FakeRefreshScheduler(),
            ),
        )
        render {
            RssTheme {
                SettingsScreen(onClose = onClose, viewModel = viewModel)
            }
        }
    }
}

@Suppress("DEPRECATION")
fun unsubscribeDialogRobot(fixture: ScreenFixture) = UnsubscribeDialogRobot(createV1ComposeRule(), fixture)

class UnsubscribeDialogRobot(
    rule: ComposeContentTestRule,
    private val fixture: ScreenFixture,
) : IsolatedScreenRobot(rule) {
    fun show(feedId: String) {
        val viewModel = fixture.tracked(
            FeedsViewModel(repository = fixture.repository, refresher = FakeRefresher()),
        )
        render {
            RssTheme {
                FeedDetailScreen(
                    feedId = feedId,
                    controller = fixture.controller,
                    onClose = {},
                    onDeleted = {},
                    viewModel = viewModel,
                )
            }
        }
    }
}

fun addFeedScreenRobot(fixture: ScreenFixture) = AddFeedScreenRobot(fixture)

class AddFeedScreenRobot(fixture: ScreenFixture) : ComponentActivityRobot(
    androidx.compose.ui.test.junit4.v2.createAndroidComposeRule()
) {
    private val fixture = fixture

    class GatedFetcher(private val body: String) : FeedFetcher {
        val started = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()

        override suspend fun fetch(url: String, etag: String?, lastModified: String?): FetchResult {
            started.complete(Unit)
            release.await()
            return FetchResult(status = 200, body = body, etag = null, lastModified = null)
        }
    }

    fun show(
        fetcher: FeedFetcher = FakeFeedFetcher(),
        parser: FeedParser = RssParserFeedParser(),
        searchClient: FakeFeedSearchClient = FakeFeedSearchClient(),
        onOpenPreview: (FeedPreviewArgs) -> Unit = {},
        onOpenFeed: (String) -> Unit = {},
        onClose: () -> Unit = {},
    ) {
        val viewModel = fixture.tracked(
            AddFeedViewModel(
                repository = fixture.repository,
                discovery = com.crowleysimon.rss.feed.FeedDiscovery(fetcher, parser),
                searchClient = searchClient,
                importer = OpmlImporter(fixture.repository),
            ),
        )
        render {
            RssTheme {
                AddFeedScreen(
                    controller = fixture.controller,
                    onOpenPreview = onOpenPreview,
                    onOpenFeed = onOpenFeed,
                    onClose = onClose,
                    viewModel = viewModel,
                )
            }
        }
    }

    val focusedNodes = matcher("focused nodes") {
        it.config.contains(SemanticsProperties.Focused) && it.config[SemanticsProperties.Focused]
    }

    /** The list box: focusable, no own text, not clickable, containing [label]. */
    fun listBoxContaining(label: String) =
        matcher("focusable list") { node ->
            node.config.contains(SemanticsActions.RequestFocus) &&
                !node.config.contains(SemanticsProperties.Text) &&
                !node.config.contains(SemanticsActions.OnClick)
        }.and(containing(textMatcher(label, substring = true)))

    /** The results list container: focusable and not the text field. */
    val resultsBox = matcher("focusable results box") { node ->
        node.config.contains(SemanticsActions.RequestFocus) &&
            !node.config.contains(SemanticsProperties.Text) &&
            !node.config.contains(SemanticsActions.OnClick) &&
            !node.config.contains(SemanticsActions.SetText)
    }

    fun awaitFocused(matcher: RobotSelector) {
        waitUntil(timeoutMillis = 5_000) {
            all(focusedNodes.and(matcher)).fetch().isNotEmpty()
        }
    }

    /** The arrival autofocus races the test clock; put focus there explicitly. */
    fun focusTheUrlField() {
        select(editableMatcher()).performAction(SemanticsActions.RequestFocus)
        awaitFocused(editableMatcher())
    }

    fun submitFromTheField() {
        focusTheUrlField()
        root().keyEvents { pressKey(Key.DirectionDown) }
    }
}

@Suppress("DEPRECATION")
fun statusStringsRobot(resolved: MutableMap<UiText, String>) =
    StatusStringsRobot(createV1ComposeRule(), resolved)

class StatusStringsRobot(
    rule: ComposeContentTestRule,
    private val resolved: MutableMap<UiText, String>,
) : IsolatedScreenRobot(rule) {
    fun resolve(all: List<Pair<UiText, String>>) {
        render {
            Column {
                all.forEach { (message, _) ->
                    // Resolution has to happen here: stringResource and
                    // pluralStringResource are Composable-only, which is the whole reason
                    // the ViewModel emits a UiText instead of formatted copy.
                    val text = message.resolve()
                    resolved[message] = text
                    Text(text = text)
                }
            }
        }
    }
}
