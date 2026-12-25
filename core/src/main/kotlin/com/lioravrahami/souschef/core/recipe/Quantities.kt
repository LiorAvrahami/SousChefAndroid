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
        "a dozen" to 12, "dozen" to 12, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6,
        "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12, "fifteen" to 15,
        "twenty-five" to 25, "twenty" to 20, "thirty-five" to 35, "thirty" to 30, "forty-five" to 45, "forty" to 40, "fifty" to 50,
        "אחת" to 1, "אחד" to 1, "שתיים" to 2, "שתי" to 2, "שני" to 2, "שלושה" to 3, "שלוש" to 3, "ארבעה" to 4, "ארבע" to 4,
        "חמישה" to 5, "חמש" to 5, "שישה" to 6, "שש" to 6, "שבעה" to 7, "שבע" to 7, "שמונה" to 8, "תשעה" to 9, "תשע" to 9,
        "עשרה" to 10, "עשר" to 10, "עשרים" to 20, "שלושים" to 30, "ארבעים" to 40, "חמישים" to 50,
    )
    private val PARTS = mapOf(
        "half" to 1 / 2.0, "third" to 1 / 3.0, "quarter" to 1 / 4.0, "two thirds" to 2 / 3.0, "three quarters" to 3 / 4.0,
        "חצי" to 1 / 2.0, "שליש" to 1 / 3.0, "רבע" to 1 / 4.0, "שני שליש" to 2 / 3.0, "שלושת רבעי" to 3 / 4.0,
    )

    private const val WORD_END = """(?![\p{L}\p{N}])"""
    private val NUMBER = """(?:${Numbers.PATTERN}|(?:${WHOLES.keys.joinToString("|")})$WORD_END)"""

    /** The quantity that begins at [at], or null. */
    fun at(line: String, at: Int): Quantity? =
        dozens(line, at) ?: thirdsOrQuarters(line, at) ?: between(line, at) ?: numberOrRange(line, at) ?: half(line, at) ?: one(line, at)

    fun isHebrew(char: Char): Boolean = char in '\u05D0'..'\u05EA'

    /** "and a half", "and three quarters" behind a number or behind its unit: how much more and where it ends (exclusive). */
    fun andAHalf(line: String, at: Int): Pair<Double, Int>? =
        AND_A_HALF.matchAt(line, at)?.let { match -> part(match.groupValues.drop(1).first { it.isNotEmpty() }) to match.range.last + 1 }

    private val AND_A_HALF = Regex(
        """(?i)$GAP+(?:and$GAP+an?$GAP+(half|third|quarter)|and$GAP+(two thirds|three quarters)|""" +
            """ו-?(חצי|שליש|רבע|שני שליש|שלושת רבעי))$WORD_END""",
    )

    /** "One" stands behind its noun in Hebrew, "כוס אחת". The end (exclusive) of such a "one" that follows [at], else [at] itself. */
    fun oneBehind(line: String, at: Int): Int = ONE_BEHIND.matchAt(line, at)?.let { it.range.last + 1 } ?: at

    private val ONE_BEHIND = Regex("""$GAP+(?:אחת|אחד)$WORD_END""")

    private fun part(word: String): Double = PARTS.getValue(word.lowercase())

    private fun number(text: String): Double = Numbers.parse(text) ?: WHOLES[text.lowercase()]?.toDouble() ?: 0.0

    /** Digits stay as they were typed. */
    private fun spelling(text: String, value: Double): String = when {
        Numbers.parse(text) == null -> Numbers.write(value)
        text.startsWith(".") -> "0$text"
        else -> Numbers.ascii(text)
    }

    private val DOZENS = Regex("""(?i)(half|$NUMBER)$GAP+(?:an?$GAP+)?dozen$WORD_END""")

    /** "2 dozen", "1/2 a dozen" */
    private fun dozens(line: String, at: Int): Quantity? = DOZENS.matchAt(line, at)?.let { match ->
        val count = match.groupValues[1]
        Quantity(at, match.range.last + 1, 12 * (if (count.lowercase() == "half") part(count) else number(count)))
    }

    private val THIRDS_OR_QUARTERS = Regex(
        """(?i)(?:(two|2|שני|שתי)|three|3|שלושת|שלושה|שלוש)(?:$GAP|-)(?:(thirds|שליש|שלישי|שלישים)|quarters|רבעי|רבעים)$WORD_END""" +
            """(?:$GAP+of$GAP+an?$WORD_END)?""",
    )

    private fun thirdsOrQuarters(line: String, at: Int): Quantity? = THIRDS_OR_QUARTERS.matchAt(line, at)?.let { match ->
        val (two, thirds) = match.destructured
        Quantity(at, match.range.last + 1, (if (two.isEmpty()) 3 else 2) / (if (thirds.isEmpty()) 4.0 else 3.0))
    }

    private val BETWEEN = Regex("""(?i)(?:between$GAP+($NUMBER)$GAP+and|בין$GAP+($NUMBER)$GAP+(?:ל-?|עד))$GAP*($NUMBER)""")

    private fun between(line: String, at: Int): Quantity? = BETWEEN.matchAt(line, at)?.let { match ->
        val (from, hebrewFrom, to) = match.destructured
        Quantity(at, match.range.last + 1, (number(from + hebrewFrom) + number(to)) / 2)
    }

    private val NUMBER_OR_RANGE = Regex("""(?i)($NUMBER)(?:$GAP*(-|–|—|\u2212|to|or|and|&|עד|או|ו-?)$GAP*($NUMBER))?""")
    private val AND = setOf("and", "&", "ו", "ו-")

    private fun numberOrRange(line: String, at: Int): Quantity? {
        val match = NUMBER_OR_RANGE.matchAt(line, at) ?: return null
        val first = match.groupValues[1]
        val value = number(first)
        andAHalf(line, at + first.length)?.let { (more, end) -> return Quantity(at, end, value + more) }
        val single = ofOne(line, Quantity(at, at + first.length, value, spelling(first, value)))
        val second = match.groupValues[3].ifEmpty { return single }
        val separator = match.groupValues[2].lowercase()
        val end = match.range.last + 1
        return when {
            // "1-1/2 cups", "1 and 1/2 cups"
            (separator == "-" || separator in AND) && value % 1 == 0.0 && number(second) < 1 ->
                (value + number(second)).let { Quantity(at, end, it, spelling("$first $second", it)) }
            // "reduce from 200 to 180 °C" is no range
            separator in AND || number(second) < value -> single
            else -> ofOne(line, Quantity(at, end, (value + number(second)) / 2))
        }
    }

    private val OF_ONE = Regex("""(?i)(?:$GAP+of)?$GAP+an?(?=$GAP)""")

    /** "1/2 a cup", "3/4 of an hour": the article belongs to the part, or it would be read as a whole cup. */
    private fun ofOne(line: String, part: Quantity): Quantity {
        val article = OF_ONE.matchAt(line, part.end)?.takeIf { part.value < 1 } ?: return part
        return Quantity(part.start, article.range.last + 1, part.value, part.number)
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

    /** "fry for another minute" */
    private val ANOTHER_ONE = Regex("""(?i)(?<=(?<!\p{L})another$GAP)(?=(?:minute|min|hour|hr)$WORD_END)""")

    /** "With a spoon", "with a big spoon and ...": then it is stirred with it, not measured. */
    private const val JUST_A_SPOON = """(?!מתכת|גדולה|קטנה|הפוכה|בקוטר|ו(?!ניל)|(?:עד|על|את|או|כדי|לתוך)$GAP)"""

    /**
     * Hebrew has no "a": "כפית מלח" is a teaspoon of salt and "לשעה" is for an hour, but "עם כף עץ" is with a wooden
     * spoon, "כף אחר כף" is spoon by spoon and "סיר של ליטר" a pot. Only "and" may be glued to a spoon; to a time also "for" and
     * "about".
     */
    private val HEBREW_ONE = Regex(
        """(?<!\p{L}\p{L}|["״-]|(?:עם|בעזרת|באמצעות|כל)$GAP)""" +
            """(?:(?<!\p{L})|(?<=ו))(?=(?:כוס|כף|כפית)$GAP+(?!עץ|מדידה|חד|יד|אחר)\p{L})|""" +
            """(?<=(?<!\p{L})עם$GAP)(?=(?:כוס|כף|כפית)$GAP+(?!עץ|מדידה|חד|יד)$JUST_A_SPOON\p{L})|""" +
            """(?<!\p{L}\p{L}|["״-]|(?:של|כל)$GAP)(?:(?<!\p{L})|(?<=ו))(?=(?:ליטר|קילו|ק["״]ג)$GAP+\p{L})|""" +
            """(?<!\p{L}\p{L}|["״-]|כל$GAP)(?:(?<!\p{L})|(?<=[ולכ]))(?=(?:שעה|דקה)$WORD_END)""",
    )

    private fun one(line: String, at: Int): Quantity? {
        val article = ARTICLE.matchAt(line, at)
        return when {
            article != null -> Quantity(at, article.range.last + 1, 1.0, isVague = true)
            HEBREW_ONE.matchesAt(line, at) || ANOTHER_ONE.matchesAt(line, at) -> Quantity(at, at, 1.0)
            else -> null
        }
    }
}
