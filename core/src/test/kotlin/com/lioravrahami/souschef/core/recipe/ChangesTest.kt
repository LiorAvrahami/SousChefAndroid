package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.IngredientFact
import com.lioravrahami.souschef.core.units.Pantry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChangesTest {
    private val changes = Changes(AmountFormatter(Pantry(listOf(IngredientFact("water", gramsPerMl = 1.0)))))
    private val steps = listOf(
        Step.Text("Add 1.75[cups] water, 3[shakes] of salt and 2[] eggs"),
        Step.Text("Bake at 180[°C] for 20[min]"),
        Step.Wait("Let it cool", 600),
    )

    @Test
    fun everyKindIsDescribedInItsOwnWay() {
        val found = changes.between(steps, null, listOf(2.0, 4.0, 3.0, 170.0, 22.0, 570.0))
        assertEquals(
            listOf(
                "water: 420 g → 480 g", "salt: 3 shakes → 4 shakes", "eggs: 2 eggs → 3 eggs",
                "oven temperature: 180 °C → 170 °C", "bake time: 20 min → 22 min", "cool time: 10 min → 9 min 30 s",
            ),
            found.map { it.text },
        )
        assertEquals(listOf("+14 % water", "+33 % salt", "+50 % eggs", "−10 °C", "+2 min bake", "−30 s cool"), found.map { it.short })
    }

    @Test
    fun comparesTwoRuns() {
        val from = listOf(1.75, 3.0, 2.0, 180.0, 20.0, 600.0)
        assertTrue(changes.between(steps, from, from).isEmpty())
        val change = changes.between(steps, from.map { it + 1 }, from).first()
        assertEquals(-0.3636, change.relative, 1e-3)
        assertEquals("−36 % water", change.short)
    }

    @Test
    fun roundingNoiseIsNoChange() {
        val rounded = listOf(Step.Text("1.813[cups] flour"), Step.Wait("Bake", 900))
        assertTrue(changes.between(rounded, null, listOf(1.8125, 900.4)).isEmpty())
    }

    @Test
    fun smallChangesAreStillTold() {
        val change = changes.between(listOf(Step.Text("5[cups] grandma's mix")), null, listOf(5.0625)).single()
        assertEquals("the measuring cup cannot tell, the numbers can", "grandma's mix: 5 cups → 5.06 cups", change.text)
        assertEquals("+0.5 % flour", changes.between(listOf(Step.Text("2000[g] flour")), null, listOf(2010.0)).single().short)
        assertEquals("+3 g salt", changes.between(listOf(Step.Text("0[g] salt")), null, listOf(3.0)).single().short)
    }

    /** "More salt": in the pot, in the sauce or in the salad? */
    @Test
    fun namesakesAreToldApartByTheirStep() {
        val pasta = listOf(
            Step.Text("Boil 2[l] water with 10[g] salt"), Step.Text("Fry 1[] onion for 5[min]"),
            Step.Text("Dress the salad with 2[g] salt and 1[tbsp] oil"), Step.Text("Fry the bread for 5[min]"),
        )
        val found = changes.between(pasta, null, listOf(2.5, 12.0, 1.0, 6.0, 3.0, 2.0, 7.0))
        assertEquals(
            listOf(
                "water: 2000 g → 2500 g", "salt (step 1): 10 g → 12 g", "fry time (step 2): 5 min → 6 min",
                "salt (step 3): 2 g → 3 g", "oil: 14 g → 28 g", "fry time (step 4): 5 min → 7 min",
            ),
            found.map { it.text },
        )
        assertEquals("+1 min fry (step 2)", found[2].short)
    }

    /** The list of a pasted recipe has no pages: its salt is where it is used. */
    @Test
    fun namesakesOfAPastedRecipe() {
        val steps = RecipeText.parsePasted("Schnitzel\nIngredients\n600 g chicken\n6 g salt\nMethod\n1. Season the chicken with the salt.\n2. Dress the salad with 2 g salt.").steps
        val changed = changes.between(steps, null, listOf(600.0, 7.0, 3.0))
        assertEquals(listOf("salt (step 1): 6 g → 7 g", "salt (step 2): 2 g → 3 g"), changed.map { it.text })
    }

    @Test
    fun oneOvenIsOneChange() {
        val cake = listOf(Step.Text("Preheat the oven to 180[°C]"), Step.Text("Bake at 180[°C] for 40[min]"))
        val change = changes.between(cake, null, listOf(170.0, 170.0, 40.0)).single()
        assertEquals("oven temperature: 180 °C → 170 °C", change.text)
        assertEquals(listOf(0, 1), change.places)
        assertEquals("a run may have done otherwise", 2, changes.between(cake, null, listOf(170.0, 160.0, 40.0)).size)
    }

    @Test
    fun sizesMustMatch() {
        assertTrue(changes.between(steps, null, listOf(1.0)).isEmpty())
        assertTrue(changes.between(steps, listOf(1.0), listOf(2.0, 4.0, 3.0, 170.0, 22.0, 570.0)).isEmpty())
    }
}
