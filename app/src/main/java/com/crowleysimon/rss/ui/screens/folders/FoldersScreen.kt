package com.crowleysimon.rss.ui.screens.folders

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.crowleysimon.rss.R
import com.crowleysimon.rss.data.FolderEntity
import com.crowleysimon.family.ui.components.ConfirmDialog
import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.family.ui.components.EmptyState
import com.crowleysimon.rss.ui.components.DpadTextField
import com.crowleysimon.family.ui.components.FocusableRow
import com.crowleysimon.family.ui.components.Hint
import com.crowleysimon.family.ui.components.HintBar
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.family.ui.input.isInitialPress
import com.crowleysimon.family.ui.input.numberedSemantics
import com.crowleysimon.family.ui.input.shortcutNumberFor
import com.crowleysimon.rss.ui.nav.AppController
import com.crowleysimon.rss.ui.nav.HardwareKey

private data class NumberedFolder(val folder: FolderEntity, val position: Int)

@Composable
fun FoldersScreen(
    controller: AppController,
    onClose: () -> Unit,
    viewModel: FoldersViewModel = hiltViewModel(),
) {
    val folders by viewModel.folders.collectAsStateWithLifecycle()
    var name by remember { mutableStateOf("") }
    var editingId by remember { mutableStateOf<String?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var nameFieldFocused by remember { mutableStateOf(false) }
    // The cursor is a folder's *identity*, not its row number. Left and Right reorder
    // the very list the cursor indexes into, so a row number would name a different
    // folder after every swap and a held key would drag the wrong one. Deriving the
    // index from the id is what makes the cursor follow the row it is on.
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val selected = folders.indexOfFirst { it.id == selectedId }.coerceAtLeast(0)

    // The cursor is a folder's *identity*, not its row number, and it is latched exactly
    // once when the rows first arrive. Left and Right reorder the very list the cursor
    // indexes into, and `folders` is a snapshot that stays stale until the previous
    // swap's write lands, so an index -- or a re-derived fallback -- names whatever used
    // to sit at that row and a held key drags the wrong folder. The id is stable across
    // the swap. Latching is also what stops a *re*-derived fallback from re-naming the
    // cursor after every swap; until the latch runs there is no cursor, so a reorder
    // arriving in that one frame does nothing rather than moving the wrong row.
    LaunchedEffect(folders) {
        if (selectedId == null) selectedId = folders.firstOrNull()?.id
    }
    val fieldFocus = remember { FocusRequester() }
    val listFocus = remember { FocusRequester() }
    val restoreListFocus = remember { selectedId != null }

    // A restored cursor belongs to the list, so give the row its ring back on arrival.
    // The field still takes a first visit with no cursor; starting an edit asks for it explicitly.
    LaunchedEffect(Unit) {
        if (restoreListFocus) listFocus.requestFocus() else fieldFocus.requestFocus()
    }

    DisposableEffect(Unit) {
        onDispose { controller.hardwareShortcutsEnabled = true }
    }

    // Single source of truth: field focus and the confirm dialog both gate hardware keys.
    // The value is derived *in composition* (a SideEffect-only read would not subscribe to
    // the states, so the gate would never re-run when they change).
    val hardwareKeysAllowed = !nameFieldFocused && !showDeleteConfirm
    SideEffect {
        controller.hardwareShortcutsEnabled = hardwareKeysAllowed
    }

    val commit = {
        val id = editingId
        if (id != null) {
            if (name.isNotBlank()) viewModel.rename(id, name)
        } else if (name.isNotBlank()) {
            viewModel.add(name)
        }
        name = ""
        editingId = null
    }

    val select: (FolderEntity) -> Unit = { folder ->
        if (editingId == folder.id) {
            commit()
        } else {
            name = folder.name
            editingId = folder.id
            fieldFocus.requestFocus()
        }
    }

    val deleteSelected = {
        val folder = folders.getOrNull(selected)
        if (folder != null) {
            // The cursor is an id, and this id is about to stop existing, so hand it to
            // the row that takes the deleted one's place -- the one below, or the one
            // above if the deleted row was last. Left to itself the derived index would
            // fall back to the top and throw the user back to the first folder.
            selectedId = folders.getOrNull(selected + 1)?.id
                ?: folders.getOrNull(selected - 1)?.id
            viewModel.delete(folder.id)
            if (editingId == folder.id) {
                name = ""
                editingId = null
            }
        }
    }

    val askDelete: () -> Unit = {
        if (folders.isNotEmpty()) {
            showDeleteConfirm = true
        }
    }
    val dismissDeleteConfirm: () -> Unit = { showDeleteConfirm = false }
    val confirmDelete: () -> Unit = {
        showDeleteConfirm = false
        deleteSelected()
    }

    val folderRows = folders.mapIndexed { index, folder ->
        NumberedFolder(folder, index)
    }

    val overrideOwner = remember { Any() }
    SideEffect {
        controller.setKeyOverride(overrideOwner) { key ->
            when (key) {
                HardwareKey.Call -> {
                    commit()
                    true
                }

                HardwareKey.Star -> {
                    askDelete()
                    true
                }

                HardwareKey.Pound -> false
            }
        }
    }
    DisposableEffect(overrideOwner) {
        onDispose { controller.clearKeyOverride(overrideOwner) }
    }

    BackHandler(enabled = editingId != null) {
        name = ""
        editingId = null
    }

    Column(modifier = Modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringResource(R.string.common_folders),
            subtitle = folders.size.toString(),
        )
        FocusableRow(focused = nameFieldFocused) {
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(text = stringResource(R.string.folders_name_label), style = MaterialTheme.typography.bodyLarge)
                DpadTextField(
                    value = name,
                    onValueChange = { name = it },
                    onDone = { commit() },
                    onDigit = { name += it },
                    modifier = Modifier
                        .weight(1f)
                        .focusRequester(fieldFocus)
                        .onFocusChanged { focusState ->
                            nameFieldFocused = focusState.isFocused
                        },
                    onPreviewKey = { event ->
                        when (event.key) {
                            Key.DirectionDown -> {
                                // The list's Box is focusable even when it is empty, so Down
                                // always hands focus over: the IME drops and the keypad works
                                // again. Guarding on folders.isNotEmpty() left an empty library
                                // with the field owning the IME and no key able to escape it.
                                listFocus.requestFocus()
                                true
                            }

                            Key.DirectionCenter, Key.Enter -> {
                                // Committing is an action, so a held key must not repeat it:
                                // each auto-repeat would run the add or the rename again.
                                // DirectionDown above is deliberately unguarded.
                                if (!isInitialPress(event.nativeKeyEvent.repeatCount)) {
                                    true
                                } else {
                                    commit()
                                    true
                                }
                            }

                            else -> false
                        }
                    },
                )
            }
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .onPreviewKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown &&
                        (event.key == Key.DirectionLeft || event.key == Key.DirectionRight)
                    ) {
                        // Deliberately unguarded: this is a direction, and a held key
                        // must keep reordering (family §1). Correctness under the hold
                        // comes from addressing the folder by id and letting the DAO
                        // compute the target against the order as it is when the swap
                        // runs -- not from throttling the repeats.
                        selectedId?.let { viewModel.move(it, up = event.key == Key.DirectionLeft) }
                        true
                    } else {
                        false
                    }
                }
                .onKeyEvent { event ->
                    // Family §1: Up from the first folder reaches the name field above.
                    if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                        fieldFocus.requestFocus()
                        true
                    } else {
                        false
                    }
                },
        ) {
            DpadList(
                items = folderRows,
                keyOf = { it.folder.id },
                numberedItems = folderRows.size.coerceAtMost(9),
                selectedIndex = selected,
                onSelectedIndexChange = { index -> selectedId = folders.getOrNull(index)?.id },
                onConfirm = { select(it.folder) },
                modifier = Modifier.fillMaxSize(),
                focusRequester = listFocus,
                autoFocus = false,
                wrapUp = false,
            ) { item, focused ->
                FocusableRow(
                    focused = focused,
                    onClick = { select(item.folder) },
                    shortcutNumber = shortcutNumberFor(item.position),
                    hideShortcutSemantics = true,
                ) {
                    Text(
                        text = item.folder.name,
                        style = MaterialTheme.typography.bodyLarge,
                        color = if (editingId == item.folder.id) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.numberedSemantics(item.position, item.folder.name),
                    )
                }
            }
            if (folders.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.folders_empty),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        HintBar(
            hints = when {
                showDeleteConfirm -> emptyList()

                nameFieldFocused -> listOf(
                    // The IME owns OK/Call/* and Back while the field has focus, so only
                    // promise the key that works from here: Down drops the IME and hands
                    // the keypad to the list.
                    Hint(
                        stringResource(R.string.hintkey_down),
                        stringResource(R.string.folders_hint_list),
                        { listFocus.requestFocus() },
                    ),
                )

                else -> listOf(
                    Hint(
                        stringResource(R.string.common_ok),
                        stringResource(R.string.common_rename),
                        { folders.getOrNull(selected)?.let(select) },
                    ),
                    Hint(stringResource(R.string.common_call), stringResource(R.string.folders_hint_add), { commit() }),
                    Hint(
                        stringResource(R.string.hintkey_star),
                        stringResource(R.string.common_delete),
                        askDelete,
                    ),
                )
            },
        )
        if (showDeleteConfirm) {
            ConfirmDialog(
                title = stringResource(
                    R.string.folders_delete_title,
                    folders.getOrNull(selected)?.name ?: "",
                ),
                message = stringResource(R.string.folders_delete_message),
                confirmLabel = stringResource(R.string.common_delete),
                cancelLabel = stringResource(R.string.dialog_cancel),
                onConfirm = confirmDelete,
                onDismiss = dismissDeleteConfirm,
            )
        }
    }
}
