package com.lioravrahami.souschef.ui.rate

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.session.RateReminder
import com.lioravrahami.souschef.session.Rating
import com.lioravrahami.souschef.session.measuredValues
import com.lioravrahami.souschef.session.plannedValues
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface RateState {
    data object Loading : RateState

    /** Thrown away, or the recipe was deleted. */
    data object Gone : RateState

    data class Rating(val form: RunForm, internal val amounts: RunAmounts?) : RateState

    /** Rated; what follows from it arrives little by little. */
    data class Saved(val result: RateResult) : RateState
}

class RateViewModel(private val app: AppContainer, private val trialId: String, private val memory: SavedStateHandle) : ViewModel() {
    internal val answers = RunAnswers(amounts = { (state.value as? RateState.Rating)?.amounts }, onChange = ::keepSoon)

    /** Saving or throwing away has begun; nothing may be pressed twice. */
    var busy by mutableStateOf(false)
        private set

    /** The cook has thrown the cooking away and the page is about to close. */
    var thrownAway by mutableStateOf(false)
        private set

    /** When the rating was saved; what is newer than this is a result of it. */
    private val savedAt = memory.getStateFlow<Long?>(SAVED_AT, null)
    private var keeping: Job? = null

    /** The recipe, the steps that were cooked, and the answers when the page was opened, maybe half finished at an earlier visit. */
    private val opened = viewModelScope.async(Dispatchers.Default) {
        val trial = app.repository.trial(trialId) ?: return@async null
        // Rated long ago, or the app was closed right after saving: make sure that the next experiment does get planned.
        if (trial.status == TrialStatus.DONE) app.scope.launch { app.laboratory.nextExperiment(trial.recipeId) }
        val steps = app.repository.details(trial.recipeId)?.version(trial.versionId)?.steps.orEmpty()
        Triple(trial.recipeId, steps, RunDraft.of(trial).copy(values = trial.measuredValues(steps)))
    }

    val state: StateFlow<RateState> = flow {
        val (recipeId, _, start) = opened.await() ?: return@flow emit(RateState.Gone)
        val line = combine(app.repository.allErrands, app.settings.choices, app.brain.problem, ::ChefLine)
        emitAll(
            combine(app.repository.observe(recipeId), answers.values.filterNotNull(), app.formatter, line) { details, values, formatter, chef ->
                describe(details, start, values, formatter, chef)
            },
        )
    }.distinctUntilChanged().flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RateState.Loading)

    init {
        viewModelScope.launch {
            val (_, steps, start) = opened.await() ?: return@launch
            answers.open(start)
            // Something may still be in the oven, and its timer will know how long it really took.
            app.repository.observeTrial(trialId).filterNotNull().collect { answers.follow(it.measuredValues(steps)) }
        }
    }

    private fun describe(details: RecipeDetails?, start: RunDraft, values: List<Double>, formatter: AmountFormatter, line: ChefLine): RateState {
        val trial = details?.trial(trialId)?.takeIf { details.recipe.deletedAt == null } ?: return RateState.Gone
        return when (trial.status) {
            TrialStatus.IN_PROGRESS -> form(details, trial, start, values, formatter)
            TrialStatus.DONE -> RateState.Saved(
                rateResult(details, trial, since = savedAt.value ?: trial.cookedAt, app.laboratory.prepared(details), line, formatter),
            )
            TrialStatus.ABORTED -> RateState.Gone
        }
    }

    private fun form(details: RecipeDetails, trial: Trial, start: RunDraft, values: List<Double>, formatter: AmountFormatter): RateState {
        val steps = details.version(trial.versionId)?.steps.orEmpty()
        val written = RecipeText.amounts(steps)
        val planned = trial.plannedValues
        // The recipe may have been rewritten since; numbers that no longer belong to it are better not shown.
        val amounts = if (listOf(planned, start.values, values).any { it.size != written.size }) null else RunAmounts(
            amounts = written,
            reference = planned,
            opened = start.values.mapIndexed { i, value -> if (i in answers.corrected) value else values[i] },
            scale = trial.scale,
            formatter = formatter,
            overrun = trial.extra.overrun,
            timed = written.filter { it.kind == AmountKind.TIME }.mapTo(HashSet()) { it.index },
        )
        return RateState.Rating(
            RunForm(
                recipeName = details.recipe.name,
                isExperiment = trial.mode.isExperiment,
                changes = if (trial.mode.isExperiment) RunAmounts.differences(written, planned, trial.scale, formatter) else emptyList(),
                marks = details.scoreMarks(trialId, trial.cookedAt),
                axes = details.axes,
                amounts = amounts?.rows(values).orEmpty(),
                scale = trial.scale,
            ),
            amounts,
        )
    }

    fun save(context: Context) {
        val draft = answers.draft ?: return
        val rating = Rating(draft.score ?: return, draft.axes, draft.comment, answers.corrected)
        once {
            memory[SAVED_AT] = System.currentTimeMillis()
            app.scope.launch {
                app.sessions.rate(trialId, rating)
                RateReminder.cancel(context.applicationContext, trialId)
            }
        }
    }

    fun throwAway(context: Context, then: () -> Unit) = once {
        thrownAway = true
        viewModelScope.launch {
            withContext(NonCancellable) {
                app.sessions.skipRating(trialId)
                RateReminder.cancel(context.applicationContext, trialId)
            }
            ensureActive()
            then()
        }
    }

    fun undo(recipeId: String, noteId: String) = app.brain.undo(recipeId, noteId)

    private fun once(block: () -> Unit) {
        if (busy) return
        busy = true
        keeping?.cancel()
        block()
    }

    /** Half-finished answers stay with the run, so nothing is lost when the cook is called away from the table. */
    private fun keepSoon() {
        keeping?.cancel()
        keeping = viewModelScope.launch {
            delay(KEEP_AFTER_MS)
            keep()
        }
    }

    private fun keep() {
        val draft = answers.draft ?: return
        val corrected = answers.corrected
        app.scope.launch { app.repository.updateTrial(trialId) { it.withHalfFinished(draft, corrected) } }
    }

    override fun onCleared() = keep()

    private companion object {
        const val SAVED_AT = "savedAt"
        const val KEEP_AFTER_MS = 600L
    }
}
