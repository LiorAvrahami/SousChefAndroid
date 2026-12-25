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
 * A recipe and its runs in numbers. Every knob is a column, measured in notches from where the recipe started (see [Dial]); an oven
 * is one column, in however many places the text names it. Every further version of the recipe is a column as well: 1 in its own
 * runs, 0 in all others. So what was learned about the water in one version still counts in the next, and whether the new steps are
 * better is one more thing to find out.
 *
 * Amounts that never changed and may not change have no column: nothing can be learned about them.
 */
internal class Notebook(private val details: RecipeDetails, private val pantry: Pantry) {
    /** What is turned as one: an ingredient, a time, or an oven with all its places. */
    inner class Thing(private val amount: Amount, private val start: Double) {
        /** Its knobs in all versions. */
        val knobs = HashSet<String>()
        var column: Int? = null

        /** Where it started, in the unit of [other]; null when nobody can tell. */
        fun startLike(other: Amount): Double? = convert(start, amount.unit, other)
    }

    /** A version of the recipe: what can be turned, and how far. */
    inner class Sheet(val version: RecipeVersion, val amounts: List<Amount>, private val things: Map<Int, Thing>, firstWritten: List<Double>) {
        /** The amounts as the version has them now. */
        val now: List<Double> = amounts.map { it.value }

        private val starts: List<Double> = amounts.map { thingOf(it).startLike(it) ?: firstWritten[it.index] }

        /** The amount that each one follows, mostly itself; see [SameOven]. */
        val leader: List<Int> = SameOven.leaders(amounts)

        fun thingOf(amount: Amount): Thing = things.getValue(amount.index)

        fun placesOf(thing: Thing): List<Amount> = amounts.filter { thingOf(it) === thing }

        /**
         * Whether experiments may turn an amount at all. Not if it is fixed here or where it is followed, and not if it is left out:
         * there is no "a quarter more" of nothing.
         */
        val free: List<Boolean> = amounts.map { a ->
            leader[a.index] == a.index && a.value > 0 && placesOf(thingOf(a)).all { details.knob(it.knobId)?.tuning == true }
        }

        val dials: List<Dial> by lazy {
            val floors = Safety.floors(version)
            amounts.map { amount ->
                val places = placesOf(thingOf(amount))
                val range = Knobs.range(SameOven.asOne(places.map(::knobIn)), amount.value)
                val high = range.endInclusive
                val low = (places.mapNotNull { floors[it.index] } + range.start).max().coerceAtMost(maxOf(high, amount.value))
                Dial(amount.knobId, amount.kind, amount.unit, starts[amount.index], low..maxOf(high, low), keep = listOf(amount.value))
            }
        }

        /** Where [values] stand in the space of all columns. If an oven was used with two temperatures after all, the last one counts. */
        fun position(values: List<Double>): DoubleArray {
            val at = DoubleArray(columns.size)
            amounts.forEach { a -> columnOf(a)?.let { at[it] = notches(a, values[a.index]) } }
            flags[version.id]?.let { at[it] = 1.0 }
            return at
        }

        fun notches(amount: Amount, value: Double): Double = Dial.notches(amount.kind, amount.unit, starts[amount.index], value)

        fun columnOf(amount: Amount): Int? = thingOf(amount).column

        /**
         * "Too dry" with 340 g of water and "too wet" with 400 g, everything else being equal: the right amount is in between, by
         * column. The worlds may take one of the two answers for a slip and look elsewhere. No cook would, unless a later dinner has
         * shown otherwise.
         */
        val between: Map<Int, ClosedFloatingPointRange<Double>> by lazy {
            opposites.filter { it.unsolved.isEmpty() && it.holdFor(this) }.groupBy { it.column }
                .mapValues { (column, pairs) -> pairs.maxOf { it.low.at[column] }..pairs.minOf { it.high.at[column] } }
                // Two answers against two others: then nobody knows.
                .filterValues { !it.isEmpty() }
        }
    }

    /** A rated run. */
    class Run(
        val trial: Trial,
        val sheet: Sheet,
        val at: DoubleArray,
        val score: Double,
        /** The answer on every scale from -2 to 2; NaN where there is none. */
        val said: DoubleArray,
        /** 1 = counts fully, towards 0 = shaky. */
        val weight: Double,
    ) {
        /** Whether it may prove something, and not only hint at it. */
        val isSure: Boolean get() = weight >= SURE
    }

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

    private val flags = LinkedHashMap<String, Int>()
    val columns: List<Column>

    /** Oldest first. */
    val runs: List<Run>
    private val opposites: List<Opposites>

    /** The version that normal cooking uses. */
    val current: Sheet? get() = sheets.firstOrNull { it.version.id == details.current?.id }

    /** Whether experiments may cook a version. The others are only there for what their runs have taught. */
    fun isInUse(sheet: Sheet): Boolean = details.mayBeCooked(sheet.version)

    init {
        val batches = Batches(details)
        val ratedRuns = details.doneTrials.filter { it.extra.trust > 0 && batches.isUsual(it) }
        val things = ArrayList<Thing>()
        sheets = details.versions.sortedBy { it.createdAt }
            .filter { v -> details.mayBeCooked(v) || ratedRuns.any { it.versionId == v.id } }
            .map { sheet(it, things) }
        val cooked = ratedRuns.mapNotNull { trial ->
            sheets.firstOrNull { it.version.id == trial.versionId && it.amounts.size == trial.values.size }?.let { trial to it }
        }

        val knobColumns = ArrayList<Column>()
        for (sheet in sheets) for (amount in sheet.amounts) {
            val thing = sheet.thingOf(amount)
            fun Sheet.isMoved(values: List<Double>) = placesOf(thing).any { abs(notches(it, values[it.index])) > SAME }
            val matters = sheets.any { s -> s.isMoved(s.now) || isInUse(s) && s.placesOf(thing).any { s.free[it.index] } } ||
                cooked.any { (trial, s) -> s.isMoved(trial.values) }
            if (thing.column != null || !matters) continue
            thing.column = knobColumns.size
            knobColumns += Column(amount.knobId, KitchenSense.isHeat(amount, sheet.version.steps), effects(amount, thing))
        }
        sheets.drop(1).forEach { flags[it.version.id] = knobColumns.size + flags.size }
        columns = knobColumns + flags.map { Column(null, false, DoubleArray(scales.size)) }

        runs = cooked.map { (trial, sheet) ->
            Run(
                trial, sheet, sheet.position(trial.values), checkNotNull(trial.overallScore),
                said = DoubleArray(scales.size) { trial.axis(scales[it].id)?.coerceIn(-2.0, 2.0) ?: Double.NaN },
                weight = trial.extra.trust.coerceIn(0.0, 1.0),
            )
        }
        opposites = findOpposites()
        noteSteepAmounts()
    }

    /**
     * What a [version] turns, and where that started. If an oven has one temperature here and two in another version, the last place is what
     * they have in common: there the food is in it.
     */
    private fun sheet(version: RecipeVersion, things: MutableList<Thing>): Sheet {
        val amounts = RecipeText.amounts(version.steps)
        val firstWritten = version.original?.let(RecipeText::values)?.takeIf { it.size == amounts.size } ?: amounts.map { it.value }
        val own = HashMap<Int, Thing>()
        for (places in SameOven.together(amounts).sortedByDescending { it.last().index }) {
            val last = places.last()
            val thing = places.asReversed().firstNotNullOfOrNull { place -> things.firstOrNull { place.knobId in it.knobs && it !in own.values } }
                ?: Thing(last, firstWritten[last.index]).also { things += it }
            thing.knobs += places.map { it.knobId }
            places.forEach { own[it.index] = thing }
        }
        return Sheet(version, amounts, own, firstWritten)
    }

    /** Two runs that differ in one amount only, and on the [scale] the cook has complained about both sides. */
    private inner class Opposites(val column: Int, val scale: Int, val low: Run, val high: Run) {
        /** Where the complaint was the same both times. "Still too dry": then the right amount may lie further on, whatever else has changed sides. */
        val unsolved: List<Int> = scales.indices.filter { low.said[it] * high.said[it] > 0 }

        /** By how many steps a notch has moved the taste. An answer is rounded, so a step may be too many. */
        val slope: Double get() = (high.said[scale] - low.said[scale]).let { it - sign(it) } / (high.at[column] - low.at[column])

        fun holdFor(sheet: Sheet): Boolean = isLastWord(low, -1, sheet) && isLastWord(high, 1, sheet)

        /** Not if a later dinner of their version, or of [sheet], went as far as [end] or further, and the complaint was gone. */
        private fun isLastWord(end: Run, outwards: Int, sheet: Sheet) = runs.takeLastWhile { it !== end }.none { later ->
            val goesAsFar = (later.at[column] - end.at[column]) * outwards > -ALIKE
            val complains = later.said[scale] * end.said[scale] > 0
            goesAsFar && !complains && later.isSure && later.said.any { !it.isNaN() } && (later.sheet === end.sheet || later.sheet === sheet)
        }
    }

    private fun findOpposites(): List<Opposites> = runs.filter { it.isSure }.let { sure -> sure.flatMap { a -> sure.flatMap { b -> opposites(a, b) } } }

    private fun opposites(low: Run, high: Run): List<Opposites> {
        val column = low.at.indices.singleOrNull { abs(low.at[it] - high.at[it]) >= ALIKE }
        return if (column == null || low.at[column] > high.at[column]) emptyList()
        else scales.indices.filter { low.said[it] * high.said[it] < 0 }.map { Opposites(column, it, low, high) }
    }

    /**
     * "Way too dry" with 340 g of water and "way too wet" with 400 g, everything else being equal. If the bread was too dry both times, more
     * water did not even do what water does, and it was hardly the water that has turned "too salty" into "bland".
     */
    private fun noteSteepAmounts() {
        for ((place, pairs) in opposites.filter { o -> o.unsolved.none { drives(columns[o.column], it) } }.groupBy { it.column to it.scale }) {
            val (column, scale) = place
            val slope = pairs.map { it.slope }.average()
            if (abs(slope) > STEEP) columns[column].steep[scale] = slope.coerceIn(-STEEPEST, STEEPEST)
        }
    }

    /** Whether everybody knows that an amount moves a taste. */
    private fun drives(column: Column, scale: Int) = column.effects[scale] != 0.0 || column.isHeat && scales[scale].id == "doneness"

    /** The runs that cooked practically what [idea] is about, oldest first. */
    fun runsLike(idea: DoubleArray): List<Run> = runs.filter { run -> idea.indices.all { abs(idea[it] - run.at[it]) < ALIKE } }

    /** The column of a knob as [sheet] understands it; if it has no such amount, as another version does. */
    fun columnOf(knobId: String, sheet: Sheet): Int? =
        (listOf(sheet) + sheets).firstNotNullOfOrNull { s -> s.amounts.firstOrNull { it.knobId == knobId }?.let(s::columnOf) }

    /** Tells apart everything the first [count] runs can teach, together with what was assumed before them. */
    fun fingerprint(count: Int): Long {
        val text = StringBuilder()
        scales.joinTo(text) { it.id }
        columns.joinTo(text) { "${it.knobId} ${it.isHeat} ${it.effects.joinToString()} ${it.steep.joinToString()}" }
        runs.take(count).joinTo(text) { "${it.at.joinToString()} ${it.score} ${it.said.joinToString()} ${it.weight}" }
        return text.fold(-0x340d631b7bdddcdbL) { hash, c -> (hash xor c.code.toLong()) * 0x100000001b3L } // FNV-1a
    }

    /** What Sous Chef (or the cook) says about an amount counts more than what its name suggests. */
    private fun effects(amount: Amount, thing: Thing) = DoubleArray(scales.size) { i ->
        val scale = scales[i].id
        details.brain.links.lastOrNull { it.axisId == scale && it.knobId in thing.knobs }?.effect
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

    private companion object {
        const val SAME = 1e-6

        /** Nobody tastes a difference this small, in notches. */
        const val ALIKE = 0.15

        /** Runs that count less than this prove nothing. */
        const val SURE = 0.5

        /** Most amounts move a taste by less than one step per notch. */
        const val STEEP = 1.5
        const val STEEPEST = 6.0
    }
}
