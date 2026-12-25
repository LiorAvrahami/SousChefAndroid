package com.lioravrahami.souschef.core.units

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the owner expects from the built-in weights. Reference values are grams per 240 ml cup from common baking charts. */
class PantryAcceptanceTest {
    private val pantry = Pantry()

    private fun gramsPerCup(name: String): Double {
        val fact = pantry.find(name)
        assertNotNull("'$name' must be known", fact)
        return checkNotNull(fact!!.gramsPerMl) { "'$name' must have a density" } * 240
    }

    @Test
    fun everydayIngredientsWeighWhatBakingChartsSay() {
        val expected = mapOf(
            "water" to 240.0..240.0, "all-purpose flour" to 118.0..130.0, "flour" to 118.0..130.0, "bread flour" to 118.0..135.0,
            "whole wheat flour" to 113.0..135.0, "sugar" to 195.0..205.0, "brown sugar" to 200.0..222.0, "powdered sugar" to 110.0..125.0,
            "butter" to 225.0..232.0, "olive oil" to 214.0..222.0, "vegetable oil" to 214.0..222.0, "milk" to 240.0..248.0, "honey" to 335.0..345.0,
            "rice" to 180.0..205.0, "rolled oats" to 80.0..100.0, "cocoa powder" to 82.0..110.0, "yogurt" to 235.0..250.0, "heavy cream" to 230.0..242.0,
            "table salt" to 270.0..300.0, "salt" to 270.0..300.0, "kosher salt" to 130.0..250.0, "baking powder" to 180.0..235.0, "chocolate chips" to 165.0..180.0,
            "chopped walnuts" to 110.0..125.0, "peanut butter" to 250.0..275.0, "cornstarch" to 112.0..135.0, "semolina" to 160.0..180.0, "tahini" to 235.0..260.0,
        )
        val wrong = expected.mapNotNull { (name, range) -> gramsPerCup(name).let { if (it in range) null else "$name: $it not in $range" } }
        assertTrue(wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test
    fun namesAreFoundTheWayTheyAppearInRecipes() {
        fun same(a: String, b: String) = assertEquals("'$a' should be '$b'", pantry.find(b)?.name, pantry.find(a)?.name.also { assertNotNull("'$a' must be known", it) })
        same("lukewarm water", "water")
        same("hot  Water,", "water")
        same("sifted all-purpose flour", "all-purpose flour")
        same("AP flour", "all-purpose flour")
        same("extra virgin olive oil", "olive oil")
        same("light brown sugar, packed", "brown sugar")
        same("unsalted butter", "butter")
        same("granulated sugar", "sugar")
        same("eggs", "egg")
        same("cloves garlic", "garlic clove")
        same("garlic cloves", "garlic clove")
        same("basmati rice", "rice")
        same("soup-powder", "soup powder")
        same("קמח", "flour")
        same("סוכר", "sugar")
        same("מים", "water")
    }

    @Test
    fun theMostSpecificNameWinsAndLookalikesAreNotMixedUp() {
        val flour = gramsPerCup("flour")
        assertTrue("almond flour is much lighter", gramsPerCup("almond flour") < flour - 10)
        assertTrue("powdered sugar is not sugar", gramsPerCup("powdered sugar") < gramsPerCup("sugar") - 50)
        assertTrue("oat flour is not oats", pantry.find("oat flour")?.name != pantry.find("rolled oats")?.name)
        assertTrue("rice vinegar is not rice", gramsPerCup("rice vinegar") > 230)
        assertTrue("coconut milk is a liquid", gramsPerCup("coconut milk") in 225.0..250.0)
        assertNull("butternut squash is not butter", pantry.find("butternut squash")?.takeIf { it.name == "butter" })
        assertNull("eggplant is not egg", pantry.find("eggplant")?.takeIf { it.name == "egg" })
    }

    @Test
    fun piecesHaveWeights() {
        assertEquals(50.0, pantry.find("egg")!!.gramsPerPiece!!, 5.0)
        assertTrue(pantry.find("garlic clove")!!.gramsPerPiece!! in 3.0..6.0)
        assertTrue(pantry.find("onion")!!.gramsPerPiece!! in 110.0..200.0)
    }

    @Test
    fun unknownThingsStayUnknownAndOwnFactsWin() {
        assertNull(pantry.find("unobtainium"))
        assertNull(pantry.find(""))
        assertNull(pantry.find("the oven"))
        val own = Pantry(listOf(IngredientFact("flour", gramsPerMl = 0.6, measured = true), IngredientFact("grandma's mix", gramsPerMl = 0.7)))
        assertEquals(0.6, own.find("flour")!!.gramsPerMl!!, 1e-9)
        assertEquals(0.7, own.find("Grandma's mix")!!.gramsPerMl!!, 1e-9)
    }

    @Test
    fun theOriginalRiceRecipeReadsInGramsAndCups() {
        val f = AmountFormatter(pantry)
        assertEquals("420 g · 1¾ cups", f.view(1.75, "cups", "water").oneLine)
        assertEquals("1 cup", f.view(1.0, "cups", "rice").cups)
        assertNotNull(f.view(1.0, "spoon", "soup-powder").grams)
        assertEquals("3 shakes", f.view(3.0, "shakes", "salt").oneLine)
    }
}
