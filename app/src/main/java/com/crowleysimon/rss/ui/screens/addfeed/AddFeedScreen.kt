package com.crowleysimon.rss.ui.screens.addfeed

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import coil3.compose.AsyncImagePainter
import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.family.ui.components.EmptyState
import com.crowleysimon.family.ui.components.FocusableRow
import com.crowleysimon.family.ui.components.Hint
import com.crowleysimon.family.ui.components.HintBar
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.family.ui.input.isInitialPress
import com.crowleysimon.family.ui.input.literalDigit
import com.crowleysimon.family.ui.input.numberedSemantics
import com.crowleysimon.family.ui.input.shortcutNumberFor
import com.crowleysimon.rss.R
import com.crowleysimon.rss.network.FeedSearchResult
import com.crowleysimon.rss.network.FeedUrl
import com.crowleysimon.rss.ui.nav.AppController
import com.crowleysimon.rss.ui.nav.FeedPreviewArgs
import com.crowleysimon.rss.ui.nav.HardwareKey
import com.crowleysimon.rss.ui.nav.PendingFeedShare
import com.crowleysimon.rss.ui.nav.SharedFeedInput
import com.crowleysimon.rss.ui.resolve
import com.crowleysimon.rss.ui.screens.preview.formatCompactCount
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AddFeedScreen(
    controller: AppController,
    onOpenPreview: (FeedPreviewArgs) -> Unit,
    onOpenFeed: (String) -> Unit,
    onClose: () -> Unit,
    shareRequest: PendingFeedShare? = null,
    onFeedShareConsumed: (Long) -> Unit = {},
    viewModel: AddFeedViewModel = hiltViewModel(),
) {
    val query by viewModel.query.collectAsStateWithLifecycle()
    val submitted by viewModel.submitted.collectAsStateWithLifecycle()
    val searching by viewModel.searching.collectAsStateWithLifecycle()
    val items by viewModel.items.collectAsStateWithLifecycle()
    val status by viewModel.status.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var fieldFocused by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val resultsFocus = remember { FocusRequester() }
    val overrideOwner = remember { Any() }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { fieldFocus.requestFocus() }
    LaunchedEffect(items.size) {
        selected = selected.coerceIn(0, items.lastIndex.coerceAtLeast(0))
    }
    // Declared before the share effect so the collector is subscribed before a
    // shared URL can emit; the flow has no replay.
    LaunchedEffect(viewModel) {
        viewModel.openPreview.collect(onOpenPreview)
    }
    LaunchedEffect(shareRequest?.requestId) {
        val request = shareRequest ?: return@LaunchedEffect
        try {
            when (val input = request.input) {
                is SharedFeedInput.Url -> viewModel.acceptSharedUrl(input.value)
                SharedFeedInput.Invalid -> viewModel.reportSharedInputError(R.string.addfeed_shared_url_invalid)
                SharedFeedInput.Ambiguous -> viewModel.reportSharedInputError(R.string.addfeed_shared_url_ambiguous)
            }
        } finally {
            onFeedShareConsumed(request.requestId)
        }
    }

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val xml = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    }.getOrNull()
                }
                if (xml != null) {
                    viewModel.importOpml(xml)
                } else {
                    viewModel.reportImportFailure()
                }
            }
        }
    }
    val launchImport = {
        importLauncher.launch(arrayOf("text/xml", "application/xml", "text/x-opml", "*/*"))
    }

    // The URL field owns the IME, but Call is not an editor action: keep the
    // app-wide key live and route it to the OPML picker this screen advertises.
    // Star and Pound are consumed by MainActivity.onKeyDown before the navigation
    // branch, so the override leaves them to fall through rather than acting.
    SideEffect {
        controller.hardwareShortcutsEnabled = true
        controller.setKeyOverride(overrideOwner) { key ->
            when (key) {
                HardwareKey.Call -> {
                    launchImport()
                    true
                }

                HardwareKey.Star, HardwareKey.Pound -> false
            }
        }
    }
    DisposableEffect(overrideOwner) {
        onDispose { controller.clearKeyOverride(overrideOwner) }
    }

    val submitAndFocusResults: () -> Unit = {
        viewModel.submit()
        resultsFocus.requestFocus()
    }

    val submitIfChanged: () -> Unit = {
        if (query.trim() != submitted) viewModel.submit()
        resultsFocus.requestFocus()
    }

    val draftAlreadySubmitted = submitted.isNotBlank() && query.trim() == submitted

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onKeyEvent { event ->
                // Family §1: Up from the first list row reaches the control above the
                // list (the field) instead of wrapping.
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                    fieldFocus.requestFocus()
                    true
                } else {
                    false
                }
            },
    ) {
        ScreenHeader(title = stringResource(R.string.common_add_feed))
        FocusableRow(focused = fieldFocused) {
            BasicTextField(
                value = query,
                onValueChange = viewModel::setQuery,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitAndFocusResults() }),
                decorationBox = { innerTextField ->
                    Box {
                        if (query.isEmpty()) {
                            Text(
                                text = stringResource(R.string.addfeed_search_or_url_label),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        innerTextField()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(fieldFocus)
                    .onFocusChanged { fieldFocused = it.isFocused }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            // The T9 IME remaps keypad digits to letters before
                            // the field sees them, silently corrupting URLs like
                            // /feed2.xml?id=123, so the field types the digit
                            // itself and consumes the key. Read the live draft:
                            // the composed query can lag a fast key sequence.
                            // A held digit consumes without appending.
                            event.key.literalDigit()?.let { digit ->
                                if (isInitialPress(event.nativeKeyEvent.repeatCount)) {
                                    viewModel.setQuery(viewModel.query.value + digit)
                                }
                                return@onPreviewKeyEvent true
                            }
                        }
                        if (event.type == KeyEventType.KeyDown &&
                            isInitialPress(event.nativeKeyEvent.repeatCount) &&
                            (event.key == Key.DirectionCenter || event.key == Key.Enter)
                        ) {
                            submitAndFocusResults()
                            true
                        } else if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                            // Down submits a changed draft and always hands focus
                            // to the list, even when it is empty, so the IME drops
                            // and the keypad works again.
                            submitIfChanged()
                            true
                        } else {
                            false
                        }
                    },
            )
        }
        status?.let { message ->
            Text(
                text = message.resolve(),
                style = MaterialTheme.typography.bodySmall,
                // The ViewModel marks the failure rather than the wording, so the colour
                // no longer depends on an English string it happens to recognise.
                color = if (message.isError) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp),
            )
        }
        Box(modifier = Modifier.weight(1f)) {
            DpadList(
                items = items,
                keyOf = { item ->
                    when (item) {
                        is AddFeedItem.Result -> "result:${item.result.feedUrl}"
                        AddFeedItem.Retry -> "retry"
                        AddFeedItem.Empty -> "empty"
                    }
                },
                selectedIndex = selected,
                onSelectedIndexChange = { selected = it },
                onConfirm = { item ->
                    when (item) {
                        is AddFeedItem.Result -> {
                            val existing = item.subscribedFeedId
                            if (existing != null) onOpenFeed(existing) else onOpenPreview(item.result.toPreviewArgs())
                        }

                        AddFeedItem.Retry -> viewModel.submit()
                        AddFeedItem.Empty -> Unit
                    }
                },
                modifier = Modifier.fillMaxSize(),
                focusRequester = resultsFocus,
                autoFocus = false,
                isSelectable = { it !is AddFeedItem.Empty },
                wrapUp = false,
                numberedItems = items.count { it !is AddFeedItem.Empty }.coerceAtMost(9),
            ) { item, focused ->
                when (item) {
                    is AddFeedItem.Result -> ResultRow(
                        item = item,
                        position = items.indexOf(item),
                        focused = focused,
                        onClick = {
                            val existing = item.subscribedFeedId
                            if (existing != null) onOpenFeed(existing) else onOpenPreview(item.result.toPreviewArgs())
                        },
                    )

                    AddFeedItem.Retry -> RetryRow(
                        focused = focused,
                        onClick = { viewModel.submit() },
                    )

                    AddFeedItem.Empty -> Unit
                }
            }
            if (items.singleOrNull() == AddFeedItem.Empty) {
                when {
                    // URL discovery already has a status line saying "Fetching…"; a second
                    // progress message in the list would contradict it.
                    searching && status != null -> Unit
                    searching -> EmptyState(
                        title = stringResource(R.string.addfeed_searching),
                        modifier = Modifier.fillMaxSize(),
                    )
                    else -> EmptyState(
                        title = stringResource(R.string.addfeed_no_results, submitted),
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
        }
        HintBar(
            hints = buildList {
                if (fieldFocused) {
                    // The IME owns OK and Back while the field has focus, so promise
                    // the key that works from here: Down drops the IME and hands the
                    // keypad to the results.
                    add(
                        Hint(
                            stringResource(R.string.hintkey_down),
                            stringResource(
                                if (draftAlreadySubmitted) {
                                    R.string.addfeed_hint_results
                                } else {
                                    R.string.addfeed_hint_search
                                },
                            ),
                            submitIfChanged,
                        ),
                    )
                }
                add(
                    Hint(
                        key = stringResource(R.string.common_call),
                        label = stringResource(R.string.common_import_opml),
                        onClick = launchImport,
                    ),
                )
            },
        )
    }
}

@Composable
private fun ResultRow(
    item: AddFeedItem.Result,
    position: Int,
    focused: Boolean,
    onClick: () -> Unit,
) {
    val result = item.result
    val subscribed = item.subscribedFeedId != null
    FocusableRow(
        focused = focused,
        onClick = onClick,
        shortcutNumber = shortcutNumberFor(position),
        hideShortcutSemantics = true,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = result.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.numberedSemantics(position, result.title),
                )
                resultSubtitle(item)?.let { subtitle ->
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (subscribed) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            FeedThumbnail(url = result.iconUrl, title = result.title)
        }
    }
}

/**
 * Subscribed wins over the metadata: the user asked whether this feed is already
 * in the library, and the host/reader count is only a hint when it is not.
 */
@Composable
private fun resultSubtitle(item: AddFeedItem.Result): String? {
    if (item.subscribedFeedId != null) return stringResource(R.string.addfeed_subscribed)
    val result = item.result
    val host = FeedUrl.displayHost(result.website ?: result.feedUrl)
    val readers = result.subscribers?.let { count ->
        stringResource(R.string.addfeed_readers, formatCompactCount(count))
    }
    return when {
        host != null && readers != null -> {
            stringResource(R.string.addfeed_subtitle_pair, host, readers)
        }

        host != null -> host
        else -> readers
    }
}

@Composable
private fun RetryRow(focused: Boolean, onClick: () -> Unit) {
    val label = stringResource(R.string.addfeed_search_unavailable)
    FocusableRow(
        focused = focused,
        onClick = onClick,
        shortcutNumber = shortcutNumberFor(0),
        hideShortcutSemantics = true,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            modifier = Modifier.numberedSemantics(0, label),
        )
    }
}

@Composable
private fun FeedThumbnail(url: String?, title: String) {
    var failed by remember(url) { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = title.trim().take(1).uppercase(),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        if (url != null && !failed) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
                onState = { failed = it is AsyncImagePainter.State.Error },
            )
        }
    }
}

private fun FeedSearchResult.toPreviewArgs() = FeedPreviewArgs(
    feedUrl = feedUrl,
    title = title,
    description = description,
    website = website,
    iconUrl = iconUrl,
    subscribers = subscribers,
)
