package com.lioravrahami.souschef.ui.workshop

import androidx.compose.runtime.Composable
import com.lioravrahami.souschef.AppContainer

/** Everything about one recipe: experiments and scores, what is tweaked, the recipe itself. */
@Composable
fun RecipeScreen(
    app: AppContainer,
    recipeId: String,
    onBack: () -> Unit,
    onEdit: (versionId: String?) -> Unit,
    onCook: (experiment: Boolean) -> Unit,
    onOpenRun: (trialId: String) -> Unit,
    onAddRun: () -> Unit,
    onConnectClaude: () -> Unit,
) = Unit
