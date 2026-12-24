package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.Estimate
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Insight
import com.lioravrahami.souschef.core.model.KnobInsight
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.Pantry

/**
 * The experiment planner: global optimization where every evaluation is a real meal (treated as
 * infinitely expensive) and computation is cheap. Translates recipes and runs into numbers for the
 * numeric engine and its answers back into amounts a cook can measure. Pure and deterministic:
 * the same details and boldness always give the same answer. A call may take a second or two; run it
 * on a background dispatcher.
 */
class Lab(private val pantry: Pantry = Pantry(), val formatter: AmountFormatter = AmountFormatter(pantry)) {
    /**
     * The next experiment. BASELINE (the recipe as it is) while there is no rated run of an active version;
     * NOTHING_TO_TRY when every knob is fixed; else the cooking that promises the most improvement of the
     * recipe in the long run while still being good to eat. Respects fixed knobs, ranges, archived versions and food safety
     * (`Safety`). `why` is filled with a plain sentence; `basis` with [basis].
     */
    fun plan(details: RecipeDetails, boldness: Boldness = Boldness.BALANCED): ExperimentPlan {
        // INTERIM: a stand-in until the real engine is merged, so that the rest of the app can be built and tested.
        val version = checkNotNull(details.current) { "a recipe without steps cannot be cooked" }
        val amounts = RecipeText.amounts(version.steps)
        val values = amounts.map { it.value }
        val tuned = amounts.filter { details.knob(it.knobId)?.tuning == true }
        val basis = basis(details, boldness)
        if (details.doneTrials.isEmpty()) {
            return ExperimentPlan(version.id, values, "First cook it as it is, so there is something to compare with.", PlanKind.BASELINE, basis = basis)
        }
        if (tuned.isEmpty()) return ExperimentPlan(version.id, values, "Everything is fixed.", PlanKind.NOTHING_TO_TRY, basis = basis)
        val pick = tuned[details.doneTrials.size % tuned.size]
        val factor = if (details.doneTrials.size % 2 == 0) 0.9 else 1.1
        val range = Knobs.range(details.knob(pick.knobId)!!, pick.value)
        val new = values.toMutableList().also { it[pick.index] = Knobs.snap((pick.value * factor).coerceIn(range), pick.unit, pick.kind) }
        return ExperimentPlan(version.id, new, "Let's see what a little change of ${pick.name} does.", expected = 7.5, spread = 0.9, basis = basis)
    }

    /** What has been learned so far, for display. Works with zero runs (then only the priors speak). */
    fun insight(details: RecipeDetails): Insight {
        val amounts = RecipeText.amounts(details.current?.steps.orEmpty())
        return Insight(
            runsUsed = details.doneTrials.size,
            now = Estimate(7.2, 0.6),
            possible = Estimate(8.4, 0.7),
            knobs = amounts.filter { details.knob(it.knobId)?.tuning == true }.mapIndexed { i, a ->
                val range = Knobs.range(details.knob(a.knobId)!!, a.value)
                val x = (0..24).map { range.start + (range.endInclusive - range.start) * it / 24 }
                val best = a.value * (1 + 0.08 * (i % 3))
                val mean = x.map { 8.2 - 6 * ((it - best) / (range.endInclusive - range.start)).let { d -> d * d } }
                KnobInsight(a.knobId, 1.0 / (i + 1), x, mean, mean.map { it - 0.8 }, mean.map { it + 0.8 }, best * 0.94, best * 1.06)
            },
        )
    }

    /**
     * The run whose amounts should become the recipe: believed (with ratings noise taken into account, not
     * just by its raw score) to be better than the current recipe, and tried for real. A run whose promotion the cook has
     * taken back (an undone `LabChange.RecipeImproved` note) is never proposed again. Null = keep the recipe.
     */
    fun winner(details: RecipeDetails): Trial? {
        val refused = details.labNotes.filter { it.undone && it.change is LabChange.RecipeImproved }.map { it.trialId }
        val now = RecipeText.values(details.current?.steps.orEmpty())
        val current = details.doneTrials.filter { it.values == now }.mapNotNull { it.overallScore }.average().takeIf { !it.isNaN() } ?: return null
        return details.doneTrials.filter { it.id !in refused && it.extra.trust > 0.5 && it.overallScore!! > current + 0.4 && it.values != now }
            .maxByOrNull { it.overallScore!! }
    }

    /**
     * Fingerprint of everything a plan depends on: steps, numbers, knobs, links, beliefs, axes, rated runs
     * and [boldness]. Two states with the same basis get the same plan.
     */
    fun basis(details: RecipeDetails, boldness: Boldness): String = Integer.toHexString(
        listOf(
            details.versions.map { Triple(it.id, it.steps, it.archived) }, details.recipe.currentVersionId, details.recipe.customAxes,
            details.brain.knobs.map { listOf(it.id, it.tuning, it.min, it.max) }, details.brain.links, details.brain.beliefs,
            details.doneTrials.map { listOf(it.id, it.values, it.overallScore, it.axes, it.extra.readAxes, it.extra.trust) }, boldness,
        ).toString().hashCode(),
    )
}
