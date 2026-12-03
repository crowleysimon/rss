package com.crowleysimon.rss.ui.screens.more

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.crowleysimon.rss.R
import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.family.ui.components.FocusableRow
import com.crowleysimon.family.ui.components.HintBar
import com.crowleysimon.rss.ui.resolve
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.family.ui.input.numberedSemantics
import com.crowleysimon.family.ui.input.shortcutNumberFor
import com.crowleysimon.rss.ui.nav.PendingOpmlImport
import com.crowleysimon.rss.ui.theme.LocalRssAccents

private data class MoreAction(val key: String, val label: String, val action: () -> Unit)

@Composable
fun MoreScreen(
    onAddFeed: () -> Unit,
    onFeeds: () -> Unit,
    onFolders: () -> Unit,
    onSettings: () -> Unit,
    onClose: () -> Unit,
    opmlImportRequest: PendingOpmlImport? = null,
    onOpmlImportConsumed: (Long) -> Unit = {},
    viewModel: MoreViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    val status by viewModel.status.collectAsStateWithLifecycle()
    val statusOk by viewModel.statusOk.collectAsStateWithLifecycle()
    val undoAvailable by viewModel.undoAvailable.collectAsStateWithLifecycle()

    LaunchedEffect(opmlImportRequest?.requestId) {
        val request = opmlImportRequest ?: return@LaunchedEffect
        try {
            viewModel.importOpml(context.contentResolver, request.uri)
        } finally {
            onOpmlImportConsumed(request.requestId)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importOpml(context.contentResolver, it) }
    }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/xml"),
    ) { uri ->
        uri?.let { viewModel.exportOpml(context.contentResolver, it) }
    }

    val actions = buildList {
        if (undoAvailable) {
            add(MoreAction("undo", stringResource(R.string.more_undo_mark_all_read)) { viewModel.undoMarkAllRead() })
        }
        add(MoreAction("add", stringResource(R.string.common_add_feed), onAddFeed))
        add(MoreAction("feeds", stringResource(R.string.common_feeds), onFeeds))
        add(MoreAction("folders", stringResource(R.string.common_folders), onFolders))
        add(MoreAction("mark", stringResource(R.string.common_mark_all_read)) { viewModel.markAllRead() })
        add(
            MoreAction("import", stringResource(R.string.common_import_opml)) {
                importLauncher.launch(arrayOf("text/xml", "application/xml", "text/x-opml", "*/*"))
            },
        )
        add(MoreAction("export", stringResource(R.string.common_export_opml)) { exportLauncher.launch("subscriptions.opml") })
        add(MoreAction("settings", stringResource(R.string.common_settings), onSettings))
    }
    val indexed = actions.mapIndexed { index, action -> index to action }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(actions.size) {
        selected = selected.coerceIn(0, actions.lastIndex.coerceAtLeast(0))
    }

    DisposableEffect(Unit) {
        onDispose { viewModel.clearUndo() }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(title = stringResource(R.string.title_more))
        DpadList(
            items = indexed,
            keyOf = { (_, action) -> action.key },
            numberedItems = indexed.size.coerceAtMost(9),
            selectedIndex = selected,
            onSelectedIndexChange = { selected = it },
            onConfirm = { (_, action) -> action.action() },
            modifier = Modifier.weight(1f),
        ) { (index, item), focused ->
            FocusableRow(
                focused = focused,
                onClick = item.action,
                shortcutNumber = shortcutNumberFor(index),
                hideShortcutSemantics = true,
            ) {
                Text(
                    text = item.label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.numberedSemantics(index, item.label),
                )
            }
        }
        status?.let { message ->
            Text(
                text = message.resolve(),
                style = MaterialTheme.typography.bodySmall,
                color = if (statusOk) {
                    LocalRssAccents.current.success
                } else {
                    MaterialTheme.colorScheme.error
                },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }
        HintBar(hints = emptyList())
    }
}
