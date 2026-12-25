package com.lioravrahami.souschef.ui.rate

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.dropUnlessResumed
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.ui.components.BigButton
import com.lioravrahami.souschef.ui.components.ButtonRole
import com.lioravrahami.souschef.ui.components.ConfirmDialog
import com.lioravrahami.souschef.ui.components.Loading
import com.lioravrahami.souschef.ui.components.MessagePage
import com.lioravrahami.souschef.ui.components.SousScreen

/** How was it? First the questions, then, on the same page, what follows from the answers. */
@Composable
fun RateScreen(app: AppContainer, trialId: String, onDone: () -> Unit, onOpenRecipe: (recipeId: String) -> Unit) {
    val vm: RateViewModel = viewModel(
        key = trialId,
        factory = viewModelFactory { initializer { RateViewModel(app, trialId, createSavedStateHandle()) } },
    )
    val state by vm.state.collectAsStateWithLifecycle()
    val timers by app.timers.timers.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val done = dropUnlessResumed { onDone() }

    when (val s = state) {
        RateState.Loading -> Loading()
        RateState.Gone ->
            if (vm.thrownAway) Loading() else MessagePage("All done", "This cooking is over, there is nothing to rate.", button = "Back", onClick = done)
        is RateState.Rating -> vm.answers.draft?.let { draft ->
            RatingPage(
                form = s.form,
                draft = draft,
                canSave = draft.score != null && !vm.busy,
                answers = vm.answers,
                onSave = { vm.save(context) },
                onNotNow = done,
                onThrowAway = { vm.throwAway(context, onDone) },
                timerRuns = timers.any { it.trialId == trialId && it.state == TimerState.RUNNING },
            )
        }
        is RateState.Saved -> RateResultPage(
            result = s.result,
            onUndo = { noteId -> vm.undo(s.result.recipeId, noteId) },
            onOpenRecipe = dropUnlessResumed { onOpenRecipe(s.result.recipeId) },
            onDone = done,
        )
    }
}

/** The score first; whoever has only ten seconds slides, saves and is done. */
@Composable
internal fun RatingPage(
    form: RunForm,
    draft: RunDraft,
    canSave: Boolean,
    answers: RunFormActions,
    onSave: () -> Unit,
    onNotNow: () -> Unit,
    onThrowAway: () -> Unit,
    timerRuns: Boolean = false,
) {
    var askThrowAway by rememberSaveable { mutableStateOf(false) }
    SousScreen(form.recipeName, onBack = onNotNow, bottomBar = { SaveBar(canSave, onSave) }) { padding ->
        FormPage(padding) {
            ScoreInContext(draft.score, form.marks, answers::score) {
                if (form.changes.isNotEmpty()) ChangesStrip("This time", form.changes, form.isExperiment)
            }
            TasteQuestion(form.axes, draft.axes, form.readAxes, answers::taste)
            CommentQuestion(draft.comment, answers::comment)
            AmountsQuestion("I did something differently", "Another amount? A longer time? Correct it here.", form.amounts, form.scale, answers::amount)
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                BigButton("Not now", onNotNow, role = ButtonRole.QUIET)
                BigButton("Throw away this cooking", { askThrowAway = true }, role = ButtonRole.QUIET)
            }
        }
    }
    if (askThrowAway) {
        ConfirmDialog(
            title = "Throw away this cooking?",
            text = "It won't count, and nobody can learn from it." + if (timerRuns) " Its timer keeps running." else "",
            confirm = "Throw away",
            dismiss = "Keep it",
            danger = true,
            onConfirm = {
                askThrowAway = false
                onThrowAway()
            },
            onDismiss = { askThrowAway = false },
        )
    }
}
