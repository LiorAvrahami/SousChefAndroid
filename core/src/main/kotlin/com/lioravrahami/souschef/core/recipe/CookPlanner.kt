package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountFormatter

/** Compiles recipe steps into the pages of a cooking session. */
object CookPlanner {
    /**
     * @param steps the version being cooked; its written numbers are "the usual" amounts.
     * @param values this run's amounts (null = as written).
     * @param scale batch size; multiplies ingredients, never times, temperatures or what each piece gets.
     *
     * Rules:
     * - a text step becomes a [CookPage.Do]; ingredient amounts with a name move out of the sentence into
     *   cards, other numbers stay in the sentence as strong pieces ("Bake at **180 °C** for **20 min**");
     * - every time amount in a text step also adds a [CookPage.Wait] right after it, labelled from the
     *   sentence ("Bake"), except recurring ones ("stir every 5 min"), ones that say when ("5 min before the end")
     *   and ones directly followed by a wait step of the same duration. "3 min on each side" adds two;
     * - a wait step becomes a [CookPage.Wait];
     * - the list of ingredients of a pasted recipe ("Get ready: 183[g] flour") has no pages of its own: its amounts are
     *   cards where a later step names them ("Mix in the flour"), and what no step names is on one first page;
     * - a value that differs from the written one marks its piece as changed / fills `usual`.
     */
    fun plan(
        steps: List<Step>,
        values: List<Double>? = null,
        scale: Double = 1.0,
        formatter: AmountFormatter = AmountFormatter(),
    ): CookPlan = CookPlanBuilder(steps, values, scale, formatter).build()
}

private class CookPlanBuilder(private val steps: List<Step>, values: List<Double>?, scale: Double, formatter: AmountFormatter) {
    private val amounts = RecipeText.amounts(steps)
    private val texts = steps.withIndex().mapNotNull { (i, step) -> (step as? Step.Text)?.let { i to StepText(it.text) } }.toMap()
    private val batch = Batch(amounts, texts, values, scale, formatter)
    private val instructions = texts.mapValues { (i, text) -> Instruction(text, amountsOf(i), batch::shown) }
    private val getReady = GetReady(steps, amounts, batch, formatter.pantry)

    fun build() = CookPlan(
        gather = Cupboard(batch, getReady).gather(steps.indices.flatMap(::ingredientsOf)),
        pages = steps.indices.flatMap(::pages),
    )

    private fun amountsOf(i: Int): List<Amount> = amounts.filter { it.stepIndex == i }

    private fun ingredientsOf(i: Int): List<Amount> = instructions[i]?.ingredients.orEmpty()

    // ------------------------------------------------------------ pages

    private fun pages(i: Int): List<CookPage> = when (val step = steps[i]) {
        is Step.Wait -> listOfNotNull(pageBefore(i, step)) + wait(amountsOf(i).single(), label(i, step))
        is Step.Text -> when {
            i in getReady.lines -> if (i == getReady.leftOver.firstOrNull()) firstPages(getReady.leftOver) else emptyList()
            step.text.isBlank() -> emptyList()
            else -> listOf(page(i, instructions.getValue(i).pieces(batch::piece), cards(i, step.text))) + waits(i)
        }
    }

    private fun page(i: Int, text: List<TextPiece>, cards: List<AmountCard>) = CookPage.Do("do-$i", i, text, cards)

    /** In the order in which the [sentence] names them. */
    private fun cards(i: Int, sentence: String): List<AmountCard> {
        val own = ingredientsOf(i).map { checkNotNull(it.span).first to batch.card(it) }
        return (own + getReady.cardsIn(i, sentence)).sortedBy { it.first }.map { it.second }
    }

    /** "Soak the rice" is nothing but a wait, but somebody has to weigh the rice first. */
    private fun pageBefore(i: Int, step: Step.Wait): CookPage.Do? {
        val cards = cards(i, step.label).ifEmpty { return null }
        return page(i, listOf(TextPiece("${label(i, step)}, "), batch.piece(amountsOf(i).single())), cards)
    }

    /** The part of the list that no sentence names: "Get ready: flour, baking powder". Some of it may have to soak first. */
    private fun firstPages(lines: List<Int>): List<CookPage> {
        val sentences = lines.map { i ->
            val pieces = instructions.getValue(i).pieces(batch::piece)
            listOf(TextPiece(pieces[0].text.substringAfter(':').trimStart())) + pieces.drop(1)
        }
        val between = TextPiece(if (sentences.flatten().any { ',' in it.text }) "; " else ", ")
        val text = listOf(TextPiece(GetReady.PREFIX)) + sentences.reduce { all, next -> all + between + next }
        val cards = lines.flatMap(::ingredientsOf).map(batch::card)
        return listOf(page(lines[0], text.filter { it.text.isNotEmpty() }, cards)) + lines.flatMap(::waits)
    }

    // ------------------------------------------------------------ waits

    private fun waits(i: Int): List<CookPage.Wait> {
        val text = texts.getValue(i)
        val timers = amountsOf(i).filter {
            it.kind == AmountKind.TIME && batch.seconds(it) > 0 && Activities.isDuration(text, checkNotNull(it.span))
        }
        // "Bake for 20 min" followed by a wait of 20 min means one timer, not two.
        val next = steps.getOrNull(i + 1) as? Step.Wait
        val repeated = timers.lastOrNull { batch.usualSeconds(it) == next?.seconds }
        return timers.flatMapIndexed { k, timer ->
            if (timer == repeated) emptyList() else waits(timer, label(text, timer, timers.getOrNull(k - 1)))
        }
    }

    /** One wait, or two for "3 min on each side". */
    private fun waits(timer: Amount, label: String): List<CookPage.Wait> {
        if (!WaitLabels.isEachSide(batch.around(timer))) return listOf(wait(timer, label))
        val (first, second) = WaitLabels.ofBothSides(label).map { wait(timer, it) }
        return listOf(first, second.copy(key = "${second.key}-2"))
    }

    private fun wait(amount: Amount, label: String): CookPage.Wait {
        val seconds = batch.seconds(amount)
        return CookPage.Wait(
            // By the lasting identity of the amount: a step that is added while it cooks must not part the timer from its page.
            key = "wait-" + amount.knobId.ifEmpty { "${amount.stepIndex}-${amount.indexInStep}" }, stepIndex = amount.stepIndex, label = label,
            seconds = seconds, amountIndex = amount.index, usualSeconds = batch.usualSeconds(amount).takeIf { it != seconds },
        )
    }

    /** What goes on meanwhile. A later wait of the same step says what to do when the one [before] is over. */
    private fun label(text: StepText, timer: Amount, before: Amount?): String {
        val span = checkNotNull(timer.span)
        val activity = Activities.at(text, span)
        if (timer.stepIndex in getReady.lines) return getReady.label(timer).ifEmpty { activity.label }
        val last = checkNotNull(before?.span ?: return activity.label)
        val sentenceEnd = span.last + 1 + text.around(span).after.length
        return WaitLabels.next(
            between = batch.written(timer.stepIndex, last.last + 1 until span.first),
            behind = batch.written(timer.stepIndex, span.last + 1 until sentenceEnd),
            activity,
        )
    }

    /** A wait without a label is about what the step before it said: "Cover and let it rise". */
    private fun label(i: Int, step: Step.Wait): String =
        step.label.trim().ifEmpty { Activities.of((steps.getOrNull(i - 1) as? Step.Text)?.text.orEmpty()).label }.capitalized()
}
