package com.lioravrahami.souschef.core.units

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnitsTest {
    @Test
    fun readsUnitsTheWayPeopleWriteThem() {
        val expected = mapOf(
            "cups" to MeasureUnit.CUP, "Cup" to MeasureUnit.CUP, "c" to MeasureUnit.CUP, "c." to MeasureUnit.CUP, "כוסות" to MeasureUnit.CUP,
            "T" to MeasureUnit.TABLESPOON, "Tbsp." to MeasureUnit.TABLESPOON, "spoon" to MeasureUnit.TABLESPOON, "כף" to MeasureUnit.TABLESPOON,
            "t" to MeasureUnit.TEASPOON, "TSP" to MeasureUnit.TEASPOON, "tea  spoons" to MeasureUnit.TEASPOON, "כפית" to MeasureUnit.TEASPOON,
            "gr" to MeasureUnit.GRAM, "Grams" to MeasureUnit.GRAM, "גרם" to MeasureUnit.GRAM, "ק״ג" to MeasureUnit.KILOGRAM,
            "ml" to MeasureUnit.MILLILITER, "ML" to MeasureUnit.MILLILITER, "Litre" to MeasureUnit.LITER, "מ\"ל" to MeasureUnit.MILLILITER,
            "minuets" to MeasureUnit.MINUTE, "mins" to MeasureUnit.MINUTE, "דקות" to MeasureUnit.MINUTE, "hrs" to MeasureUnit.HOUR, "s" to MeasureUnit.SECOND,
            "°C" to MeasureUnit.CELSIUS, "C" to MeasureUnit.CELSIUS, "degrees" to MeasureUnit.CELSIUS, "F" to MeasureUnit.FAHRENHEIT, "°f" to MeasureUnit.FAHRENHEIT,
        )
        expected.forEach { (text, unit) -> assertEquals(text, unit, Units.parse(text)) }
        listOf("", "shakes", "handful", "eggs", "cm").forEach { assertNull(it, Units.parse(it)) }
    }

    @Test
    fun convertsWithinAndBetweenDimensions() {
        assertEquals(2.0, Units.convert(480.0, MeasureUnit.MILLILITER, MeasureUnit.CUP)!!, 1e-9)
        assertEquals(1.0, Units.convert(1000.0, MeasureUnit.GRAM, MeasureUnit.KILOGRAM)!!, 1e-9)
        assertEquals(120.0, Units.convert(1.0, MeasureUnit.CUP, MeasureUnit.GRAM, gramsPerMl = 0.5)!!, 1e-9)
        assertEquals(2.0, Units.convert(240.0, MeasureUnit.GRAM, MeasureUnit.CUP, gramsPerMl = 0.5)!!, 1e-9)
        assertEquals(500.0, Units.convert(2.0, MeasureUnit.CUP, MeasureUnit.MILLILITER, kitchen = KitchenUnits(250.0))!!, 1e-9)
        assertEquals(356.0, Units.convert(180.0, MeasureUnit.CELSIUS, MeasureUnit.FAHRENHEIT)!!, 1e-9)
        assertNull(Units.convert(1.0, MeasureUnit.CUP, MeasureUnit.GRAM))
        assertNull(Units.convert(1.0, MeasureUnit.CUP, MeasureUnit.MINUTE, gramsPerMl = 1.0))
    }

    @Test
    fun volumesReadLikeMeasuringCups() {
        val expected = mapOf(
            420.0 to "1¾ cups", 240.0 to "1 cup", 480.0 to "2 cups", 120.0 to "½ cup", 80.0 to "⅓ cup", 160.0 to "⅔ cup", 60.0 to "¼ cup",
            270.0 to "1 cup + 2 tbsp", 435.0 to "1¾ cups + 1 tbsp", 75.0 to "¼ cup + 1 tbsp", 600.0 to "2½ cups",
            45.0 to "3 tbsp", 30.0 to "2 tbsp", 22.5 to "1½ tbsp", 15.0 to "1 tbsp", 10.0 to "2 tsp", 7.5 to "1½ tsp", 5.0 to "1 tsp",
            2.5 to "½ tsp", 1.875 to "¼ tsp + ⅛ tsp", 1.25 to "¼ tsp", 0.3 to "a pinch",
        )
        expected.forEach { (ml, text) -> assertEquals("$ml ml", text, AmountFormatter.cups(ml)) }
        assertEquals("1 cup", AmountFormatter.cups(250.0, KitchenUnits(250.0)))
    }

    /** Whatever the amount, what we print must be close to what we mean. */
    @Test
    fun printedVolumesAreNeverFarOff() {
        val part = Regex("""(\d*)([¼⅓½⅔¾⅛]?) ?(cups?|tbsp|tsp)""")
        val fraction = mapOf("" to 0.0, "¼" to .25, "⅓" to 1 / 3.0, "½" to .5, "⅔" to 2 / 3.0, "¾" to .75, "⅛" to .125)
        var ml = 0.6
        while (ml < 2500) {
            val text = AmountFormatter.cups(ml)
            val total = part.findAll(text).sumOf { m ->
                val n = (m.groupValues[1].toDoubleOrNull() ?: 0.0) + fraction.getValue(m.groupValues[2])
                n * when (m.groupValues[3]) { "tbsp" -> 15.0; "tsp" -> 5.0; else -> 240.0 }
            }
            assertEquals("$ml ml printed as $text", ml, total, maxOf(ml * 0.055, if (ml < 8) 0.65 else 1.3))
            ml *= 1.013
        }
    }

    @Test
    fun numbersDurationsAndClocks() {
        assertEquals("1¾", AmountFormatter.number(1.75))
        assertEquals("⅓", AmountFormatter.number(0.33))
        assertEquals("2", AmountFormatter.number(2.0))
        assertEquals("1.8", AmountFormatter.number(1.8))
        assertEquals("440", AmountFormatter.number(440.2))
        assertEquals("15 min", AmountFormatter.duration(900))
        assertEquals("1 h 5 min", AmountFormatter.duration(3900))
        assertEquals("1 min 30 s", AmountFormatter.duration(90))
        assertEquals("0 s", AmountFormatter.duration(0))
        assertEquals("15:00", AmountFormatter.clock(900))
        assertEquals("1:05:00", AmountFormatter.clock(3900))
        assertEquals("0:07", AmountFormatter.clock(7))
        assertEquals("180 °C", AmountFormatter.temperature(180.0, "C"))
        assertEquals("420 g", AmountFormatter.grams(419.7))
        assertEquals("2.5 g", AmountFormatter.grams(2.4))
        assertEquals("0.4 g", AmountFormatter.grams(0.42))
    }

    @Test
    fun amountsWithoutPantryKnowledge() {
        val f = AmountFormatter(Pantry(listOf(IngredientFact("test flour", gramsPerMl = 0.5), IngredientFact("test egg", gramsPerPiece = 50.0))))
        val flour = f.view(2.0, "cups", "test flour")
        assertEquals("240 g", flour.primary)
        assertEquals("2 cups", flour.secondary)
        assertNull(flour.asWritten)
        assertEquals(true, flour.gramsEstimated)

        val weighed = f.view(300.0, "g", "test flour")
        assertEquals("300 g", weighed.primary)
        assertEquals("2½ cups", weighed.secondary)
        assertEquals(true, weighed.cupsEstimated)

        val ml = f.view(200.0, "ml", "test flour")
        assertEquals("100 g · ¾ cup + 1 tbsp", ml.oneLine)
        assertEquals("200 ml", ml.asWritten)

        val egg = f.view(2.0, "", "test egg")
        assertEquals("2", egg.primary)
        assertEquals("100 g", egg.secondary)

        val shakes = f.view(3.0, "shakes", "test flour")
        assertEquals("3 shakes", shakes.primary)
        assertNull(shakes.secondary)
    }

    @Test
    fun partsHaveAWeightWhereItIsKnown() {
        val f = AmountFormatter()
        assertEquals("3 cloves", f.view(3.0, "cloves", "garlic").primary)
        assertEquals("12 g", f.view(3.0, "cloves", "garlic").secondary)
        assertEquals("8 g", f.view(2.0, "שיני", "שום").secondary)
        assertEquals("60 g", f.view(2.0, "slices", "bread").secondary)
        assertEquals("80 g", f.view(2.0, "stalks", "celery").secondary)
        assertEquals("900 g", f.view(1.0, "head", "cabbage").secondary)
        assertNull("a slice of what size?", f.view(2.0, "slices", "onion").secondary)
        assertNull(f.view(1.0, "can", "tomatoes").secondary)
    }
}
