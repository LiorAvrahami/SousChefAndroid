package com.lioravrahami.souschef.ui.workshop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.ui.components.ScoreBadge
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.ago
import com.lioravrahami.souschef.ui.rate.isolated
import com.lioravrahami.souschef.ui.rate.unbroken
import com.lioravrahami.souschef.ui.rate.withNamesIsolated

/** One cooking: when, how good, what was different, what the cook said. Tap for everything else. */
@Composable
internal fun RunCard(run: NotebookEntry.Run, onOpen: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    SousCard(modifier, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ScoreBadge(run.score, Modifier.alpha(if (run.doubt == null) 1f else 0.5f))
            Column(Modifier.weight(1f)) {
                Text(day(run.at), style = MaterialTheme.typography.titleMedium)
                Text(ago(run.at), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            if (run.isExperiment) Icon(SousIcons.Flask, "Experiment", Modifier.size(32.dp), tint = scheme.tertiary)
        }
        run.doubt?.let { Text(it, style = MaterialTheme.typography.titleSmall) }
        WhatWasDifferent(run)
        if (run.comment.isNotEmpty()) {
            Text(
                "“${run.comment}”",
                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                maxLines = 5,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (run.tastes.isNotEmpty()) Tastes(run.tastes)
    }
}

@Composable
private fun WhatWasDifferent(run: NotebookEntry.Run) {
    val style = MaterialTheme.typography.bodyMedium
    val quiet = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        run.version?.let { Text("Cooked as “${it.isolated()}”", style = style) }
        run.differences?.take(MOST_DIFFERENCES)?.forEach { Text(it.inWords(), style = style) }
        val more = (run.differences?.size ?: 0) - MOST_DIFFERENCES
        when {
            more > 0 -> Text(if (more == 1) "and one more change" else "and $more more changes", style = style, color = quiet)
            run.version == null && run.differences?.isEmpty() == true -> Text("Just like your recipe today", style = style, color = quiet)
        }
    }
}

/** More than this is no longer read; the page of the run has them all. */
private const val MOST_DIFFERENCES = 3

/** "Water: 400 g instead of 440 g", which is what today's recipe says. */
private fun Changes.Change.inWords() = buildAnnotatedString {
    append(name.replaceFirstChar { it.uppercase() }.isolated())
    append(": ")
    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(toText.unbroken()) }
    append(" instead of ${fromText.unbroken()}")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Tastes(tastes: List<Taste>) {
    FlowRow(
        Modifier.padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        tastes.forEach { taste ->
            Surface(shape = MaterialTheme.shapes.small, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                Row(
                    Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (taste.readByChef) Icon(SousIcons.Sparkle, "Read in your comment", Modifier.size(18.dp))
                    Text(taste.text, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}

/** Something that was noticed or decided, and the way back. */
@Composable
internal fun NoteRow(note: NotebookEntry.Note, onUndo: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        if (note.introduced) Icon(note.icon, contentDescription = null, Modifier.size(28.dp), tint = scheme.primary)
        Column(Modifier.weight(1f).padding(start = if (note.introduced) 0.dp else 42.dp)) {
            if (note.introduced) {
                Text("${note.by.inWords} · ${day(note.at)}", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
            }
            Text(
                note.text.withNamesIsolated(),
                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                color = if (note.undone) scheme.onSurfaceVariant else scheme.onSurface,
                textDecoration = if (note.undone) TextDecoration.LineThrough else null,
                modifier = Modifier.fillMaxWidth(),
            )
            when {
                note.undone -> Text("Taken back", style = MaterialTheme.typography.labelMedium, color = scheme.onSurfaceVariant)
                // Its text lines up with the note, not its invisible edge.
                note.canUndo -> QuietLink("Undo", onUndo, Modifier.offset(x = (-12).dp))
            }
        }
    }
}

private val DecidedBy.inWords: String
    get() = when (this) {
        DecidedBy.COOK -> "You"
        DecidedBy.CHEF -> "Sous Chef"
        DecidedBy.APP -> "The app"
    }

private val NotebookEntry.Note.icon: ImageVector
    get() = when (by) {
        DecidedBy.COOK -> Icons.Default.Person
        DecidedBy.CHEF -> SousIcons.Sparkle
        DecidedBy.APP -> if (isNewBest) SousIcons.Trophy else Icons.Default.Info
    }
