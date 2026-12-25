package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountFormatter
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
        val recognised = recognise(steps, known, previous, pantry)
        val byKnob = RecipeText.amounts(recognised.steps).associateBy { it.knobId }
        return recognised.copy(
            knobs = recognised.knobs.map { knob ->
                byKnob[knob.id]?.let { inUnitOf(it, knob, AmountFormatter(pantry)).copy(name = Naming.label(it)) } ?: knob
            },
        )
    }

    /**
     * Brings a whole recipe (new, imported or from the old app) into shape: all versions assigned
     * (oldest first, each one compared with its parent or predecessor), brain.knobs complete,
     * `currentVersionId` set to a version that is in use. Idempotent.
     */
    fun sync(recipe: Recipe, versions: List<RecipeVersion>, pantry: Pantry = Pantry()): Pair<Recipe, List<RecipeVersion>> {
        var knobs = recipe.brain.knobs
        val done = LinkedHashMap<String, RecipeVersion>()
        for (version in versions.sortedBy { it.createdAt }) {
            val before = done[version.parentVersionId] ?: done.values.lastOrNull()
            val recognised = recognise(version.steps, knobs, before?.steps.orEmpty(), pantry)
            knobs = recognised.knobs
            done[version.id] = version.copy(steps = recognised.steps)
        }
        val synced = versions.map { done.getValue(it.id) }
        val current = RecipeDetails(recipe, synced, trials = emptyList()).current
        // Where versions disagree about a unit, the current one has the last word.
        val amounts = (done.values + listOfNotNull(current)).flatMap { RecipeText.amounts(it.steps) }
        val brain = recipe.brain.copy(knobs = follow(knobs, amounts, AmountFormatter(pantry)))
        return recipe.copy(currentVersionId = current?.id, brain = brain) to synced.inUse(current)
    }

    /**
     * Puts a recipe in order whenever its versions or knobs have changed. Today's recipe is a version that is in use. And the knobs
     * speak its language, name, unit and limits, because that is what the cook sees next to them: how another version measures
     * the water, or what it takes instead, does not matter. Knobs that today's recipe does not have stay as they are.
     */
    fun settle(details: RecipeDetails, measures: AmountFormatter = AmountFormatter()): RecipeDetails {
        val current = details.current ?: return details
        val amounts = RecipeText.amounts(current.steps)
        val knobs = SameOven.withTheCooksWord(follow(details.brain.knobs, amounts, measures), amounts)
        return details.copy(
            recipe = details.recipe.copy(brain = details.brain.copy(knobs = knobs)),
            versions = details.versions.inUse(current),
        )
    }

    private fun List<RecipeVersion>.inUse(current: RecipeVersion?) = map { if (it.id == current?.id) it.copy(archived = false) else it }

    /**
     * Like [assign], but known knobs keep the name, the unit and the limits they have. For steps that may become just another version
     * of the recipe; when they become today's recipe, [settle] does the rest.
     */
    fun recognise(steps: List<Step>, known: List<Knob>, previous: List<Step> = emptyList(), pantry: Pantry = Pantry()): Assigned {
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
        val saysHow = saysHow(amount, step)
        return Knob(
            id = id, name = Naming.label(amount), kind = amount.kind, unit = amount.unit,
            tuning = !saysHow, reason = if (saysHow) "It says how to do it, not how much to take" else "",
        )
    }

    /** How big the cubes are, how often to stir, what each ball weighs: a dinner is too precious to find out about that. */
    private fun saysHow(amount: Amount, step: Step): Boolean {
        if (Naming.isSize(amount.unit)) return true
        val text = StepText((step as? Step.Text ?: return false).text)
        return when (amount.kind) {
            AmountKind.TIME -> !Activities.isDuration(text, checkNotNull(amount.span))
            AmountKind.TEMPERATURE -> false
            AmountKind.INGREDIENT -> Units.parse(amount.unit) != null && (amount.name.isBlank() || PerPiece.isPortion(amount.name))
        }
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

    /**
     * Knobs speak the language of the text: they take over name and unit of their (last) amount in [amounts]. Limits are a decision,
     * so they are never lost on the way: when they cannot be converted, the knob keeps its unit until the recipe speaks it again.
     */
    private fun follow(knobs: List<Knob>, amounts: List<Amount>, measures: AmountFormatter): List<Knob> {
        val byKnob = amounts.associateBy { it.knobId }
        return knobs.map { knob ->
            val amount = byKnob[knob.id] ?: return@map knob
            (converted(knob, amount, measures) ?: knob).copy(name = Naming.label(amount))
        }
    }

    /** [knob] with its limits in the unit of [amount]; without them when there is no way to tell what they mean there. */
    fun inUnitOf(amount: Amount, knob: Knob, measures: AmountFormatter = AmountFormatter()): Knob =
        converted(knob, amount, measures) ?: knob.copy(unit = amount.unit, min = null, max = null)

    private fun converted(knob: Knob, amount: Amount, measures: AmountFormatter): Knob? {
        fun inUnit(limit: Double) = convert(limit, knob.unit, amount.unit, amount.name, measures)
        val min = knob.min?.let { inUnit(it) ?: return null }
        val max = knob.max?.let { inUnit(it) ?: return null }
        return knob.copy(unit = amount.unit, min = min, max = max)
    }

    /** So many [from] of an [ingredient] in the unit [to]; null when nobody can tell, as with cloves and grams. */
    internal fun convert(value: Double, from: String, to: String, ingredient: String, measures: AmountFormatter): Double? {
        if (isSameUnit(from, to)) return value
        val unit = Units.parse(from) ?: return null
        val other = Units.parse(to) ?: return null
        return Units.convert(value, unit, other, measures.pantry.find(ingredient)?.gramsPerMl, measures.kitchen)
    }

    /**
     * "cup" and "cups", "min" and "minutes", "shake" and "shakes", and "shaks" with a typo. Runs and limits are bare numbers, so any other unit
     * changes their meaning.
     */
    fun isSameUnit(a: String, b: String): Boolean {
        val known = Units.parse(a)
        if (known != null || Units.parse(b) != null) return known == Units.parse(b)
        val (short, long) = listOf(a, b).map { it.trim().lowercase() }.sortedBy { it.length }
        val isPlural = long.startsWith(short) && (short.isNotEmpty() || long.isEmpty()) && long.removePrefix(short) in setOf("", "s", "es")
        return isPlural || short.length >= 4 && isOneLetterOff(short, long)
    }

    private fun isOneLetterOff(short: String, long: String) =
        long.length - short.length <= 1 && short.commonPrefixWith(long).length + short.commonSuffixWith(long).length >= long.length - 1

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
