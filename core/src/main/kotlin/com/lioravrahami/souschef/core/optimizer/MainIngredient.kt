package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.Dimension
import com.lioravrahami.souschef.core.units.Pantry
import com.lioravrahami.souschef.core.units.Units

/**
 * Twice of everything is the same dish, only more of it. So one ingredient has to stay as it is, and the others are tuned
 * against it, the way bakers count everything in percent of the flour. The app picks the main ingredient; the cook and Sous
 * Chef may decide otherwise.
 */
internal object MainIngredient {
    const val REASON = "The other amounts are measured against it."

    /** Fixes the main ingredient of the current version, unless somebody has decided about it already. */
    fun hold(details: RecipeDetails, pantry: Pantry): RecipeDetails {
        val amounts = RecipeText.amounts(details.current?.steps ?: return details)
        val knobs = details.brain.knobs
        fun isHeld(id: String) = details.knob(id)?.let { !it.tuning && it.reason == REASON } ?: false
        if (amounts.any { isHeld(it.knobId) }) return details
        val main = find(amounts, pantry)?.knobId?.takeIf { details.knob(it)?.decidedBy == DecidedBy.APP }
        val new = knobs.map { knob ->
            when {
                knob.id == main -> knob.copy(tuning = false, reason = REASON)
                // The main ingredient of an earlier form of the recipe is one like any other now.
                isHeld(knob.id) -> knob.copy(tuning = true, reason = "")
                else -> knob
            }
        }
        return if (new == knobs) details else details.copy(recipe = details.recipe.copy(brain = details.brain.copy(knobs = new)))
    }

    /**
     * The heaviest thing that is not a liquid; in a soup or a cup of tea, where the rest hardly weighs anything, the liquid. Null
     * when there is only a bit of seasoning: then it belongs to something without a number ("salt the steak").
     */
    private fun find(amounts: List<Amount>, pantry: Pantry): Amount? {
        val weighed = amounts.filter { it.kind == AmountKind.INGREDIENT }.associateWith { grams(it, pantry) ?: 0.0 }
        val heaviest = weighed.maxByOrNull { it.value }?.takeIf { it.value >= A_BIT } ?: return null
        val solid = weighed.filterKeys { KitchenSense.effect("moisture", it.name) < 1 }.maxByOrNull { it.value }
        return if (solid != null && solid.value >= heaviest.value * WORTH_COUNTING) solid.key else heaviest.key
    }

    private fun grams(amount: Amount, pantry: Pantry): Double? {
        val fact = pantry.find(amount.name)
        val unit = Units.parse(amount.unit)
        return when {
            unit == null -> if (amount.unit.isEmpty()) fact?.gramsPerPiece?.times(amount.value) else null
            unit.dimension == Dimension.MASS -> amount.value * unit.toBase
            unit.dimension == Dimension.VOLUME -> amount.value * unit.toBase * (fact?.gramsPerMl ?: 1.0)
            else -> null
        }
    }

    /** Less than this many grams is seasoning. */
    private const val A_BIT = 40.0

    /** Share of the liquid's weight from which on something is more than a flavour. */
    private const val WORTH_COUNTING = 0.2
}
