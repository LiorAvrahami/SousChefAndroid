package com.lioravrahami.souschef.ui.editor

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextDirection

/**
 * Text that can be written on right where it stands, without a frame. Hebrew runs from right to left by itself.
 *
 * The field keeps what is typed to itself, so that the keyboard never has to wait for anything, and reports it with [onText].
 * [text] is therefore read only when the field appears, or when [resetKey] changes.
 */
@Composable
internal fun WritingField(
    text: String,
    onText: (String) -> Unit,
    placeholder: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    resetKey: Any? = null,
    /** Where the cursor is at first; a long text shows the lines around it. */
    startsAtEnd: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = Int.MAX_VALUE,
    /** What the Enter key does; null = it starts a new line. */
    onEnter: (() -> Unit)? = null,
    /** Several lines were pasted at once although Enter does something else here. */
    onPasteLines: (String) -> Unit = {},
) {
    var field by remember(resetKey) { mutableStateOf(TextFieldValue(text, TextRange(if (startsAtEnd) text.length else 0))) }
    fun accept(new: TextFieldValue) {
        val isOther = new.text != field.text
        field = new
        if (isOther) onText(new.text)
    }

    val color = LocalContentColor.current
    val written = style.copy(color = color, textDirection = TextDirection.Content)
    BasicTextField(
        value = field,
        onValueChange = { new ->
            val added = if (onEnter == null) "" else added(field.text, new.text)
            when {
                '\n' in added.trim() -> onPasteLines(added.trim())
                '\n' in added -> {
                    // Some keyboards write the Enter key into the text, often together with the word they have just corrected.
                    accept(new.withoutLineBreaks())
                    if (added.endsWith('\n')) onEnter?.invoke()
                }
                else -> accept(new)
            }
        },
        textStyle = written,
        minLines = minLines,
        maxLines = maxLines,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        visualTransformation = AmountsInOrder,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.Sentences,
            imeAction = if (onEnter == null) ImeAction.Default else ImeAction.Next,
        ),
        keyboardActions = KeyboardActions(onNext = { onEnter?.invoke() }),
        decorationBox = { content ->
            // As wide as the card, or else short Hebrew lines would stick to the left.
            Box(Modifier.fillMaxWidth(), propagateMinConstraints = true) {
                if (field.text.isEmpty()) Text(placeholder, style = style, color = color.copy(alpha = 0.62f))
                content()
            }
        },
        modifier = modifier.fillMaxWidth(),
    )
}

private fun TextFieldValue.withoutLineBreaks(): TextFieldValue {
    val cursor = text.take(selection.end).count { it != '\n' }
    return TextFieldValue(text.replace("\n", ""), TextRange(cursor))
}

/** What was put in between when [old] became [new]. */
private fun added(old: String, new: String): String {
    val start = old.commonPrefixWith(new).length
    val end = old.substring(start).commonSuffixWith(new.substring(start)).length
    return new.substring(start, new.length - end)
}
