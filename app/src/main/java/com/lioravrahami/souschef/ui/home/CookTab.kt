package com.lioravrahami.souschef.ui.home

import androidx.compose.runtime.Composable
import com.lioravrahami.souschef.AppContainer

/** Mode 1: what are we cooking? Tapping a recipe starts it. */
@Composable
fun CookTab(
    app: AppContainer,
    onCook: (recipeId: String, experiment: Boolean) -> Unit,
    onResume: (trialId: String) -> Unit,
    onRate: (trialId: String) -> Unit,
    onNewRecipe: () -> Unit,
    bottomBar: @Composable () -> Unit,
) = Unit
