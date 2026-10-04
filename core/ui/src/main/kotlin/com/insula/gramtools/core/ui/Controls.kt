package com.insula.gramtools.core.ui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import kotlin.math.roundToInt

/**
 * A compact numeric field. The value is applied when the user presses Done or leaves the field,
 * not on every keystroke, so each edit is one undo step.
 */
@Composable
fun NumberField(
    label: String,
    value: Float,
    onCommit: (Float) -> Unit,
    modifier: Modifier = Modifier,
    decimals: Int = 0,
) {
    fun format(v: Float) = if (decimals == 0) v.roundToInt().toString() else "%.${decimals}f".format(v)
    var text by remember(value) { mutableStateOf(format(value)) }
    fun commit() {
        val parsed = text.replace(',', '.').toFloatOrNull()
        if (parsed != null && parsed != value) onCommit(parsed) else text = format(value)
    }
    OutlinedTextField(
        value = text,
        onValueChange = { new -> text = new.filter { it.isDigit() || it == '-' || it == '.' || it == ',' }.take(8) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = modifier.onFocusChanged { if (!it.isFocused) commit() },
    )
}
