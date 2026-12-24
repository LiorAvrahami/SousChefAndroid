package com.lioravrahami.souschef.core.units

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Guards the data: a typo in the table would quietly spoil somebody's cake. */
class PantryTableTest {
    private val pantry = Pantry()
    private val table = PantryTable.entries

    private fun String.isHebrew() = any { it in 'א'..'ת' }
    private fun String.withoutMarks() = trimStart('*', '=')

    @Test
    fun hasPlentyOfIngredientsWithEnglishAndHebrewNames() {
        assertTrue("only ${table.size}", table.size >= 250)
        assertEquals(table.map { it.fact }, Pantry.builtIn)
        val oneLanguageOnly = table.filter { entry -> entry.names.none { it.isHebrew() } || entry.names.all { it.isHebrew() } }
        assertEquals(emptyList<String>(), oneLanguageOnly.map { it.fact.name })
        assertEquals("names are unique", table.size, table.map { it.fact.name }.toSet().size)
        assertEquals("names are lower-case", table.map { it.fact.name.lowercase() }, table.map { it.fact.name })
    }

    @Test
    fun noStraySeparators() {
        val odd = table.flatMap { it.names }.filter { it.isBlank() || it != it.trim() || '/' in it || ':' in it || "  " in it }
        assertEquals(emptyList<String>(), odd)
    }

    @Test
    fun everyNameLeadsToItsOwnLine() {
        val wrong = table.flatMap { entry ->
            entry.names.map { it.withoutMarks() }.filter { pantry.find(it) != entry.fact }.map { "'$it' is ${pantry.find(it)?.name}, not ${entry.fact.name}" }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    /** The way through the words of a text instead of a direct hit on the whole name. */
    @Test
    fun everyNameIsFoundInsideOfALongerText() {
        val wrong = table.flatMap { entry ->
            entry.names.filter { !it.startsWith("=") && " and " !in it }.map { it.withoutMarks() }
                .map { if (it.isHebrew()) "עוד קצת $it" else "some more $it, divided" }
                .filter { pantry.find(it) != entry.fact }.map { "'$it' is ${pantry.find(it)?.name}, not ${entry.fact.name}" }
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun weightsArePhysicallyPossible() {
        for (fact in table.map { it.fact }) {
            assertTrue(fact.name, fact.gramsPerMl != null || fact.gramsPerPiece != null)
            // From popcorn (dried chives are lighter still) to honey.
            fact.gramsPerMl?.let { assertTrue("${fact.name}: $it g/ml", it in 0.012..1.45) }
            fact.gramsPerPiece?.let { assertTrue("${fact.name}: $it g each", it in 0.2..900.0) }
            assertEquals("a typical value is not a measurement", false, fact.measured)
        }
    }

    /** Written down a second time, straight from the charts, for the ingredients that ruin a dish when they are off. */
    @Test
    fun criticalWeightsAreThoseOfTheCharts() {
        val gramsPerUsCup = mapOf(
            "all-purpose flour" to 120, "bread flour" to 120, "whole wheat flour" to 113, "rye flour" to 106, "almond flour" to 96,
            "rice flour" to 142, "semolina" to 165, "cornstarch" to 128, "potato starch" to 152, "matzo meal" to 116, "breadcrumbs" to 112,
            "sugar" to 198, "brown sugar" to 213, "powdered sugar" to 113, "honey" to 339, "cocoa powder" to 85, "chocolate chips" to 170,
            "rolled oats" to 89, "rice" to 185, "couscous" to 173, "bulgur" to 140, "lentils" to 192, "chickpeas" to 200,
            "milk" to 244, "yogurt" to 245, "heavy cream" to 238, "sour cream" to 230, "butter" to 227, "olive oil" to 216, "vegetable oil" to 218,
            "tahini" to 240, "peanut butter" to 258, "soy sauce" to 255, "tomato paste" to 262, "grated parmesan" to 100, "grated cheddar" to 113,
        )
        gramsPerUsCup.forEach { (name, grams) -> assertEquals(name, grams.toDouble(), pantry.find(name)!!.gramsPerMl!! * 236.6, 0.01) }

        val gramsPerTeaspoon = mapOf(
            "salt" to 6.0, "sea salt" to 5.6, "diamond crystal kosher salt" to 2.8, "morton kosher salt" to 4.8,
            "baking powder" to 4.6, "baking soda" to 4.6, "dry yeast" to 3.1, "gelatin" to 3.1, "cream of tartar" to 3.0, "vanilla extract" to 4.33,
            "black pepper" to 2.3, "cayenne pepper" to 1.8, "cinnamon" to 2.6, "ground cloves" to 2.1, "nutmeg" to 2.2, "turmeric" to 3.0,
        )
        gramsPerTeaspoon.forEach { (name, grams) -> assertEquals(name, grams, pantry.find(name)!!.gramsPerMl!! * 236.6 / 48, 0.01) }

        val gramsPerPiece = mapOf(
            "egg" to 50, "egg white" to 33, "egg yolk" to 17, "onion" to 110, "tomato" to 123, "carrot" to 61, "banana" to 118, "apple" to 182,
            "slice of bread" to 30, "stick of butter" to 113, "packet of yeast" to 7,
        )
        gramsPerPiece.forEach { (name, grams) -> assertEquals(name, grams.toDouble(), pantry.find(name)!!.gramsPerPiece!!, 0.01) }
    }

    /** "2 carrots, grated" are still two carrots. */
    @Test
    fun preparationDoesNotLoseTheWeightOfAPiece() {
        val same = mapOf(
            "onions, thinly sliced" to "onion", "carrots, grated" to "carrot", "bananas, mashed" to "banana", "potatoes, mashed" to "potato",
            "avocados, mashed" to "avocado", "tomatoes, grated" to "tomato", "cabbage, shredded" to "cabbage", "bell peppers, sliced" to "bell pepper",
            "eggs, hard-boiled" to "egg", "garlic cloves, minced" to "garlic", "גזרים מגוררים" to "גזר",
            "beets, boiled and peeled" to "beet", "carrots, steamed" to "carrot", "strawberries, crushed" to "strawberry",
            "zucchini, boiled" to "zucchini", "mushrooms, canned" to "mushroom", "סלקים מבושלים" to "סלק",
        )
        same.forEach { (prepared, plain) -> assertEquals(prepared, pantry.find(plain)!!.gramsPerPiece, pantry.find(prepared)?.gramsPerPiece) }
    }
}
