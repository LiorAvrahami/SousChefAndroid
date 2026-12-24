package com.lioravrahami.souschef.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.ui.components.SousCard

/** A big row that leads to another page; [status] says at a glance how things are there, otherwise an arrow points the way. */
@Composable
internal fun LinkCard(
    icon: ImageVector,
    title: String,
    detail: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.surfaceContainerLow,
    status: @Composable () -> Unit = {
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(36.dp))
    },
) {
    SousCard(modifier, color, onClick, PaddingValues(horizontal = 20.dp, vertical = 16.dp)) {
        Row(
            Modifier.heightIn(min = 64.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(36.dp))
            TitleAndDetail(title, detail, Modifier.weight(1f))
            status()
        }
    }
}

@Composable
internal fun TitleAndDetail(title: String, detail: String, modifier: Modifier = Modifier) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = LocalContentColor.current.copy(alpha = 0.8f))
    }
}

/** A few short answers side by side, one of them chosen: a big [first] line and a small [second] one. */
@Composable
internal fun <T> Segments(
    answers: List<T>,
    isChosen: (T) -> Boolean,
    first: (T) -> String,
    second: (T) -> String,
    onChoose: (T) -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(shape = MaterialTheme.shapes.large, color = scheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            answers.forEach { answer ->
                val chosen = isChosen(answer)
                Surface(
                    selected = chosen,
                    onClick = { onChoose(answer) },
                    shape = MaterialTheme.shapes.medium,
                    color = if (chosen) scheme.primary else Color.Transparent,
                    contentColor = if (chosen) scheme.onPrimary else scheme.onSurface,
                    modifier = Modifier.weight(1f),
                ) {
                    Column(
                        Modifier.heightIn(min = 76.dp).padding(vertical = 6.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(first(answer), style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, maxLines = 1)
                        Text(second(answer), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** One of several answers below each other, each with a line that says what it means. */
@Composable
internal fun OptionRow(title: String, detail: String, chosen: Boolean, onChoose: () -> Unit, chosenColor: Color, onChosenColor: Color) {
    Surface(
        selected = chosen,
        onClick = onChoose,
        shape = MaterialTheme.shapes.medium,
        color = if (chosen) chosenColor else Color.Transparent,
        contentColor = if (chosen) onChosenColor else MaterialTheme.colorScheme.onSurface,
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(start = 12.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            RadioButton(
                chosen, onClick = null, modifier = Modifier.size(32.dp).scale(1.3f),
                colors = RadioButtonDefaults.colors(selectedColor = LocalContentColor.current),
            )
            TitleAndDetail(title, detail)
        }
    }
}

/** On or off; the whole row can be pressed. */
@Composable
internal fun SwitchRow(title: String, detail: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Surface(checked = on, onCheckedChange = onChange, color = Color.Transparent, shape = MaterialTheme.shapes.medium) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 76.dp).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            TitleAndDetail(title, detail, Modifier.weight(1f))
            Switch(on, onCheckedChange = null, modifier = Modifier.padding(end = 8.dp).scale(1.25f))
        }
    }
}

/** Something to read and to put away. */
@Composable
internal fun MessageDialog(title: String, text: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = { Text(text, style = MaterialTheme.typography.bodyLarge) },
        confirmButton = {
            TextButton(onDismiss, Modifier.heightIn(min = 60.dp)) { Text("OK", style = MaterialTheme.typography.titleMedium) }
        },
    )
}
