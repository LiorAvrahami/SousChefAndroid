package com.lioravrahami.souschef.ui.workshop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.core.recipe.AmountCard
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.ConfirmDialog
import com.lioravrahami.souschef.ui.components.ScoreBadge
import com.lioravrahami.souschef.ui.components.SectionTitle
import com.lioravrahami.souschef.ui.components.Segments
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.styled
import com.lioravrahami.souschef.ui.rate.isolated
import com.lioravrahami.souschef.ui.rate.unbroken
import com.lioravrahami.souschef.ui.theme.SousTheme

/** Everything the cook can do on the tab "Recipe". */
internal interface WrittenActions {
    fun cook(experiment: Boolean)

    /** Null: today's recipe. */
    fun edit(versionId: String?)
    fun useVersion(versionId: String)
    fun putAway(versionId: String, away: Boolean)
    fun keepNotes(text: String)
    fun shareText()
    fun shareFile()
    fun moveToTrash()
}

/** The recipe to read: its steps, its versions, notes, and what one can do with it. */
@Composable
internal fun WrittenTab(name: String, state: WrittenState, actions: WrittenActions, list: LazyListState = rememberLazyListState()) {
    var asFirstWritten by rememberSaveable { mutableStateOf(false) }
    var showPutAway by rememberSaveable { mutableStateOf(false) }
    var askTrash by rememberSaveable { mutableStateOf(false) }
    val (putAway, inUse) = state.versions.partition { it.archived && !it.isCurrent }

    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = TabPadding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(key = "steps") {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                if (state.steps.isEmpty()) {
                    NothingWritten(onWrite = { actions.edit(null) })
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        BigButton("Cook it", { actions.cook(experiment = false) }, Modifier.weight(1f), icon = SousIcons.Cook, tight = true)
                        BigButton("Edit", { actions.edit(null) }, Modifier.weight(1f), ButtonRole.QUIET, Icons.Default.Edit, tight = true)
                    }
                    if (state.original != null) {
                        Segments(listOf(false, true), asFirstWritten, { asFirstWritten = it }, { if (it) "As first written" else "Now" })
                    }
                    SousCard { Steps(state.original?.takeIf { asFirstWritten } ?: state.steps) }
                }
            }
        }
        if (state.versions.isNotEmpty()) {
            item(key = "versions") { SectionTitle("Versions") }
            items(if (showPutAway) inUse + putAway else inUse, key = { it.id }) { VersionCard(it, actions, Modifier.animateItem()) }
            if (putAway.isNotEmpty() && !showPutAway) {
                item(key = "put away") {
                    BigButton("Show what was put away", { showPutAway = true }, role = ButtonRole.QUIET)
                }
            }
        }
        item(key = "notes") {
            KeptTextField("Notes", state.notes, "e.g. from Grandma, enough for four", actions::keepNotes)
        }
        item(key = "share") { Share(actions) }
        item(key = "trash") {
            BigButton("Move to trash", { askTrash = true }, Modifier.padding(top = 16.dp), ButtonRole.QUIET, Icons.Default.Delete)
        }
    }

    if (askTrash) {
        ConfirmDialog(
            title = "Move to the trash?",
            text = "“${name.isolated()}” and all its runs. You can bring them back in the settings.",
            confirm = "Move to trash",
            dismiss = "Keep it",
            danger = true,
            onConfirm = {
                askTrash = false
                actions.moveToTrash()
            },
            onDismiss = { askTrash = false },
        )
    }
}

@Composable
private fun NothingWritten(onWrite: () -> Unit) {
    SousCard {
        Text("Nothing to cook yet", style = MaterialTheme.typography.headlineSmall)
        Text("This recipe has no steps.", style = MaterialTheme.typography.bodyLarge)
        BigButton("Write them down", onWrite)
    }
}

@Composable
private fun Steps(steps: List<WrittenStep>) {
    Column(Modifier.padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(22.dp)) {
        steps.forEachIndexed { i, step ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.size(34.dp), contentAlignment = Alignment.Center) {
                    if (step.isWait) Icon(SousIcons.Timer, contentDescription = null, Modifier.size(30.dp), tint = SousTheme.accents.timer)
                    else Text("${i + 1}", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.primary)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        step.text.styled(),
                        style = MaterialTheme.typography.titleMedium.copy(textDirection = TextDirection.Content),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    step.amounts.forEach { AmountLine(it) }
                }
            }
        }
    }
}

/** "water: **414 g** (1¾ cups)" */
@Composable
private fun AmountLine(card: AmountCard) {
    Text(
        buildAnnotatedString {
            append("${card.name}: ")
            // The amounts read from left to right, also behind a Hebrew name.
            append('\u2066')
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(card.view.primary.unbroken()) }
            card.view.secondary?.let { append(" (${it.unbroken()})") }
            append('\u2069')
        },
        style = MaterialTheme.typography.titleSmall.copy(textDirection = TextDirection.Content),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun VersionCard(version: VersionLine, actions: WrittenActions, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    SousCard(modifier, color = if (version.isCurrent) scheme.primaryContainer else scheme.surfaceContainerLow) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(version.name, style = MaterialTheme.typography.titleLarge)
                Text(history(version.runs, experiments = 0), style = MaterialTheme.typography.bodyMedium)
            }
            if (version.best != null) ScoreBadge(version.best)
        }
        when {
            version.isCurrent -> Text("This is your recipe.", style = MaterialTheme.typography.titleSmall)
            version.archived -> Text("Put away: experiments leave it alone.", style = MaterialTheme.typography.titleSmall)
        }
        if (version.note.isNotEmpty()) {
            Text(
                version.note,
                style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Content),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (!version.isCurrent) OtherVersion(version, actions)
    }
}

@Composable
private fun OtherVersion(version: VersionLine, actions: WrittenActions) {
    var open by rememberSaveable { mutableStateOf(false) }
    QuietLink(if (open) "Hide the steps" else "Show the steps", { open = !open }, Modifier.offset(x = (-12).dp))
    if (open) Steps(version.steps)
    Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        val half = Modifier.weight(1f).fillMaxHeight()
        BigButton("Use this", { actions.useVersion(version.id) }, half, tight = true)
        BigButton(
            if (version.archived) "Bring back" else "Put away",
            { actions.putAway(version.id, away = !version.archived) },
            half,
            ButtonRole.QUIET,
            tight = true,
        )
    }
}

@Composable
private fun Share(actions: WrittenActions) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        SectionTitle("Share")
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            BigButton("As text", actions::shareText, Modifier.weight(1f), ButtonRole.QUIET, tight = true)
            BigButton("As a file", actions::shareFile, Modifier.weight(1f), ButtonRole.QUIET, tight = true)
        }
        Text(
            "The file also holds all runs and scores, for Sous Chef on another phone.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
