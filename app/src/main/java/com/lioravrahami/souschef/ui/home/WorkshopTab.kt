package com.lioravrahami.souschef.ui.home

import androidx.compose.runtime.Composable
import com.lioravrahami.souschef.AppContainer

/** Mode 2: write recipes and see how the experiments are going. */
@Composable
fun WorkshopTab(
    app: AppContainer,
    onOpen: (recipeId: String) -> Unit,
    onNewRecipe: () -> Unit,
    onSettings: () -> Unit,
    bottomBar: @Composable () -> Unit,
) = Unit
