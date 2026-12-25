package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.units.Dimension
import com.lioravrahami.souschef.core.units.MeasureUnit
import com.lioravrahami.souschef.core.units.Units
import kotlin.math.abs

/**
 * Amounts that stand next to each other are often one amount ("1 hour 30 minutes", "30 minutes to 1 hour") or the
 * same one twice ("1 cup (240 ml)"). Only one may remain, or the app would turn half of it.
 */
internal object Neighbours {
    private val RANGE = Regex("""(?i)$GAP*(?:-|–|—|\u2212|to|or|עד|או)$GAP*""")
    private val SUM = Regex("""(?i)$GAP*(?:and|plus|\+|&|ו-?)?$GAP*""")
    private val SUM_OF_TIMES = Regex("""(?i)$GAP*,?$GAP*(?:and|plus|\+|&|ו-?)?$GAP*""")

    /** " (", " flour (about ", "/", " or ": what stands in front of a repetition. Group 1 is the thing in between. */
    private val AGAIN = Regex("""(?i)((?:$GAP+[\p{L}-]+){0,4}?)(?:$GAP*[(/=]|$GAP+or$GAP)$GAP*(?:about|approx\.?|ca\.?|or|~|≈)?$GAP*""")
    private val CLOSED = Regex("""$GAP*\)""")
    private val CLOSED_LATER = Regex("""[^()0-9]*\)""")
    private val KITCHEN = setOf(Dimension.MASS, Dimension.VOLUME)

    fun settle(line: String, found: List<FoundAmount>): List<FoundAmount> = found.fold(emptyList()) { settled, next ->
        val last = settled.lastOrNull()
        if (last == null) listOf(next) else settled.dropLast(1) + pair(line, last, next)
    }

    /** What is left of two neighbours: both, one of them, or something new. */
    private fun pair(line: String, last: FoundAmount, next: FoundAmount): List<FoundAmount> {
        val between = line.substring(last.end, next.start)
        val areNew = !last.isFixed && !next.isFixed
        return when {
            isNoteAbout(line, last, next, between) -> oneOf(last, next)
            last.measure == null || next.measure == null -> listOf(last, next)
            areNew && isRange(last, next, between) -> listOf(middle(last, next))
            areNew && isRemainder(last, next, between) -> listOf(sum(last, next))
            isAgain(last.measure, next.measure, between) -> {
                val end = if ('(' in between) CLOSED.matchAt(line, next.end)?.let { it.range.last + 1 } else next.end
                if (areNew && end != null && isEqual(last, next)) listOf(merge(last, next, between, end)) else listOf(last) + kept(next)
            }
            else -> listOf(last, next)
        }
    }

    /** Brackets that are there stay there. */
    private fun kept(amount: FoundAmount) = listOf(amount).filter { it.isFixed }

    // ------------------------------------------------------------ a count and a weight

    /** "1 can (400 g)", "200 g onions (2 medium ones)" */
    private fun isNoteAbout(line: String, last: FoundAmount, next: FoundAmount, between: String): Boolean {
        val measure = listOfNotNull(last.measure, next.measure).singleOrNull() ?: return false
        val isInParentheses = '(' in between && AGAIN.matches(between) && CLOSED_LATER.matchAt(line, next.end) != null
        return measure.dimension in KITCHEN && isInParentheses
    }

    /** "1 can (400 g) tomatoes": the weight says more. "2 cans (400 g) tomatoes": it is the weight of only one. */
    private fun oneOf(last: FoundAmount, next: FoundAmount): List<FoundAmount> {
        val isSinglePiece = last.measure == null && last.value == 1.0 && !last.isFixed
        return if (isSinglePiece) listOf(next) else listOf(last) + kept(next)
    }

    // ------------------------------------------------------------ the same amount twice

    private fun isAgain(a: MeasureUnit, b: MeasureUnit, between: String) =
        (a.dimension == b.dimension || a.dimension in KITCHEN && b.dimension in KITCHEN) && AGAIN.matches(between)

    /** As far as one can tell without knowing how heavy the ingredient is. */
    private fun isEqual(a: FoundAmount, b: FoundAmount): Boolean {
        val from = a.measure ?: return false
        val to = b.measure ?: return false
        if (from.dimension == Dimension.TEMPERATURE) return abs(Units.toCelsius(a.value, from) - Units.toCelsius(b.value, to)) <= 10
        val ratio = a.value * from.toBase / (b.value * to.toBase)
        val density = if (from.dimension == Dimension.MASS) ratio else 1 / ratio
        return if (from.dimension == to.dimension) ratio in 0.8..1.25 else density in 0.08..2.5
    }

    /** Weight beats volume: that is what the kitchen scale shows. °C beats °F: "350°F (175°C)" is written for ovens that show °C. */
    private fun merge(last: FoundAmount, next: FoundAmount, between: String, end: Int): FoundAmount {
        val isWeightBehindVolume = last.measure?.dimension == Dimension.VOLUME && next.measure?.dimension == Dimension.MASS
        val better = if (isWeightBehindVolume || next.measure == MeasureUnit.CELSIUS) next else last
        val thing = checkNotNull(AGAIN.matchEntire(between)).groupValues[1]
        return FoundAmount(last.start, end, better.value, better.number, better.unit, better.measure, last.tail + thing)
    }

    // ------------------------------------------------------------ two halves of one amount

    /** "30 minutes to 1 hour", but not "reduce from 2 cups to 1 cup". */
    private fun isRange(last: FoundAmount, next: FoundAmount, between: String): Boolean {
        val from = checkNotNull(last.measure)
        val to = checkNotNull(next.measure)
        return RANGE.matches(between) && last.value <= (Units.convert(next.value, to, from) ?: return false)
    }

    private fun middle(last: FoundAmount, next: FoundAmount): FoundAmount {
        val from = checkNotNull(last.measure)
        val to = checkNotNull(next.measure)
        val (unit, measure) = if (from.toBase <= to.toBase) last.unit to from else next.unit to to
        val value = listOf(last.value to from, next.value to to).sumOf { (value, own) -> Units.convert(value, own, measure) ?: value } / 2
        return FoundAmount(last.start, next.end, value, Numbers.write(value), unit, measure, next.tail)
    }

    /** "1 hour 30 minutes", "1 cup plus 2 tbsp": the second part is less than one unit of the first. */
    private fun isRemainder(last: FoundAmount, next: FoundAmount, between: String): Boolean {
        val big = checkNotNull(last.measure)
        val small = checkNotNull(next.measure)
        val joint = if (big.dimension == Dimension.TIME) SUM_OF_TIMES else SUM
        val isLess = small.toBase < big.toBase && next.value * small.toBase < big.toBase
        return big.dimension == small.dimension && isLess && joint.matches(between)
    }

    /** Times in the smaller unit (90 min), everything else in the bigger one (1.5 lb). */
    private fun sum(last: FoundAmount, next: FoundAmount): FoundAmount {
        val big = checkNotNull(last.measure)
        val small = checkNotNull(next.measure)
        val isTime = big.dimension == Dimension.TIME
        val value = (last.value * big.toBase + next.value * small.toBase) / (if (isTime) small else big).toBase
        val unit = if (!isTime) last.unit else if (next.unit.all { it.code < 128 }) small.label else next.unit
        return FoundAmount(last.start, next.end, value, Numbers.write(value), unit, if (isTime) small else big, next.tail)
    }
}
