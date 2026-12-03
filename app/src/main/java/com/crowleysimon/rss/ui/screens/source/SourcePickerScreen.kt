package com.crowleysimon.rss.ui.screens.source

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.crowleysimon.rss.R
import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.family.ui.components.FocusableRow
import com.crowleysimon.family.ui.components.HintBar
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.rss.ui.screens.timeline.SourceFilter
import com.crowleysimon.rss.ui.screens.timeline.TimelineViewModel

private data class SourceOption(val label: String, val filter: SourceFilter)

@Composable
fun SourcePickerScreen(
    onClose: () -> Unit,
    viewModel: TimelineViewModel = hiltViewModel(),
) {
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val feeds by viewModel.feeds.collectAsStateWithLifecycle()
    val current by viewModel.source.collectAsStateWithLifecycle()

    val allFeedsLabel = stringResource(R.string.source_all_feeds)
    val options = remember(folders, feeds) {
        buildList {
            add(SourceOption(allFeedsLabel, SourceFilter.All))
            folders.forEach { folder ->
                add(
                    SourceOption(
                        label = folder.name,
                        filter = SourceFilter(folderId = folder.id, feedId = null, label = folder.name),
                    ),
                )
            }
            feeds.forEach { item ->
                add(
                    SourceOption(
                        label = item.feed.title,
                        filter = SourceFilter(folderId = null, feedId = item.feed.id, label = item.feed.title),
                    ),
                )
            }
        }
    }

    var selected by rememberSaveable {
        mutableIntStateOf(options.indexOfFirst { it.filter == current }.coerceAtLeast(0))
    }

    // Options can shrink between visits (feeds deleted while the picker is closed);
    // a stale restored selection would leave OK dead with no focus ring.
    LaunchedEffect(options.size) {
        selected = selected.coerceIn(0, maxOf(0, options.lastIndex))
    }

    val activate = { option: SourceOption ->
        viewModel.setSource(option.filter)
        onClose()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.title_source))
        DpadList(
            items = options,
            keyOf = { option ->
                option.filter.feedId?.let { "feed:$it" }
                    ?: option.filter.folderId?.let { "folder:$it" }
                    ?: "all"
            },
            selectedIndex = selected,
            onSelectedIndexChange = { selected = it },
            onConfirm = activate,
            modifier = Modifier.weight(1f),
        ) { option, focused ->
            FocusableRow(
                focused = focused,
                onClick = { activate(option) },
            ) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (option.filter == current) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        Color.Unspecified
                    },
                    maxLines = 1,
                )
            }
        }
        HintBar(hints = emptyList())
    }
}
