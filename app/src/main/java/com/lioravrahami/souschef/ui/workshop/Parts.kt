package com.lioravrahami.souschef.ui.workshop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect

/** Big segments side by side, one of them chosen. Longer words get more room, and all of them shrink before one has to break. */
@Composable
internal fun <T> Segments(
    options: List<T>,
    chosen: T,
    onChoose: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    icon: (T) -> ImageVector? = { null },
) {
    val scheme = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    BoxWithConstraints(modifier) {
        val measurer = rememberTextMeasurer()
        val density = LocalDensity.current
        val words = options.map(label)
        val (style, widths) = remember(words, maxWidth, density, type) {
            val room = with(density) { (maxWidth - TrayEdge * 2 - TrayGap * (words.size - 1)).toPx() }
            val air = with(density) { 14.dp.toPx() }
            listOf(type.titleMedium, type.titleSmall, type.labelMedium, type.labelSmall)
                .map { style -> style to words.map { measurer.measure(it, style, softWrap = false).size.width + air } }
                .let { all -> all.firstOrNull { (_, widths) -> widths.sum() <= room } ?: all.last() }
        }
        Surface(shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerHigh) {
            Row(Modifier.fillMaxWidth().padding(TrayEdge).selectableGroup(), horizontalArrangement = Arrangement.spacedBy(TrayGap)) {
                options.forEachIndexed { i, option ->
                    val selected = option == chosen
                    Surface(
                        selected = selected,
                        onClick = { onChoose(option) },
                        shape = MaterialTheme.shapes.medium,
                        color = if (selected) scheme.primary else Color.Transparent,
                        contentColor = if (selected) scheme.onPrimary else scheme.onSurface,
                        modifier = Modifier.weight(widths[i]).heightIn(min = 68.dp).semantics { role = Role.Tab },
                    ) {
                        Column(
                            Modifier.padding(vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            icon(option)?.let { Icon(it, contentDescription = null, modifier = Modifier.size(28.dp)) }
                            Text(words[i], style = style, textAlign = TextAlign.Center, softWrap = false)
                        }
                    }
                }
            }
        }
    }
}

private val TrayEdge = 6.dp
private val TrayGap = 6.dp

/** For short texts of two or three lines: all about equally long, no lonely word at the end. */
internal fun TextStyle.balanced() = copy(lineBreak = LineBreak.Heading)

/** A small way out next to a big button, still easy to hit. */
@Composable
internal fun QuietLink(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    TextButton(onClick, modifier.heightIn(min = 56.dp)) { Text(text, style = MaterialTheme.typography.titleSmall) }
}

/**
 * A text that is kept without a save button: [onKeep] is called when the cook leaves the field, and also when the page or the app
 * is left in the middle of a sentence.
 */
@Composable
internal fun KeptTextField(label: String, text: String, placeholder: String, onKeep: (String) -> Unit, fieldModifier: Modifier = Modifier) {
    var typed by rememberSaveable { mutableStateOf(text) }
    // What is stored or on its way there, and the last text that came back.
    var kept by rememberSaveable { mutableStateOf(text) }
    var seen by rememberSaveable { mutableStateOf(text) }
    var focused by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keep by rememberUpdatedState {
        if (typed.trim() != kept.trim()) {
            kept = typed
            onKeep(typed.trim())
        }
    }
    LaunchedEffect(text) {
        if (text != seen) {
            seen = text
            // Changed somewhere else; but what is being typed right now goes first.
            if (text.trim() != kept.trim() && !focused) typed = text
            kept = text
        }
    }
    LifecycleStartEffect(Unit) { onStopOrDispose { keep() } }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = MaterialTheme.typography.headlineSmall)
        OutlinedTextField(
            value = typed,
            onValueChange = { typed = it },
            textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
            shape = MaterialTheme.shapes.large,
            minLines = 2,
            placeholder = { Text(placeholder, style = MaterialTheme.typography.bodyLarge) },
            // The keyboard's own button leaves the field: that is all the saving there is.
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            modifier = fieldModifier.fillMaxWidth().onFocusChanged {
                if (focused && !it.isFocused) keep()
                focused = it.isFocused
            },
        )
    }
}
