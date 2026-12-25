package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.Safety
import com.lioravrahami.souschef.core.recipe.SameOven
import com.lioravrahami.souschef.core.units.AmountFormatter

/**
 * "Next time try exactly this." The wish is the cook's own, but it comes through the words of an AI, and weeks may pass until it is
 * cooked. So only the wished amounts are remembered; everything else is taken from the recipe on that day, and what the cook has
 * decided by then holds.
 */
internal class WishRules(private val details: RecipeDetails, private val measures: AmountFormatter) {
    private val recipe = details.current
    private val amounts = RecipeText.amounts(recipe?.steps.orEmpty())
    private val leaders = SameOven.leaders(amounts)
    private val floors by lazy { recipe?.let(Safety::floors).orEmpty() }

    /** Everywhere [amount] stands in the steps: the oven is preheated and used, but it is one oven. */
    private fun placesOf(amount: Amount): List<Amount> = amounts.filter { leaders[it.index] == leaders[amount.index] }
    private fun knobsOf(amount: Amount): List<Knob> = placesOf(amount).mapNotNull { details.knob(it.knobId)?.measuredLike(it, measures) }
    private fun floorOf(amount: Amount): Double? = placesOf(amount).mapNotNull { floors[it.index] }.maxOrNull()

    /** What the [values] by knob ask of [amount]. For an oven it is enough to name one of its places. */
    fun wishFor(amount: Amount, values: Map<String, Double>): Double? =
        values[amount.knobId] ?: placesOf(amount).firstNotNullOfOrNull { values[it.knobId] }

    /** What of a [plan] with a wish can be cooked today. Null when it was cooked already, or when nothing is left of it. */
    fun today(plan: ExperimentPlan): ExperimentPlan? {
        if (recipe == null || details.trials.any { it.mode.isExperiment && it.createdAt > plan.madeAt }) return null
        val wished = plan.wish.associate { wish ->
            wish.knobId to amounts.firstOrNull { it.knobId == wish.knobId }?.let { convert(wish.value, wish.unit, it.unit, it.name, measures) }
        }
        val values = amounts.map { amount -> wished[amount.knobId]?.let { possible(amount, it) } ?: amount.value }
        if (values == amounts.map { it.value }) return null
        val isComplete = wished.all { (id, value) -> amounts.any { it.knobId == id && values[it.index] == value } }
        return plan.copy(versionId = recipe.id, values = values, why = if (isComplete) plan.why else IN_PART)
    }

    /** How much of a wish for [amount] may be cooked: nothing against the cook's own decisions, and nothing below what is safe. */
    fun possible(amount: Amount, wished: Double): Double {
        val knobs = knobsOf(amount)
        if (knobs.any { it.isFixedByCook }) return amount.value
        val allowed = knobs.filter { it.isLimitedByCook }.fold(wished) { value, knob -> value.coerceIn(Knobs.range(knob, amount.value)) }
        return maxOf(allowed, floorOf(amount) ?: allowed)
    }

    /** Why it cannot be as [wished], after "because". */
    fun whyNot(amount: Amount, wished: Double): String = when {
        knobsOf(amount).any { it.isFixedByCook } -> "you want that to stay as it is"
        wished < (floorOf(amount) ?: wished) -> "less may not be safe to eat"
        else -> "that is the limit you have set"
    }

    companion object {
        const val IN_PART = "What you have asked for, as far as it is possible."
    }
}
