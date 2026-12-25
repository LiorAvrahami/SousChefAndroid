package com.lioravrahami.souschef.ui.editor

import kotlin.math.max

/** A sentence as its words, to find out what the cook has changed in it and what is still the same. */
internal class Sentence(val text: String) {
    /** Where the words and numbers stand. Other signs count for themselves, so that "20 minutes." begins like "20 minutes or so". */
    val words: List<IntRange> = WORD.findAll(text).map { it.range }.toList()

    operator fun get(word: Int): String? = words.getOrNull(word)?.let(text::substring)

    fun isNumber(word: Int): Boolean = HAS_DIGITS.containsMatchIn(this[word].orEmpty())

    fun wordsIn(place: IntRange): List<Int> = words.indices.filter { words[it].first in place }

    /** From the first to the last of these words, which stand together. */
    fun place(together: List<Int>): IntRange = words[together.first()].first..words[together.last()].last

    fun textOf(together: List<Int>): String = if (together.isEmpty()) "" else text.substring(place(together))

    /** Place of every word in the [other] sentence, -1 for those that are gone. */
    fun placesIn(other: Sentence): IntArray = counterparts(words.map(text::substring), other.words.map(other.text::substring))

    companion object {
        // Written out instead of \d and \s, which mean different things on a phone and on a PC.
        private val HAS_DIGITS = Regex("""[0-9\u00BC-\u00BE\u2150-\u215E]""")
        private const val GAPS = """ \t\n\u00A0\u2009\u202F"""

        /** In Hebrew "at 180" is written as one word, "ב-180" or "ב180", but the number counts for itself. */
        private val WORD = Regex("""\p{L}+(?=-\p{N})|[\u05D0-\u05EA]+(?=\p{N})|[\p{L}\p{N}](?:[^$GAPS]*[\p{L}\p{N}\]°º˚])?|[^$GAPS]""")

        /** Also with a typo in it: "egss" is the same as "eggs", but "pans" is not. */
        fun isSameWord(a: String?, b: String?): Boolean {
            if (a == null || b == null || a == b) return a == b
            val inCommon = counterparts(a.map(Char::toString), b.map(Char::toString)).count { it >= 0 }
            return inCommon * 4 >= max(a.length, b.length) * 3
        }

        /** One more word in common is worth more than any number of neighbours. */
        private const val A_WORD = 10_000

        /** Nobody corrects a letter in a sentence that long. */
        private const val MOST_COMPARISONS = 250_000L

        /**
         * For every one of [old] its place in [new], or -1. As many as possible are found again; and of two equal ones it is the one with the
         * same neighbours, so that in "2 cups milk and 2 eggs" the 2 of the eggs is the one from "2 eggs".
         */
        private fun counterparts(old: List<String>, new: List<String>): IntArray {
            val found = IntArray(old.size) { -1 }
            if (old.size.toLong() * new.size > MOST_COMPARISONS) return found
            // How much the rest of both has in common, by position. The first index is 1 when the two right before are a pair.
            val common = Array(2) { Array(old.size + 1) { IntArray(new.size + 1) } }
            fun asPair(neighbours: Int, i: Int, j: Int) = if (old[i] == new[j]) A_WORD + neighbours + common[1][i + 1][j + 1] else -1
            for (i in old.indices.reversed()) for (j in new.indices.reversed()) for (neighbours in 0..1) {
                common[neighbours][i][j] = max(asPair(neighbours, i, j), max(common[0][i + 1][j], common[0][i][j + 1]))
            }
            var i = 0
            var j = 0
            var neighbours = 0
            while (i < old.size && j < new.size) {
                val best = common[neighbours][i][j]
                val isPair = best == asPair(neighbours, i, j)
                when {
                    isPair -> found[i++] = j++
                    best == common[0][i + 1][j] -> i++
                    else -> j++
                }
                neighbours = if (isPair) 1 else 0
            }
            return found
        }
    }
}
