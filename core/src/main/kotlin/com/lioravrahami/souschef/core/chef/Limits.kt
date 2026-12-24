package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.units.Pantry
import com.lioravrahami.souschef.core.units.Units

/*
 * What the cook has decided about an amount, in whatever unit it is measured. The limits of a knob always go with its unit; the versions
 * of a recipe may measure the same thing in another one.
 */

/** Experiments and ideas leave it as it is, because the cook wants it so. */
internal val Knob.isFixedByCook: Boolean get() = decidedBy == DecidedBy.COOK && !tuning

/** The cook has said how far it may go. */
internal val Knob.isLimitedByCook: Boolean get() = decidedBy == DecidedBy.COOK && tuning && (min != null || max != null)

/** This knob with its limits in the unit of [amount]; without limits when the units cannot be compared. */
fun Knob.measuredLike(amount: Amount, pantry: Pantry): Knob {
    if (unit == amount.unit) return this
    fun converted(limit: Double?) = limit?.let { convert(it, unit, amount.unit, amount.name, pantry) }
    return copy(unit = amount.unit, min = converted(min), max = converted(max))
}

/** So many [from] of an ingredient in the unit [to]; null when nobody can tell, as with cloves and grams. */
internal fun convert(value: Double, from: String, to: String, ingredient: String, pantry: Pantry): Double? {
    if (isSameUnit(from, to)) return value
    return Units.convert(value, Units.parse(from) ?: return null, Units.parse(to) ?: return null, pantry.find(ingredient)?.gramsPerMl)
}

/** "cup" and "cups", "clove" and "cloves". */
private fun isSameUnit(a: String, b: String): Boolean {
    val known = Units.parse(a)
    if (known != null || Units.parse(b) != null) return known == Units.parse(b)
    fun one(unit: String) = unit.trim().lowercase().removeSuffix("s")
    return one(a) == one(b)
}
