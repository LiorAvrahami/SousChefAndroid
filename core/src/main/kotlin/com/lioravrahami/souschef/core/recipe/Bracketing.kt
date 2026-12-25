package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.units.Dimension
import com.lioravrahami.souschef.core.units.MeasureUnit
import com.lioravrahami.souschef.core.units.Units

/** An amount found in a line of ordinary writing. */
internal class FoundAmount(
    val start: Int,
    /** Exclusive. */
    val end: Int,
    val value: Double,
    /** As it will be written in front of the brackets ... */
    val number: String,
    /** ... and between them. */
    val unit: String,
    /** Null for things that are counted. */
    val measure: MeasureUnit?,
    /** Goes behind the brackets: "5 more minutes" -> "5[minutes] more". */
    val tail: String = "",
    /** Had brackets already: stays as it is and only matters for its neighbours. */
    val isFixed: Boolean = false,
)

/**
 * Finds the amounts in ordinary writing and puts brackets around their units. Works line by line: reads every
 * [Quantity], looks whether a unit or something countable follows, and lets [Neighbours] sort out amounts that belong together.
 */
internal object Bracketing {
    fun bracket(text: String): String = text.split('\n').joinToString("\n", transform = ::bracketLine)

    /** "Two hours" is a single word in Hebrew, with "for" or "about" glued to it. */
    private val TWO_HOURS = Regex("""(?<!\p{L})([ולכ]?)שעתיים(?!\p{L})""")

    private fun bracketLine(typed: String): String {
        val line = typed.replace(TWO_HOURS) { match -> match.groupValues[1].let { if (it.isEmpty()) "2 שעות" else "$it-2 שעות" } }
        val result = StringBuilder(line)
        Neighbours.settle(line, find(line)).filter { !it.isFixed }.asReversed().forEach {
            result.setRange(it.start, it.end, "${hyphen(line, it.start)}${it.number}[${it.unit}]${it.tail}")
        }
        return result.toString()
    }

    /** "and", "for" and "about" are glued to a Hebrew word, but a digit needs a hyphen: "וחצי" -> "ו-0.5". */
    private fun hyphen(line: String, start: Int) =
        if (start > 0 && Quantities.isHebrew(line[start - 1]) && !line[start].isDigit()) "-" else ""

    private fun find(line: String): List<FoundAmount> {
        val existing = StepText(line).amounts.associateBy { it.span.first }
        val found = ArrayList<FoundAmount>()
        var at = 0
        while (at < line.length) {
            val fixed = existing[at]
            if (fixed != null) {
                at = fixed.span.last + 1
                found += FoundAmount(fixed.span.first, at, fixed.value, fixed.number, fixed.unit, Units.parse(fixed.unit), isFixed = true)
                continue
            }
            val canStart = canStart(line, at, found.lastOrNull())
            val piece = if (canStart) hebrewPiece(line, at) else null
            val quantity = if (canStart && piece == null) Quantities.at(line, at) else null
            val end = piece?.end ?: quantity?.end
            // "2-3[cups]" is a plain "2-" and an amount
            if (end == null || existing.keys.any { it in at until end }) {
                at++
                continue
            }
            val amount = piece ?: quantity?.let { amountOf(line, it) }
            if (amount != null) found += amount
            at = maxOf(at + 1, amount?.end ?: end)
        }
        return found
    }

    /**
     * Not in the middle of a word, of another number, of a price or a time of day. And never inside an emoji:
     * the regex engine of Android crashes when it has to start on the second half of one.
     */
    private fun canStart(line: String, at: Int, last: FoundAmount?): Boolean {
        if (line[at].isLowSurrogate()) return false
        // Right behind an amount the hyphen of "100g-150g" is no obstacle.
        if (last?.end == at - 1) return true
        val before = line.getOrNull(at - 1) ?: return true
        val beforeThat = line.getOrNull(at - 2)
        return when (before) {
            '.', ',', ':', '/' -> beforeThat?.isDigit() != true
            '-', '\u2212' -> beforeThat == null || beforeThat.isWhitespace() || Quantities.isHebrew(beforeThat)
            in "#$€£₪×[" -> false
            else -> !before.isLetterOrDigit() || Quantities.isHebrew(before) && beforeThat?.isLetterOrDigit() != true
        }
    }

    /** "step 2", "serves 4-6", "gas mark 4", "2 x 400 g" */
    private val NO_AMOUNT_BEHIND = Regex(
        """(?i)(?:(?<!\p{L})(?:steps?|serves?|servings?|makes|yields?|feeds|no|nr|number|mark|level|speed|setting|power|size|""" +
            """page|part|day|week|version|מנות)[:.]?(?:$GAP+(?:about|around|approximately|up to|to|and|[0-9]+))*|[0-9]$GAP*[x×*])$GAP*$""",
    )

    private fun amountOf(line: String, quantity: Quantity): FoundAmount? {
        if (NO_AMOUNT_BEHIND.containsMatchIn(line.substring(0, quantity.start))) return null
        return measured(line, quantity) ?: counted(line, quantity) ?: ovenTemperature(line, quantity)
    }

    private fun amount(quantity: Quantity, end: Int, unit: String, measure: MeasureUnit?, tail: String = "") =
        FoundAmount(quantity.start, end, quantity.value, quantity.number, unit, measure, tail)

    // ------------------------------------------------------------ units

    /** A word or a degree sign, with or without its scale. */
    private val UNIT = Regex("""$GAP*([°º˚]$GAP?[CcFf](?!\p{L})|[°º˚℃℉]|\p{L}(?:\p{L}|["'’״׳](?=\p{L}))*['׳]?)""")
    private val DEGREE = Regex("""[°º˚]$GAP?""")
    private val ABBREVIATION = Regex("""(?i)fl oz|tbsp?s?|tbl|tsps?|oz|lbs?|pts?|qts?|gal|mins?|secs?|hrs?|gr?|kg|ml|cl|dl|l|c|t|h|s""")

    private class UnitText(val text: String, val end: Int, val measure: MeasureUnit)

    private fun unitAt(line: String, at: Int): UnitText? {
        val first = UNIT.matchAt(line, at) ?: return null
        val word = first.groupValues[1].replace(DEGREE, "°")
        val end = first.range.last + 1
        val unit = pairAt(line, word, end) ?: Units.parse(word)?.let { UnitText(word, end, it) } ?: return null
        // "2 T-bone steaks"
        if (line.getOrNull(unit.end) == '-' && line.getOrNull(unit.end + 1)?.isLetter() == true) return null
        return if (line.startsWith("(s)", unit.end)) UnitText(unit.text, unit.end + 3, unit.measure) else unit
    }

    /** "fl. oz.", "degrees C" */
    private fun pairAt(line: String, word: String, end: Int): UnitText? {
        val second = UNIT.matchAt(line, if (line.getOrNull(end) == '.') end + 1 else end) ?: return null
        val pair = "$word ${second.groupValues[1]}"
        return Units.parse(pair)?.let { UnitText(pair, second.range.last + 1, it) }
    }

    private val MODIFIER = Regex("""(?i)$GAP+(more|additional|extra|${Words.FILLINGS.joinToString("|")})(?=$GAP)""")

    private fun measured(line: String, quantity: Quantity): FoundAmount? {
        val modifier = MODIFIER.matchAt(line, quantity.end)
        val unit = unitAt(line, modifier?.let { it.range.last + 1 } ?: quantity.end)?.let { withOne(line, quantity, it) } ?: return null
        if (unit.measure.dimension == Dimension.TEMPERATURE || unit.text == "c") return degreesOrCups(line, quantity, unit)
        if (quantity.isVague && !isMeant(line, quantity, unit) || isVesselSize(line, unit.end)) return null
        minutesBehindHours(line, quantity, unit)?.let { return it }
        // "level" is what a spoon is anyway
        val tail = modifier?.groupValues?.get(1)?.takeIf { it.lowercase() != "level" }?.let { " $it" }.orEmpty()
        val half = Quantities.andAHalf(line, unit.end)
        val end = half?.second ?: endWithDot(line, quantity, unit)
        val whole = if (half == null) quantity else Quantity(quantity.start, end, quantity.value + half.first)
        return amount(whole, end, unit.text, unit.measure, tail)
    }

    /** "כוס אחת סוכר" is a cup of sugar, not of "one sugar". */
    private fun withOne(line: String, quantity: Quantity, unit: UnitText) =
        if (quantity.value == 1.0) UnitText(unit.text, Quantities.oneBehind(line, unit.end), unit.measure) else unit

    private val OF = Regex("""(?i)$GAP+of$GAP""")

    /** "a cup of milk" and "half a cup milk" are amounts; "use a cup", "a pinch of salt" and "a second time" are none. */
    private fun isMeant(line: String, quantity: Quantity, unit: UnitText): Boolean = when {
        quantity.value != 1.0 -> true
        unit.measure in setOf(MeasureUnit.PINCH, MeasureUnit.DASH, MeasureUnit.SECOND) -> false
        unit.measure.dimension == Dimension.TIME -> true
        else -> OF.matchAt(line, unit.end) != null || Quantities.andAHalf(line, unit.end) != null
    }

    private val VESSELS = setOf(
        "pot", "pan", "saucepan", "bowl", "jug", "dish", "casserole", "skillet", "tray", "mold", "mould", "pitcher", "container",
        "tin", "jar", "bottle", "wok", "kettle", "ramekin", "סיר", "קערה", "תבנית", "צנצנת",
    )

    /** "a 2 l heavy pot" is no ingredient, "a 400 g tin of tomatoes" is. */
    private fun isVesselSize(line: String, at: Int): Boolean {
        val words = Words.split(line.substring(at))
        val phrase = words.take(4).takeWhile { !it.detached && it.key !in Words.GLUE && it.key !in Words.OF }
        return phrase.lastOrNull()?.key in VESSELS && words.getOrNull(phrase.size)?.key !in Words.OF
    }

    /** The dot of "2 tbsp. sugar" goes with the unit; the one of "add 2 tbsp. Stir" ends the sentence. */
    private fun endWithDot(line: String, quantity: Quantity, unit: UnitText): Int {
        if (line.getOrNull(unit.end) != '.' || !ABBREVIATION.matches(unit.text)) return unit.end
        val next = line.substring(unit.end + 1).trimStart()
        val isListEntry = unit.measure.dimension != Dimension.TIME && line.substring(0, quantity.start).none { it.isLetter() }
        return if (next.firstOrNull()?.isLowerCase() == true || next.isNotEmpty() && isListEntry) unit.end + 1 else unit.end
    }

    private val MINUTES_BEHIND_HOURS =
        Regex("""([0-5]?[0-9])(?:$GAP?m(?:ins?|inutes?)?)?(?![\p{L}\p{N}]|$GAP*\[)|$GAP([0-5]?[0-9])$GAP?m(?!\p{L})""")

    /** "1h30", "1 h 30 m" */
    private fun minutesBehindHours(line: String, quantity: Quantity, unit: UnitText): FoundAmount? {
        if (unit.measure != MeasureUnit.HOUR) return null
        val match = MINUTES_BEHIND_HOURS.matchAt(line, unit.end) ?: return null
        val minutes = quantity.value * 60 + match.groupValues.drop(1).first { it.isNotEmpty() }.toDouble()
        return amount(Quantity(quantity.start, quantity.end, minutes), match.range.last + 1, MeasureUnit.MINUTE.label, MeasureUnit.MINUTE)
    }

    // ------------------------------------------------------------ temperatures

    private val AT_OR_TO = Regex("""(?i)(?:(?<!\p{L})(?:at|to)$GAP+|[בל]-?)$""")
    private val OVEN = Regex("""(?i)(?<!\p{L})(?:oven|bake|roast|broil|preheat|תנור|לאפות|אופים|אפו|לחמם)(?!\p{L})""")
    private val MINUS = Regex("""(?:^|$GAP)[-\u2212]$""")

    /** No home oven gets this hot in °C, but plenty of recipes say "350 degrees" and mean °F. */
    private const val SURELY_FAHRENHEIT = 270.0

    /** "2 C flour" are cups, "180 C" are degrees. */
    private const val TOO_MANY_CUPS = 30.0

    private fun degreesOrCups(line: String, quantity: Quantity, unit: UnitText): FoundAmount? {
        val before = line.substring(0, quantity.start)
        if (quantity.isVague || MINUS.containsMatchIn(before)) return null
        if (unit.text.lowercase() == "c" && quantity.value < TOO_MANY_CUPS && !AT_OR_TO.containsMatchIn(before)) {
            return amount(quantity, endWithDot(line, quantity, unit), if (unit.text == "c") "c" else "cups", MeasureUnit.CUP)
        }
        val saysScale = unit.text.any { it.lowercaseChar() in "cf℃℉" }
        return if (saysScale) degrees(quantity, unit.end, unit.measure == MeasureUnit.FAHRENHEIT) else degrees(quantity, unit.end)
    }

    /** "Bake at 180 for 20 minutes": everybody knows what is meant. */
    private fun ovenTemperature(line: String, quantity: Quantity): FoundAmount? {
        val before = line.substring(0, quantity.start)
        val next = Words.split(line.substring(quantity.end)).firstOrNull()
        val isAlone = line.getOrNull(quantity.end) !in setOf('%', '/') && (next == null || next.detached || next.key in Words.GLUE)
        val isOven = quantity.value in 100.0..550.0 && AT_OR_TO.containsMatchIn(before) && OVEN.containsMatchIn(before)
        return if (isOven && isAlone) degrees(quantity, quantity.end) else null
    }

    private fun degrees(quantity: Quantity, end: Int, isFahrenheit: Boolean = quantity.value >= SURELY_FAHRENHEIT): FoundAmount {
        val measure = if (isFahrenheit) MeasureUnit.FAHRENHEIT else MeasureUnit.CELSIUS
        return amount(quantity, end, measure.label, measure)
    }

    // ------------------------------------------------------------ things that are counted

    private val NOTE = Regex("""^$GAP*\([^()]*\)""")
    private val MAKES = Regex("""(?i)(?<!\p{L})(?:makes?|form|shape|create)$GAP+(?:about$GAP+)?$""")
    private val INTO = Regex("""(?i)(?<!\p{L})(?:(?:in|into)$GAP+(?:about$GAP+)?|[לב]-?$GAP*)$""")

    /** "Cut into 4 pieces", "bake in 2 batches", "לחלק ל-4 חלקים": what comes out, not what goes in. */
    private fun isResult(before: String, counted: List<Word>): Boolean =
        MAKES.containsMatchIn(before) || INTO.containsMatchIn(before) && !Naming.goesIn(Words.split(before), counted)

    /** "2 baking sheets", "a few eggs", "a second egg" */
    private val NOT_COUNTED = setOf(
        "baking", "cookie", "frying", "roasting", "cooling", "serving", "muffin", "cake", "loaf",
        "few", "couple", "little", "lot", "bit", "pair", "half", "first", "second", "third", "last",
    )

    private val END_OF_COUNTING = Words.OF + Words.NOT_IN_NAMES + Words.ACTIONS
    private const val LONGEST_COUNT = 5

    private fun counted(line: String, quantity: Quantity): FoundAmount? {
        // "1st"
        if (line.getOrNull(quantity.end)?.isWhitespace() != true) return null
        val words = Words.split(line.substring(quantity.end).replaceFirst(NOTE, " "))
        if (isResult(line.substring(0, quantity.start), words)) return null
        val measure = UNIT.matchAt(line, quantity.end)?.takeIf { Words.singular(it.groupValues[1].lowercase()) in Words.MEASURES }
        if (measure != null && !quantity.isVague) return amount(quantity, measure.range.last + 1, measure.groupValues[1], null)
        val end = words.indices.firstOrNull { i -> words[i].detached && !Naming.isDescribedBefore(words, i) || endsCounting(words[i]) }
        val phrase = words.take(minOf(end ?: words.size, LONGEST_COUNT))
        val isPiece = when {
            quantity.isVague -> isOnePiece(quantity, phrase, words.getOrNull(phrase.size))
            else -> phrase.any { Naming.isFood(it) || Naming.isPortion(it) }
        }
        return if (isPiece) amount(quantity, quantity.end, "", null) else null
    }

    /** "an egg", "half an onion", "a can of", "חצי חבילת חמאה"; not "an egg wash", "a jar", "a third egg". */
    private fun isOnePiece(quantity: Quantity, phrase: List<Word>, next: Word?): Boolean {
        // "a red onion", "חצי בצל סגול"
        val noun = (if (phrase.firstOrNull()?.isHebrew == true) phrase.first() else phrase.lastOrNull()) ?: return false
        if (Naming.isPortion(noun)) return next?.key in Words.OF || noun.isHebrew && phrase.size > 1
        val isComplete = next == null || next.detached || next.key in Words.GLUE
        return Naming.isFood(noun) && isComplete && quantity.value in setOf(1.0, 0.5, 0.25)
    }

    private val HEBREW_PIECE = Regex("""([\u05D0-\u05EA]+)((?:$GAP+[\u05D0-\u05EA]+)?)$GAP+(?:אחת|אחד)(?![\p{L}\p{N}])""")

    /** "One" stands behind its noun in Hebrew: "ביצה אחת" (one egg) becomes "1[] ביצה", "בצל גדול אחד" "1[] בצל גדול". */
    private fun hebrewPiece(line: String, at: Int): FoundAmount? {
        val match = HEBREW_PIECE.matchAt(line, at) ?: return null
        val (noun, more) = match.destructured
        val words = Words.split(noun + more)
        // "3 ביצים אחת אחרי השנייה" are three eggs, one after the other.
        val isOne = (Naming.isFood(words[0]) || Naming.isPortion(words[0])) && !Words.isPlural(noun)
        val isPiece = isOne && Naming.nameEnd(words, 0) == words.size
        return if (isPiece) FoundAmount(at, match.range.last + 1, 1.0, "1", "", null, tail = " $noun$more") else null
    }

    private fun endsCounting(word: Word): Boolean = when {
        word.key in NOT_COUNTED -> true
        Naming.isFood(word) || Naming.isPortion(word) || word.key in Words.NOUNS_TOO || word.key in Words.ADVERBS -> false
        else -> word.isNumber || word.key in END_OF_COUNTING || Words.verb(word) == word.key
    }
}
