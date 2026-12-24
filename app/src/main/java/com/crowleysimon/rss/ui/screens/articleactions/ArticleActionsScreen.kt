package com.crowleysimon.rss.ui.screens.articleactions

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.data.OfflineState
import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.family.ui.components.FocusableRow
import com.crowleysimon.family.ui.components.HintBar
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.family.ui.input.numberedSemantics
import com.crowleysimon.family.ui.input.shortcutNumberFor
import com.crowleysimon.rss.ui.resolve
import com.crowleysimon.rss.ui.screens.reader.ReaderViewModel

private data class ArticleAction(
    val key: String,
    val label: String,
    val enabled: Boolean = true,
    val action: () -> Unit,
)

@Composable
fun ArticleActionsScreen(
    articleId: String,
    filter: ArticleFilter,
    feedId: String?,
    folderId: String?,
    onBack: () -> Unit,
    onOpenLinks: () -> Unit,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val article by viewModel.article.collectAsStateWithLifecycle()
    val links by viewModel.links.collectAsStateWithLifecycle()
    val extracting by viewModel.extracting.collectAsStateWithLifecycle()
    val savingOffline by viewModel.savingOffline.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val missingImages by viewModel.missingImages.collectAsStateWithLifecycle()

    LaunchedEffect(articleId, filter, feedId, folderId) {
        viewModel.observe(articleId, filter, feedId, folderId)
    }

    val link = article?.link
    val shareChooserTitle = stringResource(R.string.actions_share_chooser)
    val actions = buildList {
        add(
            ArticleAction(
                "star",
                stringResource(if (article?.starred == true) R.string.actions_unstar else R.string.actions_star),
            ) {
                viewModel.toggleStar()
            },
        )
        add(
            ArticleAction("share", stringResource(R.string.actions_share), enabled = link != null) {
                link?.let { url ->
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_TEXT, url)
                    }
                    context.startActivity(
                        Intent.createChooser(share, shareChooserTitle),
                    )
                }
            },
        )
        add(
            ArticleAction(
                "browser",
                stringResource(R.string.actions_open_in_browser),
                enabled = link != null,
            ) {
                link?.let { context.startActivity(Intent(Intent.ACTION_VIEW, it.toUri())) }
            },
        )
        add(
            ArticleAction("mark-unread", stringResource(R.string.actions_mark_unread)) {
                viewModel.markUnread()
                onBack()
            },
        )
        add(
            ArticleAction(
                "offline",
                when {
                    savingOffline -> stringResource(R.string.actions_saving)
                    article?.savedOffline == true -> stringResource(R.string.actions_remove_offline)
                    else -> stringResource(R.string.actions_save_offline)
                },
                enabled = !savingOffline,
            ) {
                viewModel.toggleSavedOffline()
            },
        )
        if ((article?.savedOffline == true || article?.offlineState == OfflineState.PARTIAL) && missingImages > 0) {
            add(
                ArticleAction(
                    "retry-images",
                    stringResource(R.string.actions_retry_images, missingImages),
                    enabled = !savingOffline,
                ) {
                    viewModel.retryMissingImages()
                },
            )
        }
        add(
            ArticleAction(
                "links",
                stringResource(R.string.actions_links_count, links.size),
                enabled = links.isNotEmpty(),
                action = onOpenLinks,
            ),
        )
        add(
            ArticleAction(
                "extract",
                if (extracting) {
                    stringResource(R.string.actions_extracting)
                } else {
                    stringResource(R.string.actions_extract_full_text)
                },
                enabled = link != null && !extracting,
            ) {
                viewModel.extractFullText(force = true)
            },
        )
    }
    val indexed = actions.mapIndexed { index, action -> index to action }

    var selected by rememberSaveable(actions.size) { mutableIntStateOf(0) }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.common_actions), subtitle = article?.title)
        DpadList(
            items = indexed,
            keyOf = { (_, action) -> action.key },
            numberedItems = indexed.size.coerceAtMost(9),
            selectedIndex = selected,
            onSelectedIndexChange = { selected = it },
            onConfirm = { (_, action) -> if (action.enabled) action.action() },
            modifier = Modifier.weight(1f),
        ) { (index, item), focused ->
            FocusableRow(
                focused = focused,
                onClick = { if (item.enabled) item.action() },
                shortcutNumber = shortcutNumberFor(index),
                hideShortcutSemantics = true,
            ) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (item.enabled) {
                        Color.Unspecified
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.numberedSemantics(index, item.label),
                )
            }
        }
        status?.let { readerStatus ->
            Text(
                text = readerStatus.message.resolve(),
                style = MaterialTheme.typography.bodySmall,
                color = if (readerStatus.isError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }
        HintBar(hints = emptyList())
    }
}
