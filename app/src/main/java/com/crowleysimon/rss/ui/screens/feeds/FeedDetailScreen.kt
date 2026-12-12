package com.crowleysimon.rss.ui.screens.feeds

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.crowleysimon.rss.R
import com.crowleysimon.family.ui.components.ConfirmDialog
import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.rss.ui.components.DpadTextField
import com.crowleysimon.family.ui.components.FocusableRow
import com.crowleysimon.family.ui.components.Hint
import com.crowleysimon.family.ui.components.HintBar
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.family.ui.input.isInitialPress
import com.crowleysimon.family.ui.input.numberedSemantics
import com.crowleysimon.family.ui.input.shortcutNumberFor
import com.crowleysimon.rss.ui.nav.AppController
import com.crowleysimon.rss.ui.resolve
import com.crowleysimon.rss.ui.theme.LocalRssAccents

private enum class FeedDetailRow { Folder, Name, Refresh, MarkRead, Unsubscribe }

private data class NumberedRow(val row: FeedDetailRow, val position: Int, val text: String)

@Composable
fun FeedDetailScreen(
    feedId: String,
    controller: AppController,
    onClose: () -> Unit,
    onDeleted: () -> Unit,
    viewModel: FeedsViewModel = hiltViewModel(),
) {
    val feedFlow = remember(feedId) { viewModel.observeFeed(feedId) }
    val feed by feedFlow.collectAsStateWithLifecycle(initialValue = null)
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    val statusOk by viewModel.statusOk.collectAsStateWithLifecycle()

    var selected by rememberSaveable { mutableIntStateOf(0) }
    var renaming by remember { mutableStateOf(false) }
    var nameDraft by remember { mutableStateOf("") }
    var showConfirm by remember { mutableStateOf(false) }
    val nameFocus = remember { FocusRequester() }
    val listFocus = remember { FocusRequester() }

    LaunchedEffect(renaming) {
        if (renaming) nameFocus.requestFocus()
    }

    // Single source of truth: rename mode and the confirm dialog both gate hardware keys,
    // derived in composition instead of last-writer-wins dispose order.
    val hardwareKeysAllowed = !renaming && !showConfirm
    SideEffect {
        controller.hardwareShortcutsEnabled = hardwareKeysAllowed
    }

    DisposableEffect(Unit) {
        onDispose { controller.hardwareShortcutsEnabled = true }
    }
    val applyRename = {
        feed?.let { current ->
            if (nameDraft.isNotBlank()) viewModel.renameFeed(current.id, nameDraft.trim())
        }
        renaming = false
    }
    val cancelRename = {
        nameDraft = ""
        renaming = false
    }

    val cycleFolder = { forward: Boolean ->
        feed?.let { current ->
            val options = listOf<String?>(null) + folders.map { it.id }
            val index = options.indexOf(current.folderId).coerceAtLeast(0)
            val next = if (forward) {
                (index + 1) % options.size
            } else {
                (index - 1 + options.size) % options.size
            }
            viewModel.moveFeed(current.id, options[next])
        }
    }

    BackHandler(enabled = renaming) { cancelRename() }

    val folderName = folders.firstOrNull { it.id == feed?.folderId }?.name
    val labels = mapOf(
        FeedDetailRow.Folder to stringResource(
            R.string.feeddetail_folder,
            folderName ?: stringResource(R.string.feeddetail_none),
        ),
        FeedDetailRow.Name to stringResource(R.string.feeddetail_name, feed?.title.orEmpty()),
        FeedDetailRow.Refresh to stringResource(R.string.feeddetail_refresh_now),
        FeedDetailRow.MarkRead to stringResource(R.string.common_mark_all_read),
        FeedDetailRow.Unsubscribe to stringResource(R.string.feeddetail_unsubscribe),
    )

    val confirmRow: (FeedDetailRow) -> Unit = { row ->
        when (row) {
            FeedDetailRow.Folder -> cycleFolder(true)
            FeedDetailRow.Name -> {
                if (renaming) {
                    applyRename()
                } else {
                    feed?.let {
                        nameDraft = it.title
                        renaming = true
                    }
                }
            }
            FeedDetailRow.Refresh -> feed?.let { viewModel.refreshFeed(it.id) }
            FeedDetailRow.MarkRead -> feed?.let { viewModel.markAllRead(it.id) }
            FeedDetailRow.Unsubscribe -> feed?.let {
                showConfirm = true
            }
        }
    }

    val rows = FeedDetailRow.entries.mapIndexed { index, row ->
        NumberedRow(row, index, labels.getValue(row))
    }
    val dismissConfirm: () -> Unit = { showConfirm = false }
    val confirmUnsubscribe: () -> Unit = {
        showConfirm = false
        feed?.let {
            viewModel.deleteFeed(it.id)
            onDeleted()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = feed?.title ?: stringResource(R.string.feeddetail_header_fallback),
            subtitle = feed?.feedUrl,
        )
        feed?.errorMessage?.let { error ->
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when {
                        // While the draft editor owns the IME, Back backspaces and OK is an
                        // IME action, so no screen handler sees them. Down hands the keypad
                        // back to the list: OK then commits through confirmRow, Back through
                        // the BackHandler, and the number shortcuts reach the rows again.
                        // Up returns the IME to the still-open field.
                        renaming && event.key == Key.DirectionDown -> {
                            listFocus.requestFocus()
                            true
                        }
                        renaming && event.key == Key.DirectionUp -> {
                            nameFocus.requestFocus()
                            true
                        }
                        !renaming && selected == FeedDetailRow.Folder.ordinal &&
                            (event.key == Key.DirectionLeft || event.key == Key.DirectionRight) -> {
                            cycleFolder(event.key == Key.DirectionRight)
                            true
                        }
                        else -> false
                    }
                },
        ) {
            DpadList(
                items = rows,
                keyOf = { it.row.name },
                numberedItems = rows.size.coerceAtMost(9),
                selectedIndex = selected,
                onSelectedIndexChange = { selected = it },
                onConfirm = { confirmRow(it.row) },
                modifier = Modifier.weight(1f),
                focusRequester = listFocus,
            ) { item, focused ->
                if (item.row == FeedDetailRow.Name && renaming) {
                    val nameLabel = stringResource(R.string.folders_name_label)
                    FocusableRow(
                        focused = true,
                        shortcutNumber = shortcutNumberFor(item.position),
                        hideShortcutSemantics = true,
                    ) {
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = nameLabel,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.numberedSemantics(item.position, nameLabel),
                            )
                            DpadTextField(
                                value = nameDraft,
                                onValueChange = { nameDraft = it },
                                onDone = { applyRename() },
                                onDigit = { nameDraft += it },
                                onPreviewKey = { event ->
                                    if (event.key == Key.DirectionCenter || event.key == Key.Enter) {
                                        if (isInitialPress(event.nativeKeyEvent.repeatCount)) applyRename()
                                        true
                                    } else {
                                        false
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .focusRequester(nameFocus),
                            )
                        }
                    }
                } else {
                    FocusableRow(
                        focused = focused,
                        shortcutNumber = shortcutNumberFor(item.position),
                        hideShortcutSemantics = true,
                    ) {
                        Text(
                            text = item.text,
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (item.row == FeedDetailRow.Unsubscribe) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            modifier = Modifier.numberedSemantics(item.position, item.text),
                        )
                    }
                }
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
        HintBar(
            hints = if (renaming && !showConfirm) {
                listOf(
                    Hint(stringResource(R.string.common_ok), stringResource(R.string.common_save), { applyRename() }),
                )
            } else {
                emptyList()
            },
        )
        if (showConfirm) {
            ConfirmDialog(
                title = stringResource(
                    R.string.feeddetail_unsubscribe_title,
                    feed?.title ?: stringResource(R.string.feeddetail_title_fallback),
                ),
                message = stringResource(R.string.feeddetail_unsubscribe_message),
                confirmLabel = stringResource(R.string.feeddetail_unsubscribe),
                cancelLabel = stringResource(R.string.dialog_cancel),
                onConfirm = confirmUnsubscribe,
                onDismiss = dismissConfirm,
            )
        }
    }
}
