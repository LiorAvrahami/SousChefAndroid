package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.Pantry

/*
 * What the cook has decided about an amount, in whatever unit it is measured. The limits of a knob always go with its unit; the versions
 * of a recipe may measure the same thing in another one.
 */

/** Experiments and ideas leave it as it is, because the cook wants it so. */
internal val Knob.isFixedByCook: Boolean get() = decidedBy == DecidedBy.COOK && !tuning

/** The cook has said how far it may go. */
internal val Knob.isLimitedByCook: Boolean get() = decidedBy == DecidedBy.COOK && tuning && (min != null || max != null)

/** This knob with its limits in the unit of [amount]; without limits when the units cannot be compared. */
fun Knob.measuredLike(amount: Amount, pantry: Pantry): Knob = Knobs.inUnitOf(amount, this, AmountFormatter(pantry))

/** So many [from] of an ingredient in the unit [to]; null when nobody can tell, as with cloves and grams. */
internal fun convert(value: Double, from: String, to: String, ingredient: String, pantry: Pantry): Double? =
    Knobs.convert(value, from, to, ingredient, AmountFormatter(pantry))
