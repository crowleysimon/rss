package com.crowleysimon.rss.testing.robots

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.junit4.createComposeRule as createV1ComposeRule
import androidx.compose.ui.test.junit4.v2.createComposeRule as createV2ComposeRule
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.width
import com.crowleysimon.family.ui.input.numberedLabel
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.feed.OpmlExporter
import com.crowleysimon.rss.feed.OpmlImporter
import com.crowleysimon.rss.testing.FakeRefreshScheduler
import com.crowleysimon.rss.testing.FakeRefresher
import com.crowleysimon.rss.testing.MainDispatcherRule
import com.crowleysimon.rss.testing.ScreenFixture
import com.crowleysimon.rss.testing.holdDigitsInOrder
import com.crowleysimon.rss.testing.pressDigitsInOrder
import com.crowleysimon.rss.ui.nav.HardwareKey
import com.crowleysimon.rss.ui.screens.timeline.SourceFilter
import com.crowleysimon.rss.ui.screens.timeline.TimelineViewModel
import com.crowleysimon.rss.ui.theme.RssTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.TestCoroutineScheduler
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

import com.crowleysimon.rss.ui.screens.more.*
import com.crowleysimon.rss.ui.screens.reader.*
import com.crowleysimon.rss.ui.screens.feeds.*
import com.crowleysimon.rss.ui.screens.folders.*
import com.crowleysimon.rss.ui.screens.search.*
import com.crowleysimon.rss.ui.screens.source.*

fun moreScreenRobot(fixture: ScreenFixture) = MoreScreenRobot(createV2ComposeRule(), fixture)

class MoreScreenRobot(rule: ComposeContentTestRule, protected val fixture: ScreenFixture) : IsolatedScreenRobot(rule) {
    fun show(
        onAddFeed: () -> Unit = {},
        onFeeds: () -> Unit = {},
        onFolders: () -> Unit = {},
        onSettings: () -> Unit = {},
    ) {
        val viewModel = fixture.tracked(
            MoreViewModel(
                repository = fixture.repository,
                importer = OpmlImporter(fixture.repository),
                exporter = OpmlExporter(fixture.repository),
            ),
        )
        render {
            RssTheme {
                MoreScreen(
                    onAddFeed = onAddFeed,
                    onFeeds = onFeeds,
                    onFolders = onFolders,
                    onSettings = onSettings,
                    onClose = {},
                    viewModel = viewModel,
                )
            }
        }
    }
}

fun readerScreenRobot(fixture: ScreenFixture) = ReaderScreenRobot(createV2ComposeRule(), fixture)

class ReaderScreenRobot(rule: ComposeContentTestRule, protected val fixture: ScreenFixture) : IsolatedScreenRobot(rule) {
    fun show(
        articleId: String,
        onBack: () -> Unit = {},
        onOpenActions: () -> Unit = {},
        onNavigate: (String) -> Unit = {},
    ) {
        val viewModel = fixture.readerViewModel()
        render {
            RssTheme {
                ReaderScreen(
                    articleId = articleId,
                    filter = ArticleFilter.ALL,
                    feedId = null,
                    folderId = null,
                    onBack = onBack,
                    onOpenActions = onOpenActions,
                    onNavigate = onNavigate,
                    viewModel = viewModel,
                )
            }
        }
    }
}

fun feedsScreenRobot(fixture: ScreenFixture) = FeedsScreenRobot(createV2ComposeRule(), fixture)

class FeedsScreenRobot(rule: ComposeContentTestRule, protected val fixture: ScreenFixture) : IsolatedScreenRobot(rule) {
    fun show(
        onOpenFeed: (String) -> Unit = {},
        onAddFeed: () -> Unit = {},
        onFolders: () -> Unit = {},
    ) {
        val viewModel = fixture.tracked(
            FeedsViewModel(repository = fixture.repository, refresher = FakeRefresher()),
        )
        render {
            RssTheme {
                FeedsScreen(
                    controller = fixture.controller,
                    onOpenFeed = onOpenFeed,
                    onAddFeed = onAddFeed,
                    onFolders = onFolders,
                    onSearch = {},
                    onClose = {},
                    viewModel = viewModel,
                )
            }
        }
    }
}

fun feedDetailScreenRobot(fixture: ScreenFixture) = FeedDetailScreenRobot(createV2ComposeRule(), fixture)

class FeedDetailScreenRobot(rule: ComposeContentTestRule, protected val fixture: ScreenFixture) : IsolatedScreenRobot(rule) {
    fun show(
        feedId: String,
        onClose: () -> Unit = {},
        onDeleted: () -> Unit = {},
    ) {
        val viewModel = fixture.tracked(
            FeedsViewModel(repository = fixture.repository, refresher = FakeRefresher()),
        )
        render {
            RssTheme {
                FeedDetailScreen(
                    feedId = feedId,
                    controller = fixture.controller,
                    onClose = onClose,
                    onDeleted = onDeleted,
                    viewModel = viewModel,
                )
            }
        }
    }
}

fun foldersScreenEllipsisRobot(fixture: ScreenFixture) = FoldersScreenEllipsisRobot(createV2ComposeRule(), fixture)

class FoldersScreenEllipsisRobot(rule: ComposeContentTestRule, protected val fixture: ScreenFixture) : IsolatedScreenRobot(rule) {
    fun show() {
        val viewModel = fixture.tracked(FoldersViewModel(repository = fixture.repository))
        render {
            RssTheme {
                FoldersScreen(
                    controller = fixture.controller,
                    onClose = {},
                    viewModel = viewModel,
                )
            }
        }
    }
}

@Suppress("DEPRECATION")
fun foldersScreenRobot(fixture: ScreenFixture) = FoldersScreenRobot(createV1ComposeRule(), fixture)

class FoldersScreenRobot(rule: ComposeContentTestRule, protected val fixture: ScreenFixture) : IsolatedScreenRobot(rule) {
    fun show(onClose: () -> Unit = {}) {
        val viewModel = fixture.tracked(FoldersViewModel(repository = fixture.repository))
        render {
            RssTheme {
                FoldersScreen(
                    controller = fixture.controller,
                    onClose = onClose,
                    viewModel = viewModel,
                )
            }
        }
    }

    fun awaitFocused(selector: RobotSelector) = awaitOptionalFocus(selector)
    fun awaitNoFocus(selector: RobotSelector) = awaitOptionalUnfocused(selector)

    /** The arrival autofocus races the test clock; put focus there explicitly. */
    fun focusTheNameField() {
        editable().requestFocus()
        awaitFocused(editableMatcher())
    }

    /** The action hints live on the list's side of the Down escape; get there first. */
    fun escapeToTheList() {
        focusTheNameField()
        down()
        awaitNoFocus(editableMatcher())
    }

}

fun searchScreenRobot(fixture: ScreenFixture) = SearchScreenRobot(createV2ComposeRule(), fixture)

class SearchScreenRobot(rule: ComposeContentTestRule, protected val fixture: ScreenFixture) : IsolatedScreenRobot(rule) {
    fun show() {
        val viewModel = fixture.tracked(SearchViewModel(fixture.repository, fixture.clock))
        render {
            RssTheme {
                SearchScreen(
                    controller = fixture.controller,
                    onOpenArticle = {},
                    onClose = {},
                    viewModel = viewModel,
                )
            }
        }
    }

    /** The arrival autofocus races the test clock; put focus there explicitly. */
    fun focusTheQueryField() {
        editable().requestFocus()
        awaitOptionalFocus(editableMatcher())
    }

    fun awaitNoFieldFocus() = awaitOptionalUnfocused(editableMatcher())

}

fun sourcePickerScreenRobot(fixture: ScreenFixture, onClosedChanged: (Boolean) -> Unit = {}) =
    SourcePickerScreenRobot(createV2ComposeRule(), fixture, onClosedChanged)

class SourcePickerScreenRobot(rule: ComposeContentTestRule, protected val fixture: ScreenFixture, private val onClosedChanged: (Boolean) -> Unit) : IsolatedScreenRobot(rule) {
    fun show(): TimelineViewModel {
        onClosedChanged(false)
        val viewModel = fixture.tracked(
            TimelineViewModel(
                repository = fixture.repository,
                refresher = FakeRefresher(),
                scheduler = FakeRefreshScheduler(),
                settings = fixture.settings,
                clock = fixture.clock,
            ),
        )
        render {
            RssTheme {
                SourcePickerScreen(onClose = { onClosedChanged(true) }, viewModel = viewModel)
            }
        }
        return viewModel
    }
}
