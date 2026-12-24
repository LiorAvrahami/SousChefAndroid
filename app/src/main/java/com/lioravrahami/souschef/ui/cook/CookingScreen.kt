package com.lioravrahami.souschef.ui.cook

import androidx.compose.runtime.Composable
import com.lioravrahami.souschef.AppContainer

/** The cooking session: one big page per thing to do. */
@Composable
fun CookingScreen(app: AppContainer, trialId: String, onRate: (trialId: String) -> Unit, onLeave: () -> Unit) = Unit
