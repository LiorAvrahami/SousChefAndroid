package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.Pantry

/** Gives every amount a lasting identity and knows how far and in which steps it may be turned. */
object Knobs {
    /** Steps whose amounts all carry knob ids, and every knob of the recipe (old ones are kept). */
    data class Assigned(val steps: List<Step>, val knobs: List<Knob>)

    /**
     * Assigns a knob to every amount of [steps]. Ids already present (and known) are kept. Otherwise an
     * amount takes over the knob of the matching amount in [previous] (same place in an unchanged
     * sentence, else same kind and name), else gets a new knob with a readable id made from its name:
     * "water", "bake_time", "oven_temperature", "salt_2". No id is used twice within the steps.
     * New knobs start with `tuning = true`, except amounts whose legacy lock is set
     * ([Step.Text.locked], [Step.Wait.locked]): those are fixed, decided by the cook, and the legacy
     * lock is cleared. A kept knob follows the amount's current unit; its range is converted, or dropped when
     * the units cannot be converted.
     */
    fun assign(
        steps: List<Step>,
        known: List<Knob>,
        previous: List<Step> = emptyList(),
        pantry: Pantry = Pantry(),
    ): Assigned = TODO()

    /**
     * Brings a whole recipe (new, imported or from the old app) into shape: all versions assigned
     * (oldest first, each one compared with its parent or predecessor), brain.knobs complete,
     * `currentVersionId` set. Idempotent.
     */
    fun sync(recipe: Recipe, versions: List<RecipeVersion>, pantry: Pantry = Pantry()): Pair<Recipe, List<RecipeVersion>> = TODO()

    /**
     * The search range of a knob around its [current] value, in the knob's unit: [Knob.min]/[Knob.max] where
     * set, else half to double for ingredients, 0.6 to 1.7 times for times, ±30 °C (±55 °F) for
     * temperatures. Always contains [current]; never reaches zero.
     */
    fun range(knob: Knob, current: Double): ClosedFloatingPointRange<Double> = TODO()

    /**
     * [value] rounded to something a cook can measure, in the unit as written: grams to 5 from 100 up,
     * to 1 from 10 up, to 0.5 below; cups to a tablespoon from half a cup up, else to a teaspoon; tablespoons
     * to ½, teaspoons to ¼ (⅛ below 1); other volumes like grams; times to 15 s below 5 min, 30 s below 15 min,
     * 1 min below 1 h, 5 min above; temperatures to 5; pieces to ½ below 10, else whole. Never 0 for a positive value.
     */
    fun snap(value: Double, unit: String, kind: AmountKind): Double = TODO()

    /** The step used by [snap] around [value]. */
    fun resolution(value: Double, unit: String, kind: AmountKind): Double = TODO()
}
