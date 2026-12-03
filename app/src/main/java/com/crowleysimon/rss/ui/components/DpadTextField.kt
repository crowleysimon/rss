package com.crowleysimon.rss.ui.components

import com.crowleysimon.family.ui.input.isInitialPress
import com.crowleysimon.family.ui.input.literalDigit

import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction

/**
 * The one text-field configuration the keypad screens share.
 *
 * The F25's T9 IME remaps keypad digits to letters before the field sees them
 * ('9to5' arrived as 'Wtoj'), so the field types each literal digit itself and
 * consumes the key. A held digit consumes without appending. [onDigit] lets the
 * caller append to its live draft: the composed [value] can lag a fast key
 * sequence.
 *
 * While the IME owns OK, the screen's key handlers never see it, so the Done
 * action must run [onDone] -- the same commit the hardware keys use.
 */
@Composable
fun DpadTextField(
    value: String,
    onValueChange: (String) -> Unit,
    onDone: () -> Unit,
    onDigit: (Char) -> Unit,
    modifier: Modifier = Modifier,
    onPreviewKey: (KeyEvent) -> Boolean = { false },
) {
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.bodyLarge.copy(
            color = MaterialTheme.colorScheme.onSurface,
        ),
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier.onPreviewKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            event.key.literalDigit()?.let { digit ->
                if (isInitialPress(event.nativeKeyEvent.repeatCount)) {
                    onDigit(digit)
                }
                return@onPreviewKeyEvent true
            }
            onPreviewKey(event)
        },
    )
}
