package com.lioravrahami.souschef.ui.workshop

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.backup.BackupCodec
import com.lioravrahami.souschef.core.chef.Errand
import com.lioravrahami.souschef.core.chef.ErrandPurpose
import com.lioravrahami.souschef.core.chef.LlmException
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Insight
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.data.settings.BrainKind
import com.lioravrahami.souschef.data.settings.Choices
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.takeWhile
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalCoroutinesApi::class)
internal class RecipeViewModel(private val app: AppContainer, private val recipeId: String) : ViewModel() {
    /** What the cook has just done on this page and what became of it. */
    private data class Moment(
        val claudeOfferHidden: Boolean,
        /** "Think again" was pressed, but the question is not on its way yet. */
        val asking: Boolean = false,
    )

    /** A recipe with the fingerprint of everything that experiments and curves depend on. */
    private data class Studied(val details: RecipeDetails, val basis: String)

    /** The part of the page that needs nothing but the stored recipe. */
    private class Stored(studied: Studied, formatter: AmountFormatter) {
        val recipe = studied.details.recipe
        val basis = studied.basis
        val describer = RecipeDescriber(studied.details, formatter)
        val runs = describer.runs()
        val notebook = describer.notebook()
        val written = describer.written()
        val questions = studied.details.run { axes.map { TasteQuestion(it.id, it.lowLabel, it.highLabel, isOwn = it in recipe.customAxes) } }
    }

    /** What the runs have taught about the recipe with this fingerprint. */
    private class Learned(val basis: String, val insight: Insight?)

    private val moment = MutableStateFlow(Moment(claudeOfferHidden = app.settings.memo(CLAUDE_OFFER_HIDDEN) != null))

    /** On its way to the trash: the page stays as it is while it slides away. */
    @Volatile
    private var leaving = false

    /** Null when the recipe is gone. */
    private val studied: Flow<Studied?> =
        combine(app.repository.observe(recipeId), app.settings.choices.map { it.boldness }.distinctUntilChanged()) { found, boldness ->
            found?.takeIf { it.recipe.deletedAt == null }?.let { Studied(it, app.lab.basis(it, boldness)) }
        }
            .takeWhile { !leaving }
            .distinctUntilChanged()
            .flowOn(Dispatchers.Default)
            .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    /** One big calculation after the other: they begin with the same hard part, and the page has to stay alive meanwhile. */
    private val thinking = Dispatchers.Default.limitedParallelism(1)

    /** The prepared experiment, or null while a new one is being worked out because something has changed. */
    private val plan: Flow<ExperimentPlan?> = studied.filterNotNull()
        .distinctUntilChangedBy { it.basis to it.details.brain.next }
        .transformLatest { (details) ->
            val prepared = app.laboratory.prepared(details)
            emit(prepared)
            if (prepared == null) {
                delay(SETTLE_MS)
                emit(guarded { app.laboratory.nextExperiment(recipeId) })
            }
        }
        .flowOn(thinking)
        .onStart { emit(null) }

    @Volatile
    private var latest: Learned? = null

    /** Worked out again only when something it depends on has changed; until then the last picture stays. */
    private val learned: Flow<Learned?> = studied.filterNotNull()
        .distinctUntilChangedBy { it.basis }
        .mapLatest { (details, basis) ->
            if (latest?.basis != basis) {
                delay(SETTLE_MS)
                latest = Learned(basis, guarded { app.lab.insight(details) } ?: latest?.insight)
            }
            latest
        }
        .flowOn(thinking)
        .onStart { emit(latest) }

    private val chef: Flow<ChefState> =
        combine(studied.map { it?.details }, app.repository.openErrands, app.settings.choices, app.brain.problem, moment, ::describeChef)

    val state: StateFlow<RecipeState> = combine(
        combine(studied, app.formatter) { studied, formatter -> studied?.let { Stored(it, formatter) } },
        plan, learned, chef,
    ) { stored, plan, learned, chef ->
        if (stored == null) RecipeState.Gone else describe(stored, plan, learned, chef)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RecipeState.Loading)

    private fun describe(stored: Stored, plan: ExperimentPlan?, learned: Learned?, chef: ChefState) = RecipeState.Ready(
        name = stored.recipe.name,
        experiments = ExperimentsState(stored.runs, stored.describer.next(plan), chef, stored.notebook),
        tweaks = TweaksState(
            wishes = stored.recipe.wishes,
            chefConnected = chef.connected,
            chefThinking = chef.thinking != null,
            outlook = outlook(learned?.insight, stored.runs.size),
            tweaks = stored.describer.tweaks(learned?.insight, thinking = learned?.basis != stored.basis),
            questions = stored.questions,
        ),
        written = stored.written,
    )

    private fun describeChef(
        recipe: RecipeDetails?,
        errands: List<Errand>,
        choices: Choices,
        problem: LlmException?,
        moment: Moment,
    ): ChefState {
        val errand = errands.lastOrNull { it.recipeId == recipeId && it.purpose == ErrandPurpose.ORGANIZE }
        return ChefState(
            connected = choices.brainConnected,
            offerClaude = !choices.brainConnected && choices.brain != BrainKind.OFF && !moment.claudeOfferHidden,
            thinking = when {
                errand != null -> Thinking(errand.inWords(recipe), errand.watchUrl)
                moment.asking -> Thinking("Asking Sous Chef …", watchUrl = null)
                else -> null
            },
            problem = problem?.message,
        )
    }

    private fun Errand.inWords(recipe: RecipeDetails?): String {
        val comments = trialIds.count { recipe?.trial(it)?.notes?.isNotBlank() == true }
        return when {
            comments == 1 -> "Sous Chef is reading your comment …"
            comments > 1 -> "Sous Chef is reading your comments …"
            trialIds.isNotEmpty() -> "Sous Chef is looking at your last run …"
            else -> "Sous Chef is thinking about this recipe …"
        }
    }

    /** What cannot be worked out is left out; it must not take the rest of the page with it. */
    private suspend fun <T> guarded(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("SousChefWorkshop", "Could not work it out", e)
        null
    }

    // ---------------------------------------------------------------- what the cook does

    /**
     * In the app's own scope, so that nothing is lost when the page closes right now; and on the main thread, because the others may
     * all be busy working out an experiment.
     */
    private fun write(block: suspend () -> Unit) {
        app.scope.launch(Dispatchers.Main.immediate) { block() }
    }

    /** Changes the recipe. When it matters to the experiments, the laboratory thinks about it afterwards. */
    private fun change(matters: Boolean = true, block: (RecipeDetails) -> RecipeDetails) = write {
        var changed = false
        app.repository.update(recipeId) { old -> block(old).also { changed = it !== old } }
        if (changed && matters) app.brain.run { afterEdit(recipeId) }
    }

    private fun now() = System.currentTimeMillis()

    fun allowTweaks(tweak: Tweak, on: Boolean) = change { it.allowTweaks(tweak.amount.knobId, on, tweak.name, now()) }

    fun limitTweaks(tweak: Tweak, low: Double, high: Double) {
        val formatter = app.formatter.value
        val (from, to) = listOf(low, high).map { formatter.view(it, tweak.amount.unit, tweak.amount.name).primary }
        change { it.limitTweaks(tweak.amount.knobId, low, high, "${tweak.name}: between $from and $to.", now(), tweak.amount.unit) }
    }

    fun usualLimits(tweak: Tweak) = change { it.limitTweaks(tweak.amount.knobId, null, null, "${tweak.name}: back to the usual range.", now()) }

    fun leaveToChef(tweak: Tweak) = change { it.leaveToChef(tweak.amount.knobId, tweak.name, now()) }

    fun ask(low: String, high: String) = change { it.askAbout(low, high, now()) }

    fun stopAsking(question: TasteQuestion) = change { it.stopAskingAbout(question.id, now()) }

    fun keepWishes(text: String) = change { if (it.recipe.wishes == text) it else it.copy(recipe = it.recipe.copy(wishes = text)) }

    fun keepNotes(text: String) =
        change(matters = false) { if (it.recipe.notes == text) it else it.copy(recipe = it.recipe.copy(notes = text)) }

    fun useVersion(versionId: String) = change { it.useVersion(versionId, now()) }

    fun putAway(versionId: String, away: Boolean) = change { it.putAway(versionId, away) }

    fun undo(noteId: String) = app.brain.undo(recipeId, noteId)

    fun thinkAgain() {
        if (moment.value.asking) return
        moment.update { it.copy(asking = true) }
        app.brain.run {
            try {
                thinkAgain(recipeId)
            } finally {
                moment.update { it.copy(asking = false) }
            }
        }
    }

    fun hideClaudeOffer() {
        app.settings.memo(CLAUDE_OFFER_HIDDEN, "yes")
        moment.update { it.copy(claudeOfferHidden = true) }
    }

    fun moveToTrash() {
        leaving = true
        write { app.repository.moveToTrash(recipeId) }
    }

    /** [show] gets null when it could not be prepared, for example because the phone is full. */
    fun shareText(show: (Intent?) -> Unit) = share(show) {
        app.repository.details(recipeId)?.let { recipe ->
            val text = plainRecipe(recipe.recipe.name, recipe.current?.steps.orEmpty(), recipe.recipe.notes, app.formatter.value)
            shareTextIntent(recipe.recipe.name, text)
        }
    }

    /** The recipe with all its runs, for another phone. */
    fun shareFile(context: Context, show: (Intent?) -> Unit) = share(show) {
        val file = app.repository.export(recipeId)
        file.recipes.singleOrNull()?.name?.let { name ->
            shareFileIntent(name, recipeFile(context.applicationContext, name, BackupCodec.encode(file)))
        }
    }

    private fun share(show: (Intent?) -> Unit, prepare: suspend () -> Intent?) {
        viewModelScope.launch { show(withContext(Dispatchers.IO) { guarded(prepare) }) }
    }

    private companion object {
        const val CLAUDE_OFFER_HIDDEN = "claude_offer_hidden"

        /** Several changes in a row are thought about only once. */
        const val SETTLE_MS = 300L
    }
}
