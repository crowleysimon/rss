package com.crowleysimon.rss.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.IntOffset
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import com.crowleysimon.rss.ui.nav.AppController
import com.crowleysimon.rss.ui.nav.Navigator
import com.crowleysimon.rss.ui.nav.Screen
import com.crowleysimon.rss.ui.nav.evictsStateOnPop
import com.crowleysimon.rss.ui.nav.saveKey
import com.crowleysimon.rss.ui.screens.addfeed.AddFeedScreen
import com.crowleysimon.rss.ui.screens.addfeed.AddFeedViewModel
import com.crowleysimon.rss.ui.screens.articleactions.ArticleActionsScreen
import com.crowleysimon.rss.ui.screens.articleactions.LinksScreen
import com.crowleysimon.rss.ui.screens.feeds.FeedDetailScreen
import com.crowleysimon.rss.ui.screens.feeds.FeedsScreen
import com.crowleysimon.rss.ui.screens.folders.FoldersScreen
import com.crowleysimon.rss.ui.screens.more.MoreScreen
import com.crowleysimon.rss.ui.screens.preview.FeedPreviewScreen
import com.crowleysimon.rss.ui.screens.reader.ReaderScreen
import com.crowleysimon.rss.ui.screens.search.SearchScreen
import com.crowleysimon.rss.ui.screens.search.SearchViewModel
import com.crowleysimon.rss.ui.screens.settings.SettingsScreen
import com.crowleysimon.rss.ui.screens.source.SourcePickerScreen
import com.crowleysimon.rss.ui.screens.timeline.TimelineScreen

@Composable
fun RssRoot(
    navigator: Navigator,
    controller: AppController,
    addFeedViewModel: AddFeedViewModel = hiltViewModel(),
    searchViewModel: SearchViewModel = hiltViewModel(),
) {
    BackHandler(enabled = navigator.canGoBack) { navigator.pop() }

    val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
    val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
    val stateHolder = rememberSaveableStateHolder()
    DisposableEffect(navigator, stateHolder, addFeedViewModel, searchViewModel) {
        navigator.onPop = { popped ->
            if (popped.evictsStateOnPop()) stateHolder.removeState(popped.saveKey())
            when (popped) {
                Screen.AddFeed -> addFeedViewModel.reset()
                Screen.Search -> searchViewModel.reset()
                else -> Unit
            }
        }
        onDispose { navigator.onPop = null }
    }
    // Edge-to-edge is enabled in MainActivity; pad the content once at the root so screens stay
    // inside the status bar, side cutouts and the top of the screen. The bottom (navigation bar)
    // inset is left to the HintBar, whose background owns it so its colour runs all the way down
    // to the bottom of the screen; the Surface stays full-bleed so the bars show the theme
    // background.
    Column(
        modifier = Modifier
            .fillMaxSize()
            .windowInsetsPadding(
                WindowInsets.safeDrawing.only(
                    WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                ),
            ),
    ) {
        AnimatedContent(
            targetState = navigator.current,
            transitionSpec = {
                (slideInHorizontally(animationSpec = spatial) { it / 6 } + fadeIn(animationSpec = effects))
                    .togetherWith(
                        slideOutHorizontally(animationSpec = spatial) { -it / 6 } + fadeOut(animationSpec = effects),
                    )
            },
            label = "screen",
        ) { screen ->
            stateHolder.SaveableStateProvider(screen.saveKey()) {
                when (screen) {
                Screen.Timeline -> TimelineScreen(
                    navigator = navigator,
                    controller = controller,
                    onOpenArticle = { articleId, filter, feedId, folderId ->
                        navigator.push(Screen.Reader(articleId, filter, feedId, folderId))
                    },
                )

                is Screen.Reader -> ReaderScreen(
                    articleId = screen.articleId,
                    filter = screen.filter,
                    feedId = screen.feedId,
                    folderId = screen.folderId,
                    onBack = { navigator.pop() },
                    onOpenActions = {
                        navigator.push(
                            Screen.ArticleActions(screen.articleId, screen.filter, screen.feedId, screen.folderId),
                        )
                    },
                    onNavigate = {
                        navigator.replaceTop(Screen.Reader(it, screen.filter, screen.feedId, screen.folderId))
                    },
                )

                Screen.Search -> SearchScreen(
                    controller = controller,
                    onOpenArticle = { navigator.replaceTop(Screen.Reader(it)) },
                    onClose = { navigator.pop() },
                    viewModel = searchViewModel,
                )

                is Screen.ArticleActions -> ArticleActionsScreen(
                    articleId = screen.articleId,
                    filter = screen.filter,
                    feedId = screen.feedId,
                    folderId = screen.folderId,
                    onBack = { navigator.pop() },
                    onOpenLinks = { navigator.push(Screen.Links(screen.articleId)) },
                )

                is Screen.Links -> LinksScreen(
                    articleId = screen.articleId,
                    onBack = { navigator.pop() },
                )

                Screen.More -> MoreScreen(
                    onAddFeed = { navigator.push(Screen.AddFeed) },
                    onFeeds = { navigator.push(Screen.Feeds) },
                    onFolders = { navigator.push(Screen.Folders) },
                    onSettings = { navigator.push(Screen.Settings) },
                    onClose = { navigator.pop() },
                    opmlImportRequest = controller.pendingOpmlImport,
                    onOpmlImportConsumed = controller::consumeOpmlImport,
                )

                Screen.Feeds -> FeedsScreen(
                    controller = controller,
                    onOpenFeed = { navigator.push(Screen.FeedDetail(it)) },
                    onAddFeed = { navigator.push(Screen.AddFeed) },
                    onFolders = { navigator.push(Screen.Folders) },
                    onSearch = { navigator.push(Screen.Search) },
                    onClose = { navigator.pop() },
                )

                is Screen.FeedDetail -> FeedDetailScreen(
                    feedId = screen.feedId,
                    controller = controller,
                    onClose = { navigator.pop() },
                    onDeleted = {
                        navigator.pop()
                        navigator.pop()
                    },
                )

                Screen.Folders -> FoldersScreen(
                    controller = controller,
                    onClose = { navigator.pop() },
                )

                Screen.AddFeed -> AddFeedScreen(
                    controller = controller,
                    onOpenPreview = { navigator.push(Screen.FeedPreview(it)) },
                    onOpenFeed = { navigator.push(Screen.FeedDetail(it)) },
                    onClose = { navigator.pop() },
                    shareRequest = controller.pendingFeedShare,
                    onFeedShareConsumed = controller::consumeFeedShare,
                    viewModel = addFeedViewModel,
                )

                is Screen.FeedPreview -> FeedPreviewScreen(
                    args = screen.args,
                    onSubscribed = { navigator.pop() },
                    onOpenFeed = { navigator.replaceTop(Screen.FeedDetail(it)) },
                )

                Screen.SourcePicker -> SourcePickerScreen(
                    onClose = { navigator.pop() },
                )

                Screen.Settings -> SettingsScreen(
                    onClose = { navigator.pop() },
                )
                }
            }
        }
    }
}
