package com.lioravrahami.souschef.core.recipe

/** Stands for an amount wherever only the words around it matter. */
internal const val AMOUNT_MARK = '\uFFFC'

/** One `number[unit]` as it stands in a text. */
internal class WrittenAmount(val span: IntRange, val number: String, val value: Double, val unit: String)

/** The sentence around one amount, cut at the amount; other amounts in it are replaced by [AMOUNT_MARK]. */
internal class Surroundings(
    val before: String,
    val after: String,
    /** The sentences before this one. */
    val earlier: String,
)

/** The text of a step, read once: where its amounts are and where its sentences end. */
internal class StepText(val text: String) {
    val amounts: List<WrittenAmount> = AMOUNT.findAll(text).mapNotNull { match ->
        val (number, unit) = match.destructured
        Numbers.parse(number)?.let { WrittenAmount(match.range, number, it, unit.trim()) }
    }.toList()

    private val masked: String by lazy {
        val masked = StringBuilder(text)
        amounts.forEach { amount -> amount.span.forEach { masked[it] = AMOUNT_MARK } }
        masked.toString()
    }

    /** Every amount counts as something that stands between two words. */
    val words: List<Word> by lazy { Words.split(masked) }

    private val ends: List<Int> by lazy { SENTENCE_END.findAll(masked).map { it.range.last + 1 }.toList() }

    fun around(span: IntRange): Surroundings {
        val start = ends.lastOrNull { it <= span.first } ?: 0
        val end = ends.firstOrNull { it > span.last } ?: masked.length
        return Surroundings(
            before = masked.substring(start, span.first),
            after = masked.substring(minOf(span.last + 1, end), end),
            earlier = masked.substring(0, start),
        )
    }

    private companion object {
        val AMOUNT = Regex("""(${Numbers.PATTERN})$GAP*\[([^\]]*)\]""")
        val SENTENCE_END = Regex("""\n|[.!?;](?=$GAP|$)""")
    }
}
