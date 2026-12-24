package com.lioravrahami.souschef.ui.workshop

import android.content.Context
import android.os.Bundle
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.os.bundleOf
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.session.RateReminder
import com.lioravrahami.souschef.ui.rate.RunAmounts
import com.lioravrahami.souschef.ui.rate.RunAnswers
import com.lioravrahami.souschef.ui.rate.RunDraft
import com.lioravrahami.souschef.ui.rate.RunForm
import com.lioravrahami.souschef.ui.rate.cookedAt
import com.lioravrahami.souschef.ui.rate.scoreMarks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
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
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

sealed interface RunState {
    data object Loading : RunState

    /** The run or its recipe has been deleted. */
    data object Gone : RunState

    data class Ready(
        val form: RunForm,
        /** The run as it is stored; the cook's answers may be ahead of it. */
        val stored: RunDraft,
        val isNew: Boolean,
        /** Why these amounts were chosen. */
        val why: String,
        /** Why Sous Chef does not (fully) count the run; may be blank. */
        val doubt: String,
        val place: Place,
        internal val amounts: RunAmounts?,
    ) : RunState
}

/** What the amounts of a run have to do with the recipe of today. */
sealed interface Place {
    /** They are the recipe. [noteId] can be undone, if the cook has made them so by hand. */
    data class IsRecipe(val noteId: String?) : Place

    /** They could become the recipe. [otherVersion] is the name of the version that would, if it is not the recipe's own. */
    data class CouldBeRecipe(val otherVersion: String?) : Place

    /** The recipe has been rewritten, they do not fit any more. */
    data object Outdated : Place
}

/** One run; or, with [trialId] null, a cooking that the cook remembers. */
class RunViewModel(
    private val app: AppContainer,
    private val recipeId: String,
    private val trialId: String?,
    private val memory: SavedStateHandle,
) : ViewModel() {
    internal val answers = RunAnswers(amounts = { (state.value as? RunState.Ready)?.amounts })

    /** The page is about to close; nothing may be pressed twice. */
    var leaving by mutableStateOf(false)
        private set

    private val stored = MutableStateFlow<RunDraft?>(null)
    private val opened = viewModelScope.async(Dispatchers.Default) { app.repository.details(recipeId)?.startingPoint() }

    val state: StateFlow<RunState> = flow {
        if (opened.await() == null) emit(RunState.Gone)
        else emitAll(combine(app.repository.observe(recipeId), stored.filterNotNull(), answers.values.filterNotNull(), app.formatter, ::describe))
    }.distinctUntilChanged().flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), RunState.Loading)

    init {
        // Answers that were not saved yet survive the app being closed by the system.
        val unsaved = memory.get<Bundle>(UNSAVED)?.getString(UNSAVED)
        memory.setSavedStateProvider(UNSAVED) { bundleOf(UNSAVED to (answers.draft?.let { json.encodeToString(it) } ?: unsaved)) }
        viewModelScope.launch {
            val start = opened.await() ?: return@launch
            val draft = unsaved?.let { json.decodeFromString<RunDraft>(it) }?.takeIf { it.values.size == start.values.size } ?: start
            stored.value = if (trialId == null) start.copy(cookedAt = draft.cookedAt) else start
            answers.open(draft)
        }
    }

    private fun RecipeDetails.startingPoint(): RunDraft? =
        if (trialId != null) trial(trialId)?.let(RunDraft::of)
        else current?.let { RunDraft(values = RecipeText.values(it.steps), cookedAt = System.currentTimeMillis()) }

    private fun describe(details: RecipeDetails?, stored: RunDraft, values: List<Double>, formatter: AmountFormatter): RunState {
        if (details == null || details.recipe.deletedAt != null) return RunState.Gone
        val trial = details.trial(trialId)
        if (trialId != null && trial == null) return RunState.Gone
        val version = (if (trial == null) details.current else details.version(trial.versionId)) ?: return RunState.Gone

        val written = RecipeText.amounts(version.steps)
        val fits = written.size == values.size && written.size == stored.values.size
        val scale = trial?.scale ?: 1.0
        val amounts = if (fits) RunAmounts(written, reference = stored.values, opened = stored.values, scale, formatter) else null
        return RunState.Ready(
            form = RunForm(
                recipeName = details.recipe.name,
                isExperiment = trial?.mode?.isExperiment == true,
                changes = RunAmounts.differences(written, values, scale, formatter),
                marks = details.scoreMarks(trialId, stored.cookedAt, lastLabel = if (trial == null) "last time" else "the time before"),
                axes = details.axes,
                readAxes = trial?.extra?.readAxes.orEmpty(),
                amounts = amounts?.rows(values).orEmpty(),
                scale = scale,
            ),
            stored = stored,
            isNew = trial == null,
            why = trial?.rationale.orEmpty(),
            doubt = trial?.extra?.trustReason.orEmpty(),
            place = when {
                !fits -> Place.Outdated
                version.id == details.current?.id && RunAmounts.same(written.map { it.value }, values) -> Place.IsRecipe(details.choiceOf(trialId))
                else -> Place.CouldBeRecipe(version.name.takeIf { version.id != details.current?.id })
            },
            amounts = amounts,
        )
    }

    /** The note about this run having been made the recipe by hand, while it can be undone. */
    private fun RecipeDetails.choiceOf(trialId: String?): String? =
        labNotes.lastOrNull { it.change is LabChange.RecipeImproved && !it.undone }?.takeIf { it.by == DecidedBy.COOK && it.trialId == trialId }?.id

    /** [day] is midnight UTC, the way date pickers count. */
    fun cookedOn(day: Long) = answers.change { it.copy(cookedAt = it.cookedAt.movedToDay(day)) }

    fun counts(on: Boolean) = answers.change { it.copy(counts = on) }

    fun save(context: Context, then: () -> Unit) {
        val draft = answers.draft?.takeIf { it.score != null } ?: return
        leaveAfter(then) {
            val before = stored.value ?: draft
            app.repository.update(recipeId) { if (trialId == null) it.withRemembered(draft) else it.withEdited(trialId, before, draft) }
            if (trialId != null) noLongerOpen(context, trialId)
            app.brain.run { afterRun(recipeId) }
        }
    }

    fun delete(context: Context, then: () -> Unit) {
        val id = trialId ?: return
        leaveAfter(then) {
            app.repository.deleteTrial(id)
            noLongerOpen(context, id)
            app.brain.run { afterRun(recipeId) }
        }
    }

    /** The amounts on the page become the recipe. Corrections of the run are stored along with them. */
    fun makeRecipe() {
        val id = trialId ?: return
        val before = stored.value ?: return
        val draft = answers.draft ?: return
        app.scope.launch {
            val now = System.currentTimeMillis()
            app.repository.update(recipeId) { it.withEdited(id, before, draft).withRecipeFrom(id, now, app.formatter.value) } ?: return@launch
            stored.value = draft
            app.brain.run { afterEdit(recipeId) }
        }
    }

    fun undo(noteId: String) = app.brain.undo(recipeId, noteId)

    /** A run that was still waiting for its rating is not cooked or asked about any more. */
    private fun noLongerOpen(context: Context, id: String) {
        app.timers.stopAllOf(id)
        RateReminder.cancel(context.applicationContext, id)
    }

    private fun leaveAfter(then: () -> Unit, block: suspend () -> Unit) {
        if (leaving) return
        leaving = true
        viewModelScope.launch {
            withContext(NonCancellable) { block() }
            then()
        }
    }

    private companion object {
        const val UNSAVED = "unsaved"
        val json = Json { ignoreUnknownKeys = true }
    }
}

/** The recipe with a cooking from memory. */
internal fun RecipeDetails.withRemembered(draft: RunDraft): RecipeDetails {
    val version = current ?: return this
    val usual = RecipeText.values(version.steps)
    return copy(
        trials = trials + Trial(
            recipeId = recipe.id,
            versionId = version.id,
            values = draft.values.takeIf { it.size == usual.size } ?: usual,
            status = TrialStatus.DONE,
            mode = TrialMode.MEMORY,
            createdAt = draft.cookedAt,
            finishedAt = draft.cookedAt,
            overallScore = draft.score,
            axes = draft.axes,
            notes = draft.comment.trim(),
        ),
    )
}

internal fun RecipeDetails.withEdited(trialId: String, before: RunDraft, draft: RunDraft): RecipeDetails =
    copy(trials = trials.map { if (it.id == trialId) it.edited(before, draft) else it })

/**
 * The run with the cook's corrections. [before] is how the page has shown it: if Sous Chef has decided in the meantime that the
 * run does not count, that stays, unless the cook has touched that switch.
 */
internal fun Trial.edited(before: RunDraft, draft: RunDraft): Trial {
    val used = draft.values.takeIf { it.size == values.size } ?: values
    val comment = draft.comment.trim()
    val newWords = comment != notes.trim()
    val newTrust = draft.counts != before.counts
    return copy(
        status = if (draft.score != null) TrialStatus.DONE else status,
        createdAt = minOf(createdAt, draft.cookedAt),
        finishedAt = if (draft.cookedAt == cookedAt) finishedAt else draft.cookedAt,
        overallScore = draft.score,
        axes = draft.axes,
        notes = comment,
        values = used,
        extra = extra.copy(
            planned = extra.planned ?: values.takeIf { it != used },
            // Another comment has to be read again.
            readAt = extra.readAt.takeIf { !newWords },
            readAxes = if (newWords) emptyMap() else extra.readAxes,
            trust = if (newTrust) (if (draft.counts) 1.0 else 0.0) else extra.trust,
            trustBy = if (newTrust) DecidedBy.COOK else extra.trustBy,
            trustReason = if (newTrust) "" else extra.trustReason,
        ),
    )
}

/** The amounts of a run become the recipe, because the cook wants it so. Nothing changes when they no longer fit. */
internal fun RecipeDetails.withRecipeFrom(trialId: String, now: Long, formatter: AmountFormatter): RecipeDetails {
    val trial = trial(trialId) ?: return this
    val version = version(trial.versionId) ?: return this
    val before = RecipeText.values(version.steps)
    val sameNumbers = RunAmounts.same(before, trial.values)
    val otherVersion = version.id != current?.id
    if (before.size != trial.values.size || sameNumbers && !otherVersion) return this

    val chosen = version.copy(
        steps = if (sameNumbers) version.steps else RecipeText.withValues(version.steps, trial.values),
        original = version.original ?: version.steps.takeIf { !sameNumbers },
        archived = false,
    )
    val changes = Changes(formatter).between(version.steps, null, trial.values).joinToString(", ") { it.text }
    val what = if (otherVersion) "“${version.name}” is now the recipe" else "New amounts for the recipe"
    return copy(
        recipe = recipe.copy(currentVersionId = version.id),
        versions = versions.map { if (it.id == version.id) chosen else it },
        labNotes = labNotes + LabNote(
            recipeId = recipe.id,
            trialId = trialId,
            createdAt = now,
            by = DecidedBy.COOK,
            text = "You chose the run of ${trial.cookedAt.shortDay()}. $what" + (if (changes.isEmpty()) "." else ": $changes."),
            change = LabChange.RecipeImproved(version.id, before, trial.values, current?.id?.takeIf { otherVersion }),
        ),
    )
}

/** The same time of the day on another [day] (midnight UTC, the way date pickers count), but never in the future. */
internal fun Long.movedToDay(day: Long, zone: ZoneId = ZoneId.systemDefault(), now: Long = System.currentTimeMillis()): Long {
    val date = Instant.ofEpochMilli(day).atZone(ZoneOffset.UTC).toLocalDate()
    val time = Instant.ofEpochMilli(this).atZone(zone).toLocalTime()
    return minOf(date.atTime(time).atZone(zone).toInstant().toEpochMilli(), now)
}

/** The day of a moment as midnight UTC, the way date pickers count. */
internal fun Long.pickerDay(zone: ZoneId = ZoneId.systemDefault()): Long =
    Instant.ofEpochMilli(this).atZone(zone).toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

/** "12 Nov" */
internal fun Long.shortDay(): String = inWords("d MMM")

/** "Thu, 12 Nov 2026" */
internal fun Long.dayInFull(): String = inWords("EEE, d MMM yyyy")

private fun Long.inWords(pattern: String) =
    Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(pattern, Locale.ENGLISH))
