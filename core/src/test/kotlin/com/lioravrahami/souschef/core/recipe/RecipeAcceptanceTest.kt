package com.lioravrahami.souschef.core.recipe

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The behaviour the owner asked for, spelled out on real recipe text. Do not weaken these tests. */
class RecipeAcceptanceTest {
    /** The very first recipe of the original web app. */
    private val rice = listOf(
        "1[cups] rice", "1.75[cups] water", "3[shakes] of salt", "1[spoon] of soup-powder", "some olive oil", "15[minuets] in the microwave",
    ).map { Step.Text(it) }

    private fun steps(vararg text: String) = text.map { Step.Text(it) }

    // ---------------------------------------------------------------- reading amounts

    @Test
    fun readsTheOriginalRecipe() {
        val a = RecipeText.amounts(rice)
        assertEquals(listOf(1.0, 1.75, 3.0, 1.0, 15.0), a.map { it.value })
        assertEquals(listOf("rice", "water", "salt", "soup-powder"), a.take(4).map { it.name })
        assertEquals(listOf("cups", "cups", "shakes", "spoon", "minuets"), a.map { it.unit })
        assertEquals(AmountKind.TIME, a[4].kind)
        assertEquals("microwave", a[4].name.lowercase())
        assertTrue(a.take(4).all { it.kind == AmountKind.INGREDIENT })
    }

    @Test
    fun namesOfTimesAndTemperaturesComeFromTheSentence() {
        val a = RecipeText.amounts(steps("Bake at 180[°C] for 20[min]", "Mix 200[g] flour with 100[ml] of lukewarm water and knead for 8[min]"))
        assertEquals(listOf(AmountKind.TEMPERATURE, AmountKind.TIME, AmountKind.INGREDIENT, AmountKind.INGREDIENT, AmountKind.TIME), a.map { it.kind })
        assertEquals("bake", a[1].name.lowercase())
        assertEquals("flour", a[2].name)
        assertEquals("lukewarm water", a[3].name)
        assertEquals("knead", a[4].name.lowercase())
    }

    @Test
    fun numbersInAllSpellings() {
        listOf("1.75" to 1.75, "1,5" to 1.5, "1,000" to 1000.0, "1/2" to 0.5, "1 1/2" to 1.5, "½" to 0.5, "1½" to 1.5, "1 ½" to 1.5, "2 ⅓" to 2.3333333).forEach { (t, v) ->
            assertEquals(t, v, RecipeText.parseNumber(t)!!, 1e-6)
        }
        assertNull(RecipeText.parseNumber("some"))
        assertEquals(listOf(1.5, 0.5), RecipeText.values(steps("1½[cups] milk and ½[tsp] vanilla")))
    }

    @Test
    fun nobodyHasToTypeBrackets() {
        val cases = mapOf(
            "Add 2 cups flour, ½ tsp salt and bake 20 minutes at 180C" to "Add 2[cups] flour, 1/2[tsp] salt and bake 20[minutes] at 180[°C]",
            "Add 2 cups of flour" to "Add 2[cups] of flour",
            "Pour in 250ml milk" to "Pour in 250[ml] milk",
            "300 g flour" to "300[g] flour",
            "1 1/2 tbsp honey" to "1 1/2[tbsp] honey",
            "Beat 3 eggs" to "Beat 3[] eggs",
            "Add 2-3 cups water" to "Add 2.5[cups] water",
            "Bake for 1 hour" to "Bake for 1[hour]",
            "Heat the oven to 200 °C" to "Heat the oven to 200[°C]",
            "2 כוסות קמח" to "2[כוסות] קמח",
        )
        cases.forEach { (typed, bracketed) ->
            assertEquals(bracketed, RecipeText.bracket(typed))
            assertEquals("must be idempotent", bracketed, RecipeText.bracket(bracketed))
        }
        listOf("Repeat step 2", "Use a 24 cm pan", "Microwave at 500 W", "Add 2% milk", "Do this on the 1st day", "some olive oil", "Serves 4", "").forEach {
            assertEquals(it, RecipeText.bracket(it))
        }
    }

    @Test
    fun writingValuesBackOnlyTouchesTheNumbers() {
        val s = listOf(Step.Text("Add 1 3/4[cups] water,  then 3[shakes] of salt", knobs = listOf("water", "salt")), Step.Wait("Rest", 900, knob = "rest_time"))
        val new = RecipeText.withValues(s, listOf(1.9, 3.0, 840.0))
        assertEquals("Add 1.9[cups] water,  then 3[shakes] of salt", (new[0] as Step.Text).text)
        assertEquals(listOf("water", "salt"), (new[0] as Step.Text).knobs)
        assertEquals(840, (new[1] as Step.Wait).seconds)
        assertEquals(listOf(1.9, 3.0, 840.0), RecipeText.values(new))
        assertEquals("unchanged values keep their spelling", s, RecipeText.withValues(s, RecipeText.values(s)))
    }

    // ---------------------------------------------------------------- pasting

    @Test
    fun pastedRecipesBecomeSteps() {
        val r = RecipeText.parsePasted(
            """
            Grandma's Pancakes

            1. Mix 2 cups flour with 1 tbsp sugar
            2. Whisk in 1 ½ cups milk and 2 eggs
            3. Let the batter rest for 30 minutes
            4. Fry in butter
            """.trimIndent(),
        )
        assertEquals("Grandma's Pancakes", r.name)
        assertEquals(4, r.steps.size)
        assertEquals("Mix 2[cups] flour with 1[tbsp] sugar", (r.steps[0] as Step.Text).text)
        assertEquals(listOf(2.0, 1.0, 1.5, 2.0, 30.0 * 60), RecipeText.amounts(r.steps).map { if (it.unit == "s") it.value else if (it.kind == AmountKind.TIME) it.value * 60 else it.value })
        assertEquals("Fry in butter", (r.steps[3] as Step.Text).text)
    }

    // ---------------------------------------------------------------- knobs

    @Test
    fun everyAmountGetsAReadableLastingKnob() {
        val (steps, knobs) = Knobs.assign(rice, emptyList())
        assertEquals(listOf("rice", "water", "salt", "soup_powder", "microwave_time"), RecipeText.amounts(steps).map { it.knobId })
        assertEquals(5, knobs.size)
        assertTrue(knobs.all { it.tuning && it.decidedBy == DecidedBy.APP })
        assertEquals("nothing changes the second time", Knobs.Assigned(steps, knobs), Knobs.assign(steps, knobs))
    }

    @Test
    fun knobsSurviveReorderingEditingAndNewUnits() {
        val (before, knobs) = Knobs.assign(rice, emptyList())
        // The cook retyped the recipe: other order, other wording, water in grams, one new ingredient.
        val retyped = steps("Pour 420[g] of water into the bowl", "Add 1[cups] of rice", "1[tsp] of cumin", "3[shakes] of salt", "15[min] in the microwave")
        val (after, all) = Knobs.assign(retyped, knobs, previous = before)
        assertEquals(listOf("water", "rice", "cumin", "salt", "microwave_time"), RecipeText.amounts(after).map { it.knobId })
        assertEquals("g", all.first { it.id == "water" }.unit)
        assertNotNull("knobs that are not used right now are kept", all.firstOrNull { it.id == "soup_powder" })
    }

    @Test
    fun theSameIngredientTwiceGetsTwoKnobs() {
        val (s, _) = Knobs.assign(steps("Add 1[tsp] salt", "Sprinkle 0.5[tsp] salt on top"), emptyList())
        val ids = RecipeText.amounts(s).map { it.knobId }
        assertEquals(2, ids.toSet().size)
        assertTrue(ids.all { it.startsWith("salt") })
    }

    @Test
    fun locksOfTheOldAppAreRespected() {
        val recipe = Recipe(id = "r", name = "Rice")
        val version = RecipeVersion(
            id = "v", recipeId = "r", name = "v1",
            steps = listOf(Step.Text("Add 1.75[cups] water and 3[shakes] of salt", locked = listOf(1)), Step.Wait("Microwave", 900, locked = true)),
        )
        val (r, vs) = Knobs.sync(recipe, listOf(version))
        assertEquals("v", r.currentVersionId)
        assertEquals(listOf(true, false, false), RecipeText.amounts(vs[0].steps).map { a -> r.brain.knobs.first { it.id == a.knobId }.tuning })
        assertEquals(DecidedBy.COOK, r.brain.knobs.first { it.id == "salt" }.decidedBy)
        assertTrue("the old locks are consumed", (vs[0].steps[0] as Step.Text).locked.isEmpty() && !(vs[0].steps[1] as Step.Wait).locked)
        assertEquals("sync is idempotent", r to vs, Knobs.sync(r, vs))
    }

    @Test
    fun rangesAndRounding() {
        val water = Knobs.assign(steps("400[g] water"), emptyList()).knobs[0]
        assertEquals(200.0, Knobs.range(water, 400.0).start, 1e-6)
        assertEquals(800.0, Knobs.range(water, 400.0).endInclusive, 1e-6)
        assertTrue("the current value is always inside", 900.0 in Knobs.range(water.copy(min = 300.0, max = 500.0), 900.0))
        assertEquals(435.0, Knobs.snap(436.7, "g", AmountKind.INGREDIENT), 1e-9)
        assertEquals(1.8125, Knobs.snap(1.80, "cups", AmountKind.INGREDIENT), 1e-9)
        assertEquals(1.25, Knobs.snap(1.3, "tsp", AmountKind.INGREDIENT), 1e-9)
        assertEquals(17.0, Knobs.snap(17.2, "min", AmountKind.TIME), 1e-9)
        assertEquals(1020.0, Knobs.snap(1031.0, "s", AmountKind.TIME), 1e-9)
        assertEquals(185.0, Knobs.snap(183.0, "°C", AmountKind.TEMPERATURE), 1e-9)
        assertEquals(2.5, Knobs.snap(2.4, "", AmountKind.INGREDIENT), 1e-9)
        assertTrue(Knobs.snap(0.01, "g", AmountKind.INGREDIENT) > 0)
    }

    // ---------------------------------------------------------------- the cook plan

    @Test
    fun amountsMoveOutOfTheSentenceIntoBigCards() {
        val plan = CookPlanner.plan(Knobs.assign(steps("Add 1.75[cups] of water and 1[tsp] salt"), emptyList()).steps)
        val page = plan.pages.single() as CookPage.Do
        assertEquals("Add water and salt", page.plainText)
        assertEquals(listOf("water", "salt"), page.cards.map { it.name.lowercase() })
        assertEquals("420 g · 1¾ cups", page.cards[0].view.oneLine)
    }

    @Test
    fun timesStayInTheSentenceAndStartATimer() {
        val plan = CookPlanner.plan(Knobs.assign(steps("Bake at 180[°C] for 20[min]", "Enjoy"), emptyList()).steps)
        assertEquals(3, plan.pages.size)
        val bake = plan.pages[0] as CookPage.Do
        assertEquals("Bake at 180 °C for 20 min", bake.plainText)
        assertTrue(bake.cards.isEmpty())
        assertEquals(listOf("180 °C", "20 min"), bake.text.filter { it.strong }.map { it.text })
        val wait = plan.pages[1] as CookPage.Wait
        assertEquals(1200, wait.seconds)
        assertEquals("Bake", wait.label)
        assertEquals("Enjoy", (plan.pages[2] as CookPage.Do).plainText)
    }

    @Test
    fun theOriginalRecipeCooksPageByPage() {
        val plan = CookPlanner.plan(Knobs.assign(rice, emptyList()).steps)
        assertEquals("Rice", (plan.pages[0] as CookPage.Do).plainText)
        assertEquals("some olive oil", (plan.pages[4] as CookPage.Do).plainText.lowercase())
        val wait = plan.pages.last() as CookPage.Wait
        assertEquals(900, wait.seconds)
        assertEquals("Microwave", wait.label)
        assertEquals(listOf("rice", "water", "salt", "soup-powder"), plan.gather.map { it.name.lowercase() })
        assertEquals("page keys are unique", plan.pages.size, plan.pages.map { it.key }.toSet().size)
    }

    @Test
    fun recurringTimesDoNotStartATimer() {
        val plan = CookPlanner.plan(Knobs.assign(steps("Simmer for 30[min], stirring every 5[min]"), emptyList()).steps)
        assertEquals(listOf(1800), plan.pages.filterIsInstance<CookPage.Wait>().map { it.seconds })
    }

    @Test
    fun anExperimentShowsWhatIsDifferentThisTime() {
        val s = Knobs.assign(listOf(Step.Text("Add 400[g] water and 6[g] salt"), Step.Wait("Bake", 1200)), emptyList()).steps
        val plan = CookPlanner.plan(s, values = listOf(440.0, 6.0, 1080.0))
        val page = plan.pages[0] as CookPage.Do
        assertEquals("440 g", page.cards[0].view.primary)
        assertEquals("400 g", page.cards[0].usual!!.primary)
        assertNull(page.cards[1].usual)
        val wait = plan.pages[1] as CookPage.Wait
        assertEquals(1080, wait.seconds)
        assertEquals(1200, wait.usualSeconds)
        val change = Changes().between(s, null, listOf(440.0, 6.0, 1080.0))
        assertEquals(2, change.size)
        assertEquals("water: 400 g → 440 g", change[0].text)
        assertEquals("+10 % water", change[0].short)
    }

    @Test
    fun aDoubleBatchDoublesIngredientsButNotTimes() {
        val s = Knobs.assign(listOf(Step.Text("Add 400[g] water"), Step.Wait("Bake", 1200)), emptyList()).steps
        val plan = CookPlanner.plan(s, scale = 2.0)
        assertEquals("800 g", (plan.pages[0] as CookPage.Do).cards[0].view.primary)
        assertNull("a bigger batch is not 'different from usual'", (plan.pages[0] as CookPage.Do).cards[0].usual)
        assertEquals(1200, (plan.pages[1] as CookPage.Wait).seconds)
        assertEquals("800 g", plan.gather.single().view.primary)
    }

    @Test
    fun gatherAddsUpWhatIsUsedTwice() {
        val s = Knobs.assign(steps("Add 1[tsp] salt and 200[g] flour", "Sprinkle 1[tsp] salt"), emptyList()).steps
        val gather = CookPlanner.plan(s).gather
        assertEquals(listOf("salt", "flour"), gather.map { it.name })
        assertEquals("2 tsp", gather[0].view.cups)
    }

    // ---------------------------------------------------------------- safety

    @Test
    fun chickenIsNeverUndercooked() {
        fun version(vararg s: Step) = RecipeVersion(recipeId = "r", name = "v", steps = s.toList())
        val chicken = version(Step.Text("Season the chicken thighs with 1[tsp] salt"), Step.Text("Roast at 200[°C] for 40[min]"))
        val floors = Safety.floors(chicken)
        assertEquals(setOf(1, 2), floors.keys)
        assertEquals(200.0, floors.getValue(1), 1e-9)
        assertEquals(40.0, floors.getValue(2), 1e-9)
        assertNotNull(Safety.reason(chicken, 2))
        assertTrue("marinating or resting time is not cooking time", Safety.floors(version(Step.Text("Marinate the chicken for 30[min]"))).isEmpty())
        assertTrue(Safety.floors(version(Step.Text("Bake the bread for 40[min] at 220[°C]"))).isEmpty())
        assertFalse("eggplant is not egg", Safety.floors(version(Step.Text("Roast the eggplant for 30[min]"))).isNotEmpty())
    }
}
