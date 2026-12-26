package com.quantithaca.psspotify

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** What a field shows after typing [digit]: it is added to a single digit, and otherwise starts a new number. */
fun typeDigit(shown: String, digit: Char, max: Int): String {
    val longer = shown + digit
    return if (longer.length <= 2 && longer.toInt() <= max) longer else digit.toString()
}

/** Hour and minute to type in. [hour] is always 0 to 23; without [is24Hour] it is shown with AM or PM. */
@Composable
fun TimeEntry(hour: Int, minute: Int, is24Hour: Boolean, onChange: (hour: Int, minute: Int) -> Unit) {
    val half = hour / 12 * 12 // 0 for AM, 12 for PM
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (is24Hour) {
            DigitField("Hour", hour, 23) { onChange(it, minute) }
        } else {
            DigitField("Hour", (hour + 11) % 12 + 1, 12) { onChange(it % 12 + half, minute) }
        }
        Text(":", fontSize = 48.sp)
        DigitField("Minute", minute, 59) { onChange(hour, it) }
        if (!is24Hour) {
            OutlinedButton(onClick = { onChange((hour + 12) % 24, minute) }) { Text(if (half == 0) "AM" else "PM") }
        }
    }
}

@Composable
private fun DigitField(label: String, value: Int, max: Int, onValue: (Int) -> Unit) {
    val focusManager = LocalFocusManager.current
    /** What was typed since the field was selected; null before that. */
    var typed by remember { mutableStateOf<String?>(null) }
    var focused by remember { mutableStateOf(false) }
    val shown = typed ?: value.toString().padStart(2, '0')
    val shape = RoundedCornerShape(12.dp)

    BasicTextField(
        // The cursor is invisible and always at the end, wherever the field is tapped
        value = TextFieldValue(shown, TextRange(shown.length)),
        onValueChange = { new ->
            if (new.text.length < shown.length) {
                typed = typed?.dropLast(1) ?: "" // when left empty, the old value stays
            } else {
                for (digit in new.text.removePrefix(shown).filter { it in '0'..'9' }) {
                    typed = typeDigit(typed ?: "", digit, max)
                }
            }
            typed?.toIntOrNull()?.let(onValue)
        },
        modifier = Modifier
            .size(104.dp, 80.dp)
            .onFocusChanged {
                focused = it.isFocused
                typed = null
            }
            .semantics { contentDescription = label },
        textStyle = TextStyle(color = Color.White, fontSize = 48.sp, textAlign = TextAlign.Center),
        cursorBrush = SolidColor(Color.Transparent),
        singleLine = true,
        // Not NumberPassword, which has fewer keys but makes password managers offer to fill it in
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
        decorationBox = { text ->
            val colors = MaterialTheme.colorScheme
            Box(
                Modifier
                    .background(if (focused) colors.primaryContainer else colors.surfaceVariant, shape)
                    .border(2.dp, if (focused) colors.primary else Color.Transparent, shape),
                contentAlignment = Alignment.Center,
            ) { text() }
        },
    )
}
