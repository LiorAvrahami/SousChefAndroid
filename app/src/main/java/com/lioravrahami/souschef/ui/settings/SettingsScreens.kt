package com.lioravrahami.souschef.ui.settings

import androidx.compose.runtime.Composable
import com.lioravrahami.souschef.AppContainer

@Composable
fun SettingsScreen(app: AppContainer, onBack: () -> Unit, onClaude: () -> Unit, onTimerCheck: () -> Unit, onTrash: () -> Unit) = Unit

/** Connects the cook's own Claude. */
@Composable
fun ClaudeScreen(app: AppContainer, onBack: () -> Unit) = Unit

/** Is everything set so that timers will be heard? */
@Composable
fun TimerCheckScreen(app: AppContainer, onBack: () -> Unit) = Unit

@Composable
fun TrashScreen(app: AppContainer, onBack: () -> Unit) = Unit
