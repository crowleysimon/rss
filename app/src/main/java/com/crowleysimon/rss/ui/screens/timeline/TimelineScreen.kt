package com.crowleysimon.rss.ui.screens.timeline

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.FeedWithCount
import com.crowleysimon.rss.ui.components.ArticleRow
import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.family.ui.components.EmptyState
import com.crowleysimon.rss.ui.components.FilterBar
import com.crowleysimon.family.ui.components.Hint
import com.crowleysimon.family.ui.components.HintBar
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.rss.ui.nav.AppController
import com.crowleysimon.rss.ui.nav.HardwareKey
import com.crowleysimon.rss.ui.nav.Navigator
import com.crowleysimon.rss.ui.nav.Screen
import com.crowleysimon.rss.ui.theme.LocalRssAccents

@Composable
fun TimelineScreen(
    navigator: Navigator,
    controller: AppController,
    onOpenArticle: (String, ArticleFilter, String?, String?) -> Unit,
    viewModel: TimelineViewModel = hiltViewModel(),
) {
    val articles by viewModel.articles.collectAsStateWithLifecycle()
    val feeds by viewModel.feeds.collectAsStateWithLifecycle()
    val filter by viewModel.filter.collectAsStateWithLifecycle()
    val source by viewModel.source.collectAsStateWithLifecycle()
    val refreshState by viewModel.refreshState.collectAsStateWithLifecycle()
    val selectedIndex by viewModel.selectedIndex.collectAsStateWithLifecycle()
    val articleCount by viewModel.unreadTotal.collectAsStateWithLifecycle()

    var focusedField by remember { mutableStateOf<Int?>(0) }
    var listOwnedFocus by rememberSaveable { mutableStateOf(false) }
    val filterFocus = remember { FocusRequester() }
    val listFocus = remember { FocusRequester() }
    val overrideOwner = remember { Any() }

    LaunchedEffect(articles.size) {
        viewModel.clampSelection(articles.size)
    }

    SideEffect {
        controller.setKeyOverride(overrideOwner) { key ->
            if (key == HardwareKey.Call) {
                viewModel.refreshNow()
                true
            } else {
                false
            }
        }
    }
    DisposableEffect(overrideOwner) {
        onDispose { controller.clearKeyOverride(overrideOwner) }
    }

    val stateLabel = when (filter) {
        ArticleFilter.UNREAD -> stringResource(R.string.timeline_filter_unread)
        ArticleFilter.ALL -> stringResource(R.string.timeline_filter_all)
        ArticleFilter.STARRED -> stringResource(R.string.timeline_filter_starred)
        ArticleFilter.SAVED_OFFLINE -> stringResource(R.string.timeline_filter_saved_offline)
    }
    val countLabel = when (filter) {
        ArticleFilter.UNREAD ->
            pluralStringResource(R.plurals.timeline_unread, articleCount, articleCount)
        ArticleFilter.ALL ->
            pluralStringResource(R.plurals.timeline_all, articleCount, articleCount)
        ArticleFilter.STARRED ->
            pluralStringResource(R.plurals.timeline_starred, articleCount, articleCount)
        ArticleFilter.SAVED_OFFLINE ->
            pluralStringResource(R.plurals.timeline_saved, articleCount, articleCount)
    }
    val failingFeedItems by viewModel.failingFeedItems.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()

    val activateField: (Int) -> Unit = { field ->
        when (field) {
            0 -> viewModel.cycleFilter()
            1 -> navigator.push(Screen.SourcePicker)
        }
    }
    val enterList: () -> Unit = {
        if (articles.isNotEmpty()) {
            focusedField = null
            listOwnedFocus = true
            listFocus.requestFocus()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.title_timeline),
            subtitle = countLabel,
        )
        FilterBar(
            stateLabel = stateLabel,
            sourceLabel = if (source == SourceFilter.All) {
                stringResource(R.string.source_all_feeds)
            } else {
                source.label
            },
            focusedField = focusedField,
            onFocusedFieldChange = { focusedField = it; listOwnedFocus = it == null },
            onActivateField = activateField,
            onEnterList = enterList,
            focusRequester = filterFocus,
        )
        val firstFailingFeed = failingFeedItems.firstOrNull()
        if (firstFailingFeed != null) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)) {
                Text(
                    text = pluralStringResource(
                        R.plurals.timeline_failing_feeds,
                        failingFeedItems.size,
                        failingFeedItems.size,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                FailingFeedDetail(firstFailingFeed)
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .onKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        event.key == Key.DirectionUp &&
                        selectedIndex == 0 &&
                        focusedField == null
                    ) {
                        focusedField = 1
                        listOwnedFocus = false
                        filterFocus.requestFocus()
                        true
                    } else {
                        false
                    }
                },
        ) {
            DpadList(
                items = articles,
                keyOf = { it.article.id },
                selectedIndex = selectedIndex,
                onSelectedIndexChange = { viewModel.moveSelection(it) },
                onConfirm = {
                    viewModel.openArticle(it.article.id)
                    onOpenArticle(it.article.id, filter, source.feedId, source.folderId)
                },
                modifier = Modifier.fillMaxSize(),
                focusRequester = listFocus,
                autoFocus = false,
                wrapUp = false,
            ) { item, focused ->
                ArticleRow(
                    item = item,
                    focused = focused,
                    now = now,
                    onClick = {
                        viewModel.openArticle(item.article.id)
                        onOpenArticle(item.article.id, filter, source.feedId, source.folderId)
                    },
                )
            }
            if (articles.isEmpty()) {
                EmptyState(
                    title = when {
                        filter == ArticleFilter.SAVED_OFFLINE -> stringResource(R.string.timeline_empty_saved_offline)
                        feeds.isEmpty() -> stringResource(R.string.timeline_empty_no_feeds)
                        else -> stringResource(R.string.timeline_empty_no_articles)
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        when (val state = refreshState) {
            RefreshUiState.Refreshing -> Text(
                text = stringResource(R.string.timeline_refreshing),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )

            is RefreshUiState.Done -> Text(
                text = stringResource(
                    R.string.timeline_refresh_summary,
                    pluralStringResource(
                        R.plurals.timeline_new,
                        state.summary.newArticles,
                        state.summary.newArticles,
                    ),
                    pluralStringResource(
                        R.plurals.timeline_failed,
                        state.summary.failedFeeds,
                        state.summary.failedFeeds,
                    ),
                ),
                style = MaterialTheme.typography.bodySmall,
                color = if (state.summary.failedFeeds > 0) {
                    MaterialTheme.colorScheme.error
                } else {
                    LocalRssAccents.current.success
                },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )

            RefreshUiState.Idle -> Unit
        }
        val focusHints = if (focusedField != null && articles.isNotEmpty()) {
            listOf(
                Hint(
                    stringResource(R.string.hintkey_down),
                    stringResource(R.string.timeline_hint_list),
                    enterList,
                ),
            )
        } else {
            emptyList()
        }
        HintBar(
            hints = focusHints + listOf(
                Hint(
                    stringResource(R.string.common_call),
                    stringResource(R.string.timeline_hint_refresh),
                    { viewModel.refreshNow() },
                ),
                Hint(
                    stringResource(R.string.hintkey_pound),
                    stringResource(R.string.common_search),
                    { navigator.push(Screen.Search) },
                ),
                Hint(
                    stringResource(R.string.hintkey_star),
                    stringResource(R.string.timeline_hint_more),
                    { navigator.push(Screen.More) },
                ),
            ),
        )
    }

    LaunchedEffect(Unit) {
        if (listOwnedFocus && articles.isNotEmpty()) {
            focusedField = null
            listFocus.requestFocus()
        } else {
            listOwnedFocus = false
            filterFocus.requestFocus()
        }
    }
}

@Composable
private fun FailingFeedDetail(feed: FeedWithCount, modifier: Modifier = Modifier) {
    Text(
        text = stringResource(
            R.string.timeline_failing_feed_detail,
            feed.feed.title,
            feed.feed.errorMessage ?: stringResource(R.string.feeds_failing),
        ),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.error,
        modifier = modifier,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
    )
}
