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
import com.lioravrahami.souschef.core.recipe.SameOven
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.Pantry
import com.lioravrahami.souschef.core.units.Units
import kotlin.math.abs
import kotlin.math.sign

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

        /** The amount that each one follows, mostly itself; see [SameOven]. */
        val leader: List<Int> = SameOven.leaders(amounts)

        private fun followersOf(leading: Int) = amounts.filter { leader[it.index] == leading }

        /**
         * Whether experiments may turn an amount at all. Not if it is fixed here or where it is followed, and not if it is left out:
         * there is no "a quarter more" of nothing.
         */
        val free: List<Boolean> = amounts.map { a ->
            leader[a.index] == a.index && a.value > 0 && followersOf(a.index).all { details.knob(it.knobId)?.tuning == true }
        }

        val dials: List<Dial> by lazy {
            val floors = Safety.floors(version)
            amounts.map { amount ->
                val same = followersOf(leader[amount.index])
                val ranges = same.map { Knobs.range(knobIn(it), it.value) }
                val high = ranges.minOf { it.endInclusive }
                val low = (ranges.map { it.start } + same.mapNotNull { floors[it.index] }).max().coerceAtMost(maxOf(high, amount.value))
                Dial(amount.knobId, amount.kind, amount.unit, starts[amount.index], low..maxOf(high, low), keep = listOf(amount.value))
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
    ) {
        /**
         * How many steps of a scale a notch more has really moved the taste, where that was much more than one would think: water in a
         * dough, or the last minutes in the oven. 0 = nothing of that kind was seen.
         */
        val steep = DoubleArray(effects.size)
    }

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
    fun isInUse(sheet: Sheet): Boolean = details.mayBeCooked(sheet.version)

    init {
        val batches = Batches(details)
        val ratedRuns = details.doneTrials.filter { it.extra.trust > 0 && batches.isUsual(it) }
        val inUse = details.versions.sortedBy { it.createdAt }
            .filter { v -> details.mayBeCooked(v) || ratedRuns.any { it.versionId == v.id } }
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

        runs = cooked.map { (trial, sheet) ->
            Run(
                trial, sheet.position(trial.values), checkNotNull(trial.overallScore),
                said = DoubleArray(scales.size) { trial.axis(scales[it].id)?.coerceIn(-2.0, 2.0) ?: Double.NaN },
                weight = trial.extra.trust.coerceIn(0.0, 1.0),
            )
        }
        noteSteepAmounts()
    }

    /** "Way too dry" with 340 g of water and "way too wet" with 400 g, everything else being equal. An answer is rounded, so a step may be too many. */
    private fun noteSteepAmounts() {
        for ((column, pairs) in opposites().groupBy { it.column }) for (scale in scales.indices) {
            val seen = pairs.mapNotNull { (_, low, high) ->
                val moved = high.said[scale] - low.said[scale]
                if (low.said[scale] * high.said[scale] < 0) (moved - sign(moved)) / (high.at[column] - low.at[column]) else null
            }
            val average = if (seen.isEmpty()) 0.0 else seen.average()
            if (abs(average) > STEEP) columns[column].steep[scale] = average.coerceIn(-STEEPEST, STEEPEST)
        }
    }

    /** Two runs that differ in one amount only, and on one scale the cook has complained about both sides. */
    private data class Opposites(val column: Int, val low: Run, val high: Run)

    private fun opposites(): List<Opposites> = runs.flatMap { a ->
        runs.mapNotNull { b ->
            val column = a.at.indices.singleOrNull { abs(a.at[it] - b.at[it]) >= ALIKE }
            if (column == null || a.at[column] > b.at[column] || scales.indices.none { a.said[it] * b.said[it] < 0 }) null else Opposites(column, a, b)
        }
    }

    /** The runs that cooked practically what [idea] is about, oldest first. */
    fun runsLike(idea: DoubleArray): List<Run> = runs.filter { run -> idea.indices.all { abs(idea[it] - run.at[it]) < ALIKE } }

    /**
     * "Too dry" with 340 g of water and "too wet" with 400 g, everything else being equal: the right amount is in between, by
     * column. The worlds may take one of the two answers for a slip and look elsewhere. No cook would.
     */
    val between: Map<Int, ClosedFloatingPointRange<Double>> by lazy {
        opposites().groupBy { it.column }
            .mapValues { (column, pairs) -> pairs.maxOf { it.low.at[column] }..pairs.minOf { it.high.at[column] } }
            // Two answers against two others: then nobody knows.
            .filterValues { !it.isEmpty() }
    }

    /** Tells apart everything the first [count] runs can teach, together with what was assumed before them. */
    fun fingerprint(count: Int): Long {
        val text = StringBuilder()
        scales.joinTo(text) { it.id }
        columns.joinTo(text) { "${it.knobId} ${it.isHeat} ${it.effects.joinToString()} ${it.steep.joinToString()}" }
        runs.take(count).joinTo(text) { "${it.at.joinToString()} ${it.score} ${it.said.joinToString()} ${it.weight}" }
        return text.fold(-0x340d631b7bdddcdbL) { hash, c -> (hash xor c.code.toLong()) * 0x100000001b3L } // FNV-1a
    }

    /** What Sous Chef (or the cook) says about an amount counts more than what its name suggests. */
    private fun effects(amount: Amount) = DoubleArray(scales.size) { i ->
        val scale = scales[i].id
        details.brain.links.lastOrNull { it.axisId == scale && it.knobId == amount.knobId }?.effect
            ?: if (amount.kind == AmountKind.INGREDIENT) KitchenSense.effect(scales[i], amount.name) else 0.0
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

        /** Nobody tastes a difference this small, in notches. */
        const val ALIKE = 0.15

        /** Most amounts move a taste by less than one step per notch. */
        const val STEEP = 1.5
        const val STEEPEST = 6.0
    }
}
