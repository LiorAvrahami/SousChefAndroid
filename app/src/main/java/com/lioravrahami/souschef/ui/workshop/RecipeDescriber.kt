package com.lioravrahami.souschef.ui.workshop

import com.lioravrahami.souschef.core.chef.DecisionRules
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
import com.lioravrahami.souschef.core.optimizer.Batches
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.AmountNames
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.CookPlanner
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.Safety
import com.lioravrahami.souschef.core.recipe.SameOven
import com.lioravrahami.souschef.core.recipe.TextPiece
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.ui.rate.NextExperiment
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
    private val batches = Batches(details)

    /** Runs that teach nothing: the cook or Sous Chef has said so, or the batch was much bigger or smaller than usual. */
    private val Trial.isLeftOut: Boolean get() = isIgnored || !batches.isUsual(this)

    // ---------------------------------------------------------------- Experiments

    fun runs(): List<ScoredRun> = details.doneTrials.map {
        ScoredRun(it.id, it.cookedAt, it.overallScore ?: 0.0, it.mode.isExperiment, it.isLeftOut)
    }

    /** Null while [plan] is not known. */
    fun next(plan: ExperimentPlan?): NextExperiment? {
        val version = plan?.let { details.version(it.versionId) } ?: return null
        return NextExperiment(plan, changes.between(version.steps, null, plan.values), otherThanCurrent(version))
    }

    fun notebook(): List<NotebookEntry> {
        val runs = details.trials.filter { it.status == TrialStatus.DONE }.map(::describe)
        val undoable = DecisionRules.undoable(details)
        val entries = (runs + details.labNotes.map { describe(it, canUndo = it.id in undoable) }).sortedByDescending { it.at }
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
        doubt = doubt(trial) ?: "Doesn't count: ${AmountFormatter.number(trial.scale)}× batch".takeIf { !batches.isUsual(trial) },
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

    private fun describe(note: LabNote, canUndo: Boolean) = NotebookEntry.Note(
        noteId = note.id,
        at = note.createdAt,
        by = note.by,
        text = note.text,
        undone = note.undone,
        canUndo = canUndo,
        isNewBest = note.by == DecidedBy.APP && note.change is LabChange.RecipeImproved,
    )

    // ---------------------------------------------------------------- Tweaks

    /**
     * What may be tweaked first, each group in the order of the recipe. While Sous Chef is [thinking], [insight] is about the
     * recipe before its last change: an old curve is better than none.
     */
    fun tweaks(insight: Insight?, thinking: Boolean): List<Tweak> = today
        // The oven is preheated and used, but it is one oven.
        .filter { leaders[it.index] == it.index }
        .mapNotNull { amount -> knobOf(amount)?.let { describe(it, amount, insight, thinking) } }
        .sortedByDescending { it.tuning }

    private val leaders = SameOven.leaders(today)
    private val names = AmountNames(current?.steps.orEmpty(), today)

    /** With an oven, the word about any of its places holds for all of them. */
    private fun knobOf(amount: Amount): Knob? {
        val all = today.filter { leaders[it.index] == amount.index }.mapNotNull { details.knob(it.knobId) }
        val own = all.firstOrNull() ?: return null
        return (if (own.tuning) all.firstOrNull { !it.tuning } else null)?.let { own.copy(tuning = false, decidedBy = it.decidedBy, reason = it.reason) } ?: own
    }

    /** What is done in the step of [amount], if it takes that to tell it from another one. */
    private fun whereIs(amount: Amount): String? {
        names.stepOf(amount) ?: return null
        val page = CookPlanner.plan(current?.steps.orEmpty(), formatter = formatter).pages.first { it.stepIndex == amount.stepIndex }
        return if (page is CookPage.Do) page.plainText else (page as CookPage.Wait).label
    }

    private fun describe(knob: Knob, amount: Amount, insight: Insight?, thinking: Boolean): Tweak {
        val hasRuns = details.doneTrials.isNotEmpty()
        val curve = insight?.knobs?.firstOrNull { it.knobId == knob.id && it.fits(amount) }?.takeIf { hasRuns }
        val onItsWay = curve == null && hasRuns && thinking
        val verdict = curve?.verdict(amount.value) ?: Verdict.UNKNOWN
        return Tweak(
            amount = amount,
            name = names.of(amount).replaceFirstChar { it.uppercase() },
            where = whereIs(amount),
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
        val knob = Knobs.inUnitOf(amount, stored, formatter)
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

    private fun dots(knob: Knob, amount: Amount): List<Dot> = details.doneTrials.filter { !it.isLeftOut }.mapNotNull { trial ->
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
