package com.crowleysimon.rss.ui.screens.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import com.crowleysimon.rss.R
import coil3.compose.AsyncImage
import com.crowleysimon.rss.data.ArticleFilter
import com.crowleysimon.rss.reader.ArticleBlock
import com.crowleysimon.rss.reader.SpeechState
import com.crowleysimon.rss.reader.SpeechUnavailableReason
import com.crowleysimon.rss.settings.ReaderTextSize
import com.crowleysimon.family.ui.input.isInitialPress
import com.crowleysimon.family.ui.components.Hint
import com.crowleysimon.family.ui.components.HintBar
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.family.ui.icons.FamilyIcons
import kotlinx.coroutines.launch

@Composable
fun ReaderScreen(
    articleId: String,
    filter: ArticleFilter,
    feedId: String?,
    folderId: String?,
    onBack: () -> Unit,
    onOpenActions: () -> Unit,
    onNavigate: (String) -> Unit,
    viewModel: ReaderViewModel = hiltViewModel(),
) {
    val article by viewModel.article.collectAsStateWithLifecycle()
    val blocks by viewModel.blocks.collectAsStateWithLifecycle()
    val extracting by viewModel.extracting.collectAsStateWithLifecycle()
    val neighbours by viewModel.neighbours.collectAsStateWithLifecycle()
    val loadImages by viewModel.loadImages.collectAsStateWithLifecycle()
    val readerTextSize by viewModel.readerTextSize.collectAsStateWithLifecycle()
    val speechState by viewModel.speechState.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    val focusRequester = remember { FocusRequester() }
    val speechFocusRequester = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    val stepPx = with(LocalDensity.current) { SCROLL_STEP_DP.dp.roundToPx() }
    val bodyStyle = readerBodyStyle(MaterialTheme.typography.bodyLarge, readerTextSize)
    // Hoisted from the speech row so the hint bar can mirror its focus and selection.
    var speechFocused by remember { mutableStateOf(false) }
    var selectedSpeechAction by rememberSaveable { mutableIntStateOf(0) }
    val speechPlayLabel = when (speechState) {
        SpeechState.Initializing -> stringResource(R.string.reader_speech_initializing)
        SpeechState.Playing -> stringResource(R.string.reader_speech_pause)
        SpeechState.Paused -> stringResource(R.string.reader_speech_resume)
        else -> stringResource(R.string.reader_speech_read_aloud)
    }
    val articleReady = article != null && !extracting && blocks.isNotEmpty()
    val canStop = articleReady && speechState in setOf(SpeechState.Playing, SpeechState.Paused)
    val effectiveSpeechAction = if (canStop) selectedSpeechAction else 0

    LaunchedEffect(canStop) {
        if (!canStop) selectedSpeechAction = 0
    }
    LaunchedEffect(articleId, filter, feedId, folderId) {
        viewModel.observe(articleId, filter, feedId, folderId)
    }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    LaunchedEffect(articleId) { scrollState.scrollTo(0) }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ScreenHeader(
                title = article?.title ?: stringResource(R.string.reader_header_fallback),
                subtitle = if (extracting) stringResource(R.string.reader_extracting) else null,
                modifier = Modifier.weight(1f),
            )
            if (article?.starred == true) {
                Icon(
                    imageVector = FamilyIcons.Star,
                    contentDescription = stringResource(R.string.cd_starred),
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier
                        .padding(end = 12.dp)
                        .size(14.dp)
                        .testTag("starred-badge"),
                )
            }
        }
        ReaderSpeechControls(
            state = speechState,
            articleReady = articleReady,
            canStop = canStop,
            extracting = extracting,
            playLabel = speechPlayLabel,
            focused = speechFocused,
            selectedAction = effectiveSpeechAction,
            focusRequester = speechFocusRequester,
            bodyFocusRequester = focusRequester,
            onFocusChanged = { speechFocused = it },
            onSelectedActionChanged = { selectedSpeechAction = it },
            onToggle = viewModel::toggleSpeech,
            onStop = viewModel::stopSpeech,
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionUp -> {
                            if (scrollState.value > 0) {
                                scope.launch {
                                    scrollState.animateScrollTo((scrollState.value - stepPx).coerceAtLeast(0))
                                }
                                true
                            } else {
                                speechFocusRequester.requestFocus()
                                true
                            }
                        }

                        Key.DirectionDown -> {
                            if (scrollState.value < scrollState.maxValue) {
                                scope.launch {
                                    scrollState.animateScrollTo(
                                        (scrollState.value + stepPx).coerceAtMost(scrollState.maxValue),
                                    )
                                }
                                true
                            } else {
                                false
                            }
                        }

                        Key.DirectionLeft -> {
                            if (!isInitialPress(event.nativeKeyEvent.repeatCount)) {
                                return@onPreviewKeyEvent neighbours.first != null
                            }
                            neighbours.first?.let(onNavigate)
                            neighbours.first != null
                        }

                        Key.DirectionRight -> {
                            if (!isInitialPress(event.nativeKeyEvent.repeatCount)) {
                                return@onPreviewKeyEvent neighbours.second != null
                            }
                            neighbours.second?.let(onNavigate)
                            neighbours.second != null
                        }

                        Key.DirectionCenter, Key.Enter -> {
                            // Both of these are actions, so a held key must not repeat them: holding Call
                        // would re-toggle the star, holding OK would re-push the dialog.
                            if (!isInitialPress(event.nativeKeyEvent.repeatCount)) {
                                return@onPreviewKeyEvent true
                            }
                            onOpenActions()
                            true
                        }

                        Key.Call -> {
                            // A held Call must not re-toggle the star.
                            if (!isInitialPress(event.nativeKeyEvent.repeatCount)) {
                                return@onPreviewKeyEvent true
                            }
                            viewModel.toggleStar()
                            true
                        }

                        else -> false
                    }
                }
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            blocks.forEach { block ->
                when (block) {
                    is ArticleBlock.Heading -> ArticleHtmlText(
                        html = block.html,
                        style = when (block.level) {
                            1 -> MaterialTheme.typography.headlineMedium
                            2 -> MaterialTheme.typography.headlineSmall
                            3 -> MaterialTheme.typography.titleLarge
                            else -> MaterialTheme.typography.titleMedium
                        },
                        modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                    )

                    is ArticleBlock.Paragraph -> ArticleHtmlText(
                        html = block.html,
                        style = bodyStyle,
                        modifier = Modifier.padding(vertical = 4.dp),
                    )

                    is ArticleBlock.ListItem -> Text(
                        text = stringResource(R.string.reader_block_bullet) + htmlToText(block.html),
                        style = bodyStyle,
                        modifier = Modifier.padding(start = 12.dp, top = 2.dp, bottom = 2.dp),
                    )

                    is ArticleBlock.Quote -> Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp)
                            .background(
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                shape = MaterialTheme.shapes.small,
                            )
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        ArticleHtmlText(
                            html = block.html,
                            style = bodyStyle,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    is ArticleBlock.Image -> if (loadImages || block.localFile != null) {
                        AsyncImage(
                            model = block.localFile ?: block.url,
                            contentDescription = block.alt,
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 120.dp, max = 360.dp)
                                .padding(vertical = 8.dp),
                        )
                    }
                }
            }
        }
        val articleHints = listOf(
            Hint(stringResource(R.string.common_ok), stringResource(R.string.common_actions), onOpenActions),
            Hint(
                stringResource(R.string.common_call),
                stringResource(if (article?.starred == true) R.string.actions_unstar else R.string.actions_star),
                { viewModel.toggleStar() },
            ),
            Hint(
                stringResource(R.string.hintkey_left),
                stringResource(R.string.reader_hint_previous),
                neighbours.first?.let { id -> { onNavigate(id) } },
            ),
            Hint(
                stringResource(R.string.hintkey_right),
                stringResource(R.string.reader_hint_next),
                neighbours.second?.let { id -> { onNavigate(id) } },
            ),
        )
        val speechHints = listOf(
            Hint(
                stringResource(R.string.hintkey_left) + "/" + stringResource(R.string.hintkey_right),
                stringResource(R.string.reader_hint_select),
            ),
            Hint(
                stringResource(R.string.hintkey_down),
                stringResource(R.string.reader_hint_body),
                { focusRequester.requestFocus() },
            ),
        )
        HintBar(hints = if (speechFocused) speechHints else articleHints)
    }

    DisposableEffect(articleId, viewModel) {
        onDispose { viewModel.releaseSpeech(articleId) }
    }
}

@Composable
private fun ReaderSpeechControls(
    state: SpeechState,
    articleReady: Boolean,
    canStop: Boolean,
    extracting: Boolean,
    playLabel: String,
    focused: Boolean,
    selectedAction: Int,
    focusRequester: FocusRequester,
    bodyFocusRequester: FocusRequester,
    onFocusChanged: (Boolean) -> Unit,
    onSelectedActionChanged: (Int) -> Unit,
    onToggle: () -> Unit,
    onStop: () -> Unit,
) {
    val canToggle = articleReady && state in setOf(SpeechState.Ready, SpeechState.Playing, SpeechState.Paused)
    val status = when {
        extracting -> stringResource(R.string.reader_speech_waiting_for_article)
        !articleReady -> stringResource(R.string.reader_speech_no_readable_text)
        state == SpeechState.Playing -> stringResource(R.string.reader_speech_speaking)
        state == SpeechState.Paused -> stringResource(R.string.reader_speech_paused)
        state is SpeechState.Unavailable -> when (state.reason) {
            SpeechUnavailableReason.NETWORK_REQUIRED_VOICE -> stringResource(R.string.reader_speech_offline_voice_required)
            SpeechUnavailableReason.ENGINE_INITIALIZATION_FAILED -> stringResource(R.string.reader_speech_engine_unavailable)
            SpeechUnavailableReason.SPEECH_FAILED -> stringResource(R.string.reader_speech_error)
        }
        else -> null
    }
    val unavailable = state is SpeechState.Unavailable

    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .onFocusChanged { onFocusChanged(it.isFocused) }
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionLeft -> {
                            onSelectedActionChanged(0)
                            true
                        }

                        Key.DirectionRight -> {
                            if (canStop) onSelectedActionChanged(1)
                            true
                        }

                        Key.DirectionDown -> {
                            bodyFocusRequester.requestFocus()
                            true
                        }

                        Key.DirectionCenter, Key.Enter -> {
                            // Toggles playback, so a held OK must not re-fire it.
                            if (!isInitialPress(event.nativeKeyEvent.repeatCount)) {
                                return@onPreviewKeyEvent true
                            }
                            if (selectedAction == 0 && canToggle) onToggle()
                            if (selectedAction == 1 && canStop) onStop()
                            true
                        }

                        else -> false
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            SpeechControl(
                text = playLabel,
                selected = focused && selectedAction == 0,
                enabled = canToggle,
                modifier = Modifier.weight(1f),
                onClick = onToggle,
            )
            SpeechControl(
                text = stringResource(R.string.reader_speech_stop),
                selected = focused && selectedAction == 1,
                enabled = canStop,
                modifier = Modifier.weight(1f),
                onClick = onStop,
            )
        }
        status?.let { message ->
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = if (unavailable) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            )
        }
    }
}

@Composable
private fun SpeechControl(
    text: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        color = if (enabled) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        modifier = modifier
            .background(
                color = if (selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
                shape = shape,
            )
            .border(
                width = 2.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = shape,
            )
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { this.selected = selected }
            .padding(horizontal = 8.dp, vertical = 8.dp),
    )
}

@Composable
private fun ArticleHtmlText(
    html: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    color: Color = Color.Unspecified,
) {
    val text = remember(html) {
        runCatching { AnnotatedString.fromHtml(html) }.getOrElse { AnnotatedString(html) }
    }
    Text(text = text, style = style, color = color, modifier = modifier)
}

private fun htmlToText(html: String): String =
    runCatching { AnnotatedString.fromHtml(html).text }.getOrElse { html }

internal fun readerBodyStyle(base: TextStyle, size: ReaderTextSize): TextStyle = base.copy(
    fontSize = base.fontSize * size.scale,
    lineHeight = base.lineHeight * size.scale,
)

private val SCROLL_STEP_DP = 120
