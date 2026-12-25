package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountFormatter
import kotlin.math.roundToInt

/**
 * Everything that knows how numbers live inside recipe text: `Add 1.75[cups] of water`.
 *
 * Accepted numbers: `1.75`, `1,5` (decimal comma), `1,000`, `1/2`, `1 1/2`, `½`, `1½`, `1 ½`.
 */
object RecipeText {
    /** All amounts of [steps] in order. The one place that defines the order of `Trial.values`. */
    fun amounts(steps: List<Step>): List<Amount> {
        val all = ArrayList<Amount>()
        steps.forEachIndexed { stepIndex, step ->
            when (step) {
                is Step.Text -> {
                    val text = StepText(step.text)
                    // Ids that do not add up were left over by an edit; Knobs.assign finds the right ones again.
                    val ids = step.knobs.takeIf { it.size == text.amounts.size }
                    text.amounts.forEachIndexed { i, amount ->
                        all += Amount(
                            index = all.size, stepIndex = stepIndex, indexInStep = i, knobId = ids?.get(i).orEmpty(),
                            value = amount.value, unit = amount.unit,
                            name = Naming.name(text, amount), kind = Naming.kind(amount.unit), span = amount.span,
                        )
                    }
                }
                is Step.Wait -> all += Amount(
                    index = all.size, stepIndex = stepIndex, indexInStep = 0, knobId = step.knob,
                    value = step.seconds.toDouble(), unit = "s",
                    name = step.label.trim(), kind = AmountKind.TIME, span = null,
                )
            }
        }
        return all
    }

    /** The numbers written in the steps. */
    fun values(steps: List<Step>): List<Double> = amounts(steps).map { it.value }

    /** The steps with [values] written into them (unit text and everything else untouched). Requires matching sizes. */
    fun withValues(steps: List<Step>, values: List<Double>): List<Step> {
        val amounts = amounts(steps)
        require(values.size == amounts.size) { "${values.size} values for ${amounts.size} amounts" }
        return steps.mapIndexed { stepIndex, step ->
            val own = amounts.filter { it.stepIndex == stepIndex }
            when (step) {
                is Step.Text -> step.copy(text = rewrite(step.text, own.map { values[it.index] }))
                is Step.Wait -> step.copy(seconds = usable(values[own.single().index], step.seconds.toDouble()).roundToInt())
            }
        }
    }

    private fun rewrite(text: String, values: List<Double>): String {
        val result = StringBuilder(text)
        StepText(text).amounts.zip(values).asReversed().forEach { (amount, value) ->
            if (!Numbers.same(usable(value, amount.value), amount.value)) {
                val start = amount.span.first
                result.setRange(start, start + amount.number.length, writeNumber(value))
            }
        }
        return result.toString()
    }

    /** A run can only have real amounts; anything else means "as written". */
    internal fun usable(value: Double, written: Double): Double = if (value.isFinite() && value >= 0) value else written

    /**
     * Puts brackets around the units of amounts typed the normal way, so nobody has to know the
     * bracket syntax: "Add 2 cups flour, ½ tsp salt and bake 20 minutes at 180C" becomes
     * "Add 2[cups] flour, 1/2[tsp] salt and bake 20[minutes] at 180[°C]".
     *
     * Existing brackets stay as they are (idempotent). Counts of things that come in pieces get
     * empty brackets ("3 eggs" -> "3[] eggs"). A range becomes its middle ("2-3 cups" -> "2.5[cups]").
     * Numbers that are no amounts stay alone: "step 2", "24 cm pan", "500 W", "1st", "2%".
     */
    fun bracket(text: String): String = Bracketing.bracket(text)

    /** One step as plain readable text with [values] (null = as written): "Add 1¾ cups of water". */
    fun plain(step: Step, stepIndex: Int, amounts: List<Amount>, values: List<Double>? = null): String {
        val own = amounts.filter { it.stepIndex == stepIndex }
        fun value(amount: Amount) = values?.getOrNull(amount.index)?.let { usable(it, amount.value) } ?: amount.value
        return when (step) {
            is Step.Text -> {
                val result = StringBuilder(step.text)
                own.asReversed().forEach { amount ->
                    val span = amount.span ?: return@forEach
                    result.setRange(span.first, span.last + 1, "${AmountFormatter.number(value(amount))} ${amount.unit}".trim())
                }
                result.toString()
            }
            is Step.Wait -> {
                val seconds = own.firstOrNull()?.let(::value) ?: step.seconds.toDouble()
                step.label.trim().ifEmpty { "Wait" } + " — " + AmountFormatter.duration(seconds.roundToInt())
            }
        }
    }

    /** Parses any accepted number spelling, null for anything else. */
    fun parseNumber(text: String): Double? = Numbers.parse(text)

    /** The number as it is written into a step's text: "1.75", "440", "0.33" (at most 3 significant decimals). */
    fun writeNumber(value: Double): String = Numbers.write(value)

    /**
     * Turns a recipe pasted from anywhere (web page, chat, notes) into steps, without AI:
     * one step per line or per list item, bullets and numbering removed, units bracketed, a long
     * paragraph split into sentences, "Let it rest for 30 minutes" recognised as a wait. A first line
     * that looks like a title becomes the name; the list of ingredients becomes one "Get ready" step per
     * line, leaving out whatever the method measures itself ([CookPlanner] shows them where they are used).
     * "Notes" and "Tips" go to [PastedRecipe.notes].
     */
    fun parsePasted(text: String): PastedRecipe = PastedText.read(text)
}

/** Result of reading a pasted recipe. */
data class PastedRecipe(
    val name: String?,
    val steps: List<Step>,
    val notes: String = "",
    /** Nothing but its place and its words says that the first line is a [name]. */
    val nameIsGuess: Boolean = false,
)
