package com.lioravrahami.souschef.ui.home

import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.model.RecipeSummary
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.session.RateReminder
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.ConfirmDialog
import com.lioravrahami.souschef.ui.components.Loading
import com.lioravrahami.souschef.ui.components.ScoreBadge
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.SousScreen
import com.lioravrahami.souschef.ui.components.ago
import com.lioravrahami.souschef.ui.components.rememberTimerFace
import com.lioravrahami.souschef.ui.theme.SousTheme
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** A cooking that is not over, or one whose timer still runs. */
data class OpenCooking(
    val trialId: String,
    val recipeName: String,
    /** Cooked, but not rated yet. While one of its timers runs, something is still in the oven. */
    val eaten: Boolean,
    /** The timer that ends (or ended) first, if any. */
    val timer: KitchenTimer?,
)

class CookTabViewModel(private val app: AppContainer) : ViewModel() {
    val recipes = app.repository.summaries.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val open = combine(app.repository.openTrials, app.repository.summaries, app.timers.timers) { trials, recipes, timers ->
        val names = recipes.associate { it.recipe.id to it.recipe.name }
        val open = trials.mapNotNull { t ->
            val timer = timers.firstOrNull { it.trialId == t.id }
            names[t.recipeId]?.let { name -> OpenCooking(t.id, name, eaten = t.finishedAt != null && timer == null, timer) }
        }
        open + timers.outliving(open)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The cooking is rated, thrown away or deleted, but something is still in the oven. */
    private fun List<KitchenTimer>.outliving(open: List<OpenCooking>): List<OpenCooking> =
        filter { timer -> timer.trialId.isNotEmpty() && open.none { it.trialId == timer.trialId } }
            .distinctBy { it.trialId }
            .map { OpenCooking(it.trialId, it.title, eaten = false, it) }

    fun skipRating(trialId: String) {
        viewModelScope.launch { app.sessions.skipRating(trialId) }
    }

    /** "Finish" was pressed too early. */
    fun goOnCooking(context: Context, trialId: String, then: () -> Unit) {
        viewModelScope.launch {
            app.sessions.goOnCooking(trialId)
            RateReminder.cancel(context.applicationContext, trialId)
            then()
        }
    }

    private var hasAddedSamples = false

    /** Once, however often it is tapped. */
    fun addSamples() {
        if (hasAddedSamples) return
        hasAddedSamples = true
        viewModelScope.launch {
            SampleRecipes.add(app.repository).forEach { recipe -> app.brain.run { afterEdit(recipe.id) } }
        }
    }
}

/** Mode 1: what are we cooking? Tapping a recipe starts it. */
@Composable
fun CookTab(
    app: AppContainer,
    onCook: (recipeId: String, experiment: Boolean) -> Unit,
    onResume: (trialId: String) -> Unit,
    onRate: (trialId: String) -> Unit,
    onNewRecipe: () -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    val vm: CookTabViewModel = viewModel(factory = viewModelFactory { initializer { CookTabViewModel(app) } })
    val recipes by vm.recipes.collectAsStateWithLifecycle()
    val open by vm.open.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var skip by remember { mutableStateOf<OpenCooking?>(null) }
    var showAllUnrated by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    SousScreen("What are we cooking?", bottomBar = bottomBar) { padding ->
        val all = recipes
        when {
            all == null -> Loading(Modifier.padding(padding))
            all.isEmpty() -> Column(Modifier.padding(padding).padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                open.forEach { cooking -> CookingNowCard(cooking, app.timers.clock, onClick = dropUnlessResumed { onResume(cooking.trialId) }) }
                NoRecipes(Modifier.weight(1f), onNewRecipe, vm::addSamples)
            }
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                val (eaten, cooking) = open.partition { it.eaten }
                items(cooking, key = { it.trialId }) { CookingNowCard(it, app.timers.clock, onClick = dropUnlessResumed { onResume(it.trialId) }) }
                // Only the last meal asks for its rating. A week of them would push the recipes off the screen.
                items(if (showAllUnrated) eaten else eaten.take(1), key = { it.trialId }) {
                    RateCard(
                        it,
                        onRate = dropUnlessResumed { onRate(it.trialId) },
                        onGoOn = dropUnlessResumed { vm.goOnCooking(context, it.trialId) { onResume(it.trialId) } },
                        onSkip = { skip = it },
                    )
                }
                if (eaten.size > 1 && !showAllUnrated) {
                    item(key = "unrated") {
                        TextButton({ showAllUnrated = true }, Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                            Text("${eaten.size - 1} more to rate", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                if (all.size >= 8 || query.isNotEmpty()) {
                    item(key = "search") { Search(query) { query = it } }
                }
                val found = all.matching(query)
                if (found.isEmpty()) item(key = "nothing") { NothingFound() }
                items(found, key = { it.recipe.id }) { summary ->
                    RecipeCard(
                        summary,
                        onCook = dropUnlessResumed { onCook(summary.recipe.id, false) },
                        onExperiment = dropUnlessResumed { onCook(summary.recipe.id, true) },
                    )
                }
            }
        }
    }

    skip?.let { cooking ->
        ConfirmDialog(
            title = "Skip the rating?",
            text = "Without a rating this cooking can't help to improve the ${cooking.recipeName}.",
            confirm = "Skip it",
            dismiss = "Keep it",
            onConfirm = {
                vm.skipRating(cooking.trialId)
                skip = null
            },
            onDismiss = { skip = null },
        )
    }
}

@Composable
internal fun NothingFound() {
    Text(
        "No recipe has that in its name.",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp),
    )
}

internal fun List<RecipeSummary>.matching(query: String): List<RecipeSummary> {
    val words = query.trim().split(' ').filter { it.isNotEmpty() }
    return filter { s -> words.all { s.recipe.name.contains(it, ignoreCase = true) } }
}

/** Big enough to hit without looking: the card cooks, the flask experiments. */
@Composable
private fun RecipeCard(summary: RecipeSummary, onCook: () -> Unit, onExperiment: () -> Unit) {
    SousCard(
        onClick = onCook,
        padding = PaddingValues(start = 24.dp, top = 16.dp, bottom = 16.dp, end = 16.dp),
        modifier = Modifier.testTag(TestTags.COOK_RECIPE),
    ) {
        Row(Modifier.heightIn(min = 88.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(summary.recipe.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (summary.bestScore != null) ScoreBadge(summary.bestScore)
                    Text(history(summary), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Surface(
                onClick = onExperiment,
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(width = 96.dp, height = 88.dp).testTag(TestTags.COOK_EXPERIMENT),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    Icon(SousIcons.Flask, contentDescription = null, modifier = Modifier.size(40.dp))
                    Text("Experiment", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

private fun history(summary: RecipeSummary): String {
    val last = summary.lastCookedAt ?: return "never cooked"
    val times = if (summary.runCount == 1) "1 run" else "${summary.runCount} runs"
    return "$times · ${ago(last)}"
}

@Composable
private fun CookingNowCard(cooking: OpenCooking, clock: TimerClock, onClick: () -> Unit) {
    val face = cooking.timer?.let { rememberTimerFace(it, clock) }
    val ringing = face?.done == true
    SousCard(
        color = if (ringing) SousTheme.accents.timerContainer else MaterialTheme.colorScheme.primaryContainer,
        onClick = onClick,
        padding = PaddingValues(24.dp),
    ) {
        Text("Cooking now", style = MaterialTheme.typography.titleSmall)
        Text(cooking.recipeName, style = MaterialTheme.typography.headlineMedium)
        if (cooking.timer != null && face != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(SousIcons.Timer, contentDescription = null, modifier = Modifier.size(32.dp))
                Text(
                    if (ringing) "${cooking.timer.label} is done!" else "${cooking.timer.label} · ${AmountFormatter.clock(face.left)}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun RateCard(cooking: OpenCooking, onRate: () -> Unit, onGoOn: () -> Unit, onSkip: () -> Unit) {
    SousCard(color = MaterialTheme.colorScheme.secondaryContainer) {
        Text("How was the ${cooking.recipeName}?", style = MaterialTheme.typography.headlineSmall)
        BigButton("Rate it", onRate)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            TextButton(onGoOn, Modifier.heightIn(min = 56.dp)) { Text("Still cooking", style = MaterialTheme.typography.titleMedium) }
            TextButton(onSkip, Modifier.heightIn(min = 56.dp)) { Text("Skip", style = MaterialTheme.typography.titleMedium) }
        }
    }
}

@Composable
internal fun Search(query: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = query,
        onValueChange = onChange,
        singleLine = true,
        textStyle = MaterialTheme.typography.titleMedium,
        shape = MaterialTheme.shapes.large,
        placeholder = { Text("Find a recipe", style = MaterialTheme.typography.titleMedium) },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        trailingIcon = {
            if (query.isNotEmpty()) IconButton({ onChange("") }) { Icon(Icons.Default.Clear, contentDescription = "Clear") }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun NoRecipes(modifier: Modifier, onNewRecipe: () -> Unit, onSamples: () -> Unit) {
    Box(modifier.fillMaxSize().padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(vertical = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(SousIcons.Pot, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(96.dp))
            Text("Nothing on the menu yet", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Text(
                "Write down a recipe the way you would tell it to a friend. I'll walk you through it and keep the time.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            BigButton("Write your first recipe", onNewRecipe)
            BigButton("Try the two recipes of the first SousChef", onSamples, role = ButtonRole.QUIET)
        }
    }
}
