package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.Pantry
import kotlin.math.abs

/**
 * Recognises the amounts of an edited recipe. What was learned about an amount is worth many dinners, so it must
 * survive rewording, reordering, other units and even a new ingredient in an old role. Signs are tried
 * from the surest to the weakest, and no knob is given away twice.
 */
internal class KnobMatcher(
    private val steps: List<Step>,
    private val known: List<Knob>,
    private val previous: List<Step>,
    private val pantry: Pantry,
) {
    /** An amount and the sentence around it. */
    private class Spot(val amount: Amount, steps: List<Step>, val position: Double) {
        val sentence = template(steps[amount.stepIndex])
        val sentenceBefore = steps.getOrNull(amount.stepIndex - 1)?.let(::template)
        val sentenceAfter = steps.getOrNull(amount.stepIndex + 1)?.let(::template)
        val words = sentence.split(' ').toSet()
        val label = Naming.label(amount)
        val name = Words.normal(label)
        val isNamed = amount.name.isNotBlank()

        fun sharedWords(other: Spot) = words.intersect(other.words).size.toDouble() / words.union(other.words).size
    }

    private val spots = spotsOf(steps)
    private val oldSpots = spotsOf(previous).filter { spot -> known.any { it.id == spot.amount.knobId } }

    /** Knob id by amount index. */
    private val found = LinkedHashMap<Int, String>()

    /** The known knobs among the amounts of the steps, by amount index. */
    fun match(): Map<Int, String> {
        for (spot in spots) ownKnob(spot)?.takeIf { isBelievable(spot, it) }?.let { take(spot, it.id) }
        pairUp { new, old -> new.sentence == old.sentence && new.amount.indexInStep == old.amount.indexInStep }
        pairUp { new, old -> new.isNamed && new.name == old.name }
        for (spot in open()) returningKnob(spot)?.let { take(spot, it.id) }
        pairUp(::isSimilar)
        pairUp(::isRenamed)
        return found
    }

    private fun ownKnob(spot: Spot): Knob? = known.firstOrNull { it.id == spot.amount.knobId && it.kind == spot.amount.kind }

    /** Ids may be left over from before an edit. Then the name of the knob has gone to another amount, which has no better knob. */
    private fun isBelievable(spot: Spot, knob: Knob): Boolean {
        val name = Words.normal(knob.name)
        fun hasBetterKnob(other: Spot) = ownKnob(other)?.let { Words.normal(it.name) == name } == true
        return spot.name == name || spots.none { it.name == name && it.amount.kind == knob.kind && !hasBetterKnob(it) }
    }

    /** An ingredient that was away for a while, or that got another name in between. */
    private fun returningKnob(spot: Spot): Knob? = known.firstOrNull { knob ->
        spot.isNamed && knob.kind == spot.amount.kind && knob.id !in found.values &&
            (Words.normal(knob.name) == spot.name || knob.id == Knobs.idFor(spot.label))
    }

    private fun open() = spots.filter { it.amount.index !in found }

    private fun take(spot: Spot, id: String) {
        if (spot.amount.index !in found && id !in found.values) found[spot.amount.index] = id
    }

    /** Hands the old knobs to the new amounts they fit, the closest pairs first. */
    private fun pairUp(fits: (Spot, Spot) -> Boolean) {
        val free = oldSpots.filter { it.amount.knobId !in found.values }
        open().flatMap { new -> free.filter { old -> new.amount.kind == old.amount.kind && fits(new, old) }.map { old -> new to old } }
            .sortedByDescending { (new, old) -> closeness(new, old) }
            .forEach { (new, old) -> take(new, old.amount.knobId) }
    }

    /** Which of several salts is it? The one in the most similar sentence, with the same number, at about the same time. */
    private fun closeness(new: Spot, old: Spot): Double =
        2 * new.sharedWords(old) + (if (hasSameAmount(new, old)) 1 else 0) - abs(new.position - old.position)

    private fun hasSameAmount(new: Spot, old: Spot) = new.amount.unit == old.amount.unit && Numbers.same(new.amount.value, old.amount.value)

    /** "water" and "lukewarm water", "flour" and "קמח", but not "rice" and "rice vinegar". */
    private fun isSimilar(new: Spot, old: Spot): Boolean {
        val a = Words.ingredient(new.label)
        val b = Words.ingredient(old.label)
        if (!new.isNamed || !old.isNamed || a.isEmpty() || b.isEmpty()) return false
        val isSpecialCase = head(a) == head(b) && (a.containsAll(b) || b.containsAll(a))
        val fact = pantry.find(new.amount.name)
        return isSpecialCase || fact != null && fact.name == pantry.find(old.amount.name)?.name
    }

    /** The noun: at the end in English, at the beginning in Hebrew. */
    private fun head(words: List<String>) = if (Quantities.isHebrew(words[0].first())) words.first() else words.last()

    /** "Add 200[g] butter" -> "Add 200[g] margarine": another ingredient in the same role. */
    private fun isRenamed(new: Spot, old: Spot): Boolean {
        val isSamePlace = new.amount.stepIndex == old.amount.stepIndex ||
            new.sentenceBefore != null && new.sentenceBefore == old.sentenceBefore ||
            new.sentenceAfter != null && new.sentenceAfter == old.sentenceAfter
        val isSameRole = hasSameAmount(new, old) || new.sharedWords(old) >= SAME_SENTENCE
        return isSamePlace && isSameRole && new.amount.indexInStep == old.amount.indexInStep
    }

    private companion object {
        /** Share of common words that makes two sentences the same instruction. */
        const val SAME_SENTENCE = 0.6
        val NOT_WORDS = Regex("""[^\p{L}\p{N}$AMOUNT_MARK]+""")

        fun spotsOf(steps: List<Step>): List<Spot> {
            val amounts = RecipeText.amounts(steps)
            return amounts.map { Spot(it, steps, position = it.index.toDouble() / amounts.size) }
        }

        /** A step without its numbers and units: "add # of water". */
        fun template(step: Step): String = when (step) {
            is Step.Text -> StringBuilder(step.text).also { text ->
                StepText(step.text).amounts.asReversed().forEach { text.setRange(it.span.first, it.span.last + 1, "$AMOUNT_MARK") }
            }.toString()
            is Step.Wait -> "${step.label} $AMOUNT_MARK"
        }.lowercase().replace(NOT_WORDS, " ").trim()
    }
}
