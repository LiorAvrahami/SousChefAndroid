package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.Units
import kotlin.math.abs
import kotlin.math.roundToInt

/** Says in words how one set of values differs from another. */
class Changes(private val formatter: AmountFormatter = AmountFormatter()) {
    /** One amount whose value differs. */
    data class Change(
        val amount: Amount,
        val from: Double,
        val to: Double,
        /** "water", "bake time", "oven temperature"; "salt (step 5)" if the recipe takes salt more than once. */
        val name: String,
        /** "420 g", "20 min", "180 °C", "2 eggs". */
        val fromText: String,
        val toText: String,
        /** +0.1 = 10 % more; for temperatures the difference in degrees is more telling, see [short]. */
        val relative: Double,
        /** Everywhere this amount stands in the steps: the oven is preheated and used, but it is one oven. */
        val places: List<Int> = listOf(amount.index),
    ) {
        /** "water 420 → 440 g" with the full forms: "water: 420 g → 440 g". */
        val text: String get() = "$name: $fromText → $toText"

        /** "+5 % water", "−10 °C", "+2 min bake". */
        val short: String get() = shortText

        internal var shortText: String = ""
    }

    /** The amounts of [steps] that differ between [from] (null = as written) and [to]; empty if sizes do not match. */
    fun between(steps: List<Step>, from: List<Double>?, to: List<Double>): List<Change> {
        val amounts = RecipeText.amounts(steps)
        if (to.size != amounts.size || from != null && from.size != amounts.size) return emptyList()
        val names by lazy { AmountNames(steps, amounts) }
        val changes = amounts.mapNotNull { amount ->
            val before = RecipeText.usable(from?.get(amount.index) ?: amount.value, amount.value)
            val after = RecipeText.usable(to[amount.index], amount.value)
            if (isSame(amount, before, after)) null else change(amount, names.of(amount), before, after)
        }
        val leaders = SameOven.leaders(amounts)
        return changes.groupBy { Triple(leaders[it.amount.index], it.from, it.to) }.values.map { same ->
            if (same.size == 1) same[0]
            else same[0].copy(places = same.map { it.amount.index }).also { it.shortText = same[0].shortText }
        }
    }

    /** Timers count whole seconds. */
    private fun isSame(amount: Amount, a: Double, b: Double) =
        if (amount.span == null) a.roundToInt() == b.roundToInt() else Numbers.same(a, b)

    private fun change(amount: Amount, name: String, from: Double, to: Double): Change {
        val texts = describe(amount, from) to describe(amount, to)
        // Too close for measuring cups: then the plain numbers have to tell the difference.
        val (fromText, toText) = if (texts.first != texts.second) texts else plain(amount, from) to plain(amount, to)
        val change = Change(amount, from, to, name, fromText, toText, relative = if (from > 0) to / from - 1 else 1.0)
        change.shortText = short(change)
        return change
    }

    private fun describe(amount: Amount, value: Double): String {
        val view = formatter.view(value, amount.unit, amount.name)
        return if (amount.kind == AmountKind.INGREDIENT && amount.unit.isEmpty()) plain(amount, value) else view.primary
    }

    private fun plain(amount: Amount, value: Double): String =
        AmountFormatter.number(value) + " " + amount.unit.ifEmpty { Naming.label(amount) }

    private fun short(change: Change): String {
        val sign = if (change.to > change.from) "+" else "−"
        val difference = abs(change.to - change.from)
        return when (change.amount.kind) {
            AmountKind.TEMPERATURE -> sign + AmountFormatter.temperature(difference, change.amount.unit)
            AmountKind.TIME -> {
                val seconds = (difference * (Units.parse(change.amount.unit)?.toBase ?: 1.0)).roundToInt()
                "$sign${AmountFormatter.duration(seconds)} ${change.name.replace(TIME, "").trim()}".trim()
            }
            AmountKind.INGREDIENT -> when {
                change.from > 0 -> "$sign${percent(abs(change.relative))} % ${change.name}"
                else -> "$sign${change.toText} ${change.name}"
            }
        }
    }

    /** "+2 min bake", "+2 min bake (step 5)" */
    private val TIME = Regex(""" ?time(?=$| \()""")

    /** Whole percents; tenths where that would say 0. */
    private fun percent(share: Double): String =
        if (share >= 0.01) "${(share * 100).roundToInt()}" else Numbers.write(maxOf(1, (share * 1000).roundToInt()) / 10.0)
}
