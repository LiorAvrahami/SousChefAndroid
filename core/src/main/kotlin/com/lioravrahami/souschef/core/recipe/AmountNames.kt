package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Step

/**
 * What the cook calls the [amounts] of a recipe. There is salt in the water, in the sauce and in the salad, and "more salt" would
 * leave the cook guessing: then the step says which one.
 */
class AmountNames(private val steps: List<Step>, private val amounts: List<Amount>) {
    private val leaders = SameOven.leaders(amounts)
    private val counts = amounts.filter { leaders[it.index] == it.index }.groupingBy(Naming::label).eachCount()
    private val pages: List<CookPage> by lazy { CookPlanner.plan(steps).pages }

    /** The steps as they are numbered on the screen: without the list of a pasted recipe, which has no pages of its own. */
    private val numbers: Map<Int, Int> by lazy { pages.map { it.stepIndex }.distinct().withIndex().associate { (i, step) -> step to i + 1 } }

    fun of(amount: Amount): String = Naming.label(amount) + step(amount)

    /** " (step 5)" if it takes that to tell [amount] from its namesakes, else nothing. */
    fun step(amount: Amount): String = pageOf(amount)?.let { " (step ${numbers[it.stepIndex]})" } ?: ""

    /** What is done with [amount], if it takes that to tell it from its namesakes. */
    fun whereIs(amount: Amount): String? = when (val page = pageOf(amount)) {
        null -> null
        is CookPage.Do -> page.plainText
        is CookPage.Wait -> page.label
    }

    /** The page that shows [amount]; null when there is no other amount of the same name. An ingredient of a pasted list is shown where it is first used. */
    private fun pageOf(amount: Amount): CookPage? =
        if ((counts[Naming.label(amount)] ?: 0) < 2) null
        else pages.firstOrNull { page -> page is CookPage.Do && page.cards.any { it.amountIndex == amount.index } }
            ?: pages.firstOrNull { it.stepIndex == amount.stepIndex }
}
