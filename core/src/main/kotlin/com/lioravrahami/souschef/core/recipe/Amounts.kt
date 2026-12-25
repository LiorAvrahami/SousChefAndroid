package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.units.KitchenUnits
import com.lioravrahami.souschef.core.units.Pantry
import com.lioravrahami.souschef.core.units.Units

/**
 * One number of a recipe version: a bracketed amount in a text step, or the duration of a wait.
 * The list of all amounts of a version, in order, defines the meaning of `Trial.values`.
 */
data class Amount(
    /** Position in the version's flat list of values. */
    val index: Int,
    val stepIndex: Int,
    /** Position among the amounts of the same step. */
    val indexInStep: Int,
    val knobId: String,
    val value: Double,
    /** Unit as written between the brackets, "" for a plain count, "s" for wait steps. */
    val unit: String,
    /**
     * What the number measures, short and lower-case where natural: "water" in `1.75[cups] of water`,
     * "bake" for the time in `Bake 20[min]`, the label of a wait step. May be blank.
     */
    val name: String,
    val kind: AmountKind,
    /** Where `number[unit]` stands in the step's text; null for a wait step. */
    val span: IntRange?,
) {
    /** "3[eggs]" is as good as "3[] eggs". */
    internal val measure: String get() = if (unit == name) "" else unit

    /** [value] of this in the unit of [other], null when they cannot be compared ("3 shakes" and "2 g"). */
    internal fun inUnitOf(other: Amount, value: Double, pantry: Pantry, kitchen: KitchenUnits = KitchenUnits()): Double? {
        val from = Units.parse(measure)
        val to = Units.parse(other.measure)
        if (from == null || to == null) {
            return value.takeIf { Words.singular(measure.lowercase()) == Words.singular(other.measure.lowercase()) }
        }
        val density = listOf(other, this).firstNotNullOfOrNull { pantry.find(it.name)?.gramsPerMl }
        return Units.convert(value, from, to, density, kitchen)
    }
}
