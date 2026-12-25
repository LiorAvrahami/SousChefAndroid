package com.lioravrahami.souschef.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Settings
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
import androidx.compose.ui.platform.testTag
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
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.BigIconButton
import com.lioravrahami.souschef.ui.components.Loading
import com.lioravrahami.souschef.ui.components.ScoreBadge
import com.lioravrahami.souschef.ui.components.ScoreLine
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousIcons
import com.lioravrahami.souschef.ui.components.SousScreen
import com.lioravrahami.souschef.ui.workshop.history
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

class WorkshopTabViewModel(app: AppContainer) : ViewModel() {
    val recipes = app.repository.summaries.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Ids of the recipes Sous Chef is thinking about right now. */
    val thinking = app.repository.openErrands.map { errands -> errands.mapNotNullTo(HashSet<String>()) { it.recipeId }.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())
}

/** Mode 2: write recipes and see how the experiments are going. */
@Composable
fun WorkshopTab(
    app: AppContainer,
    onOpen: (recipeId: String) -> Unit,
    onNewRecipe: () -> Unit,
    onSettings: () -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    val vm: WorkshopTabViewModel = viewModel(factory = viewModelFactory { initializer { WorkshopTabViewModel(app) } })
    val recipes by vm.recipes.collectAsStateWithLifecycle()
    val thinking by vm.thinking.collectAsStateWithLifecycle()
    Workshop(recipes, thinking, onOpen, onNewRecipe, onSettings, bottomBar)
}

/** [recipes] is null until they are loaded. */
@Composable
internal fun Workshop(
    recipes: List<RecipeSummary>?,
    thinking: Set<String>,
    onOpen: (recipeId: String) -> Unit,
    onNewRecipe: () -> Unit,
    onSettings: () -> Unit,
    bottomBar: @Composable () -> Unit = {},
) {
    var query by rememberSaveable { mutableStateOf("") }
    SousScreen(
        title = "Workshop",
        actions = { BigIconButton(Icons.Default.Settings, "Settings", dropUnlessResumed(block = onSettings)) },
        bottomBar = bottomBar,
    ) { padding ->
        if (recipes == null) Loading(Modifier.padding(padding))
        else LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(key = "new") {
                BigButton("New recipe", dropUnlessResumed(block = onNewRecipe), Modifier.testTag(TestTags.NEW_RECIPE), icon = Icons.Default.Add)
            }
            if (recipes.isEmpty()) item(key = "empty") { EmptyWorkshop() }
            if (recipes.size >= 8 || query.isNotEmpty()) item(key = "search") { Search(query) { query = it } }
            val found = recipes.matching(query)
            if (found.isEmpty() && recipes.isNotEmpty()) item(key = "nothing") { NothingFound() }
            items(found, key = { it.recipe.id }) { summary ->
                WorkshopCard(summary, summary.recipe.id in thinking, onOpen = dropUnlessResumed { onOpen(summary.recipe.id) })
            }
        }
    }
}

/** How a recipe is doing, at a glance. */
@Composable
private fun WorkshopCard(summary: RecipeSummary, thinking: Boolean, onOpen: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    SousCard(onClick = onOpen, padding = PaddingValues(24.dp), modifier = Modifier.testTag(TestTags.WORKSHOP_RECIPE)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(summary.recipe.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(history(summary.runCount, summary.experimentCount), style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant)
            }
            if (summary.bestScore != null) ScoreBadge(summary.bestScore)
        }
        // The last weeks tell how it is going; years would only be a scribble.
        ScoreLine(summary.scores.takeLast(30), Modifier.fillMaxWidth().height(52.dp))
        if (thinking) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(SousIcons.Sparkle, contentDescription = null, tint = scheme.primary, modifier = Modifier.size(26.dp))
                Text("Sous Chef is thinking …", style = MaterialTheme.typography.titleSmall, color = scheme.primary)
            }
        }
    }
}

@Composable
private fun EmptyWorkshop() {
    Column(Modifier.padding(vertical = 40.dp), Arrangement.spacedBy(20.dp), Alignment.CenterHorizontally) {
        Icon(SousIcons.Flask, contentDescription = null, tint = MaterialTheme.colorScheme.tertiary, modifier = Modifier.size(96.dp))
        Text(
            "Your recipes will line up here, with all their experiments and scores.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}
