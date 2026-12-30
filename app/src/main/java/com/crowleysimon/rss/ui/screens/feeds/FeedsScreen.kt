package com.crowleysimon.rss.ui.screens.feeds

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.FeedWithCount
import com.crowleysimon.rss.data.FolderEntity
import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.family.ui.components.EmptyState
import com.crowleysimon.family.ui.components.FocusableRow
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.family.ui.components.SectionHeader
import com.crowleysimon.family.ui.components.Softkey
import com.crowleysimon.family.ui.components.SoftkeyBar
import com.crowleysimon.family.ui.icons.FamilyIcons
import com.crowleysimon.family.ui.input.numberedSemantics
import com.crowleysimon.family.ui.input.shortcutNumberFor
import com.crowleysimon.rss.ui.nav.AppController
import com.crowleysimon.rss.ui.nav.HardwareKey

internal sealed interface FeedListItem {
    data class Section(val id: String, val title: String) : FeedListItem
    data class Entry(val feed: FeedWithCount, val position: Int) : FeedListItem
}

internal fun feedSections(
    folders: List<FolderEntity>,
    feeds: List<FeedWithCount>,
    unfiledLabel: String,
): List<FeedListItem> = buildList {
    var position = 0
    folders.forEach { folder ->
        val inFolder = feeds.filter { it.feed.folderId == folder.id }.sortedBy { it.feed.title }
        if (inFolder.isNotEmpty()) {
            add(FeedListItem.Section("folder:${folder.id}", folder.name))
            inFolder.forEach { add(FeedListItem.Entry(it, position++)) }
        }
    }
    val folderIds = folders.map { it.id }
    val unfiled = feeds
        .filter { it.feed.folderId !in folderIds }
        .sortedBy { it.feed.title }
    if (unfiled.isNotEmpty()) {
        add(FeedListItem.Section("unfiled", unfiledLabel))
        unfiled.forEach { add(FeedListItem.Entry(it, position++)) }
    }
}

@Composable
fun FeedsScreen(
    controller: AppController,
    onOpenFeed: (String) -> Unit,
    onAddFeed: () -> Unit,
    onFolders: () -> Unit,
    onSearch: () -> Unit,
    onClose: () -> Unit,
    viewModel: FeedsViewModel = hiltViewModel(),
) {
    val feeds by viewModel.feeds.collectAsStateWithLifecycle()
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val overrideOwner = remember { Any() }

    SideEffect {
        controller.setKeyOverride(overrideOwner) { key ->
            when (key) {
                HardwareKey.Call -> {
                    onAddFeed()
                    true
                }

                HardwareKey.Star -> {
                    onFolders()
                    true
                }

                HardwareKey.Pound -> {
                    onSearch()
                    true
                }
            }
        }
    }
    DisposableEffect(overrideOwner) {
        onDispose { controller.clearKeyOverride(overrideOwner) }
    }

    val unfiledLabel = stringResource(R.string.feeds_unfiled)
    val sections = remember(folders, feeds) {
        feedSections(folders, feeds, unfiledLabel)
    }

    // `selected` indexes `sections` (headers included), not `feeds`.
    LaunchedEffect(sections.size) {
        selected = selected.coerceIn(0, maxOf(0, sections.lastIndex))
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.common_feeds),
            subtitle = pluralStringResource(R.plurals.feeds_count, feeds.size, feeds.size),
        )
        if (feeds.isEmpty()) {
            EmptyState(
                title = stringResource(R.string.feeds_empty),
                icon = FamilyIcons.Globe,
                modifier = Modifier.weight(1f),
            )
        } else {
            DpadList(
                items = sections,
                keyOf = { item ->
                    when (item) {
                        is FeedListItem.Section -> "section:${item.id}"
                        is FeedListItem.Entry -> "feed:${item.feed.feed.id}"
                    }
                },
                isSelectable = { it is FeedListItem.Entry },
                numberedItems = feeds.size.coerceAtMost(9),
                selectedIndex = selected,
                onSelectedIndexChange = { selected = it },
                onConfirm = { item -> (item as? FeedListItem.Entry)?.let { onOpenFeed(it.feed.feed.id) } },
                modifier = Modifier.weight(1f),
            ) { item, focused ->
                when (item) {
                    is FeedListItem.Section -> SectionHeader(title = item.title)
                    is FeedListItem.Entry -> FeedRow(
                        entry = item,
                        focused = focused,
                        onClick = { onOpenFeed(item.feed.feed.id) },
                    )
                }
            }
        }
        SoftkeyBar(
            left = Softkey(stringResource(R.string.common_call), stringResource(R.string.common_add_feed), onAddFeed),
            center = Softkey(stringResource(R.string.hintkey_star), stringResource(R.string.common_folders), onFolders),
            right = Softkey(stringResource(R.string.hintkey_pound), stringResource(R.string.common_search), onSearch),
        )
    }
}

@Composable
private fun FeedRow(
    entry: FeedListItem.Entry,
    focused: Boolean,
    onClick: () -> Unit,
) {
    val title = entry.feed.feed.title
    FocusableRow(
        focused = focused,
        onClick = onClick,
        shortcutNumber = shortcutNumberFor(entry.position),
        hideShortcutSemantics = true,
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .weight(1f)
                    .numberedSemantics(entry.position, title),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (entry.feed.unreadCount > 0) {
                Text(
                    text = entry.feed.unreadCount.toString(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
        if (entry.feed.feed.lastResult == "error") {
            Text(
                text = entry.feed.feed.errorMessage ?: stringResource(R.string.feeds_failing),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
