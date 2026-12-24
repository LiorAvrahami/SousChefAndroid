package com.lioravrahami.souschef.core.recipe

import java.math.MathContext
import java.math.RoundingMode
import java.text.Normalizer
import kotlin.math.abs

/**
 * Blank space, including the invisible characters found in web pages and Hebrew text.
 *
 * The patterns of this package say exactly which characters they mean instead of using `\d`, `\w`, `\b`
 * or a bare `\s`: for Hebrew letters and non-breaking spaces those work differently on Android than on a PC.
 */
internal const val GAP = """[\s\u00A0\u2007\u2009\u202F\u200B\u200E\u200F]"""

/** The spellings of numbers in recipes. */
internal object Numbers {
    /** One of ½ ⅓ ¾ ... */
    private const val SIGN = """[\u00BC-\u00BE\u2150-\u215E]"""

    /** Everything [parse] understands, long spellings first. */
    const val PATTERN = """(?:[0-9]+$GAP*)?$SIGN""" +
        """|(?:[0-9]+$GAP+)?[0-9]+[/\u2044][0-9]+""" +
        """|[0-9]{1,3}(?:,[0-9]{3})+(?:\.[0-9]+)?""" +
        """|[0-9]+(?:[.,][0-9]+)?""" +
        // ".5", but not the full stop in "2[cups].3[] eggs"
        """|(?<![\p{L}\p{N}\]])\.[0-9]+"""

    private val FRACTION_SIGN = Regex(SIGN)
    private val GAPS = Regex("$GAP+")
    private val MIXED = Regex("""(?:([0-9]+) )?([0-9]+)/([0-9]+)""")
    private val THOUSANDS = Regex("""[0-9]{1,3}(?:,[0-9]{3})+(?:\.[0-9]+)?""")
    private val DECIMAL = Regex("""[0-9]*[.,]?[0-9]+""")

    fun parse(text: String): Double? {
        val number = ascii(text)
        val mixed = MIXED.matchEntire(number)
        val value = when {
            mixed != null -> {
                val (whole, top, bottom) = mixed.destructured
                // "1/0" is a typo, not infinity.
                val divisor = bottom.toDouble().takeIf { it > 0 } ?: 1.0
                (whole.toDoubleOrNull() ?: 0.0) + top.toDouble() / divisor
            }
            THOUSANDS.matches(number) -> number.replace(",", "").toDouble()
            DECIMAL.matches(number) -> number.replace(',', '.').toDouble()
            else -> return null
        }
        return value.takeIf { it.isFinite() }
    }

    /** The same number in plain characters: "1½" -> "1 1/2". */
    fun ascii(text: String): String = text
        .replace(FRACTION_SIGN) { " " + Normalizer.normalize(it.value, Normalizer.Form.NFKC) }
        .replace('\u2044', '/')
        .replace(GAPS, " ")
        .trim()

    /** At most three decimals, or three significant digits below 1: "1.75", "440", "0.0208". */
    fun write(value: Double): String {
        if (!value.isFinite()) return "0"
        val exact = value.toBigDecimal()
        val rounded = if (abs(value) >= 1) {
            exact.setScale(3, RoundingMode.HALF_UP)
        } else {
            exact.round(MathContext(3, RoundingMode.HALF_UP))
        }
        return rounded.stripTrailingZeros().toPlainString()
    }

    /** True when both values are written the same way; anything finer is rounding noise. */
    fun same(a: Double, b: Double): Boolean = a == b || write(a) == write(b)
}
