package com.lioravrahami.souschef.ui.editor

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.ui.components.ConfirmDialog
import com.lioravrahami.souschef.ui.components.Loading
import com.lioravrahami.souschef.ui.components.MessagePage
import java.io.File

/** Writes a new recipe or edits one. */
@Composable
fun EditorScreen(app: AppContainer, recipeId: String?, versionId: String?, onSaved: (recipeId: String) -> Unit, onBack: () -> Unit) {
    val files = LocalContext.current.applicationContext.filesDir
    val vm: EditorViewModel = viewModel(
        factory = viewModelFactory { initializer { EditorViewModel(app, recipeId, versionId, DraftStore(File(files, "drafts"))) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    when (val s = state) {
        EditorState.Loading -> Loading()
        EditorState.Gone -> MessagePage("Hm.", "This recipe is no longer here.", button = "Back", onClick = onBack)
        is EditorState.Ready -> {
            EditorPages(s, vm)
            LaunchedEffect(s.outcome) {
                when (val outcome = s.outcome) {
                    null -> Unit
                    Outcome.Left -> onBack()
                    is Outcome.Saved -> onSaved(outcome.recipeId)
                }
            }
        }
    }
}

/** What the cook sees of [state]: the cards, or one of the pages that lie on top of them. */
@Composable
internal fun EditorPages(state: EditorState.Ready, actions: EditorActions) {
    // Kept here, so that the list is where it was after a visit to another page.
    val list = rememberLazyListState()
    BackHandler { if (state.page == Page.Writing) actions.leave() else actions.closePage() }
    when (val page = state.page) {
        Page.Writing -> WritingPage(state, list, actions)
        is Page.Dial -> DialPage(page.seconds, onBack = actions::closePage, onDone = actions::setTime)
        is Page.Paste -> PastePage(page, state.round, actions)
        is Page.Question -> QuestionPage(page.difference, onAnswer = actions::saveAs, onBack = actions::closePage)
    }
    if (state.farewell != null) {
        ConfirmDialog(
            title = if (state.isNew) "Throw away this recipe?" else "Throw away your changes?",
            text = "What you wrote is not saved yet.",
            confirm = "Throw away",
            dismiss = "Keep writing",
            danger = true,
            onConfirm = actions::throwAway,
            onDismiss = actions::keepWriting,
        )
    }
    if (state.hasFailed) {
        ConfirmDialog(
            title = "I could not save it",
            text = "Nothing is lost, everything you wrote is still here. Please try again.",
            confirm = "Try again",
            dismiss = "Not now",
            onConfirm = {
                actions.forgetFailure()
                actions.save()
            },
            onDismiss = actions::forgetFailure,
        )
    }
}
