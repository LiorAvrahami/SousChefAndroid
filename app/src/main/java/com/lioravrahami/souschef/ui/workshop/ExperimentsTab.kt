package com.lioravrahami.souschef.ui.workshop

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.ExperimentCard
import com.lioravrahami.souschef.ui.components.SectionTitle
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.scoreText
import com.lioravrahami.souschef.ui.rate.NextExperiment
import com.lioravrahami.souschef.ui.rate.isolated

/** Everything the cook can do on the tab "Experiments". */
internal interface ExperimentsActions {
    fun openRun(trialId: String)

    /** Writes down a cooking from memory. */
    fun addRun()
    fun cook(experiment: Boolean)
    fun undo(noteId: String)
    fun thinkAgain()
    fun watch(url: String)

    /** Leads to the settings of Sous Chef's brain. */
    fun connectClaude()

    /** Does not want to be asked about Claude again. */
    fun hideClaudeOffer()
}

/** The edges of all three tabs. */
internal val TabPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 32.dp)

/** How it went, what comes next, and the notebook with everything that ever happened to this recipe. */
@Composable
internal fun ExperimentsTab(
    state: ExperimentsState,
    actions: ExperimentsActions,
    /** Leads to the tab where the cook decides what may change. */
    onTweaks: () -> Unit,
    list: LazyListState = rememberLazyListState(),
) {
    LazyColumn(Modifier.fillMaxSize(), list, contentPadding = TabPadding, verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item(key = "scores") { ScoreCard(state.runs, actions::openRun) }
        item(key = "next") { NextCard(state.next, actions, onTweaks) }
        item(key = "chef") { Chef(state.chef, actions) }
        if (state.notebook.isNotEmpty()) {
            item(key = "notebook") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    SectionTitle("Notebook")
                    BigButton("Add an earlier cooking", actions::addRun, role = ButtonRole.QUIET)
                }
            }
            items(state.notebook, key = { it.key }, contentType = { it::class }) { entry ->
                when (entry) {
                    is NotebookEntry.Run -> RunCard(entry, onOpen = { actions.openRun(entry.trialId) }, Modifier.animateItem())
                    is NotebookEntry.Note -> NoteRow(entry, onUndo = { actions.undo(entry.noteId) }, Modifier.animateItem())
                }
            }
        }
    }
}

@Composable
private fun NextCard(next: NextExperiment?, actions: ExperimentsActions, onTweaks: () -> Unit) {
    val teal = MaterialTheme.colorScheme.tertiaryContainer
    when (next?.plan?.kind) {
        null -> SousCard(color = teal) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                CircularProgressIndicator(Modifier.size(36.dp), color = MaterialTheme.colorScheme.tertiary)
                Text("Thinking about the next experiment …", style = MaterialTheme.typography.titleMedium)
            }
        }
        PlanKind.BASELINE -> SousCard(color = teal) {
            Text("First, your recipe as it is", style = MaterialTheme.typography.headlineSmall.balanced())
            Text(next.plan.why, style = MaterialTheme.typography.bodyLarge)
            BigButton("Cook it", { actions.cook(experiment = false) }, Modifier.padding(top = 8.dp), icon = SousIcons.Cook)
            BigButton("I know how it tastes", actions::addRun, role = ButtonRole.QUIET)
        }
        PlanKind.NOTHING_TO_TRY -> SousCard(color = teal) {
            Text("Nothing to try", style = MaterialTheme.typography.headlineSmall)
            Text(next.plan.why, style = MaterialTheme.typography.bodyLarge)
            BigButton("Choose what may change", onTweaks, Modifier.padding(top = 8.dp), role = ButtonRole.QUIET)
        }
        PlanKind.EXPERIMENT, PlanKind.REQUESTED -> ExperimentCard("Next experiment", next.plan, next.changes) {
            next.otherVersion?.let { Text("Another way to cook it: “${it.isolated()}”", style = MaterialTheme.typography.titleMedium) }
            next.plan.expected?.let { Text("I expect about ${scoreText(it)}", style = MaterialTheme.typography.titleMedium) }
            BigButton("Cook it", { actions.cook(experiment = true) }, Modifier.padding(top = 8.dp), ButtonRole.EXPERIMENT, SousIcons.Flask)
        }
    }
}

/** What Sous Chef is doing, or how to get one. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chef(chef: ChefState, actions: ExperimentsActions) {
    when {
        chef.thinking != null -> SousCard(color = MaterialTheme.colorScheme.secondaryContainer) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(SousIcons.Sparkle, contentDescription = null, Modifier.size(32.dp))
                Text(chef.thinking.text, style = MaterialTheme.typography.titleMedium.balanced())
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("This can take a few minutes.", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                chef.thinking.watchUrl?.let { url -> QuietLink("Watch", { actions.watch(url) }) }
            }
        }
        chef.connected -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BigButton("Ask Sous Chef to think again", actions::thinkAgain, role = ButtonRole.QUIET, icon = SousIcons.Sparkle)
            chef.problem?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error) }
            if (chef.watchUrl != null || chef.needsSettings) FlowRow {
                chef.watchUrl?.let { url -> QuietLink("See what Claude did", { actions.watch(url) }) }
                if (chef.needsSettings) QuietLink("Open the settings", actions::connectClaude)
            }
        }
        chef.offerClaude -> SousCard(color = MaterialTheme.colorScheme.secondaryContainer) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(SousIcons.Sparkle, contentDescription = null, Modifier.size(32.dp))
                Text("Connect Claude and Sous Chef will read your comments", style = MaterialTheme.typography.titleMedium.balanced())
            }
            BigButton("Connect Claude", actions::connectClaude, Modifier.padding(top = 8.dp))
            QuietLink("Not now", actions::hideClaudeOffer, Modifier.align(Alignment.CenterHorizontally))
        }
    }
}
