package com.lioravrahami.souschef.ui.cook

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.recipe.AmountCard
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.CookPlanner
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface GetReadyState {
    data object Loading : GetReadyState

    /** The recipe was deleted. */
    data object Gone : GetReadyState

    /** The recipe has no steps yet. */
    data object Empty : GetReadyState

    data class Ready(
        val recipeName: String,
        val wantsExperiment: Boolean,
        /** Null while it is being worked out. */
        val plan: ExperimentPlan?,
        val changes: List<Changes.Change>,
        /** Changes (by amount index) the cook does not want to try today. */
        val skipped: Set<Int>,
        /** Name of the version when the experiment uses another one than the recipe. */
        val otherVersion: String?,
        val scale: Double,
        val gather: List<AmountCard>,
        val ticked: Set<String>,
        val hasWaits: Boolean,
        /** "8 steps, 35 min of waiting" */
        val outlook: String,
        val starting: Boolean,
        internal val versionId: String,
        internal val values: List<Double>,
    ) : GetReadyState {
        /** Whether what will be cooked really differs from the recipe. */
        val isExperiment: Boolean
            get() = wantsExperiment && plan != null && plan.kind in setOf(PlanKind.EXPERIMENT, PlanKind.REQUESTED)

        val canStart: Boolean get() = !starting && (!wantsExperiment || plan != null)
    }
}

class GetReadyViewModel(private val app: AppContainer, private val recipeId: String, experiment: Boolean) : ViewModel() {
    private data class Wishes(
        val experiment: Boolean,
        val scale: Double = 1.0,
        val skipped: Set<Int> = emptySet(),
        val ticked: Set<String> = emptySet(),
        val starting: Boolean = false,
    )

    private val wishes = MutableStateFlow(Wishes(experiment))
    private val plan = MutableStateFlow<ExperimentPlan?>(null)

    val state: StateFlow<GetReadyState> =
        combine(app.repository.observe(recipeId), app.formatter, wishes, plan, ::describe)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GetReadyState.Loading)

    init {
        // Usually prepared long ago, else worked out now. And once more if something changes while the cook is here: a run was
        // rated ("I know how it tastes"), or Claude has answered.
        viewModelScope.launch {
            app.repository.observe(recipeId).filterNotNull()
                .map { app.laboratory.prepared(it) to it.doneTrials.map { run -> run.id } }
                .distinctUntilChanged()
                .collectLatest { (prepared, _) ->
                    show(prepared)
                    if (prepared == null) show(withContext(Dispatchers.Default) { app.laboratory.nextExperiment(recipeId) })
                }
        }
    }

    private fun show(next: ExperimentPlan?) {
        val before = plan.value
        // What the cook did not want to try belonged to another experiment.
        if (before != null && next != null && before.values != next.values) wishes.update { it.copy(skipped = emptySet()) }
        plan.value = next
    }

    private fun describe(details: RecipeDetails?, formatter: AmountFormatter, wishes: Wishes, plan: ExperimentPlan?): GetReadyState {
        if (details == null || details.recipe.deletedAt != null) return GetReadyState.Gone
        val current = details.current
        if (current == null || current.steps.isEmpty()) return GetReadyState.Empty

        val planned = plan?.takeIf { wishes.experiment }?.let { p -> details.version(p.versionId)?.let { it to p } }
            ?.takeIf { (version, p) -> RecipeText.amounts(version.steps).size == p.values.size }
        val version = planned?.first ?: current
        val usual = RecipeText.values(version.steps)
        val changes = planned?.let { Changes(formatter).between(version.steps, null, it.second.values) }.orEmpty()
        val values = planned?.second?.values?.mapIndexed { i, v -> if (i in wishes.skipped) usual[i] else v } ?: usual

        val pages = CookPlanner.plan(version.steps, values, wishes.scale, formatter)
        val waits = pages.pages.filterIsInstance<CookPage.Wait>()
        val steps = pages.pages.size
        return GetReadyState.Ready(
            recipeName = details.recipe.name,
            wantsExperiment = wishes.experiment,
            plan = plan,
            changes = changes,
            skipped = wishes.skipped,
            otherVersion = version.name.takeIf { version.id != current.id },
            scale = wishes.scale,
            gather = pages.gather,
            ticked = wishes.ticked,
            hasWaits = waits.isNotEmpty(),
            outlook = listOfNotNull(
                if (steps == 1) "1 step" else "$steps steps",
                waits.sumOf { it.seconds }.takeIf { it > 0 }?.let { "about ${AmountFormatter.duration((it + 30) / 60 * 60)} of waiting" },
            ).joinToString(", "),
            starting = wishes.starting,
            versionId = version.id,
            values = values,
        )
    }

    fun chooseMode(experiment: Boolean) = wishes.update { it.copy(experiment = experiment) }

    fun chooseScale(scale: Double) = wishes.update { it.copy(scale = scale) }

    fun tick(name: String) = wishes.update { it.copy(ticked = if (name in it.ticked) it.ticked - name else it.ticked + name) }

    fun toggleChange(index: Int) =
        wishes.update { it.copy(skipped = if (index in it.skipped) it.skipped - index else it.skipped + index) }

    fun start(onStarted: (trialId: String) -> Unit) {
        val s = state.value as? GetReadyState.Ready ?: return
        if (!s.canStart) return
        wishes.update { it.copy(starting = true) }
        viewModelScope.launch {
            val trial = app.sessions.start(
                recipeId = recipeId,
                versionId = s.versionId,
                values = s.values,
                mode = if (s.isExperiment) TrialMode.EXPLORE else TrialMode.BEST,
                scale = s.scale,
                rationale = if (s.isExperiment) s.plan?.why.orEmpty() else "",
            )
            onStarted(trial.id)
        }
    }
}
