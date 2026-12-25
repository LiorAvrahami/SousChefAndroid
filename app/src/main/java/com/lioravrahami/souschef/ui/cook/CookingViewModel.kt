package com.lioravrahami.souschef.ui.cook

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.CookPlanner
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.session.RateReminder
import com.lioravrahami.souschef.session.plannedValues
import com.lioravrahami.souschef.ui.components.plain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface CookingState {
    data object Loading : CookingState

    /** Rated, thrown away or deleted in the meantime. */
    data object Over : CookingState

    data class Ready(
        val recipeName: String,
        val isExperiment: Boolean,
        val pages: List<CookPage>,
        /** Pages whose wait is over. */
        val waited: Set<String>,
        /** How long the last batch of a wait has taken so far, in seconds, by page. */
        val timed: Map<String, Int>,
        /** Where the cook was when the session was last seen; [pages].size is the "enjoy" page. */
        val currentPage: Int,
    ) : CookingState
}

class CookingViewModel(private val app: AppContainer, private val trialId: String) : ViewModel() {
    val state: StateFlow<CookingState> = flow {
        val recipeId = app.repository.trial(trialId)?.recipeId
        if (recipeId == null) emit(CookingState.Over)
        else emitAll(combine(app.repository.observe(recipeId), app.formatter, ::describe))
    }.distinctUntilChanged().flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), CookingState.Loading)

    private fun describe(details: RecipeDetails?, formatter: AmountFormatter): CookingState {
        val trial = details?.trial(trialId)?.takeIf { it.status == TrialStatus.IN_PROGRESS } ?: return CookingState.Over
        val version = details.version(trial.versionId) ?: return CookingState.Over
        // The recipe may have been edited while cooking; numbers that no longer fit are worse than the written ones.
        val values = trial.plannedValues.takeIf { it.size == RecipeText.amounts(version.steps).size }
        val pages = CookPlanner.plan(version.steps, values, trial.scale, formatter).pages
        return CookingState.Ready(
            recipeName = details.recipe.name,
            isExperiment = trial.mode.isExperiment,
            pages = pages,
            waited = trial.extra.waited,
            timed = trial.extra.lastBatch,
            currentPage = trial.currentStep.coerceIn(0, pages.size),
        )
    }

    // The app's own scope: what happened in the kitchen is written down even when the screen closes right now.
    /** On the main thread, because the others may all be busy working out an experiment, and STOP must work at once. */
    private fun note(block: suspend () -> Unit) {
        app.scope.launch(Dispatchers.Main.immediate) { block() }
    }

    fun turnTo(page: Int) = note { app.sessions.turnTo(trialId, page) }

    /** [next] is what the cook does when the wait is over. [more]: that many seconds in addition to a wait that was over. */
    fun startWait(page: CookPage.Wait, next: String, more: Int?) {
        val name = (state.value as? CookingState.Ready)?.recipeName.orEmpty()
        app.sessions.startWait(trialId, name, page, next, more)
        note { app.sessions.forgetWait(trialId, page) }
    }

    fun endWait(page: CookPage.Wait) = note { app.sessions.endWait(trialId, page) }

    fun stopTimer(timerId: String) = note { app.sessions.stopTimer(timerId) }

    fun extend(timerId: String, seconds: Int) = app.timers.extend(timerId, seconds)

    fun toggleReadAloud() = app.settings.change { it.copy(readAloud = !it.readAloud) }

    /** The food is on the table. With [remind] the cook eats first and is asked for the rating later. */
    fun finish(context: Context, remind: Boolean, then: () -> Unit) = leaveAfter(then) {
        app.sessions.finish(trialId)
        if (remind) RateReminder.schedule(context.applicationContext, trialId)
    }

    fun throwAway(then: () -> Unit) = leaveAfter(then) { app.sessions.discard(trialId) }

    private fun leaveAfter(then: () -> Unit, block: suspend () -> Unit) {
        viewModelScope.launch {
            withContext(NonCancellable) { block() }
            then()
        }
    }
}

/** What the next page is about, in a few words: "Fluff it with a fork", "Bake, 25 min". */
internal fun List<CookPage>.inFewWords(index: Int): String = when (val page = getOrNull(index)) {
    null -> "Enjoy!"
    is CookPage.Do -> page.text.plain()
    is CookPage.Wait -> "${page.label}, ${AmountFormatter.duration(page.seconds)}"
}
