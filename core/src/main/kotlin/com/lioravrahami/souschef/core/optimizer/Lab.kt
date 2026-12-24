package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Insight
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Trial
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
    fun plan(details: RecipeDetails, boldness: Boldness = Boldness.BALANCED): ExperimentPlan = TODO()

    /** What has been learned so far, for display. Works with zero runs (then only the priors speak). */
    fun insight(details: RecipeDetails): Insight = TODO()

    /**
     * The run whose amounts should become the recipe: believed (with ratings noise taken into account, not
     * just by its raw score) to be better than the current recipe, and tried for real. A run whose promotion the cook has
     * taken back (an undone `LabChange.RecipeImproved` note) is never proposed again. Null = keep the recipe.
     */
    fun winner(details: RecipeDetails): Trial? = TODO()

    /**
     * Fingerprint of everything a plan depends on: steps, numbers, knobs, links, beliefs, axes, rated runs
     * and [boldness]. Two states with the same basis get the same plan.
     */
    fun basis(details: RecipeDetails, boldness: Boldness): String = TODO()
}
