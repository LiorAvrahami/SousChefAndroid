package com.lioravrahami.souschef.ui.workshop

import androidx.compose.runtime.Composable
import com.lioravrahami.souschef.AppContainer

/** One run in detail, editable; or, with [trialId] null, a form for a cooking from memory. */
@Composable
fun RunScreen(app: AppContainer, recipeId: String, trialId: String?, onBack: () -> Unit) = Unit
