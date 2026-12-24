package com.lioravrahami.souschef.ui.cook

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.recipe.AmountCard
import com.lioravrahami.souschef.core.optimizer.Batches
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
import kotlinx.coroutines.flow.shareIn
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
        /** Whether the experiments can learn anything from a batch of this size. */
        val teaches: Boolean,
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
    /** The recipe at one moment, and the experiment that was planned for it. The amounts on the page come from here. */
    private data class Page(
        val details: RecipeDetails,
        /** Null while it is being worked out. */
        val plan: ExperimentPlan?,
    )

    private data class Wishes(
        val experiment: Boolean,
        val scale: Double = 1.0,
        val skipped: Set<Int> = emptySet(),
        /** What is on the counter, by name, and how much of it. Of another amount there is not enough, or too much. */
        val ticked: Map<String, String> = emptyMap(),
        /** The cook has ticked or unticked something. */
        val hasBegun: Boolean = false,
        val starting: Boolean = false,
    )

    /**
     * A change touches several tables, and each of them reports it by itself. Half of it could be taken for something else, so the recipe is
     * read again as a whole.
     */
    private val stored = app.repository.observe(recipeId).map { app.repository.details(recipeId) }.distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.Eagerly, replay = 1)
    private val wishes = MutableStateFlow(Wishes(experiment))

    /** Null as long as nothing was read. */
    private val page = MutableStateFlow<Page?>(null)
    private val isGone = MutableStateFlow(false)

    val state: StateFlow<GetReadyState> =
        combine(page, isGone, app.formatter, wishes) { page, isGone, formatter, wishes ->
            if (isGone) GetReadyState.Gone else page?.let { describe(it, formatter, wishes) } ?: GetReadyState.Loading
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GetReadyState.Loading)

    init {
        // Something may change while the cook is here: a run was rated ("I know how it tastes"), or Claude has answered.
        viewModelScope.launch {
            stored.collect { recipe ->
                isGone.value = recipe == null || recipe.recipe.deletedAt != null
                if (recipe != null) turnTo(Page(recipe, app.laboratory.prepared(recipe)))
            }
        }
        // Usually prepared long ago, else worked out now.
        viewModelScope.launch {
            stored.filterNotNull()
                .map { (app.laboratory.prepared(it) == null) to it.doneTrials.map { run -> run.id } }
                .distinctUntilChanged()
                .collectLatest { (isMissing, _) ->
                    val plan = if (isMissing) withContext(Dispatchers.Default) { app.laboratory.nextExperiment(recipeId) } else null
                    // It is on the page already, unless something has changed while it was worked out.
                    if (plan != null) page.update { if (it?.plan == null) it?.copy(plan = plan) else it }
                }
        }
    }

    /** Shows [next], unless the cook has begun to weigh: then the amounts must not change under their hands. */
    private fun turnTo(next: Page) {
        val now = page.value
        if (now != null && (wishes.value.starting || wishes.value.hasBegun && now.mayStay(next))) {
            // It was too early for a plan when the cook began.
            if (now.plan == null) page.value = now.copy(plan = next.plan?.takeIf { it.fits(now.details) })
            return
        }
        // What the cook did not want to try belonged to another experiment.
        if (now?.plan != null && next.plan != null && now.plan.values != next.plan.values) wishes.update { it.copy(skipped = emptySet()) }
        page.value = next
    }

    /**
     * An experiment stays as long as it can be cooked. Without one, the page makes room for what the cook has done in the meantime (added a
     * run, allowed more changes), but not for an answer of Sous Chef.
     */
    private fun Page.mayStay(next: Page): Boolean {
        val experiment = plan?.takeIf { wishes.value.experiment && it.kind in EXPERIMENTS }
        val version = if (experiment != null) details.version(experiment.versionId) else details.current
        val canBeCooked = version != null && next.details.version(version.id)?.hasSameAmounts(version) == true
        return canBeCooked && (experiment != null || !next.details.wasChangedByCookSince(details))
    }

    private fun ExperimentPlan.fits(details: RecipeDetails) = details.version(versionId)?.let { RecipeText.amounts(it.steps).size } == values.size

    private fun RecipeVersion.hasSameAmounts(other: RecipeVersion) =
        RecipeText.amounts(steps).map { it.knobId to it.unit } == RecipeText.amounts(other.steps).map { it.knobId to it.unit }

    private fun RecipeDetails.wasChangedByCookSince(before: RecipeDetails) =
        doneTrials.map { it.id } != before.doneTrials.map { it.id } || (labNotes - before.labNotes.toSet()).any { it.by == DecidedBy.COOK || it.undone }

    private fun describe(page: Page, formatter: AmountFormatter, wishes: Wishes): GetReadyState {
        val (details, plan) = page
        val current = details.current
        if (current == null || current.steps.isEmpty()) return GetReadyState.Empty

        val planned = plan?.takeIf { wishes.experiment && it.fits(details) }?.let { p -> details.version(p.versionId)?.let { it to p } }
        val version = planned?.first ?: current
        val usual = RecipeText.values(version.steps)
        val changes = planned?.let { Changes(formatter).between(version.steps, null, it.second.values) }.orEmpty()
        val leftOut = changes.filter { it.amount.index in wishes.skipped }.flatMapTo(HashSet()) { it.places }
        val values = planned?.second?.values?.mapIndexed { i, v -> if (i in leftOut) usual[i] else v } ?: usual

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
            teaches = Batches(details).isUsual(version.id, wishes.scale),
            gather = pages.gather,
            ticked = pages.gather.filter { it.isIn(wishes.ticked) }.mapTo(HashSet()) { it.name },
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

    private fun AmountCard.isIn(ticked: Map<String, String>) = ticked[name] == view.written

    fun chooseMode(experiment: Boolean) = wishes.update { it.copy(experiment = experiment) }

    fun chooseScale(scale: Double) = wishes.update { it.copy(scale = scale) }

    fun tick(name: String) {
        val card = (state.value as? GetReadyState.Ready)?.gather?.firstOrNull { it.name == name } ?: return
        wishes.update { it.copy(ticked = if (card.isIn(it.ticked)) it.ticked - name else it.ticked + (name to card.view.written), hasBegun = true) }
    }

    fun toggleChange(index: Int) =
        wishes.update { it.copy(skipped = if (index in it.skipped) it.skipped - index else it.skipped + index, hasBegun = true) }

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

    private companion object {
        val EXPERIMENTS = setOf(PlanKind.EXPERIMENT, PlanKind.REQUESTED)
    }
}
