package com.crowleysimon.rss.ui.screens.search

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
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
import androidx.compose.ui.Modifier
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
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import com.crowleysimon.rss.R
import com.crowleysimon.rss.ui.components.ArticleRow
import com.crowleysimon.family.ui.components.DpadList
import com.crowleysimon.family.ui.components.EmptyState
import com.crowleysimon.family.ui.components.FocusableRow
import com.crowleysimon.family.ui.components.Hint
import com.crowleysimon.family.ui.components.HintBar
import com.crowleysimon.family.ui.components.ScreenHeader
import com.crowleysimon.family.ui.input.isInitialPress
import com.crowleysimon.family.ui.input.literalDigit
import com.crowleysimon.rss.ui.nav.AppController

@Composable
fun SearchScreen(
    controller: AppController,
    onOpenArticle: (String) -> Unit,
    onClose: () -> Unit,
    viewModel: SearchViewModel = hiltViewModel(),
) {
    val now by viewModel.now.collectAsStateWithLifecycle()
    val query by viewModel.query.collectAsStateWithLifecycle()
    val searchedQuery by viewModel.searchedQuery.collectAsStateWithLifecycle()
    val results by viewModel.results.collectAsStateWithLifecycle()
    var selected by rememberSaveable { mutableIntStateOf(0) }
    var queryFieldFocused by remember { mutableStateOf(false) }
    val fieldFocus = remember { FocusRequester() }
    val resultsFocus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        fieldFocus.requestFocus()
    }
    LaunchedEffect(results.size) {
        selected = selected.coerceIn(0, results.lastIndex.coerceAtLeast(0))
    }

    DisposableEffect(Unit) {
        onDispose { controller.hardwareShortcutsEnabled = true }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .onKeyEvent { event ->
                // Family §1: Up from the first list row reaches the control above the list
                // (the query field) instead of wrapping.
                if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionUp) {
                    fieldFocus.requestFocus()
                    true
                } else {
                    false
                }
            },
    ) {
        ScreenHeader(title = stringResource(R.string.title_search))
        FocusableRow(focused = queryFieldFocused) {
            BasicTextField(
                value = query,
                onValueChange = viewModel::setQuery,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { resultsFocus.requestFocus() }),
                decorationBox = { innerTextField ->
                    Box {
                        if (query.isEmpty()) {
                            Text(
                                text = stringResource(R.string.search_label),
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
                    .onFocusChanged { focusState ->
                        queryFieldFocused = focusState.isFocused
                        controller.hardwareShortcutsEnabled = !focusState.isFocused
                    }
                    .onPreviewKeyEvent { event ->
                        if (event.type == KeyEventType.KeyDown) {
                            // The T9 IME remaps keypad digits to letters before
                            // the field sees them, so the field types the digit
                            // itself and consumes the key. Read the live draft:
                            // the composed query can lag a fast key sequence.
                            // A held digit consumes without appending.
                            event.key.literalDigit()?.let { digit ->
                                if (isInitialPress(event.nativeKeyEvent.repeatCount)) {
                                    viewModel.setQuery(viewModel.query.value + digit)
                                }
                                return@onPreviewKeyEvent true
                            }
                            if (isInitialPress(event.nativeKeyEvent.repeatCount) &&
                                (event.key == Key.DirectionCenter || event.key == Key.Enter)
                            ) {
                                resultsFocus.requestFocus()
                                return@onPreviewKeyEvent true
                            }
                        }
                        // The results list is focusable even when it is empty, so Down
                        // always hands focus over: the IME drops and the keypad works
                        // again. Guarding on results.isNotEmpty() left a query that
                        // matched nothing with the field owning the IME and no way out.
                        if (event.type == KeyEventType.KeyDown && event.key == Key.DirectionDown) {
                            resultsFocus.requestFocus()
                            true
                        } else {
                            false
                        }
                    },
            )
        }
        Box(modifier = Modifier.weight(1f)) {
            DpadList(
                items = results,
                keyOf = { it.article.id },
                selectedIndex = selected,
                onSelectedIndexChange = { selected = it },
                onConfirm = { onOpenArticle(it.article.id) },
                modifier = Modifier.fillMaxSize(),
                focusRequester = resultsFocus,
                autoFocus = false,
                wrapUp = false,
            ) { item, focused ->
                ArticleRow(
                    item = item,
                    focused = focused,
                    now = now,
                    onClick = { onOpenArticle(item.article.id) },
                )
            }
            if (searchedQuery.isNotBlank() && query.isNotBlank() && results.isEmpty()) {
                EmptyState(
                    title = stringResource(R.string.search_no_results),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        HintBar(
            hints = if (queryFieldFocused) {
                // The IME owns OK and Back while the field has focus, so only
                // promise the key that works from here: Down drops the IME and
                // hands the keypad to the results.
                listOf(
                    Hint(
                        stringResource(R.string.hintkey_down),
                        stringResource(R.string.search_hint_results),
                        { resultsFocus.requestFocus() },
                    ),
                )
            } else {
                emptyList()
            },
        )
    }
}
