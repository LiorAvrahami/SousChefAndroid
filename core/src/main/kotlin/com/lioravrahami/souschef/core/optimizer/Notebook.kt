package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.RatingAxis
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.Safety
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.Pantry
import com.lioravrahami.souschef.core.units.Units
import kotlin.math.abs
import kotlin.math.ln

/**
 * A recipe and its runs in numbers. Every knob is a column, measured in notches from where the recipe started (see [Dial]).
 * Every further version of the recipe is a column as well: 1 in its own runs, 0 in all others. So what was learned about the
 * water in one version still counts in the next, and whether the new steps are better is one more thing to find out.
 *
 * Amounts that never changed and may not change have no column: nothing can be learned about them.
 */
internal class Notebook(private val details: RecipeDetails, private val pantry: Pantry) {
    /** A version of the recipe: what can be turned, and how far. */
    inner class Sheet(val version: RecipeVersion, val amounts: List<Amount>, private val starts: List<Double>) {
        /** The amounts as the version has them now. */
        val now: List<Double> = amounts.map { it.value }

        /** Whether experiments may turn an amount at all. */
        val free: List<Boolean> = amounts.map { details.knob(it.knobId)?.tuning == true }

        val dials: List<Dial> by lazy {
            val floors = Safety.floors(version)
            amounts.map { amount ->
                val range = Knobs.range(knobIn(amount), amount.value)
                val low = maxOf(range.start, floors[amount.index] ?: range.start).coerceAtMost(maxOf(range.endInclusive, amount.value))
                Dial(amount.knobId, amount.kind, amount.unit, starts[amount.index], low..maxOf(range.endInclusive, low), keep = listOf(amount.value))
            }
        }

        /** Where [values] stand in the space of all columns. */
        fun position(values: List<Double>): DoubleArray {
            val at = DoubleArray(columns.size)
            amounts.forEach { a -> columnOf[a.knobId]?.let { at[it] = notches(a, values[a.index]) } }
            flags[version.id]?.let { at[it] = 1.0 }
            return at
        }

        fun notches(amount: Amount, value: Double): Double = Dial.notches(amount.kind, amount.unit, starts[amount.index], value)

        fun columnOf(amount: Amount): Int? = columnOf[amount.knobId]
    }

    /** A rated run. */
    class Run(
        val trial: Trial,
        val at: DoubleArray,
        val score: Double,
        /** The answer on every scale from -2 to 2; NaN where there is none. */
        val said: DoubleArray,
        /** 1 = counts fully, towards 0 = shaky. */
        val weight: Double,
    )

    /** One thing that can differ between two runs. */
    class Column(
        /** Null for the mark of a version. */
        val knobId: String?,
        val isHeat: Boolean,
        /** What is expected of a notch more, by scale; see [com.lioravrahami.souschef.core.model.AxisLink.effect]. */
        val effects: DoubleArray,
    )

    val scales: List<RatingAxis> = details.axes

    /** Versions that may be cooked, and older ones as long as their runs still teach something. */
    val sheets: List<Sheet>

    private val columnOf = LinkedHashMap<String, Int>()
    private val flags = LinkedHashMap<String, Int>()
    val columns: List<Column>
    val runs: List<Run>

    /** The version that normal cooking uses. */
    val current: Sheet? get() = sheets.firstOrNull { it.version.id == details.current?.id }

    /** Whether experiments may cook a version. The others are only there for what their runs have taught. */
    fun isInUse(sheet: Sheet): Boolean = details.isInUse(sheet.version)

    init {
        val ratedRuns = details.doneTrials.filter { it.extra.trust > 0 }
        val inUse = details.versions.sortedBy { it.createdAt }
            .filter { v -> details.isInUse(v) || ratedRuns.any { it.versionId == v.id } }
        val origins = LinkedHashMap<String, Origin>()
        sheets = inUse.map { version ->
            val amounts = RecipeText.amounts(version.steps)
            val firstWritten = version.original?.let(RecipeText::values)?.takeIf { it.size == amounts.size } ?: amounts.map { it.value }
            amounts.forEach { a -> origins.getOrPut(a.knobId) { Origin(a, firstWritten[a.index]) } }
            Sheet(version, amounts, amounts.map { a -> origins.getValue(a.knobId).inUnitOf(a) ?: firstWritten[a.index] })
        }
        val cooked = ratedRuns.mapNotNull { trial ->
            sheets.firstOrNull { it.version.id == trial.versionId && it.amounts.size == trial.values.size }?.let { trial to it }
        }

        val knobColumns = ArrayList<Column>()
        for (sheet in sheets) for (amount in sheet.amounts) {
            if (amount.knobId in columnOf) continue
            val matters = sheets.any { s -> isInUse(s) && s.amounts.any { it.knobId == amount.knobId && s.free[it.index] } } ||
                cooked.any { (trial, s) -> s.amounts.any { it.knobId == amount.knobId && abs(s.notches(it, trial.values[it.index])) > SAME } } ||
                sheets.any { s -> s.amounts.any { it.knobId == amount.knobId && abs(s.notches(it, it.value)) > SAME } }
            if (!matters) continue
            columnOf[amount.knobId] = knobColumns.size
            knobColumns += Column(amount.knobId, KitchenSense.isHeat(amount, sheet.version.steps), effects(amount))
        }
        sheets.drop(1).forEach { flags[it.version.id] = knobColumns.size + flags.size }
        columns = knobColumns + flags.map { Column(null, false, DoubleArray(scales.size)) }

        // The batch that is cooked most often; in doubt the one closest to the recipe as it is written.
        val usualBatch = cooked.groupingBy { (trial) -> trial.scale }.eachCount().entries
            .maxWithOrNull(compareBy({ it.value }, { -abs(ln(it.key)) }))?.key ?: 1.0
        runs = cooked.map { (trial, sheet) ->
            Run(
                trial, sheet.position(trial.values), checkNotNull(trial.overallScore),
                said = DoubleArray(scales.size) { trial.axis(scales[it].id)?.coerceIn(-2.0, 2.0) ?: Double.NaN },
                weight = trial.extra.trust.coerceIn(0.0, 1.0) * likeness(trial.scale, usualBatch),
            )
        }
    }

    /**
     * How much a batch of another size says about the usual one: rice for three takes longer to cook through than rice for one,
     * although every amount was right. Twice or half as much counts half.
     */
    private fun likeness(scale: Double, usual: Double): Double = 1 / (1 + abs(ln(scale / usual)) / ln(2.0))

    /** Tells apart everything the first [count] runs can teach, together with what was assumed before them. */
    fun fingerprint(count: Int): Long {
        val text = StringBuilder()
        scales.joinTo(text) { it.id }
        columns.joinTo(text) { "${it.knobId} ${it.isHeat} ${it.effects.joinToString()}" }
        runs.take(count).joinTo(text) { "${it.at.joinToString()} ${it.score} ${it.said.joinToString()} ${it.weight}" }
        return text.fold(-0x340d631b7bdddcdbL) { hash, c -> (hash xor c.code.toLong()) * 0x100000001b3L } // FNV-1a
    }

    /** What Sous Chef (or the cook) says about an amount counts more than what its name suggests. */
    private fun effects(amount: Amount) = DoubleArray(scales.size) { i ->
        val scale = scales[i].id
        details.brain.links.lastOrNull { it.axisId == scale && it.knobId == amount.knobId }?.effect
            ?: if (amount.kind == AmountKind.INGREDIENT) KitchenSense.effect(scale, amount.name) else 0.0
    }

    /** The knob of [amount], with its limits in the unit of [amount]: another version may measure the same thing in another way. */
    private fun knobIn(amount: Amount): Knob =
        Knobs.inUnitOf(amount, details.knob(amount.knobId) ?: Knob(amount.knobId, amount.name, amount.kind, amount.unit), AmountFormatter(pantry))

    private fun convert(value: Double, unit: String, to: Amount): Double? {
        if (unit == to.unit) return value
        val from = Units.parse(unit) ?: return null
        val target = Units.parse(to.unit) ?: return null
        return Units.convert(value, from, target, pantry.find(to.name)?.gramsPerMl)
    }

    /** The first time a knob was written down. */
    private inner class Origin(private val amount: Amount, private val value: Double) {
        fun inUnitOf(other: Amount): Double? = convert(value, amount.unit, other)
    }

    private companion object {
        const val SAME = 1e-6
    }
}
