package com.lioravrahami.souschef.ui.rate

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.ChangeRow
import com.lioravrahami.souschef.ui.components.ExperimentCard
import com.lioravrahami.souschef.ui.components.ScoreBadge
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.SousScreen
import com.lioravrahami.souschef.ui.components.ago
import com.lioravrahami.souschef.ui.theme.SousTheme

/** What the rating has led to. Nobody has to wait for it: everything here can also be found with the recipe later. */
@Composable
internal fun RateResultPage(result: RateResult, onUndo: (noteId: String) -> Unit, onOpenRecipe: () -> Unit, onDone: () -> Unit) {
    SousScreen(
        title = result.recipeName,
        onBack = onDone,
        bottomBar = { BigButton("Done", onDone, Modifier.navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 24.dp)
                .animateContentSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Saved(result)
            result.improvement?.let { ImprovementCard(it, onUndo) }
            NextCard(result.next)
            result.chef?.let { ChefCard(it, onUndo) }
            BigButton("See all experiments", onOpenRecipe, role = ButtonRole.QUIET)
        }
    }
}

@Composable
private fun Saved(result: RateResult) {
    Column(Modifier.padding(horizontal = 4.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 72.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(Icons.Default.Check, contentDescription = null, tint = SousTheme.accents.good, modifier = Modifier.size(48.dp))
            Text("Saved", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
            ScoreBadge(result.score, large = true)
        }
        if (result.isExperiment && result.improvement == null && result.next != null) Plain("Your recipe stays as it is.")
    }
}

@Composable
private fun ImprovementCard(news: Improvement, onUndo: (noteId: String) -> Unit) = SousCard {
    if (news.undone) {
        Text("Taken back. Your recipe is what it was before.", style = MaterialTheme.typography.titleMedium)
        return@SousCard
    }
    CardTitle(SousIcons.Trophy, if (news.earlierRun == null) "New best!" else "New best: your run ${ago(news.earlierRun)}", SousTheme.accents.good)
    val other = news.otherVersion?.isolated()
    Text(
        when {
            other == null -> "Your recipe now has:"
            news.changes.isEmpty() -> "“$other” is your recipe now."
            else -> "“$other” is your recipe now, with:"
        },
        style = MaterialTheme.typography.bodyLarge,
    )
    news.changes.forEach { ChangeRow(it) }
    if (news.canUndo) BigButton("Undo", { onUndo(news.noteId) }, Modifier.padding(top = 8.dp), role = ButtonRole.QUIET)
}

@Composable
private fun NextCard(next: NextExperiment?) {
    if (next == null) {
        SousCard(color = MaterialTheme.colorScheme.tertiaryContainer) { Busy("Thinking about the next experiment …") }
        return
    }
    when (next.plan.kind) {
        PlanKind.EXPERIMENT, PlanKind.REQUESTED -> ExperimentCard("Next experiment", next.plan, next.changes) {
            next.otherVersion?.let { Text("Another way to cook it: “${it.isolated()}”", style = MaterialTheme.typography.titleMedium) }
        }
        PlanKind.BASELINE, PlanKind.NOTHING_TO_TRY -> SousCard {
            Text("Next time", style = MaterialTheme.typography.headlineSmall)
            Text(next.plan.why, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
private fun ChefCard(news: ChefNews, onUndo: (noteId: String) -> Unit) {
    val browser = LocalUriHandler.current
    SousCard {
        when (news) {
            ChefNews.NotConnected -> {
                CardTitle(SousIcons.Sparkle, "Comment saved")
                Plain("Connect Claude in the settings, and Sous Chef will read it.")
            }
            ChefNews.Waiting -> Busy("Sous Chef will have a look at it …")
            is ChefNews.Reading -> {
                Busy(if (news.hasComment) "Sous Chef is reading your comment …" else "Sous Chef is looking at your rating …")
                Plain("This can take a few minutes. You don't have to wait, the answer will be with your recipe.")
                news.watchUrl?.let { url -> Quiet("Watch") { runCatching { browser.openUri(url) } } }
            }
            is ChefNews.Unreachable -> {
                CardTitle(SousIcons.Sparkle, "Sous Chef")
                Plain(news.why)
                news.watchUrl?.let { url -> Quiet("See what Claude did") { runCatching { browser.openUri(url) } } }
            }
            is ChefNews.Answered -> {
                CardTitle(SousIcons.Sparkle, "Sous Chef")
                if (news.notes.isEmpty()) Plain("I have read it. Nothing to change for now.")
                news.notes.sortedBy { it.change != null }.forEach { note ->
                    Note(note, onUndo.takeIf { note.change != null && !note.undone && note.id !in news.settled })
                }
            }
        }
    }
}

/** Something Sous Chef has said or changed. [onUndo] is null when there is nothing to take back. */
@Composable
private fun Note(note: LabNote, onUndo: ((noteId: String) -> Unit)?) {
    Text(
        note.text.withNamesIsolated(),
        style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
        textDecoration = if (note.undone) TextDecoration.LineThrough else null,
        color = if (note.undone) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(top = 4.dp),
    )
    if (onUndo != null) Quiet("Undo") { onUndo(note.id) }
}

@Composable
private fun CardTitle(icon: ImageVector, text: String, color: Color = LocalContentColor.current) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(32.dp))
        Text(text, style = MaterialTheme.typography.headlineSmall, color = color)
    }
}

@Composable
private fun Busy(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        CircularProgressIndicator(Modifier.size(32.dp), color = MaterialTheme.colorScheme.tertiary)
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun Plain(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** For something that is rarely needed: no more than a word, but as easy to hit as everything else. */
@Composable
private fun Quiet(text: String, onClick: () -> Unit) {
    Box(
        Modifier.clip(MaterialTheme.shapes.small).clickable(role = Role.Button, onClick = onClick).heightIn(min = 64.dp).widthIn(min = 96.dp),
        contentAlignment = Alignment.CenterStart,
    ) { Text(text, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary) }
}
