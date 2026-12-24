package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.Dimension
import com.lioravrahami.souschef.core.units.MeasureUnit
import com.lioravrahami.souschef.core.units.Pantry
import com.lioravrahami.souschef.core.units.Units
import kotlin.math.abs
import kotlin.math.floor

/** Gives every amount a lasting identity and knows how far and in which steps it may be turned. */
object Knobs {
    /** Steps whose amounts all carry knob ids, and every knob of the recipe (old ones are kept). */
    data class Assigned(val steps: List<Step>, val knobs: List<Knob>)

    /**
     * Assigns a knob to every amount of [steps]. Ids already present (and known) are kept, unless an edit has
     * obviously moved their amount elsewhere. Otherwise an amount takes over the knob of the matching amount in
     * [previous] (same place in an unchanged sentence, else same kind and name, else a new ingredient in the same
     * role), or an unused known knob of that name, else gets a new knob with a readable id made from its name:
     * "water", "bake_time", "oven_temperature", "salt_2". No id is used twice within the steps.
     * New knobs start with `tuning = true`, except sizes and rhythms ("2 cm cubes", "stir every 5 min"), and amounts
     * whose legacy lock is set ([Step.Text.locked], [Step.Wait.locked]): those are fixed, decided by the cook, and the
     * legacy lock is cleared. A kept knob follows the amount's current unit; its range is converted, or dropped when
     * the units cannot be converted.
     */
    fun assign(
        steps: List<Step>,
        known: List<Knob>,
        previous: List<Step> = emptyList(),
        pantry: Pantry = Pantry(),
    ): Assigned {
        val identified = identify(steps, known, previous, pantry)
        return identified.copy(knobs = follow(identified.knobs, RecipeText.amounts(identified.steps), pantry))
    }

    /**
     * Brings a whole recipe (new, imported or from the old app) into shape: all versions assigned
     * (oldest first, each one compared with its parent or predecessor), brain.knobs complete,
     * `currentVersionId` set. Idempotent.
     */
    fun sync(recipe: Recipe, versions: List<RecipeVersion>, pantry: Pantry = Pantry()): Pair<Recipe, List<RecipeVersion>> {
        var knobs = recipe.brain.knobs
        val done = LinkedHashMap<String, RecipeVersion>()
        for (version in versions.sortedBy { it.createdAt }) {
            val before = done[version.parentVersionId] ?: done.values.lastOrNull()
            val identified = identify(version.steps, knobs, before?.steps.orEmpty(), pantry)
            knobs = identified.knobs
            done[version.id] = version.copy(steps = identified.steps)
        }
        val synced = versions.map { done.getValue(it.id) }
        val current = RecipeDetails(recipe, synced, trials = emptyList()).current
        // Where versions disagree about a unit, the current one has the last word.
        val amounts = (done.values + listOfNotNull(current)).flatMap { RecipeText.amounts(it.steps) }
        val brain = recipe.brain.copy(knobs = follow(knobs, amounts, pantry))
        return recipe.copy(currentVersionId = current?.id, brain = brain) to synced
    }

    /** Hands out the ids. Known knobs stay as they are, apart from the locks of the old app. */
    private fun identify(steps: List<Step>, known: List<Knob>, previous: List<Step>, pantry: Pantry): Assigned {
        val amounts = RecipeText.amounts(steps)
        val ids = KnobMatcher(steps, known, previous, pantry).match().toMutableMap()
        val knobs = known.toMutableList()
        for (amount in amounts) {
            val id = ids.getOrPut(amount.index) { newId(amount, knobs).also { knobs += newKnob(it, amount, steps[amount.stepIndex]) } }
            if (isLocked(steps[amount.stepIndex], amount)) knobs.replaceAll { if (it.id == id) locked(it) else it }
        }
        val assigned = steps.mapIndexed { i, step ->
            val own = amounts.filter { it.stepIndex == i }.map { ids.getValue(it.index) }
            when (step) {
                is Step.Text -> step.copy(knobs = own, locked = emptyList())
                is Step.Wait -> step.copy(knob = own.single(), locked = false)
            }
        }
        return Assigned(assigned, knobs)
    }

    private fun isLocked(step: Step, amount: Amount): Boolean = when (step) {
        is Step.Text -> amount.indexInStep in step.locked
        is Step.Wait -> step.locked
    }

    private fun locked(knob: Knob) = knob.copy(tuning = false, decidedBy = DecidedBy.COOK, reason = "You locked this amount")

    private fun newKnob(id: String, amount: Amount, step: Step): Knob {
        val saysHow = Naming.isSize(amount.unit) || amount.kind == AmountKind.TIME && step is Step.Text &&
            !Activities.isDuration(StepText(step.text), checkNotNull(amount.span))
        return Knob(
            id = id, name = Naming.label(amount), kind = amount.kind, unit = amount.unit,
            tuning = !saysHow, reason = if (saysHow) "It says how to do it, not how much to take" else "",
        )
    }

    private val NOT_ID = Regex("""[^\p{L}\p{N}]+""")

    /** "soup-powder" -> "soup_powder" */
    internal fun idFor(label: String): String = label.lowercase().replace(NOT_ID, "_").trim('_').ifEmpty { "amount" }

    private fun newId(amount: Amount, taken: List<Knob>): String {
        val id = idFor(Naming.label(amount))
        val candidates = sequenceOf(id) + generateSequence(2) { it + 1 }.map { "${id}_$it" }
        return candidates.first { candidate -> taken.none { it.id == candidate } }
    }

    // ------------------------------------------------------------ keeping up with the text

    /** Knobs speak the language of the text: they take over name and unit of their (last) amount in [amounts]. */
    private fun follow(knobs: List<Knob>, amounts: List<Amount>, pantry: Pantry): List<Knob> {
        val byKnob = amounts.associateBy { it.knobId }
        return knobs.map { knob ->
            val amount = byKnob[knob.id] ?: return@map knob
            val range = convertedRange(knob, amount, pantry)
            knob.copy(name = Naming.label(amount), unit = amount.unit, min = range?.first, max = range?.second)
        }
    }

    /** The limits of [knob] in the unit of [amount]; null when there is no way to tell. */
    private fun convertedRange(knob: Knob, amount: Amount, pantry: Pantry): Pair<Double?, Double?>? {
        if (knob.unit == amount.unit) return knob.min to knob.max
        val from = Units.parse(knob.unit) ?: return null
        val to = Units.parse(amount.unit) ?: return null
        val density = pantry.find(amount.name)?.gramsPerMl
        val min = knob.min?.let { Units.convert(it, from, to, density) ?: return null }
        val max = knob.max?.let { Units.convert(it, from, to, density) ?: return null }
        return min to max
    }

    // ------------------------------------------------------------ turning

    /**
     * The search range of a knob around its [current] value, in the knob's unit: [Knob.min]/[Knob.max] where
     * set, else half to double for ingredients, 0.6 to 1.7 times for times, ±30 °C (±55 °F) for
     * temperatures. Always contains [current]; never reaches zero.
     */
    fun range(knob: Knob, current: Double): ClosedFloatingPointRange<Double> {
        val smallest = resolution(0.0, knob.unit, knob.kind)
        // There is no way up from nothing, so nothing counts as the least one can measure.
        val center = if (current.isFinite() && current > 0) current else smallest
        val degrees = if (Units.parse(knob.unit) == MeasureUnit.FAHRENHEIT) 55.0 else 30.0
        val (low, high) = when (knob.kind) {
            AmountKind.INGREDIENT -> center / 2 to center * 2
            AmountKind.TIME -> center * 0.6 to center * 1.7
            AmountKind.TEMPERATURE -> center - degrees to center + degrees
        }
        val min = minOf(knob.min?.takeIf { it.isFinite() } ?: low, center)
        val max = maxOf(knob.max?.takeIf { it.isFinite() } ?: high, center)
        return (if (min > 0) min else minOf(smallest, center))..max
    }

    /**
     * [value] rounded to something a cook can measure, in the unit as written: grams to 5 from 100 up,
     * to 1 from 10 up, to 0.5 below; cups to a tablespoon from half a cup up, else to a teaspoon; tablespoons
     * to ½, teaspoons to ¼ (⅛ below 1); other volumes like grams; times to 15 s below 5 min, 30 s below 15 min,
     * 1 min below 1 h, 5 min above; temperatures to 5; pieces to ½ below 10, else whole. Never 0 for a positive value.
     */
    fun snap(value: Double, unit: String, kind: AmountKind): Double {
        if (!value.isFinite() || value <= 0) return value
        val step = resolution(value, unit, kind)
        return maxOf(1.0, floor(value / step + 0.5)) * step
    }

    /** The step used by [snap] around [value]. */
    fun resolution(value: Double, unit: String, kind: AmountKind): Double {
        val size = abs(value)
        val measure = Units.parse(unit)
        return when (kind) {
            AmountKind.TEMPERATURE -> 5.0
            AmountKind.TIME -> {
                val time = measure?.takeIf { it.dimension == Dimension.TIME } ?: MeasureUnit.SECOND
                seconds(size * time.toBase) / time.toBase
            }
            AmountKind.INGREDIENT -> when (measure) {
                null, MeasureUnit.PINCH, MeasureUnit.DASH -> if (size < 10 && unit.trim().lowercase() !in WHOLE) 0.5 else 1.0
                MeasureUnit.CUP -> if (size >= 0.5) TABLESPOON_OF_CUP else TEASPOON_OF_CUP
                MeasureUnit.TABLESPOON -> 0.5
                MeasureUnit.TEASPOON -> if (size >= 1) 0.25 else 0.125
                MeasureUnit.OUNCE, MeasureUnit.FLUID_OUNCE -> 0.25
                MeasureUnit.POUND -> OUNCE_OF_POUND
                else -> grams(size * measure.toBase) / measure.toBase
            }
        }
    }

    /** Nobody shakes the salt half a time. */
    private val WHOLE = setOf("shake", "shakes", "drop", "drops", "twist", "twists", "turn", "turns", "splash", "splashes", "טיפה", "טיפות", "ניעור", "ניעורים")
    private const val TABLESPOON_OF_CUP = 1 / 16.0
    private const val TEASPOON_OF_CUP = 1 / 48.0
    private const val OUNCE_OF_POUND = 1 / 16.0

    private fun grams(size: Double) = if (size >= 100) 5.0 else if (size >= 10) 1.0 else 0.5

    private fun seconds(size: Double) = when {
        size < 300 -> 15.0
        size < 900 -> 30.0
        size < 3600 -> 60.0
        else -> 300.0
    }
}
