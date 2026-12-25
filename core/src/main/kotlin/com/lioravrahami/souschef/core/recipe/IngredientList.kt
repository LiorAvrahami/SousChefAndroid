package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.units.Pantry

/**
 * Finds out which ingredients of a list the text of a recipe talks about. "The flour" is the all-purpose flour and "beaten egg" the
 * egg. "Oil" can be the olive oil, but never the sesame oil when there is plain oil as well. In doubt it is none of them.
 *
 * @param items what is on the list; the same name may be there twice.
 * @param texts the steps that are not part of the list, by step index.
 * @param measured the ingredient amounts in [texts].
 */
internal class IngredientList(
    private val items: List<ListedItem>,
    private val texts: Map<Int, StepText>,
    measured: List<Amount>,
    private val pantry: Pantry,
) {
    // Names are lists of words, see Likeness.
    private val fullNames: List<List<String>> = items.map { Likeness.words(it.name) }
    private val measuredNames: Map<Amount, List<String>> =
        measured.associateWith { Likeness.withoutPurpose(Likeness.words(it.name), known = fullNames.flatten().toSet()) }
    private val mentions: List<Mention> =
        BareNames(known = (fullNames + measuredNames.values).flatten().toSet() + Likeness.generalWords)
            .let { reader -> texts.flatMap { (step, text) -> reader.read(step, text) } }

    /** What the text calls by exactly this name somewhere is probably not what it means by a shorter one. */
    private val calledByName: Set<List<String>> = (measuredNames.values + mentions.map { it.name }).toSet()

    /** What the text calls the items: "flour" may be the all-purpose flour for the dough and later the flour for the filling. */
    private val names: List<List<String>> = fullNames.map { if (it in calledByName) it else Likeness.ordinary(it) }

    /** "2[tbsp] oil" is surely not the sesame oil when that has its own name: then the oil was left out of the list. */
    private val amountsByName: Map<List<String>?, List<Amount>> = measured.groupBy { amount ->
        val name = measuredNames.getValue(amount)
        meant(name, names.filter { it == name || it !in calledByName }, Likeness::ofMeasured)
    }

    /** "The chicken" is not the chicken stock of the list when the text measures a chicken by itself. */
    private val mentionsByName: Map<List<String>?, List<Mention>> =
        (names + amountsByName[null].orEmpty().map(measuredNames::getValue)).let { all -> mentions.groupBy { meant(it.name, all) } }

    /** What each piece gets, "add the flour, 1/2[cup] at a time", says nothing about how much is used of an item. */
    private val amountsByItem: Map<Int, List<Amount>> = HashMap<Int, List<Amount>>().also { shares ->
        names.indices.groupBy { names[it] }.forEach { (name, twins) ->
            amountsByName[name].orEmpty().filterNot { PerPiece.isPerPiece(it, around(it)) }.forEach { amount ->
                shares.merge(ownerOf(amount, twins, shares), listOf(amount)) { all, one -> all + one }
            }
        }
    }

    /** Butter for the dough or butter for the filling: the [amount] belongs to the one with the same number, else to the first that still has as much. */
    private fun ownerOf(amount: Amount, twins: List<Int>, shares: Map<Int, List<Amount>>): Int =
        twins.firstOrNull { shares[it] == null && isNearly(amount, items[it].amount) }
            ?: twins.firstOrNull { used(shares[it].orEmpty() + amount, items[it].amount) <= 1 / NEARLY_ALL }
            ?: twins[0]

    /** The one of [candidates] that fits [name] best; null when none does, or several do. */
    private fun meant(
        name: List<String>,
        candidates: List<List<String>>,
        likeness: (List<String>, List<String>) -> Int = Likeness::of,
    ): List<String>? {
        val fitting = candidates.distinct().groupBy { likeness(it, name) }.filterKeys { it > 0 }
        val best = fitting.maxByOrNull { it.key }?.value.orEmpty()
        return best.singleOrNull() ?: best.singleOrNull { it !in calledByName }
    }

    /** The amounts in the text that are, or are a part of, the item at [i] of the list. */
    fun amountsOf(i: Int): List<Amount> = amountsByItem[i].orEmpty()

    /** Those that are surely taken from it: "1[tbsp] of the oil", or "1[tbsp] oil" if "the rest of the oil" comes later. */
    fun partsOf(i: Int): List<Amount> =
        amountsOf(i).takeIf { parts -> parts.any(::isPart) || mentionsOf(i).any { it.isRest } }.orEmpty()

    private fun isPart(amount: Amount): Boolean {
        val around = around(amount)
        return OF_THE.containsMatchIn(around.after) || Words.split(around.before).lastOrNull()?.let(::isRest) == true
    }

    private fun around(amount: Amount): Surroundings = texts.getValue(amount.stepIndex).around(checkNotNull(amount.span))

    /** The places that name the item at [i] without an amount. */
    fun mentionsOf(i: Int): List<Mention> = mentionsByName[names[i]].orEmpty().map { mention ->
        mention.copy(isSure = mention.isSure && Likeness.of(names[i], mention.name) > Likeness.MAYBE)
    }

    /** Everything on the list with the same name as the item at [i]: butter for the dough and butter for the filling. */
    fun twinsOf(i: Int): List<Int> = names.indices.filter { names[it] == names[i] }

    /** "200 g sugar" is used up by "100 g sugar" and "the remaining 100 g sugar", but not by "2 tbsp of the sugar". */
    fun isUsedUp(i: Int): Boolean {
        val whole = items[i].amount ?: return false
        // A cup is not exactly 188 g of rice. But if the text goes on with "the remaining rice", there is some.
        val all = if (mentionsOf(i).any { it.isRest }) EXACTLY_ALL else NEARLY_ALL
        return used(amountsOf(i), whole).let { it.isFinite() && it >= all }
    }

    /** Whether these [amounts] are more than half of the item at [i]. */
    fun isMost(amounts: List<Amount>, i: Int): Boolean = used(amounts, items[i].amount).let { it.isFinite() && it > 0.5 }

    private fun isNearly(amount: Amount, item: Amount?): Boolean = used(listOf(amount), item) in NEARLY_ALL..1 / NEARLY_ALL

    /** The share of the [whole] that these amounts are together; infinite if they cannot be compared. */
    private fun used(amounts: List<Amount>, whole: Amount?): Double {
        if (whole == null) return Double.POSITIVE_INFINITY
        return amounts.sumOf { it.inUnitOf(whole, it.value, pantry) ?: return Double.POSITIVE_INFINITY } / whole.value
    }

    companion object {
        private const val NEARLY_ALL = 0.9
        private const val EXACTLY_ALL = 0.999

        /** "2[tbsp] of the sugar" is no new sugar. */
        val OF_THE = Regex("""(?i)^$GAP*(?:of$GAP+(?:the|this|that|these|those|your)(?!\p{L})|${Naming.FROM_THE})""")
    }
}
