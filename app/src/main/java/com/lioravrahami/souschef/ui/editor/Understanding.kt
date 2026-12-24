package com.lioravrahami.souschef.ui.editor

import androidx.compose.runtime.Immutable
import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.CookPlanner
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.AmountFormatter

/** One thing the app has found in a sentence: "flour  240 g · 2 cups" or "timer  20 min". */
@Immutable
internal data class Chip(val name: String, val value: String, val isTimer: Boolean = false)

/** Shows the cook, while they write, what their words will turn into when it is time to cook. */
internal object Understanding {
    /** The chips of every step. Made by the planner of the cooking pages, so that they promise nothing that will not happen. */
    fun of(steps: List<Step>, formatter: AmountFormatter): List<List<Chip>> {
        val pages = CookPlanner.plan(steps, formatter = formatter).pages
        val cards = pages.filterIsInstance<CookPage.Do>().flatMap { it.cards }.associateBy { it.amountIndex }
        val timers = pages.filterIsInstance<CookPage.Wait>().mapTo(HashSet()) { it.amountIndex }
        val amounts = RecipeText.amounts(steps).filter { it.span != null }.groupBy { it.stepIndex }
        return steps.indices.map { step ->
            amounts[step].orEmpty().map { amount ->
                val card = cards[amount.index]
                if (card != null) Chip(card.name, card.view.oneLine) else chip(amount, amount.index in timers, formatter)
            }
        }
    }

    private fun chip(amount: Amount, startsTimer: Boolean, formatter: AmountFormatter): Chip = when {
        startsTimer -> Chip("timer", AmountFormatter.valueText(amount.value, amount.unit), isTimer = true)
        amount.kind == AmountKind.INGREDIENT -> Chip(amount.name, formatter.view(amount.value, amount.unit, amount.name).oneLine)
        else -> Chip(amount.name, AmountFormatter.valueText(amount.value, amount.unit))
    }
}
