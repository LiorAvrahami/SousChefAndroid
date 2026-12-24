package com.lioravrahami.souschef.ui.rate

import com.lioravrahami.souschef.core.chef.DecisionRules
import com.lioravrahami.souschef.core.chef.Errand
import com.lioravrahami.souschef.core.chef.LlmException
import com.lioravrahami.souschef.core.chef.willBeRepeated
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.data.settings.BrainKind
import com.lioravrahami.souschef.data.settings.Choices

/** What has come of a rating so far. Grows while the page is open. */
data class RateResult(
    val recipeId: String,
    val recipeName: String,
    val score: Double,
    val isExperiment: Boolean,
    /** Null as long as the recipe has not changed because of the rating. */
    val improvement: Improvement?,
    /** Null while it is being worked out. */
    val next: NextExperiment?,
    /** Null when there is nothing to say about Sous Chef. */
    val chef: ChefNews?,
)

/** New amounts have become the recipe. */
data class Improvement(
    val noteId: String,
    /** When the better run was cooked, if it was an earlier one. */
    val earlierRun: Long?,
    /** The name of the version, when another one has become the recipe. */
    val otherVersion: String?,
    val changes: List<Changes.Change>,
    /** The cook has taken it back. */
    val undone: Boolean,
    /** False when the recipe has moved on since, so that nothing would come of taking it back. */
    val canUndo: Boolean = true,
)

data class NextExperiment(
    val plan: ExperimentPlan,
    val changes: List<Changes.Change>,
    /** The name of the version, when it is not the recipe's own. */
    val otherVersion: String?,
)

/** How far Sous Chef is with the new run. */
sealed interface ChefNews {
    /** Nobody is there to read the comment, because the cook has not connected anyone yet. */
    data object NotConnected : ChefNews

    /** It will be read soon. */
    data object Waiting : ChefNews

    data class Reading(val hasComment: Boolean, val watchUrl: String?) : ChefNews

    /** It could not be asked, or nothing useful came back. [watchUrl] shows what it did instead. */
    data class Unreachable(val why: String, val watchUrl: String? = null) : ChefNews

    /**
     * What it said and changed, and what the app has to say about that; empty when it had nothing to add. [settled] are the notes that can no
     * longer be taken back.
     */
    data class Answered(val notes: List<LabNote>, val settled: Set<String> = emptySet()) : ChefNews
}

/** What is known about the way to Sous Chef. */
data class ChefLine(val errands: List<Errand>, val choices: Choices, val problem: LlmException?)

/**
 * Works out what the rating of [trial] has led to. [since] is when it was saved, [plan] the next experiment if it is ready.
 */
internal fun rateResult(
    details: RecipeDetails,
    trial: Trial,
    since: Long,
    plan: ExperimentPlan?,
    line: ChefLine,
    formatter: AmountFormatter,
) = RateResult(
    recipeId = details.recipe.id,
    recipeName = details.recipe.name,
    score = trial.overallScore ?: 0.0,
    isExperiment = trial.mode.isExperiment,
    improvement = details.improvementSince(since, trial, formatter),
    next = plan?.let { details.describe(it, formatter) },
    chef = details.chefNews(trial, line),
)

private fun RecipeDetails.improvementSince(since: Long, trial: Trial, formatter: AmountFormatter): Improvement? {
    val note = labNotes.lastOrNull { it.change is LabChange.RecipeImproved && it.by != DecidedBy.COOK && it.createdAt >= since } ?: return null
    val change = note.change as LabChange.RecipeImproved
    val version = version(change.versionId) ?: return null
    // The same amounts may have been cooked before; then this run has settled it, whichever of them the note mentions.
    val isThisRun = note.trialId == trial.id || trial.versionId == version.id && RunAmounts.same(trial.values, change.after)
    return Improvement(
        noteId = note.id,
        earlierRun = if (isThisRun) null else trial(note.trialId)?.cookedAt,
        otherVersion = version.name.takeIf { change.previousVersionId != null },
        changes = Changes(formatter).between(version.steps, change.before, change.after),
        undone = note.undone,
        canUndo = note.id in DecisionRules.undoable(this),
    )
}

private fun RecipeDetails.describe(plan: ExperimentPlan, formatter: AmountFormatter): NextExperiment? {
    val version = version(plan.versionId) ?: return null
    return NextExperiment(plan, Changes(formatter).between(version.steps, null, plan.values), version.name.takeIf { version.id != current?.id })
}

private fun RecipeDetails.chefNews(trial: Trial, line: ChefLine): ChefNews? {
    val hasComment = trial.notes.isNotBlank()
    val readAt = trial.extra.readAt
    val errand = line.errands.lastOrNull { it.recipeId == recipe.id && trial.id in it.trialIds }
    return when {
        readAt != null -> labNotes.filter { it.createdAt >= readAt && it.isAboutChef }.let { notes ->
            ChefNews.Answered(notes, settled = notes.filter { it.change != null }.mapTo(HashSet()) { it.id } - DecisionRules.undoable(this))
        }
        // Whoever has switched Sous Chef off does not want to be asked about it after every meal.
        !line.choices.brainConnected -> ChefNews.NotConnected.takeIf { hasComment && line.choices.brain != BrainKind.OFF }
        errand?.isOpen == true -> ChefNews.Reading(hasComment, errand.watchUrl)
        errand != null -> ChefNews.Unreachable(errand.outcome() + if (errand.willBeRepeated) "" else " You can ask again on the page of the recipe.", errand.watchUrl)
        line.problem != null -> ChefNews.Unreachable(line.problem.inWords(hasComment))
        else -> ChefNews.Waiting
    }
}

/** The app itself speaks up when something Sous Chef wanted was not possible. */
private val LabNote.isAboutChef: Boolean get() = by == DecidedBy.CHEF || by == DecidedBy.APP && change == null

/** What has become of a question that got no useful answer. */
internal fun Errand.outcome(): String = when {
    trouble.isNotEmpty() -> trouble
    willBeRepeated -> "No answer has come back so far. I will ask once more later."
    else -> "I have asked $tries times, but no answer came back. So I have stopped asking."
}

private fun LlmException.inWords(hasComment: Boolean): String {
    val what = if (hasComment) "your comment" else "your rating"
    return when (kind) {
        LlmException.Kind.OFFLINE -> "There is no connection right now. Sous Chef will look at $what as soon as there is one."
        LlmException.Kind.BAD_REPLY -> "That did not work. Sous Chef will look at $what a little later."
        else -> message.orEmpty()
    }
}
