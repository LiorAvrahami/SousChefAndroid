package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.units.Dimension
import com.lioravrahami.souschef.core.units.Units

/**
 * Amounts that are meant for one piece of many: "shape into 40[g] balls", "1[tbsp] of dough per cookie", "fill each pita with
 * 2[tbsp] hummus". A bigger batch has more pieces, not bigger ones, and nobody knows how much that is altogether.
 */
internal object PerPiece {
    fun isPerPiece(unit: String, around: Surroundings): Boolean {
        val before = Words.split(around.before)
        val after = thought(around)
        return isSaidBehind(after) || isSaidInFront(before) || isRepeated(around) ||
            Units.parse(unit)?.dimension in WEIGHED && (isShaped(before, after) || isSizeOfSeveral(before))
    }

    /** "Roll 40[g] of dough into a ball and repeat" */
    private fun isRepeated(around: Surroundings) = Words.split(around.after).any { it.key == "repeat" }

    /** "Pour 1/4[cup] batter for each pancake": measured anew every time, which is easier with grams and cups on a card. */
    fun isForEach(around: Surroundings): Boolean = thought(around).let { after ->
        after.indices.any { isEach(after, it) && (after[it].key == "לכל" || after.getOrNull(it - 1)?.key == "for") }
    }

    /** What is said about the amount up to the next comma. In "1[tbsp] sauce and 30[g] cheese on each pizza" that is all of it. */
    private fun thought(around: Surroundings): List<Word> {
        val words = Words.split(around.after)
        val end = words.indices.firstOrNull { i -> words[i].detached && !isOneMore(words, i) } ?: words.size
        return words.take(end)
    }

    /** "cheese" in "and 30[g] cheese": the thought goes on with another amount. */
    private fun isOneMore(words: List<Word>, i: Int): Boolean =
        i > 0 && words[i].followsAmount && words[i].key !in Words.GLUE && (words[i - 1].key in AND || words[i - 1].key !in Words.GLUE)

    private val AND = setOf("and", "plus", "ו")

    // ------------------------------------------------------------ each

    private val HEBREW_EACH = setOf("כל", "לכל", "בכל", "מכל")

    /** "כל הקמח" is all the flour, "כל שאר" all the rest. */
    private val ALL_THE = setOf("שאר", "יתר", "מה", "זה")

    /** What stands in front of "each pancake": "for", "on", "in the center of". */
    private val PLACES = setOf("for", "in", "on", "into", "onto", "to", "over", "inside", "על", "בתוך", "במרכז")

    private fun isEach(words: List<Word>, i: Int): Boolean = when (words[i].stem) {
        "each", "every" -> true
        // "לכל 500[גרם] קמח": for every 500 g of flour
        in HEBREW_EACH -> words.getOrNull(i + 1)?.let { !it.detached && !it.key.startsWith("ה") && it.key !in ALL_THE }
            ?: (words[i].stem == "לכל")
        else -> false
    }

    private fun isAtEach(words: List<Word>, i: Int): Boolean =
        isEach(words, i) && (words[i].stem in setOf("לכל", "בכל") || words.getOrNull(i - 1)?.key in PLACES)

    private fun isSaidBehind(after: List<Word>): Boolean = after.indices.any { i ->
        val before = after.getOrNull(i - 1)?.key
        val next = after.getOrNull(i + 1)?.key
        when (after[i].key) {
            // "3.5 per cent milk", "as per the package"
            "per" -> next != "cent" && before != "as"
            "apiece", "לאדם", "לסועד", "למנה" -> true
            // "1[tbsp] at a time", but "3[] eggs one at a time"
            "time" -> before == "a" && after.getOrNull(i - 2)?.key == "at" && !isCount(after.getOrNull(i - 3))
            "בכל" -> isEach(after, i) && !(next == "פעם" && isCount(after.getOrNull(i - 1)))
            "each" -> isAtEach(after, i) || isEachOne(after, i) ||
                // "1[tbsp] of filling in the center of each circle", but "1[tsp] of each spice"
                before in Words.OF && i > 1
            "כל" -> isEach(after, i) && before != "עם"
            else -> isAtEach(after, i)
        }
    }

    private fun isCount(word: Word?) = word != null && (word.isNumber || word.key in Words.NUMBER_WORDS || word.key in setOf("אחת", "אחד"))

    /** "50[g] each and bake them", "1[tbsp] of syrup each"; but "1[cup] each of flour and sugar", "beating after each". */
    private fun isEachOne(after: List<Word>, i: Int): Boolean {
        val next = after.getOrNull(i + 1)?.key
        return (next == null || next in Words.PREPOSITIONS) && after.take(i).none { it.key in Words.PREPOSITIONS }
    }

    /** "For each pancake, pour 1/4[cup] batter", "fill each pita with 2[tbsp] hummus", "1[] egg per 500[g] flour". */
    private fun isSaidInFront(before: List<Word>): Boolean {
        if (before.lastOrNull()?.key == "per") return true
        val i = before.indices.lastOrNull { isEach(before, it) } ?: return false
        if (isAtEach(before, i) && i <= 2) return true
        val rest = before.drop(i + 1)
        // "beating well after each", "50[g] each, then ..."
        if (before[i].followsAmount || rest.firstOrNull()?.detached == true || before.getOrNull(i - 1)?.key in BETWEEN) return false
        // "Fill each pita with hummus and add 2[] eggs": the eggs are for all of them.
        if (rest.indices.any { rest[it].key == "then" || Activities.startsJob(rest, it) }) return false
        return isAtEach(before, i) || rest.any { it.key in WITH } || rest.drop(1).all { it.key in WEIGHS }
    }

    private val BETWEEN = setOf("after", "between")
    private val WITH = setOf("with", "עם", "ב")
    private val WEIGHS = setOf("should", "weigh", "weighs", "weighing", "is", "of", "about", "around", "במשקל", "של", "כ")

    // ------------------------------------------------------------ sizes

    /** What a dough or batter is measured out with: "a 1/4[cup] measure", "200[ml] ramekins". */
    private val TOOLS = setOf("measure", "measures", "scoop", "scoops", "ladle", "ladles", "ramekin", "ramekins", "mould", "moulds", "mold", "molds", "jars", "glasses")

    /** Whether an amount with this [name] is a part of what is there already: "40[g] balls", "2[tbsp] of the batter". */
    fun isPortion(name: String): Boolean =
        Words.split(name).lastOrNull()?.key.let { it in PIECES || it in TOOLS } || Cupboard.isMixed(Words.ingredient(name))

    private val WEIGHED = setOf(Dimension.MASS, Dimension.VOLUME)

    /** What food is shaped into: always several of them. */
    private val PIECES = setOf(
        "balls", "patties", "pieces", "portions", "rolls", "buns", "loaves", "rounds", "discs", "disks", "logs", "chunks", "meatballs",
        "burgers", "dumplings", "כדורים", "קציצות", "חתיכות", "מנות", "לחמניות", "כיכרות",
    )
    private val SHAPING = Words.DIVIDING - "cut" + setOf("press", "scoop", "weigh", "break", "tear")
    private val INTO = setOf("into", "in", "to", "ל")
    private val SIZED = Words.OF + setOf("weighing", "במשקל")

    /** "Shape into 40[g] balls", but "add 200[g] meatballs". */
    private fun isShaped(before: List<Word>, after: List<Word>): Boolean {
        val job = before.lastOrNull { Words.verb(it) != null || Words.isAction(it) }
        val name = after.takeWhile { it.key !in Words.NOT_IN_NAMES }.map { it.key }
        return name.any { it in PIECES } && (withoutAbout(before).lastOrNull()?.key in INTO || job?.stem in SHAPING || "dough" in name)
    }

    /** "Balls of about 40[g]", "2[] cans of 400[g]", but "a ball of 250[g] mozzarella". */
    private fun isSizeOfSeveral(before: List<Word>): Boolean {
        val words = withoutAbout(before)
        val thing = words.lastOrNull { it.key !in SIZED }?.key ?: return false
        return words.last().key in SIZED && Words.isPlural(thing)
    }

    private fun withoutAbout(words: List<Word>) = words.dropLastWhile { it.key in Words.ADVERBS || it.key == "around" || it.key == "כ" }
}
