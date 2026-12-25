package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Step

/**
 * What the cook calls the [amounts] of a recipe. There is salt in the water, in the sauce and in the salad, and "more salt" would
 * leave the cook guessing: then the step says which one.
 */
class AmountNames(private val steps: List<Step>, private val amounts: List<Amount>) {
    private val leaders = SameOven.leaders(amounts)
    private val counts = amounts.filter { leaders[it.index] == it.index }.groupingBy(Naming::label).eachCount()

    /** The steps as they are numbered on the screen; the list of a pasted recipe has no pages and no numbers. */
    private val numbers: Map<Int, Int> by lazy {
        CookPlanner.plan(steps).pages.map { it.stepIndex }.distinct().withIndex().associate { (i, step) -> step to i + 1 }
    }

    fun of(amount: Amount): String {
        val name = Naming.label(amount)
        val step = stepOf(amount) ?: return name
        return "$name (step $step)"
    }

    /** The number of the step that tells [amount] from its namesakes; null when it has none, or when the number would not help. */
    fun stepOf(amount: Amount): Int? = if ((counts[Naming.label(amount)] ?: 0) > 1) numbers[amount.stepIndex] else null
}
