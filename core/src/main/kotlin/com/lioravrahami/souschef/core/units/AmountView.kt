package com.lioravrahami.souschef.core.units

import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** One amount in every form the cook may want to measure it. Made by [AmountFormatter]. */
data class AmountView(
    /** As the recipe says it: "1¾ cups", "2", "3 shakes", "200 ml". Always there. */
    val written: String,
    /** "420 g"; null when the weight is unknown. */
    val grams: String? = null,
    /** "1¾ cups", "2 tbsp", "½ tsp"; null when cups make no sense (eggs, shakes). */
    val cups: String? = null,
    /** Things that are counted rather than measured (2 eggs, 3 shakes): the count comes first. */
    val counted: Boolean = false,
    /** The weight was worked out from a typical density, not written by the cook. */
    val gramsEstimated: Boolean = false,
    /** The volume was worked out from a typical density, not written by the cook. */
    val cupsEstimated: Boolean = false,
) {
    /** The biggest line on a card: grams if known, else cups, else as written. Counted things show their count. */
    val primary: String get() = if (counted) written else grams ?: cups ?: written

    /** The second big line: cups next to grams, or the weight of counted things; else null. */
    val secondary: String? get() = if (counted) grams else cups.takeIf { grams != null }

    /** The written form when neither line shows it already ("200 ml" next to "206 g" and "¾ cup"). */
    val asWritten: String? get() = written.takeIf { it != primary && it != secondary }

    /** "420 g · 1¾ cups" */
    val oneLine: String get() = listOfNotNull(primary, secondary).joinToString(" · ")
}

/** Turns raw numbers into the texts a cook reads. */
class AmountFormatter(
    val pantry: Pantry = Pantry(),
    val kitchen: KitchenUnits = KitchenUnits(),
) {
    /**
     * All forms of [value] [unit] of [ingredient] (already multiplied by the batch size).
     *
     * - weight -> grams exact, cups estimated when the density is known;
     * - volume -> cups exact, grams estimated when the density is known (nothing is assumed when it is not);
     * - pieces or an unknown unit ("shakes") -> counted; grams only for pieces with a known weight;
     * - times and temperatures -> only [AmountView.written].
     */
    fun view(value: Double, unit: String, ingredient: String): AmountView {
        val known = Units.parse(unit)
        if (known == null) {
            val word = unit.trim()
            val perPiece = if (word.isEmpty() || PIECE_WORDS.matches(word)) pantry.find(ingredient)?.gramsPerPiece else gramsPerPart(word, ingredient)
            return AmountView(
                written = if (word.isEmpty()) number(value) else number(value) + " " + word,
                grams = perPiece?.let { grams(value * it) },
                counted = true,
                gramsEstimated = perPiece != null,
            )
        }
        return when (known.dimension) {
            Dimension.TIME -> AmountView(duration((value * known.toBase).roundToInt()))
            Dimension.TEMPERATURE -> AmountView(temperature(value, unit))
            Dimension.MASS -> {
                val g = value * known.toBase
                val density = pantry.find(ingredient)?.gramsPerMl
                val written = if (known == MeasureUnit.GRAM) grams(g) else number(value) + " " + known.label
                AmountView(
                    written = written,
                    grams = grams(g),
                    cups = density?.let { cups(g / it, kitchen) },
                    cupsEstimated = density != null,
                )
            }
            Dimension.VOLUME -> {
                val ml = value * kitchen.toBase(known)
                val density = pantry.find(ingredient)?.gramsPerMl
                val volume = cups(ml, kitchen)
                AmountView(
                    written = when (known) {
                        MeasureUnit.CUP, MeasureUnit.TABLESPOON, MeasureUnit.TEASPOON, MeasureUnit.PINCH -> volume
                        else -> number(value) + " " + known.label
                    },
                    grams = density?.let { grams(ml * it) },
                    cups = volume,
                    gramsEstimated = density != null,
                )
            }
        }
    }

    /** "3 cloves" of garlic: a word for a part whose weight is known, though not of everything (a slice of what?). */
    private fun gramsPerPart(word: String, ingredient: String): Double? {
        val things = PARTS.entries.firstOrNull { it.key.matches(word) }?.value ?: return null
        // "cloves of garlic", but "שיני שום"
        val phrase = if (word.first() in 'א'..'ת') "$word $ingredient" else "$word of $ingredient"
        return sequenceOf(phrase, ingredient).mapNotNull(pantry::find).firstOrNull { it.name in things }?.gramsPerPiece
    }

    companion object {
        /** Units that are only another word for "a piece". */
        private val PIECE_WORDS = Regex("(?i)pcs?|pieces?|units?|whole|items?|יחידות|יחידה|יח'?")

        /** Words for a part, and the entries of the [Pantry] whose piece is just that part. */
        private val PARTS = mapOf(
            Regex("(?i)cloves?|שן|שיני|שיניים") to setOf("garlic"),
            Regex("(?i)heads?|ראש|ראשי") to setOf("head of garlic", "cabbage", "cauliflower"),
            Regex("(?i)stalks?|sticks?|ribs?|גבעול|גבעולי|גבעולים") to setOf("celery"),
            Regex("(?i)slices?|strips?|פרוסה|פרוסת|פרוסות") to setOf("slice of bread", "bacon"),
            Regex("(?i)leaf|leaves|עלה|עלי|עלים") to setOf("bay leaf", "basil leaf", "grape leaf"),
        )

        private const val TBSP = 15.0
        private const val TSP = 5.0

        /** "420 g", "6 g", "2.5 g", "0.4 g": whole grams from 10 up, half grams from 1 up, tenths below. */
        fun grams(grams: Double): String {
            val g = max(0.0, grams)
            val shown = when {
                g >= 10.0 -> g.roundToLong().toDouble()
                g >= 1.0 -> (g * 2).roundToLong() / 2.0
                g > 0.0 -> max(0.1, (g * 10).roundToLong() / 10.0)
                else -> 0.0
            }
            return decimal(shown, 1) + " g"
        }

        /**
         * A volume the way measuring cups and spoons work: the simplest combination that is within
         * about 3 % (or a quarter teaspoon) of [ml].
         * "1¾ cups", "1 cup + 2 tbsp", "½ cup", "3 tbsp", "1½ tbsp", "2 tsp", "¼ tsp", "a pinch".
         * Fractions of a cup are ¼ ⅓ ½ ⅔ ¾; never more than two parts; cups are used from ¼ cup up.
         */
        fun cups(ml: Double, kitchen: KitchenUnits = KitchenUnits()): String {
            val cup = kitchen.cupMl
            if (ml <= 0.0) return "0"
            if (ml < 0.45) return "a pinch"
            val tolerance = max(ml * 0.03, (ml * 0.06).coerceIn(0.3, 1.25))
            var best: Triple<Double, Double, String>? = null // cost, error, text
            fun offer(amount: Double, complexity: Double, text: String) {
                val error = abs(amount - ml)
                // Within tolerance the simplest wins (ties: the closest); outside, only closeness counts.
                val cost = if (error <= tolerance) complexity + 0.5 * error / tolerance else 10 + error / tolerance
                val b = best
                if (b == null || cost < b.first - 1e-9) best = Triple(cost, error, text)
            }

            if (ml >= cup * 0.24) {
                val whole = floor(ml / cup).toInt()
                for (w in max(0, whole - 1)..whole + 1) {
                    for ((fraction, _) in CUP_FRACTIONS) {
                        val c = w + fraction
                        if (c <= 0.0) continue
                        val base = c * cup
                        val text = number(c) + if (c > 1.0) " cups" else " cup"
                        offer(base, if (fraction == 0.0) 0.0 else 0.1, text)
                        for (spoons in 1..3) offer(base + spoons * TBSP, 1.4 + 0.1 * spoons, "$text + $spoons tbsp")
                        for (spoons in 1..2) offer(base + spoons * TSP, 1.6 + 0.1 * spoons, "$text + $spoons tsp")
                    }
                }
            }
            if (ml < cup * 0.26) {
                for (half in 2..10) offer(half / 2.0 * TBSP, if (half % 2 == 0) 0.2 else 0.6, number(half / 2.0) + " tbsp")
                for (quarter in listOf(0.125, 0.25, 0.5, 0.75, 1.0, 1.25, 1.5, 1.75, 2.0, 2.25, 2.5, 2.75)) {
                    offer(quarter * TSP, if (quarter % 0.5 == 0.0) 0.2 else 0.4, number(quarter) + " tsp")
                }
                for (tsp in listOf(0.25, 0.5, 0.75)) offer((tsp + 0.125) * TSP, 1.3, number(tsp) + " tsp + ⅛ tsp")
                for (spoons in 1..3) for (tsp in listOf(0.5, 1.0, 1.5, 2.0, 2.5)) {
                    offer(spoons * TBSP + tsp * TSP, if (tsp % 1.0 == 0.0) 1.5 else 1.7, "$spoons tbsp + ${number(tsp)} tsp")
                }
            }
            return best?.third ?: (number(ml / cup) + " cups")
        }

        private val CUP_FRACTIONS = listOf(0.0 to "", 0.25 to "¼", 1 / 3.0 to "⅓", 0.5 to "½", 2 / 3.0 to "⅔", 0.75 to "¾")
        private val NICE_FRACTIONS = CUP_FRACTIONS.drop(1) + (0.125 to "⅛")

        /** 1.75 -> "1¾", 0.333 -> "⅓", 2.0 -> "2", 1.8 -> "1.8": a fraction only when it is (nearly) exact. */
        fun number(value: Double): String {
            if (!value.isFinite()) return "?"
            if (value < 0) return "−" + number(-value)
            val whole = floor(value + 1e-6)
            val rest = value - whole
            if (rest < 0.005) return whole.toLong().toString()
            if (value < 20) {
                NICE_FRACTIONS.firstOrNull { abs(rest - it.first) < 0.006 }?.let { (_, sign) ->
                    return if (whole == 0.0) sign else whole.toLong().toString() + sign
                }
            }
            return decimal(value, if (value >= 100) 0 else if (value >= 10) 1 else 2)
        }

        /** 900 -> "15 min", 3900 -> "1 h 5 min", 45 -> "45 s", 90 -> "1 min 30 s". */
        fun duration(seconds: Int): String {
            val t = max(0, seconds)
            val h = t / 3600
            val m = t % 3600 / 60
            val s = t % 60
            return listOfNotNull(
                "$h h".takeIf { h > 0 },
                "$m min".takeIf { m > 0 },
                "$s s".takeIf { s > 0 || t == 0 },
            ).joinToString(" ")
        }

        /** Countdown clock: 900 -> "15:00", 3900 -> "1:05:00", 7 -> "0:07". */
        fun clock(seconds: Int): String {
            val t = max(0, seconds)
            val h = t / 3600
            val m = t % 3600 / 60
            val s = t % 60
            return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
        }

        /** One value with its unit, short: "440 g", "1¾ cups", "20 min", "180 °C", "3 shakes", "2". */
        fun valueText(value: Double, unit: String): String {
            val known = Units.parse(unit)
            return when {
                known == null -> listOf(number(value), unit.trim()).filter { it.isNotEmpty() }.joinToString(" ")
                known.dimension == Dimension.TIME -> duration((value * known.toBase).roundToInt())
                known.dimension == Dimension.TEMPERATURE -> temperature(value, unit)
                known == MeasureUnit.GRAM -> grams(value)
                known == MeasureUnit.CUP -> number(value) + if (value > 1) " cups" else " cup"
                else -> number(value) + " " + known.label
            }
        }

        /** "180 °C", "350 °F"; an unknown [unit] is kept as written. */
        fun temperature(value: Double, unit: String): String =
            decimal(value, 1) + " " + (Units.parse(unit)?.takeIf { it.dimension == Dimension.TEMPERATURE }?.label ?: unit.trim())

        private fun decimal(value: Double, digits: Int): String {
            val text = String.format(Locale.US, "%.${digits}f", value)
            return if ('.' in text) text.trimEnd('0').trimEnd('.') else text
        }
    }
}
