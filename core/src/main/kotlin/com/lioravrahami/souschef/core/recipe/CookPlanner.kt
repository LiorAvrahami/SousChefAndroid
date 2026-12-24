package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.AmountView
import com.lioravrahami.souschef.core.units.Units
import kotlin.math.roundToInt

/** Compiles recipe steps into the pages of a cooking session. */
object CookPlanner {
    /**
     * @param steps the version being cooked; its written numbers are "the usual" amounts.
     * @param values this run's amounts (null = as written).
     * @param scale batch size; multiplies ingredients, never times or temperatures.
     *
     * Rules:
     * - a text step becomes a [CookPage.Do]; ingredient amounts with a name move out of the sentence into
     *   cards, other numbers stay in the sentence as strong pieces ("Bake at **180 °C** for **20 min**");
     * - every time amount in a text step also adds a [CookPage.Wait] right after it, labelled from the
     *   sentence ("Bake"), except recurring ones ("stir every 5 min") and ones directly followed by a
     *   wait step of the same duration;
     * - a wait step becomes a [CookPage.Wait];
     * - a value that differs from the written one marks its piece as changed / fills `usual`.
     */
    fun plan(
        steps: List<Step>,
        values: List<Double>? = null,
        scale: Double = 1.0,
        formatter: AmountFormatter = AmountFormatter(),
    ): CookPlan = CookPlanBuilder(steps, values, scale, formatter).build()
}

private class CookPlanBuilder(
    private val steps: List<Step>,
    values: List<Double>?,
    scale: Double,
    private val formatter: AmountFormatter,
) {
    private val amounts = RecipeText.amounts(steps)
    private val texts = steps.withIndex().mapNotNull { (i, step) -> (step as? Step.Text)?.let { i to StepText(it.text) } }.toMap()

    /** What is cooked this time. Values that do not belong to these steps must not end up in somebody's dinner. */
    private val cooked: List<Double> = values?.takeIf { it.size == amounts.size }
        ?.mapIndexed { i, value -> RecipeText.usable(value, amounts[i].value) }
        ?: amounts.map { it.value }

    private val batch = if (scale.isFinite() && scale > 0) scale else 1.0
    private val ingredients = ArrayList<Amount>()

    fun build(): CookPlan {
        val pages = steps.flatMapIndexed { i, step ->
            val own = amounts.filter { it.stepIndex == i }
            when (step) {
                is Step.Text -> if (step.text.isBlank()) emptyList() else textPages(i, texts.getValue(i), own)
                is Step.Wait -> listOf(wait(own.single(), waitLabel(i, step)))
            }
        }
        return CookPlan(gather(), pages)
    }

    // ------------------------------------------------------------ pages

    private fun textPages(stepIndex: Int, text: StepText, own: List<Amount>): List<CookPage> {
        val instruction = Instruction(text, own) { scaled(it, cooked[it.index]) }
        ingredients += instruction.ingredients
        val page = CookPage.Do("do-$stepIndex", stepIndex, instruction.pieces(::piece), instruction.ingredients.map(::card))
        val timers = own.filter {
            it.kind == AmountKind.TIME && seconds(it, cooked[it.index]) > 0 && Activities.isDuration(text, checkNotNull(it.span))
        }
        // "Bake for 20 min" followed by a wait of 20 min means one timer, not two.
        val next = steps.getOrNull(stepIndex + 1) as? Step.Wait
        val repeated = timers.lastOrNull { seconds(it, it.value) == next?.seconds }
        return listOf(page) + timers.filter { it != repeated }.map { wait(it, Activities.at(text, checkNotNull(it.span)).label) }
    }

    private fun wait(amount: Amount, label: String): CookPage.Wait {
        val seconds = seconds(amount, cooked[amount.index])
        return CookPage.Wait(
            key = "wait-${amount.stepIndex}-${amount.indexInStep}", stepIndex = amount.stepIndex, label = label,
            seconds = seconds, amountIndex = amount.index, usualSeconds = seconds(amount, amount.value).takeIf { it != seconds },
        )
    }

    /** A wait without a label is about what the step before it said: "Cover and let it rise". */
    private fun waitLabel(stepIndex: Int, step: Step.Wait): String =
        step.label.trim().ifEmpty { Activities.of((steps.getOrNull(stepIndex - 1) as? Step.Text)?.text.orEmpty()).label }.capitalized()

    private fun seconds(amount: Amount, value: Double): Int = (value * (Units.parse(amount.unit)?.toBase ?: 1.0)).roundToInt()

    // ------------------------------------------------------------ amounts

    private fun isChanged(amount: Amount) = !Numbers.same(cooked[amount.index], amount.value)

    /** Ingredients grow with the batch; the cubes they are cut into do not. */
    private fun scaled(amount: Amount, value: Double): Double {
        val isSize = amount.kind != AmountKind.INGREDIENT || Naming.isSize(amount.unit) || Naming.isPerPiece(around(amount))
        return if (isSize) value else value * batch
    }

    private fun around(amount: Amount): Surroundings = texts.getValue(amount.stepIndex).around(checkNotNull(amount.span))

    /** "3[eggs]" is as good as "3[] eggs". */
    private fun unitOf(amount: Amount) = if (amount.unit == amount.name) "" else amount.unit

    private fun piece(amount: Amount): TextPiece {
        val view = formatter.view(scaled(amount, cooked[amount.index]), amount.unit, amount.name)
        return TextPiece(view.written, strong = true, changed = isChanged(amount))
    }

    private fun card(amount: Amount): AmountCard {
        val now = formatter.view(scaled(amount, cooked[amount.index]), unitOf(amount), amount.name)
        val usual = formatter.view(scaled(amount, amount.value), unitOf(amount), amount.name)
        return AmountCard(amount.index, amount.name, now, usual.takeIf { isChanged(amount) && it != now })
    }

    // ------------------------------------------------------------ everything to get ready

    private fun gather(): List<AmountCard> {
        val groups = ArrayList<MutableList<Amount>>()
        for (amount in ingredients) {
            val same = groups.filter { Words.ingredient(it[0].name) == Words.ingredient(amount.name) }
            if (isPartOfEarlier(amount) && (same.isNotEmpty() || Words.ingredient(amount.name).lastOrNull() in MADE_ON_THE_WAY)) continue
            val group = same.firstOrNull { inUnitOf(it[0], amount, 1.0) != null }
            if (group == null) groups += mutableListOf(amount) else group += amount
        }
        return groups.map { if (it.size == 1) card(it[0]) else sum(it) }
    }

    /** "100[g] of the flour" was counted when the flour came out of the cupboard. */
    private fun isPartOfEarlier(amount: Amount): Boolean = OF_THE.containsMatchIn(around(amount).after)

    private fun sum(group: List<Amount>): AmountCard {
        val name = group.map { it.name }.minWith(compareBy<String> { Words.split(it).size }.thenByDescending { it.length })
        fun total(value: (Amount) -> Double): AmountView =
            formatter.view(group.sumOf { inUnitOf(group[0], it, scaled(it, value(it))) ?: 0.0 }, unitOf(group[0]), name)
        val now = total { cooked[it.index] }
        val usual = total { it.value }
        return AmountCard(amountIndex = null, name, now, usual.takeIf { group.any(::isChanged) && it != now })
    }

    /** [value] of [amount] in the unit of [target], null when they cannot be added up ("3 shakes" and "2 g"). */
    private fun inUnitOf(target: Amount, amount: Amount, value: Double): Double? {
        val from = Units.parse(unitOf(amount))
        val to = Units.parse(unitOf(target))
        if (from == null || to == null) {
            return value.takeIf { Words.singular(unitOf(amount).lowercase()) == Words.singular(unitOf(target).lowercase()) }
        }
        val density = listOf(target, amount).firstNotNullOfOrNull { formatter.pantry.find(it.name)?.gramsPerMl }
        return Units.convert(value, from, to, density, formatter.kitchen)
    }

    private companion object {
        val OF_THE = Regex("""(?i)^$GAP*of$GAP+(?:the|this|that|these|those|your)(?!\p{L})""")

        /** Nobody finds these in a cupboard. */
        val MADE_ON_THE_WAY = setOf("mixture", "batter", "dough", "marinade", "sauce", "filling", "glaze", "topping", "liquid", "water")
    }
}
