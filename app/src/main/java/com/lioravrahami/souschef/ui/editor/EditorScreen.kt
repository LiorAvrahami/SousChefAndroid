package com.lioravrahami.souschef.ui.editor

import androidx.compose.runtime.Composable
import com.lioravrahami.souschef.AppContainer

/** Writes a new recipe or edits one. */
@Composable
fun EditorScreen(app: AppContainer, recipeId: String?, versionId: String?, onSaved: (recipeId: String) -> Unit, onBack: () -> Unit) = Unit
