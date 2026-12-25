package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.RecipeDetails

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

    /** The [amounts] of a version, those that are one and the same together. */
    fun together(amounts: List<Amount>): List<List<Amount>> {
        val leaders = leaders(amounts)
        return amounts.groupBy { leaders[it.index] }.values.toList()
    }

    /** The [knobs] of all places of an oven as one: what was decided about one of them holds for the oven, and of several limits the narrowest. */
    fun asOne(knobs: List<Knob>): Knob {
        val word = knobs.firstOrNull { !it.tuning } ?: knobs.firstOrNull { it.min != null || it.max != null } ?: knobs.first()
        return knobs.first().copy(
            tuning = word.tuning, decidedBy = word.decidedBy, reason = word.reason,
            min = knobs.mapNotNull { it.min }.maxOrNull(), max = knobs.mapNotNull { it.max }.minOrNull(),
        )
    }

    /** All knobs that stand for the same thing as [knobId] in today's recipe, itself first. */
    fun places(details: RecipeDetails, knobId: String): List<String> {
        val oven = together(RecipeText.amounts(details.current?.steps.orEmpty())).firstOrNull { places -> places.any { it.knobId == knobId } }
        return (listOf(knobId) + oven.orEmpty().map { it.knobId }).distinct()
    }

    /** [knobs] with what was decided in [word] about one place of an oven stored for the [places] as well. */
    fun decided(knobs: List<Knob>, word: Knob, places: Collection<String>): List<Knob> = knobs.map {
        if (it.id in places) it.copy(tuning = word.tuning, unit = word.unit, min = word.min, max = word.max, decidedBy = word.decidedBy, reason = word.reason) else it
    }

    /** A place that was written later has not heard yet what the cook has decided about the oven. */
    fun withTheCooksWord(knobs: List<Knob>, amounts: List<Amount>): List<Knob> =
        together(amounts).filter { it.size > 1 }.fold(knobs) { all, oven ->
            val places = oven.map { it.knobId }
            val (decided, others) = all.filter { it.id in places }.partition { it.decidedBy == DecidedBy.COOK }
            val word = decided.firstOrNull { !it.tuning } ?: decided.firstOrNull()
            if (word == null) all else decided(all, word, others.map { it.id })
        }
}
