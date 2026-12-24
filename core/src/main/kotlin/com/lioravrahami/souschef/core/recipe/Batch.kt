package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.AmountView
import com.lioravrahami.souschef.core.units.Units
import kotlin.math.roundToInt

/** The amounts of one cooking as the cook will see them: the values of this run, times the size of the batch. */
internal class Batch(
    private val amounts: List<Amount>,
    private val texts: Map<Int, StepText>,
    values: List<Double>?,
    scale: Double,
    private val formatter: AmountFormatter,
) {
    /** What is cooked this time. Values that do not belong to these steps must not end up in somebody's dinner. */
    private val cooked: List<Double> = values?.takeIf { it.size == amounts.size }
        ?.mapIndexed { i, value -> RecipeText.usable(value, amounts[i].value) }
        ?: amounts.map { it.value }

    private val size = if (scale.isFinite() && scale > 0) scale else 1.0

    private fun now(amount: Amount) = cooked[amount.index]

    private fun isChanged(amount: Amount) = !Numbers.same(now(amount), amount.value)

    fun seconds(amount: Amount): Int = seconds(amount, now(amount))

    /** As the recipe says it, however long it takes this time. */
    fun usualSeconds(amount: Amount): Int = seconds(amount, amount.value)

    private fun seconds(amount: Amount, value: Double): Int = (value * (Units.parse(amount.unit)?.toBase ?: 1.0)).roundToInt()

    // ------------------------------------------------------------ one amount

    /** The number that is shown for [amount]. */
    fun shown(amount: Amount): Double = scaled(amount, now(amount))

    /** Ingredients grow with the batch; the cubes they are cut into do not. */
    private fun scaled(amount: Amount, value: Double): Double {
        val isSize = amount.kind != AmountKind.INGREDIENT || Naming.isSize(amount.unit) || isPerPiece(amount)
        return if (isSize) value else value * size
    }

    fun isPerPiece(amount: Amount): Boolean = PerPiece.isPerPiece(amount.unit, around(amount))

    fun around(amount: Amount): Surroundings = texts.getValue(amount.stepIndex).around(checkNotNull(amount.span))

    fun piece(amount: Amount): TextPiece =
        TextPiece(formatter.view(shown(amount), amount.unit, amount.name).written, strong = true, changed = isChanged(amount))

    fun card(amount: Amount): AmountCard = card(listOf(amount), amount.name) { scaled(amount, it(amount)) }.copy(amountIndex = amount.index)

    /** A card for a number made of several amounts. [value] works it out, given what each of them is worth now or usually. */
    private fun card(amounts: List<Amount>, name: String, value: ((Amount) -> Double) -> Double): AmountCard {
        fun view(each: (Amount) -> Double): AmountView = formatter.view(value(each), amounts[0].measure, name)
        val now = view(::now)
        val usual = view { it.value }
        return AmountCard(amountIndex = null, name, now, usual.takeIf { amounts.any(::isChanged) && it != now })
    }

    /** A [part] of the text of a step with the numbers of this time, but without the amount [left] out. */
    fun written(step: Int, part: IntRange, left: Amount? = null): String {
        val result = StringBuilder(texts.getValue(step).text.substring(part))
        for (amount in amounts.filter { it.stepIndex == step }.asReversed()) {
            val span = checkNotNull(amount.span)
            if (span.first < part.first || span.last > part.last) continue
            val number = if (amount == left) Instruction.hole(amount) else piece(amount).text
            result.setRange(span.first - part.first, span.last + 1 - part.first, number)
        }
        return Instruction.tidy(result.toString())
    }

    // ------------------------------------------------------------ several amounts

    /** False for "3 shakes" and "2 g" of salt. */
    fun canAdd(a: Amount, b: Amount): Boolean = inUnitOf(a, b, 1.0) != null

    /** All of the same ingredient together. */
    fun sum(group: List<Amount>): AmountCard {
        val name = group.map { it.name }.minWith(compareBy<String> { Words.split(it).size }.thenByDescending { it.length })
        return card(group, name) { value -> group.sumOf { inUnitOf(group[0], it, scaled(it, value(it))) ?: 0.0 } }
    }

    fun canSubtract(whole: Amount, taken: List<Amount>): Boolean = rest(whole, taken) { it.value }.let { it != null && it > 0 }

    /** What is left of [whole] when others have been taken from it. */
    fun rest(whole: Amount, taken: List<Amount>): AmountCard =
        card(listOf(whole) + taken, whole.name) { value -> maxOf(0.0, rest(whole, taken, value) ?: value(whole)) * size }

    private fun rest(whole: Amount, taken: List<Amount>, value: (Amount) -> Double): Double? =
        value(whole) - taken.sumOf { inUnitOf(whole, it, value(it)) ?: return null }

    private fun inUnitOf(target: Amount, amount: Amount, value: Double): Double? =
        amount.inUnitOf(target, value, formatter.pantry, formatter.kitchen)
}
