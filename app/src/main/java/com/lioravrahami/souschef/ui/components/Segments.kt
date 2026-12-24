package com.lioravrahami.souschef.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Big segments side by side, one of them chosen. Longer words get more room, and all of them shrink before one has to break. */
@Composable
fun <T> Segments(
    options: List<T>,
    chosen: T,
    onChoose: (T) -> Unit,
    label: (T) -> String,
    modifier: Modifier = Modifier,
    icon: (T) -> ImageVector? = { null },
    /** Of the chosen one, with the colour of its words. */
    colors: @Composable (T) -> Pair<Color, Color> = { MaterialTheme.colorScheme.primary to MaterialTheme.colorScheme.onPrimary },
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
                    val (color, onColor) = colors(option)
                    Surface(
                        selected = selected,
                        onClick = { onChoose(option) },
                        shape = MaterialTheme.shapes.medium,
                        color = if (selected) color else Color.Transparent,
                        contentColor = if (selected) onColor else scheme.onSurface,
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
