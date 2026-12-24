package com.lioravrahami.souschef.ui.cook

import androidx.compose.runtime.Composable
import com.lioravrahami.souschef.AppContainer

/** The first page of every cooking: what to get out of the cupboard, how much of it, normal or experiment. */
@Composable
fun GetReadyScreen(
    app: AppContainer,
    recipeId: String,
    experiment: Boolean,
    onStarted: (trialId: String) -> Unit,
    onEditRecipe: (recipeId: String) -> Unit,
    onBack: () -> Unit,
) = Unit
