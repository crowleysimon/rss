package com.crowleysimon.rss.ui.components

import com.crowleysimon.family.ui.input.isInitialPress

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.crowleysimon.rss.R

@Composable
fun FilterBar(
    stateLabel: String,
    sourceLabel: String,
    focusedField: Int?,
    onFocusedFieldChange: (Int?) -> Unit,
    onActivateField: (Int) -> Unit,
    onEnterList: () -> Unit,
    focusRequester: FocusRequester,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp),
    ) {
        // At the binding 200 dp width 'State: <value>' / 'Source: <value>'
        // cannot sit whole inside a half-width chip, so below ~220 dp the
        // chips drop the prefixes and show the bare values.
        val compactLabels = maxWidth < 220.dp
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester)
                .focusable()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown || focusedField == null) {
                        return@onPreviewKeyEvent false
                    }
                    when (event.key) {
                        Key.DirectionLeft -> {
                            onFocusedFieldChange(0)
                            true
                        }

                        Key.DirectionRight -> {
                            onFocusedFieldChange(1)
                            true
                        }

                        Key.DirectionUp, Key.DirectionDown -> {
                            onEnterList()
                            true
                        }

                        Key.DirectionCenter, Key.Enter -> {
                            // Activating a field cycles the state filter or opens the source
                            // picker, so this is an action: a held key must not repeat it, or
                            // one press pushes the picker once per repeat and the user has to
                            // walk back out of each one. The directions above are deliberately
                            // unguarded -- holding one must keep crossing fields.
                            if (!isInitialPress(event.nativeKeyEvent.repeatCount)) {
                                return@onPreviewKeyEvent true
                            }
                            onActivateField(focusedField)
                            true
                        }

                        else -> false
                    }
                },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            FilterField(
                label = if (compactLabels) stateLabel else stringResource(R.string.filter_state, stateLabel),
                focused = focusedField == 0,
                onClick = {
                    onFocusedFieldChange(0)
                    focusRequester.requestFocus()
                    onActivateField(0)
                },
                modifier = Modifier.weight(1f),
            )
            FilterField(
                label = if (compactLabels) sourceLabel else stringResource(R.string.filter_source, sourceLabel),
                focused = focusedField == 1,
                onClick = {
                    onFocusedFieldChange(1)
                    focusRequester.requestFocus()
                    onActivateField(1)
                },
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun FilterField(
    label: String,
    focused: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(999.dp)
    Text(
        text = label,
        style = MaterialTheme.typography.labelMedium,
        color = if (focused) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onSurfaceVariant
        },
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .background(
                color = if (focused) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                },
                shape = shape,
            )
            .border(
                width = 2.dp,
                color = if (focused) MaterialTheme.colorScheme.primary else Color.Transparent,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}
