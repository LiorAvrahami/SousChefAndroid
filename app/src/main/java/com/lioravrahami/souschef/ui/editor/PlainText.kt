package com.lioravrahami.souschef.ui.editor

import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.RecipeText

/**
 * Steps are stored with brackets ("Add 2[cups] flour") but read and written without them ("Add 2 cups flour").
 *
 * On the way back [RecipeText.bracket] finds nearly every amount by itself. The others got their brackets by hand, from a cook
 * who wanted them there ("3[zorks] of salt", "Divide into 4[] balls"): those are recognised by their unit or by the word behind them.
 */
internal object PlainText {
    // Written out instead of \d and \s, which mean different things on a phone and on a PC.
    private const val DIGITS = """0-9\u00BC-\u00BE\u2150-\u215E"""
    private const val GAPS = """ \t\u00A0\u2009\u202F"""

    /** A whole number in any spelling, but not the second half of a range: "1 ½", not the 3 of "2-3". */
    private const val NUMBER =
        """(?<![$DIGITS.,/])(?<![-\u2013\u2014][$GAPS]?)([$DIGITS](?:[$DIGITS$GAPS.,/]*[$DIGITS])?)[$GAPS]*"""

    private val WORD_BEHIND = Regex("""^[$GAPS]*(\p{L}(?:[\p{L}'’-]*\p{L})?)""")

    /** An amount only the cook can recognise: a number in front of [sign], which is its unit or, for a plain count, the thing counted. */
    private data class OwnAmount(val sign: String, val isCount: Boolean) {
        val pattern get() = Regex("""(?i)$NUMBER(${Regex.escape(sign)})(?![\p{L}\p{N}])""")

        fun bracketIn(text: String): String = pattern.replace(text) { match ->
            val (number, word) = match.destructured
            if (isCount) "$number[] $word" else "$number[$word]"
        }
    }

    /** [stored] as the cook reads it. Brackets that could not be found again stay visible, so that no edit can lose an amount. */
    fun of(stored: String): String {
        val amounts = amountsIn(stored)
        val plain = hide(stored, amounts)
        val lost = missing(amounts, amountsIn(bracket(plain, stored)))
        return if (lost.isEmpty()) plain else hide(stored, amounts - lost.toSet())
    }

    /** [typed] as it is stored. [source] is the stored text the cook started from; untouched it comes back exactly as it was. */
    fun toStored(typed: String, source: String = ""): String {
        val text = typed.trim()
        return if (source.isNotEmpty() && text == of(source).trim()) source else bracket(text, source)
    }

    private fun bracket(text: String, source: String): String =
        RecipeText.bracket(ownAmounts(source).fold(text) { t, own -> own.bracketIn(t) })

    private fun ownAmounts(source: String): List<OwnAmount> {
        val amounts = amountsIn(source)
        val plain = hide(source, amounts)
        return missing(amounts, amountsIn(RecipeText.bracket(plain)))
            .mapNotNull { ownAmount(it, source) }
            .groupingBy { it }.eachCount()
            // "2[cm] cubes in a 24 cm pan": here the unit alone does not tell what the cook meant.
            .filter { (own, times) -> own.pattern.findAll(plain).count() == times }
            .keys.toList()
    }

    private fun ownAmount(amount: Amount, source: String): OwnAmount? {
        if (amount.unit.isNotEmpty()) return OwnAmount(amount.unit.lowercase(), isCount = false)
        val word = WORD_BEHIND.find(source.substring(checkNotNull(amount.span).last + 1)) ?: return null
        return OwnAmount(word.groupValues[1].lowercase(), isCount = true)
    }

    private fun hide(stored: String, amounts: List<Amount>): String {
        val result = StringBuilder(stored)
        amounts.asReversed().forEach { amount ->
            val span = checkNotNull(amount.span)
            val number = stored.substring(span).substringBefore('[').trim()
            // "3[]eggs" must not melt into one word.
            val gap = if (stored.getOrNull(span.last + 1)?.isLetterOrDigit() == true) " " else ""
            result.setRange(span.first, span.last + 1, "$number ${amount.unit}".trim() + gap)
        }
        return result.toString()
    }

    private fun amountsIn(text: String): List<Amount> = RecipeText.amounts(listOf(Step.Text(text)))

    /** Those of [wanted] that do not turn up, in the same order, among [found]. */
    private fun missing(wanted: List<Amount>, found: List<Amount>): List<Amount> {
        var next = 0
        return wanted.filter { amount ->
            val at = (next until found.size).firstOrNull { found[it].value == amount.value && found[it].unit == amount.unit }
            if (at != null) next = at + 1
            at == null
        }
    }
}
