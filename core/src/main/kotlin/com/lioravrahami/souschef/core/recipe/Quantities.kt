package com.lioravrahami.souschef.core.recipe

/** A number in ordinary writing, whatever it turns out to count: "2", "1 ½", "2-3", "half a", "שתי". */
internal class Quantity(
    val start: Int,
    /** Exclusive. */
    val end: Int,
    val value: Double,
    /** As it will be written in front of the brackets. */
    val number: String = Numbers.write(value),
    /** "a cup", "half an onion": it takes a second look to know that an amount is meant. */
    val isVague: Boolean = false,
)

/** Reads quantities the way people write them. */
internal object Quantities {
    private val WHOLES = mapOf(
        "half a dozen" to 6, "a dozen" to 12, "dozen" to 12, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12,
        "אחת" to 1, "אחד" to 1, "שתיים" to 2, "שתי" to 2, "שני" to 2, "שלושה" to 3, "שלוש" to 3, "ארבעה" to 4, "ארבע" to 4,
        "חמישה" to 5, "חמש" to 5, "שישה" to 6, "שש" to 6, "שבעה" to 7, "שבע" to 7, "שמונה" to 8, "תשעה" to 9, "תשע" to 9,
        "עשרה" to 10, "עשר" to 10,
    )
    private val PARTS = mapOf(
        "half" to 1 / 2.0, "thirds" to 1 / 3.0, "third" to 1 / 3.0, "quarters" to 1 / 4.0, "quarter" to 1 / 4.0,
        "חצי" to 1 / 2.0, "שליש" to 1 / 3.0, "רבעי" to 1 / 4.0, "רבע" to 1 / 4.0,
    )

    private const val WORD_END = """(?![\p{L}\p{N}])"""
    private val NUMBER = """(?:${Numbers.PATTERN}|(?:${WHOLES.keys.joinToString("|")})$WORD_END)"""

    /** The quantity that begins at [at], or null. */
    fun at(line: String, at: Int): Quantity? {
        val found = thirdsOrQuarters(line, at) ?: between(line, at) ?: numberOrRange(line, at) ?: half(line, at) ?: one(line, at)
        // The Hebrew "and" is glued to a word, but a digit needs a hyphen: "וחצי" -> "ו-0.5"
        val isGluedWord = at > 0 && isHebrew(line[at - 1]) && !line[at].isDigit()
        return if (found != null && isGluedWord) Quantity(at, found.end, found.value, "-" + found.number, found.isVague) else found
    }

    fun isHebrew(char: Char): Boolean = char in '\u05D0'..'\u05EA'

    /** "and a half" behind a number or behind its unit: how much more and where it ends (exclusive). */
    fun andAHalf(line: String, at: Int): Pair<Double, Int>? =
        AND_A_HALF.matchAt(line, at)?.let { match -> part(match.groupValues.drop(1).first { it.isNotEmpty() }) to match.range.last + 1 }

    private val AND_A_HALF = Regex("""(?i)$GAP+(?:and$GAP+an?$GAP+(half|third|quarter)|ו(חצי|שליש|רבע))$WORD_END""")

    private fun part(word: String): Double = PARTS.getValue(word.lowercase())

    private fun number(text: String): Double = Numbers.parse(text) ?: WHOLES[text.lowercase()]?.toDouble() ?: 0.0

    /** Digits stay as they were typed. */
    private fun spelling(text: String, value: Double): String = when {
        Numbers.parse(text) == null -> Numbers.write(value)
        text.startsWith(".") -> "0$text"
        else -> Numbers.ascii(text)
    }

    private val THIRDS_OR_QUARTERS =
        Regex("""(?i)(two|three|שני|שלושת)[ -](thirds|quarters|שליש|רבעי)$WORD_END(?:$GAP+of$GAP+an?$WORD_END)?""")

    private fun thirdsOrQuarters(line: String, at: Int): Quantity? = THIRDS_OR_QUARTERS.matchAt(line, at)?.let { match ->
        val count = if (match.groupValues[1].lowercase() in setOf("two", "שני")) 2 else 3
        Quantity(at, match.range.last + 1, count * part(match.groupValues[2]))
    }

    private val BETWEEN = Regex("""(?i)between$GAP+($NUMBER)$GAP+and$GAP+($NUMBER)""")

    private fun between(line: String, at: Int): Quantity? = BETWEEN.matchAt(line, at)?.let { match ->
        Quantity(at, match.range.last + 1, (number(match.groupValues[1]) + number(match.groupValues[2])) / 2)
    }

    private val NUMBER_OR_RANGE = Regex("""(?i)($NUMBER)(?:$GAP*(-|–|—|\u2212|to|or|and|&|עד|או)$GAP*($NUMBER))?""")

    private fun numberOrRange(line: String, at: Int): Quantity? {
        val match = NUMBER_OR_RANGE.matchAt(line, at) ?: return null
        val first = match.groupValues[1]
        val value = number(first)
        andAHalf(line, at + first.length)?.let { (more, end) -> return Quantity(at, end, value + more) }
        val single = Quantity(at, at + first.length, value, spelling(first, value))
        val second = match.groupValues[3].ifEmpty { return single }
        val separator = match.groupValues[2].lowercase()
        val end = match.range.last + 1
        return when {
            // "1-1/2 cups", "1 and 1/2 cups"
            separator in setOf("-", "and", "&") && value % 1 == 0.0 && number(second) < 1 ->
                (value + number(second)).let { Quantity(at, end, it, spelling("$first $second", it)) }
            separator in setOf("and", "&") -> single
            else -> Quantity(at, end, (value + number(second)) / 2)
        }
    }

    /** "half a", "a quarter", "a third of a"; "third" alone comes after "second". */
    private val HALF = Regex(
        """(?i)(?:(?:an?|one)$GAP+(half|quarter|third)|(half|quarter|חצי|שליש|רבע))$WORD_END""" +
            """(?:$GAP+of(?=$GAP+an?$GAP))?(?:$GAP+an?$WORD_END)?""",
    )

    private fun half(line: String, at: Int): Quantity? = HALF.matchAt(line, at)?.let { match ->
        Quantity(at, match.range.last + 1, part(match.groupValues.drop(1).first { it.isNotEmpty() }), isVague = true)
    }

    private val ARTICLE = Regex("""(?i)an?(?=$GAP)""")

    /**
     * Hebrew has no "a": "כפית מלח" is a teaspoon of salt, but "עם כף עץ" is with a wooden spoon.
     * In front of it only a single vav (\u05D5, "and") may be glued.
     */
    private val HEBREW_ONE = Regex(
        """(?<!\p{L}\p{L})(?<![a-zA-Z\u05D0-\u05D4\u05D6-\u05EA"״-])(?<!(?:עם|בעזרת|באמצעות|כל)$GAP)""" +
            """(?=(?:כוס|כף|כפית)$GAP+(?!עץ|מדידה|חד)\p{L}|(?:שעה|דקה)$WORD_END)""",
    )

    private fun one(line: String, at: Int): Quantity? {
        val article = ARTICLE.matchAt(line, at)
        return when {
            article != null -> Quantity(at, article.range.last + 1, 1.0, isVague = true)
            HEBREW_ONE.matchesAt(line, at) -> Quantity(at, at, 1.0)
            else -> null
        }
    }
}
