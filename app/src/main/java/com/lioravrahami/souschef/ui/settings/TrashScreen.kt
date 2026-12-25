package com.lioravrahami.souschef.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.ConfirmDialog
import com.lioravrahami.souschef.ui.components.Loading
import com.lioravrahami.souschef.ui.components.MessagePage
import com.lioravrahami.souschef.ui.components.SousCard
import com.lioravrahami.souschef.ui.components.SousScreen
import com.lioravrahami.souschef.ui.components.ago
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

internal data class TrashedRecipe(val id: String, val name: String, val deletedAt: Long, val runs: Int)

internal data class TrashState(
    val recipes: List<TrashedRecipe>,
    /** Name of the recipe that was brought back last. */
    val restored: String? = null,
)

internal class TrashViewModel(private val app: AppContainer) : ViewModel() {
    private val restored = MutableStateFlow<String?>(null)

    /** Null while loading. */
    val state: StateFlow<TrashState?> = combine(
        app.repository.trash.map { trash ->
            trash.map { TrashedRecipe(it.id, it.name, it.deletedAt ?: it.updatedAt, app.repository.details(it.id)?.doneTrials?.size ?: 0) }
        },
        restored,
        ::TrashState,
    ).flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    // All in the app's own scope: what the cook has decided happens, even if they leave at once.
    fun restore(recipe: TrashedRecipe) {
        app.scope.launch {
            app.repository.restore(recipe.id)
            restored.value = recipe.name
        }
    }

    fun deleteForever(recipes: List<TrashedRecipe>) {
        app.scope.launch { recipes.forEach { app.repository.deleteForever(it.id) } }
    }
}

@Composable
fun TrashScreen(app: AppContainer, onBack: () -> Unit) {
    val vm: TrashViewModel = viewModel(factory = viewModelFactory { initializer { TrashViewModel(app) } })
    val state by vm.state.collectAsStateWithLifecycle()
    TrashPage(state, onBack, vm::restore, vm::deleteForever)
}

@Composable
internal fun TrashPage(
    state: TrashState?,
    onBack: () -> Unit,
    onRestore: (TrashedRecipe) -> Unit,
    onDeleteForever: (List<TrashedRecipe>) -> Unit,
    today: LocalDate = LocalDate.now(),
) {
    /** What the cook is being asked about. */
    var doomed by remember { mutableStateOf(emptyList<TrashedRecipe>()) }
    SousScreen("Trash", onBack = onBack) { padding ->
        when {
            state == null -> Loading(Modifier.padding(padding))
            state.recipes.isEmpty() -> MessagePage(
                title = if (state.restored == null) "Nothing in here" else "${inQuotes(state.restored)} is back",
                text = if (state.restored == null) "Recipes you throw away wait here, in case you change your mind." else "You find it with your other recipes. The trash is empty now.",
                modifier = Modifier.padding(padding),
            )
            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (state.restored != null) item(key = "restored") { Hint("${inQuotes(state.restored)} is back with your other recipes.", good = true) }
                items(state.recipes, key = { it.id }) { recipe ->
                    TrashCard(recipe, today, onRestore = { onRestore(recipe) }, onDelete = { doomed = listOf(recipe) })
                }
                if (state.recipes.size > 1) {
                    item(key = "all") { BigButton("Empty the trash", { doomed = state.recipes }, role = ButtonRole.DANGER) }
                }
            }
        }
    }
    if (doomed.isNotEmpty()) {
        ConfirmDialog(
            title = if (doomed.size == 1) "Delete ${inQuotes(doomed.single().name)} for good?" else "Delete all ${doomed.size} recipes for good?",
            text = doomed.lossInWords(),
            confirm = "Delete",
            dismiss = "Keep",
            danger = true,
            onConfirm = {
                onDeleteForever(doomed)
                doomed = emptyList()
            },
            onDismiss = { doomed = emptyList() },
        )
    }
}

private fun List<TrashedRecipe>.lossInWords(): String {
    val runs = sumOf { it.runs }
    val what = if (size == 1) "The recipe" else "The recipes"
    return (if (runs > 0) "$what and ${counted(runs, "run")} with scores and comments will be gone. " else "$what will be gone. ") +
        "Nobody can bring that back."
}

@Composable
private fun TrashCard(recipe: TrashedRecipe, today: LocalDate, onRestore: () -> Unit, onDelete: () -> Unit) {
    SousCard {
        Text(
            recipe.name,
            style = MaterialTheme.typography.headlineSmall.copy(textDirection = TextDirection.Content),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            "Thrown away ${ago(recipe.deletedAt, today)}" + if (recipe.runs > 0) " · ${counted(recipe.runs, "run").replace(' ', '\u00A0')}" else "",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            BigButton("Bring it back", onRestore)
            BigButton("Delete for good", onDelete, role = ButtonRole.QUIET)
        }
    }
}
