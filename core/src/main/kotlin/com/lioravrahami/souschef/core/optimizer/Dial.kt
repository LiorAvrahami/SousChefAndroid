package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.units.MeasureUnit
import com.lioravrahami.souschef.core.units.Units
import kotlin.math.abs
import kotlin.math.ln

/**
 * One amount as the optimizer sees it: a dial with *notches*. One notch is a change that a cook clearly tastes, a quarter
 * more or less of an ingredient or a time, or 10 °C in the oven. Notch 0 is where the recipe started. That way salt in
 * teaspoons and water in millilitres are the same kind of thing, and one set of assumptions fits all.
 */
internal class Dial(
    val knobId: String,
    val kind: AmountKind,
    private val unit: String,
    /** The amount the recipe started with. */
    start: Double,
    /** Where an experiment may turn it, in [unit]. */
    range: ClosedFloatingPointRange<Double>,
    /** Values that must be reachable even if nobody could measure them, such as the current amount of the recipe. */
    keep: List<Double> = emptyList(),
) {
    /** Everything a cook can measure within the range, ascending, and the same in notches. */
    val values: DoubleArray = measurable(range, keep)
    val notches: DoubleArray = DoubleArray(values.size) { notches(kind, unit, start, values[it]) }

    /** Index of the measurable value closest to [notch]. */
    fun closest(notch: Double): Int {
        val i = notches.binarySearch(notch).let { if (it >= 0) return it else -it - 1 }
        return when {
            i == 0 -> 0
            i == notches.size -> i - 1
            notch - notches[i - 1] < notches[i] - notch -> i - 1
            else -> i
        }
    }

    private fun measurable(range: ClosedFloatingPointRange<Double>, keep: List<Double>): DoubleArray {
        val found = sortedSetOf<Double>()
        var value = Knobs.snap(range.start, unit, kind)
        // Four litres of water need no steps of five millilitres.
        val least = (range.endInclusive - range.start) / (MOST_VALUES - 1)
        while (value <= range.endInclusive + TINY && found.size < MOST_VALUES) {
            if (value >= range.start - TINY) found += value
            val step = maxOf(Knobs.resolution(value, unit, kind), least)
            value = Knobs.snap(value + step * (1 + TINY), unit, kind).let { next -> if (next > value + TINY) next else value + step }
        }
        for (extra in keep) {
            if (extra in range.start - TINY..range.endInclusive + TINY && found.none { abs(it - extra) < TINY }) found += extra
        }
        if (found.isEmpty()) found += range.start
        return found.toDoubleArray()
    }

    companion object {
        private val QUARTER = ln(1.25)

        /** Less than this part of the start is as good as nothing, however many times it could still be halved. */
        private const val LEAST = 0.15
        private const val TINY = 1e-9
        private const val MOST_VALUES = 400

        /** How far [value] is from [start], in notches. */
        fun notches(kind: AmountKind, unit: String, start: Double, value: Double): Double {
            if (kind == AmountKind.TEMPERATURE) return (value - start) / if (Units.parse(unit) == MeasureUnit.FAHRENHEIT) 18.0 else 10.0
            if (start <= 0 && value <= 0) return 0.0
            // There is no "a quarter more" of nothing.
            val from = if (start > 0) start else Knobs.resolution(0.0, unit, kind)
            return ln(maxOf(value, from * LEAST) / from) / QUARTER
        }
    }
}
