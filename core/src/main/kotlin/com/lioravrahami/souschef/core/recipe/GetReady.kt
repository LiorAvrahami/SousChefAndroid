package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountView
import com.lioravrahami.souschef.core.units.Pantry

/**
 * A pasted recipe begins with its list of ingredients, one step for each: "Get ready: 183[g] flour". Their amounts are what
 * experiments change, but nobody wants to turn a page for every one of them. So each becomes a card on the page that uses it, "Mix
 * in the flour", and what no sentence names stays together on one first page.
 */
internal class GetReady(steps: List<Step>, amounts: List<Amount>, private val batch: Batch, pantry: Pantry) {
    private class Line(val step: Int, val start: Int, val items: List<ListedItem>, val canMove: Boolean)

    /** An [item] of the list that step [step] names at [position]. */
    private class Use(
        val item: ListedItem,
        val step: Int,
        val position: Int,
        /** What the steps before have already taken from it: "1[tbsp] of the oil". */
        val taken: List<Amount>,
    )

    private val list: List<Line> = steps.indices.mapNotNull { i ->
        val text = (steps[i] as? Step.Text)?.text?.takeIf(::isListed) ?: return@mapNotNull null
        val own = amounts.filter { it.stepIndex == i }
        val start = text.indexOf(':') + 1
        val items = ListedItem.read(text, start, own)
        // "Cashews, soaked for 4[hours]" has a timer, and "2 x 400 g tomatoes" an amount that only the text can show.
        val saysMore = own.any { it.kind == AmountKind.TIME } || items.any { it.amount == null } && text.any { it.isDigit() }
        Line(i, start, items, canMove = items.isNotEmpty() && !saysMore)
    }

    /** The steps that make up the list. */
    val lines: Set<Int> = list.map { it.step }.toSet()

    private val items: List<ListedItem> = list.flatMap { it.items }
    private val stepOf: Map<ListedItem, Int> = list.flatMap { line -> line.items.map { it to line.step } }.toMap()

    /** The other steps. Most recipes are typed and have no list, so there is nothing to look for in them. */
    private val others: List<Int> = if (list.isEmpty()) emptyList() else steps.indices.filter { it !in lines }
    private val method = IngredientList(
        items,
        texts = others.associateWith { StepText(textOf(steps[it])) },
        measured = amounts.filter { it.stepIndex in others && it.kind == AmountKind.INGREDIENT && it.name.isNotBlank() },
        pantry,
    )
    private val uses: Map<ListedItem, Use> = items.indices.mapNotNull(::useOf).associateBy { it.item }

    /** What the steps measure by themselves has its cards already. */
    private val usedUp: Set<ListedItem> = items.indices.filter(method::isUsedUp).map(items::get).toSet()

    /** The steps that stay together on the first page, because not everything in them is named later. */
    val leftOver: List<Int> =
        list.filter { line -> !line.canMove || line.items.any { it !in uses && it !in usedUp } }.map { it.step }

    /** The amounts in the other steps that are on the list as well: they are not needed on top of it. */
    val parts: Set<Amount> = items.indices.flatMap(method::amountsOf).toSet()

    private fun textOf(step: Step): String = if (step is Step.Text) step.text else (step as Step.Wait).label

    private fun useOf(i: Int): Use? {
        val item = items[i]
        val place = if (method.isUsedUp(i)) null else placeOf(i)
        val taken = method.partsOf(i).filter { place != null && it.stepIndex < place.step }
        val isKnown = when {
            item.amount == null -> true
            // "The rest", but nobody noticed how much was used before.
            taken.isEmpty() -> place?.isRest != true || method.twinsOf(i).size > 1
            else -> batch.canSubtract(item.amount, taken)
        }
        return if (place != null && isKnown) Use(item, place.step, place.position, taken) else null
    }

    /** Where the item is named first without an amount of its own. */
    private fun placeOf(i: Int): Mention? {
        val measuredIn = method.amountsOf(i).map { it.stepIndex }
        val mentions = method.mentionsOf(i).filter { it.step > stepOf.getValue(items[i]) && it.step !in measuredIn }
        val places = mentions.filter { it.isSure }.ifEmpty { mentions }.distinctBy { it.step }
        // Butter for the dough and butter for the filling are named one after the other, like on the list.
        val twins = method.twinsOf(i).filterNot(method::isUsedUp)
        // "Grated onion" and "chopped onion", but only "fry the onion": without cards one of them would be forgotten.
        if (!items[i].hasAmount && places.size < twins.size) return null
        return places.getOrNull(minOf(twins.indexOf(i), places.lastIndex))
    }

    // ------------------------------------------------------------ cards

    /** The cards for the page of step [step], each with the place in its [sentence] that names it. */
    fun cardsIn(step: Int, sentence: String): List<Pair<Int, AmountCard>> = uses.values
        .filter { it.step == step && stepOf.getValue(it.item) !in leftOver && it.item.hasAmount }
        .map { it.position to card(it.item, it.taken).copy(name = describe(it.item, sentence)) }

    /** The card of an amount from the list as long as nothing else is known; null for any other amount. */
    fun cardOf(amount: Amount): AmountCard? =
        items.firstOrNull { it.amount == amount }?.let { card(it, taken = emptyList()).copy(name = describe(it)) }

    /** "Salt: a pinch" */
    fun cardsWithoutNumber(): List<AmountCard> =
        items.filter { it.amount == null && it.hasAmount }.map { card(it, taken = emptyList()).copy(name = describe(it)) }

    private val ListedItem.hasAmount get() = amount != null || quantity.isNotEmpty()

    private fun card(item: ListedItem, taken: List<Amount>): AmountCard = when {
        item.amount == null -> AmountCard(amountIndex = null, item.name, AmountView(item.quantity))
        taken.isEmpty() -> batch.card(item.amount)
        else -> batch.rest(item.amount, taken)
    }

    /** The name of the item with whatever else the list says, "ripe bananas, mashed", unless the [sentence] says so itself. */
    private fun describe(item: ListedItem, sentence: String = ""): String {
        val whole = item.description?.let { batch.written(stepOf.getValue(item), it, left = item.amount) }?.trim() ?: return item.name
        // "2[] (14-ounce) cans" says how big they are, "1[cup] (2 sticks) butter" how much it is, but not in a double batch.
        val line = if (item.amount?.unit.isNullOrBlank()) whole else whole.replace(SAME_IN_OTHER_WORDS, "")
        val said = Words.content(item.name) + Words.content(sentence)
        // "Mash the bananas" says "mashed" as well.
        fun isSaid(word: String) = word in said || said.any { it.length > 2 && word.startsWith(it) }
        return if ((Words.content(line) - Words.PORTIONS).all(::isSaid)) item.name else line
    }

    /** What a [timer] of the list is for: "Cashews, soaked" in "100[g] cashews, soaked for 4[hours]". */
    fun label(timer: Amount): String {
        val line = list.first { it.step == timer.stepIndex }
        val front = batch.written(line.step, line.start until checkNotNull(timer.span).first, left = line.items.firstOrNull()?.amount)
        return WaitLabels.withoutTime(front).capitalized()
    }

    companion object {
        /** In front of every line of the list when it becomes a step. */
        const val PREFIX = "Get ready: "

        private val SAME_IN_OTHER_WORDS = Regex("""^\([^()]*[0-9][^()]*\)$GAP*""")

        private fun isListed(text: String): Boolean = text.trimStart().startsWith(PREFIX.trim(), ignoreCase = true)
    }
}
