package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountFormatter

/** Compiles recipe steps into the pages of a cooking session. */
object CookPlanner {
    /**
     * @param steps the version being cooked; its written numbers are "the usual" amounts.
     * @param values this run's amounts (null = as written).
     * @param scale batch size; multiplies ingredients, never times or temperatures.
     *
     * Rules:
     * - a text step becomes a [CookPage.Do]; ingredient amounts with a name move out of the sentence into
     *   cards, other numbers stay in the sentence as strong pieces ("Bake at **180 °C** for **20 min**");
     * - every time amount in a text step also adds a [CookPage.Wait] right after it, labelled from the
     *   sentence ("Bake"), except recurring ones ("stir every 5 min") and ones directly followed by a
     *   wait step of the same duration;
     * - a wait step becomes a [CookPage.Wait];
     * - a value that differs from the written one marks its piece as changed / fills `usual`.
     */
    fun plan(
        steps: List<Step>,
        values: List<Double>? = null,
        scale: Double = 1.0,
        formatter: AmountFormatter = AmountFormatter(),
    ): CookPlan = TODO()
}
