package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.Numbers
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.Safety
import com.lioravrahami.souschef.core.recipe.SameOven
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.Pantry
import kotlin.math.abs

/**
 * What the recipe would get from a run, amount by amount. A rating is about a whole dinner. It says nothing against the salt the cook has
 * fixed, and a chicken that tasted good after half the time is no reason to roast the next one that short: only the cook may
 * decide such a thing, by hand.
 */
internal class CarryOver(private val details: RecipeDetails, pantry: Pantry) {
    private val measures = AmountFormatter(pantry)
    private val today: Map<String, Amount> = RecipeText.amounts(details.current?.steps.orEmpty()).associateBy { it.knobId }

    /**
     * The amounts of [run] as far as they may become those of its version: what somebody has fixed stays as it is today, what has limits
     * ends there, and no time or temperature goes below what is safe. Null when the run no longer fits the version, or when
     * the version itself has something the cook has ruled out: then only the cook can make it the recipe.
     */
    fun from(run: Trial): List<Double>? {
        val version = details.version(run.versionId)?.takeIf(details::mayBeCooked) ?: return null
        val amounts = RecipeText.amounts(version.steps)
        if (amounts.size != run.values.size || version.id != details.current?.id && amounts.any(::isRuledOut)) return null
        val floors = Safety.floors(version)
        val allowed = amounts.map { allowed(it, floors[it.index] ?: Double.NEGATIVE_INFINITY) }
        val leaders = SameOven.leaders(amounts)
        return amounts.map { amount ->
            val used = run.values[amount.index]
            // What holds for the oven in one place of the text holds for it everywhere.
            val same = amounts.indices.filter { leaders[it] == leaders[amount.index] && run.values[it] == used }.map(allowed::get)
            asWritten(amount, used).coerceIn(same.maxOf { it.start }, same.minOf { it.endInclusive })
        }
    }

    /** How far an amount may go without the cook being asked, and never below its safety [floor]. What it is today is always allowed. */
    private fun allowed(amount: Amount, floor: Double): ClosedFloatingPointRange<Double> {
        val knob = details.knob(amount.knobId)?.let { Knobs.inUnitOf(amount, it, measures) }
        // What only the app has fixed is a measure for experiments, not a decision: a dinner with more flour may well be the better one.
        if (knob != null && !knob.tuning && knob.decidedBy != DecidedBy.APP) return amount.value..amount.value
        // The limits as the cook reads them.
        val lowest = knob?.min?.let { minOf(snapped(amount, it), amount.value) } ?: Double.NEGATIVE_INFINITY
        val highest = knob?.max?.let { maxOf(snapped(amount, it), amount.value) } ?: Double.POSITIVE_INFINITY
        return maxOf(lowest, floor)..highest
    }

    /** The timer may have counted 17:12, but a recipe says 17 minutes. And what was cooked as it is written has not changed. */
    private fun asWritten(amount: Amount, used: Double): Double {
        val value = RecipeText.usable(used, amount.value)
        return if (Numbers.same(value, amount.value)) amount.value else if (amount.kind == AmountKind.TIME) snapped(amount, value) else value
    }

    private fun snapped(amount: Amount, value: Double) = Knobs.snap(value, amount.unit, amount.kind)

    /** Whether the [amount] of another version is against the cook's word about today's recipe. */
    private fun isRuledOut(amount: Amount): Boolean {
        val knob = details.knob(amount.knobId)?.takeIf { it.decidedBy == DecidedBy.COOK }?.let { Knobs.inUnitOf(amount, it, measures) } ?: return false
        val min = knob.min
        val max = knob.max
        if (knob.tuning) return min != null && amount.value < min * (1 - ROUNDING) || max != null && amount.value > max * (1 + ROUNDING)
        val now = today[amount.knobId] ?: return false
        val fixed = Knobs.convert(now.value, now.unit, amount.unit, amount.name, measures) ?: return true
        return abs(fixed - amount.value) > ROUNDING * abs(fixed)
    }

    private companion object {
        /** 1¾ cups and 414 g are the same water. */
        const val ROUNDING = 0.04
    }
}
