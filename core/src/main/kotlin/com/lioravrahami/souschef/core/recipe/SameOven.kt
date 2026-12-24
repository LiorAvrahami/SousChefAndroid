package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind

/** "Preheat the oven to 180 °C ... bake at 180 °C": two places in the text, one oven. */
object SameOven {
    /**
     * For each of the [amounts] of a version the index of the one it follows: the first temperature with the same name and value.
     * Everything else follows itself.
     */
    fun leaders(amounts: List<Amount>): List<Int> = amounts.map { amount ->
        if (amount.kind != AmountKind.TEMPERATURE) amount.index
        else amounts.first { it.kind == amount.kind && it.name == amount.name && it.unit == amount.unit && Numbers.same(it.value, amount.value) }.index
    }
}
