package com.lioravrahami.souschef.ui.workshop

import com.lioravrahami.souschef.core.chef.measuredLike
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Insight
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.KnobInsight
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.CookPlanner
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.Safety
import com.lioravrahami.souschef.core.recipe.TextPiece
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.rate.NextExperiment
import com.lioravrahami.souschef.ui.rate.RunAmounts
import com.lioravrahami.souschef.ui.rate.cookedAt
import kotlin.math.abs
import kotlin.math.max

/**
 * Puts a stored recipe and its history into the words and numbers of the screen. Runs are always compared with today's recipe,
 * amount by amount, which also works across versions. Pure, but not quick: use it off the main thread.
 */
internal class RecipeDescriber(private val details: RecipeDetails, private val formatter: AmountFormatter) {
    private val current: RecipeVersion? = details.current
    private val amounts: Map<String, List<Amount>> = details.versions.associate { it.id to RecipeText.amounts(it.steps) }
    private val today: List<Amount> = amounts[current?.id].orEmpty()
    private val floors: Map<Int, Double> = current?.let(Safety::floors).orEmpty()
    private val changes = Changes(formatter)

    // ---------------------------------------------------------------- Experiments

    fun runs(): List<ScoredRun> = details.doneTrials.map {
        ScoredRun(it.id, it.cookedAt, it.overallScore ?: 0.0, it.mode.isExperiment, it.isIgnored)
    }

    /** Null while [plan] is not known. */
    fun next(plan: ExperimentPlan?): NextExperiment? {
        val version = plan?.let { details.version(it.versionId) } ?: return null
        return NextExperiment(plan, changes.between(version.steps, null, plan.values), otherThanCurrent(version))
    }

    fun notebook(): List<NotebookEntry> {
        val runs = details.trials.filter { it.status == TrialStatus.DONE }.map(::describe)
        val entries = (runs + details.labNotes.map(::describe)).sortedByDescending { it.at }
        return entries.mapIndexed { i, entry ->
            val above = entries.getOrNull(i - 1)
            if (entry is NotebookEntry.Note && above is NotebookEntry.Note && entry.follows(above)) entry.copy(introduced = false) else entry
        }
    }

    private fun NotebookEntry.Note.follows(above: NotebookEntry.Note) =
        by == above.by && isNewBest == above.isNewBest && at.toLocalDate() == above.at.toLocalDate()

    private fun describe(trial: Trial) = NotebookEntry.Run(
        trialId = trial.id,
        at = trial.cookedAt,
        score = trial.overallScore,
        isExperiment = trial.mode.isExperiment,
        version = details.version(trial.versionId)?.let(::otherThanCurrent),
        differences = differences(trial),
        comment = trial.notes.trim(),
        tastes = tastes(trial, details.axes),
        doubt = doubt(trial),
    )

    private fun otherThanCurrent(version: RecipeVersion): String? = version.name.takeIf { version.id != current?.id }

    /** The biggest first. An amount that today's recipe does not have, or measures in another unit, is left out. */
    private fun differences(trial: Trial): List<Changes.Change>? {
        val version = details.version(trial.versionId) ?: return null
        val own = amounts.getValue(version.id)
        if (own.size != trial.values.size) return null
        val now = own.map { amount -> sameToday(amount)?.value ?: trial.values[amount.index] }
        return changes.between(version.steps, now, trial.values).sortedByDescending { abs(it.relative) }
    }

    private fun sameToday(amount: Amount): Amount? = today.firstOrNull { it.knobId == amount.knobId && it.unit == amount.unit }

    private fun describe(note: LabNote) = NotebookEntry.Note(
        noteId = note.id,
        at = note.createdAt,
        by = note.by,
        text = note.text,
        undone = note.undone,
        canUndo = !note.undone && note.change?.let(::isInForce) == true,
        isNewBest = note.by == DecidedBy.APP && note.change is LabChange.RecipeImproved,
    )

    /** Taking back something that was changed again since would silently throw away the later change as well. */
    private fun isInForce(change: LabChange): Boolean = when (change) {
        is LabChange.KnobChanged -> details.knob(change.after.id)?.sameLimits(change.after) == true
        is LabChange.RecipeImproved ->
            amounts[change.versionId]?.let { stillHas(it, change) } == true && (change.previousVersionId == null || current?.id == change.versionId)
        is LabChange.TrustChanged -> details.trial(change.trialId)?.extra?.trust == change.after
        is LabChange.VersionAdded -> details.version(change.versionId)?.archived == false
        is LabChange.AxisAdded -> change.axis in details.recipe.customAxes
        is LabChange.WeightLearned -> true
    }

    private fun Knob.sameLimits(other: Knob) = tuning == other.tuning && unit == other.unit && min == other.min && max == other.max

    /** Whether the recipe still has the numbers that [change] brought. Other amounts may have moved on. */
    private fun stillHas(now: List<Amount>, change: LabChange.RecipeImproved): Boolean =
        now.size == change.before.size && now.size == change.after.size &&
            now.all { change.before[it.index] == change.after[it.index] || RunAmounts.same(it.value, change.after[it.index]) }

    // ---------------------------------------------------------------- Tweaks

    /**
     * What may be tweaked first, each group in the order of the recipe. While Sous Chef is [thinking], [insight] is about the
     * recipe before its last change: an old curve is better than none.
     */
    fun tweaks(insight: Insight?, thinking: Boolean): List<Tweak> = today
        .mapNotNull { amount -> details.knob(amount.knobId)?.let { describe(it, amount, insight, thinking) } }
        .sortedByDescending { it.tuning }

    private fun describe(knob: Knob, amount: Amount, insight: Insight?, thinking: Boolean): Tweak {
        val hasRuns = details.doneTrials.isNotEmpty()
        val curve = insight?.knobs?.firstOrNull { it.knobId == knob.id && it.fits(amount) }?.takeIf { hasRuns }
        val onItsWay = curve == null && hasRuns && thinking
        val verdict = curve?.verdict(amount.value) ?: Verdict.UNKNOWN
        return Tweak(
            amount = amount,
            name = knob.name.replaceFirstChar { it.uppercase() },
            view = formatter.view(amount.value, amount.unit, amount.name),
            tuning = knob.tuning,
            range = range(knob, amount),
            decidedBy = knob.decidedBy,
            reason = knob.reason.trim(),
            story = when {
                !knob.tuning -> "Experiments never change it."
                onItsWay -> "Let me think …"
                else -> verdict.inWords(amount, peak = curve?.let { inShort(snapped(it.peak, amount), amount) }.orEmpty())
            },
            picture = when {
                !knob.tuning -> Picture.None
                onItsWay -> Picture.Pending
                curve != null -> Picture.Curve(curve, amount.value, dots(knob, amount), showBest = verdict != Verdict.UNKNOWN)
                else -> Picture.None
            },
        )
    }

    /** A curve in another unit belongs to the recipe before it was edited; the new one is on its way. */
    private fun KnobInsight.fits(amount: Amount): Boolean {
        val rounding = abs(amount.value) / 1000
        return x.size > 1 && amount.value in x.first() - rounding..x.last() + rounding
    }

    private fun range(stored: Knob, amount: Amount): TweakRange {
        val knob = stored.measuredLike(amount, formatter.pantry)
        val range = Knobs.range(knob, amount.value)
        val floor = floors[amount.index]
        val low = max(snapped(range.start, amount), floor ?: Double.NEGATIVE_INFINITY)
        val high = snapped(range.endInclusive, amount)
        return TweakRange(
            low = low,
            high = high,
            lowText = inShort(low, amount),
            highText = inShort(high, amount),
            chosen = knob.min != null || knob.max != null,
            floor = floor,
            floorReason = current?.takeIf { floor != null }?.let { Safety.reason(it, amount.index) },
        )
    }

    private fun inShort(value: Double, amount: Amount) = formatter.view(value, amount.unit, amount.name).primary

    private fun snapped(value: Double, amount: Amount) = Knobs.snap(value, amount.unit, amount.kind)

    private fun dots(knob: Knob, amount: Amount): List<Dot> = details.doneTrials.filter { !it.isIgnored }.mapNotNull { trial ->
        val own = amounts[trial.versionId]?.firstOrNull { it.knobId == knob.id && it.unit == amount.unit }
        val used = own?.let { trial.values.getOrNull(it.index) }
        val score = trial.overallScore
        if (used == null || score == null) null else Dot(used, score)
    }

    // ---------------------------------------------------------------- Recipe

    fun written(): WrittenState {
        val runs = details.doneTrials.groupBy { it.versionId }
        val versions = details.versions
            .sortedWith(compareByDescending<RecipeVersion> { it.id == current?.id }.thenBy { it.archived }.thenByDescending { it.createdAt })
            .map { version ->
                val own = runs[version.id].orEmpty()
                VersionLine(
                    id = version.id,
                    name = version.name,
                    note = version.note.trim(),
                    runs = own.size,
                    best = own.filter { !it.isIgnored }.mapNotNull { it.overallScore }.maxOrNull(),
                    isCurrent = version.id == current?.id,
                    archived = version.archived,
                    steps = steps(version.steps),
                )
            }
        val steps = versions.firstOrNull { it.isCurrent }?.steps.orEmpty()
        return WrittenState(
            versionId = current?.id,
            steps = steps,
            // Equal when every improvement was taken back.
            original = current?.original?.let(::steps)?.takeIf { it != steps },
            versions = versions.takeIf { it.size > 1 }.orEmpty(),
            notes = details.recipe.notes,
        )
    }

    /** The recipe as cook mode understands it, one entry per step. */
    private fun steps(steps: List<Step>): List<WrittenStep> =
        CookPlanner.plan(steps, formatter = formatter).pages.groupBy { it.stepIndex }.values.map { pages ->
            // The timer of "Bake for 20 min" needs no line of its own.
            when (val page = pages.firstOrNull { it is CookPage.Do } ?: pages.first()) {
                is CookPage.Do -> WrittenStep(page.text, page.cards)
                is CookPage.Wait -> WrittenStep(
                    listOf(TextPiece("${page.label}, "), TextPiece(AmountFormatter.duration(page.seconds), strong = true)),
                    isWait = true,
                )
            }
        }
}
