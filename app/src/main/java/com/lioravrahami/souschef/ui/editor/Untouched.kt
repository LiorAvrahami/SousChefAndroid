package com.lioravrahami.souschef.ui.editor

import com.lioravrahami.souschef.core.recipe.RecipeText

/**
 * What the cook has left alone in a sentence that was stored as [source].
 *
 * Whoever corrects a letter does not want to say anything about the amounts. So what was not touched stays what it was: an amount keeps its
 * brackets, and a number that never had any does not get them now. The recipes of the first app are full of those ("Beat 2 eggs with
 * 200[g] flour"), because it left the brackets to the cook.
 */
internal class Untouched(private val source: String) {
    private val amounts = PlainText.amountsIn(source)

    // ---------------------------------------------------------------- amounts

    /** [text] with the brackets of [source] around every amount that is still there, whatever became of the words next to it: "4[] bals". */
    fun withAmounts(text: String): String {
        val plain = PlainText.Plain(source, amounts)
        val before = Sentence(plain.text)
        val now = Sentence(text)
        val places = before.placesIn(now)
        return plain.places.asReversed().fold(text) { result, place ->
            val (number, unit) = before.wordsIn(place).partition(before::isNumber)
            val sameNumber = number.map { places[it] }.takeIf { it.isTogether() } ?: return@fold result
            // A plain count is only known by the thing that is counted.
            val sign = unit.ifEmpty { listOf(number.last() + 1) }
            if (!sign.indices.all { Sentence.isSameWord(before[sign[it]], now[sameNumber.last() + 1 + it]) }) return@fold result
            val sameUnit = unit.indices.map { sameNumber.last() + 1 + it }
            // "1 hour and a half", "1 h 40 min": there is more to it now.
            val means = meaningOf(sameNumber + sameUnit, now)
            if (means.isNotEmpty() && means != meaningOf(number + unit, before)) return@fold result
            result.replaceRange(now.place(sameNumber + sameUnit), "${now.textOf(sameNumber)}[${now.textOf(sameUnit)}]")
        }
    }

    // ---------------------------------------------------------------- plain numbers

    /** Finds the amounts in [text], except for the numbers that had no brackets in [source] and that the cook has not touched. */
    fun bracketOthers(text: String): String {
        val numbers = plainNumbers(text)
        return RecipeText.bracket(text.hiding(numbers)).showing(numbers, text)
    }

    /**
     * The words of [text] that would get brackets although nobody has touched them. In doubt they do get them: an amount of [source] must
     * not be lost to an equal number.
     */
    private fun plainNumbers(text: String): List<IntRange> {
        val bracketed = RecipeText.bracket(text)
        if (bracketed == text || source.isEmpty() || text.any { it in STAND_IN..LAST_STAND_IN }) return emptyList()
        val now = Sentence(text)
        val withBrackets = now.placesIn(Sentence(bracketed))
        val earlier = now.placesIn(Sentence(source))
        // What does not come through the bracketing as it was is an amount.
        return now.words.indices.filter { withBrackets[it] < 0 }.inGroups()
            .filter { isOld(it, now, earlier) && lostIn(RecipeText.bracket(text.hiding(it.map(now.words::get)))) <= lostIn(bracketed) }
            .flatten().map(now.words::get)
    }

    /** Whether the number in the [amount] that these words of [now] would become stood in [source] already, and meant the same. */
    private fun isOld(amount: List<Int>, now: Sentence, earlier: IntArray): Boolean {
        val before = Sentence(source)
        val number = amount.filter(now::isNumber).ifEmpty { amount.take(1) }
        val old = number.map { earlier[it] }
        if (old.any { it < 0 }) return false
        val meant = meaningOf(old, before)
        val means = meaningOf(number, now)
        if (meant == means) return true
        // Maybe it could not be read or was taken for another unit, because of the very typo that is corrected now.
        val isSameValue = meant.isEmpty() || meant.map { it.first } == means.map { it.first }
        return isSameValue && Sentence.isSameWord(before[old.last() + 1], now[number.last() + 1])
    }

    /** Value and unit of the amounts in [sentence] that are only there because of these [words]. */
    private fun meaningOf(words: List<Int>, sentence: Sentence): List<Pair<Double, String>> {
        fun found(text: String) = PlainText.amountsIn(RecipeText.bracket(text)).map { it.value to it.unit }
        val without = found(sentence.text.hiding(words.map(sentence.words::get)))
        return without.fold(found(sentence.text)) { all, other -> all - other }
    }

    private fun lostIn(stored: String): Int = PlainText.missing(amounts, PlainText.amountsIn(stored)).size

    private companion object {
        /** Letters that no language uses. One of them stands in for every word that must not be read as a number. */
        const val STAND_IN = '\uE000'
        const val LAST_STAND_IN = '\uF8FF'

        fun String.hiding(words: List<IntRange>): String =
            words.indices.reversed().fold(this) { text, i -> text.replaceRange(words[i], (STAND_IN + i).toString()) }

        /** Puts the [words] of [text] back where something stands in for them. */
        fun String.showing(words: List<IntRange>, text: String): String =
            words.foldIndexed(this) { i, result, word -> result.replace((STAND_IN + i).toString(), text.substring(word)) }

        /** Words that were found again, one right after the other. */
        fun List<Int>.isTogether(): Boolean = isNotEmpty() && first() >= 0 && zipWithNext().all { (a, b) -> b == a + 1 }

        /** 3, 4, 7 -> 3, 4 and 7 */
        fun List<Int>.inGroups(): List<List<Int>> = fold(emptyList()) { groups, i ->
            if (groups.lastOrNull()?.last() == i - 1) groups.dropLast(1) + listOf(groups.last() + i) else groups + listOf(listOf(i))
        }
    }
}
