package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountFormatter

/** Says in words how one set of values differs from another. */
class Changes(private val formatter: AmountFormatter = AmountFormatter()) {
    /** One amount whose value differs. */
    data class Change(
        val amount: Amount,
        val from: Double,
        val to: Double,
        /** "water", "bake time", "oven temperature". */
        val name: String,
        /** "420 g", "20 min", "180 °C", "2 eggs". */
        val fromText: String,
        val toText: String,
        /** +0.1 = 10 % more; for temperatures the difference in degrees is more telling, see [short]. */
        val relative: Double,
    ) {
        /** "water 420 → 440 g" with the full forms: "water: 420 g → 440 g". */
        val text: String get() = "$name: $fromText → $toText"

        /** "+5 % water", "−10 °C", "+2 min bake". */
        val short: String get() = shortText

        internal var shortText: String = ""
    }

    /** The amounts of [steps] that differ between [from] (null = as written) and [to]; empty if sizes do not match. */
    fun between(steps: List<Step>, from: List<Double>?, to: List<Double>): List<Change> = TODO()
}
