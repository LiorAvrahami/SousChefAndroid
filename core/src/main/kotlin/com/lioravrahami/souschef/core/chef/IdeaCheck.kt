package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.VersionOrigin
import com.lioravrahami.souschef.core.optimizer.Batches
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.Safety
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.Units
import kotlin.math.abs
import kotlin.math.max

/**
 * Whether an [idea], a new way to cook the version [base], may be tried at all. Its steps are free text, so everything the numbers of the
 * old steps stood for has to be found again in the new ones, in whatever unit: what the cook has fixed or limited, and what makes the
 * food safe. In doubt the idea is left out, which costs an idea and nothing else.
 */
internal class IdeaCheck(private val details: RecipeDetails, private val base: RecipeVersion, private val idea: RecipeVersion, private val measures: AmountFormatter) {
    private val before = base.byKnob()
    private val after = idea.byKnob()
    private val today = details.current?.byKnob().orEmpty()

    /** What speaks against it, as the end of a sentence for the cook; null when nothing does. */
    fun objection(): String? = againstTheCook() ?: againstSafety()

    // ---------------------------------------------------------------- the cook's word

    fun againstTheCook(): String? = details.brain.knobs.filter { it.isFixedByCook || it.isLimitedByCook }.firstNotNullOfOrNull { knob ->
        val old = before[knob.id] ?: today[knob.id]
        val name = knob.name.ifBlank { knob.id }
        when {
            old == null -> null
            knob.isFixedByCook && !isAsBefore(old) -> "it changes the $name, and you want that to stay as it is."
            knob.isLimitedByCook && !isWithinLimits(knob) -> "it goes beyond your limits for the $name."
            takesMoreOf(knob) -> "it takes $name once more, and you have decided how much there should be."
            else -> null
        }
    }

    private fun isAsBefore(old: Amount): Boolean {
        val new = after[old.knobId] ?: return old.knobId !in before
        val value = convert(new.value, new.unit, old.unit, old.name, measures) ?: return false
        return abs(value - old.value) <= TINY * max(1.0, abs(old.value))
    }

    private fun isWithinLimits(knob: Knob): Boolean {
        val new = after[knob.id] ?: return knob.id !in before
        val value = convert(new.value, new.unit, knob.unit, new.name, measures) ?: return false
        return value >= (knob.min ?: value) - TINY && value <= (knob.max ?: value) + TINY
    }

    /** "10 g of salt, and 5 g more to sprinkle on top" leaves the first amount as it is, and all the same it is not what the cook wants. */
    private fun takesMoreOf(knob: Knob): Boolean = knob.kind == AmountKind.INGREDIENT && after.values.any { new ->
        new.kind == AmountKind.INGREDIENT && new.knobId !in before && new.knobId != knob.id && isSameThing(new.name, knob.name)
    }

    private fun isSameThing(a: String, b: String): Boolean =
        a.isNotBlank() && (a.equals(b, ignoreCase = true) || measures.pantry.find(a)?.let { it.name == measures.pantry.find(b)?.name } == true)

    // ---------------------------------------------------------------- food safety

    private fun againstSafety(): String? {
        val old = base.floorsByKnob()
        val new = idea.floorsByKnob()
        val isKept = old.all { (id, floor) ->
            val value = after[id]?.let { convert(it.value, it.unit, before.getValue(id).unit, it.name, measures) }
            // A number that no longer counts as dangerous would leave later experiments free to cook it shorter.
            value != null && value >= floor - TINY && id in new
        }
        return if (isKept && !addsGentlerHeat(old, new.keys)) null else "it would cook the food less than your recipe does, and that may not be safe."
    }

    /** "Then turn the oven down to 100 °C": all the old numbers are still there, and still it is not hot enough. */
    private fun addsGentlerHeat(old: Map<String, Double>, dangerous: Set<String>): Boolean {
        val gentlest = before.values.filter { it.kind == AmountKind.TEMPERATURE && it.knobId in old }
            .minOfOrNull { celsius(old.getValue(it.knobId), it.unit) } ?: return false
        return after.values.any {
            val needed = if (it.name == CORE) minOf(gentlest, DONE_INSIDE) else gentlest
            it.kind == AmountKind.TEMPERATURE && it.knobId in dangerous && it.knobId !in old && celsius(it.value, it.unit) < needed - TINY
        }
    }

    private fun celsius(value: Double, unit: String): Double = Units.parse(unit)?.let { Units.toCelsius(value, it) } ?: value

    private fun RecipeVersion.byKnob(): Map<String, Amount> = RecipeText.amounts(steps).associateBy { it.knobId }

    private fun RecipeVersion.floorsByKnob(): Map<String, Double> =
        RecipeText.amounts(steps).let { amounts -> Safety.floors(this).mapKeys { (index, _) -> amounts[index].knobId } }

    private companion object {
        const val TINY = 1e-6

        /** How the app calls the temperature on a meat thermometer, and from how many °C on any food is safe. */
        const val CORE = "core"
        const val DONE_INSIDE = 74.0
    }
}

/**
 * The recipe without the ideas of Sous Chef that nobody has cooked yet and that go against what the cook has decided in the meantime:
 * the next experiment would be one of them. They are only passed over, because the cook may think differently tomorrow.
 */
internal fun RecipeDetails.withoutIdeasAgainstTheCook(measures: AmountFormatter): RecipeDetails {
    val today = current ?: return this
    val batches = Batches(this)
    // Begun and thrown away is not cooked, and neither is what does not count: the next experiment would still be this idea.
    fun isCooked(version: RecipeVersion) = doneTrials.any { it.versionId == version.id && it.extra.trust > 0 && batches.isUsual(it) }
    val outdated = activeVersions.filter { version ->
        version.origin == VersionOrigin.AI && version.id != today.id && !isCooked(version) &&
            // The cook's word is about the recipe as it is now, not as it was when the idea came up.
            IdeaCheck(this, version(version.parentVersionId)?.let(::asRewritten) ?: today, version, measures).againstTheCook() != null
    }
    return if (outdated.isEmpty()) this else copy(versions = versions.map { if (it in outdated) it.copy(archived = true) else it })
}
