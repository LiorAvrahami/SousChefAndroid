package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.chef.Kitchen
import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.Pantry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A better run changes the recipe, but only what may be changed: the cook's word and food safety stand against every rating. */
class CarryOverTest {
    private val bread = Kitchen.bread()

    private fun recipe(vararg steps: Step, original: List<Step>? = null): RecipeDetails {
        val (recipe, versions) = Knobs.sync(
            Recipe(id = "bread", name = "Dinner", createdAt = 0),
            listOf(RecipeVersion(id = "original", recipeId = "bread", name = "Original", steps = steps.toList(), createdAt = 0, original = original)),
        )
        return RecipeDetails(recipe, versions, emptyList())
    }

    private fun RecipeDetails.withKnob(id: String, change: (Knob) -> Knob) =
        copy(recipe = recipe.copy(brain = brain.copy(knobs = brain.knobs.map { if (it.id == id) change(it) else it })))

    private fun RecipeDetails.fix(id: String, by: DecidedBy = DecidedBy.COOK) = withKnob(id) { it.copy(tuning = false, decidedBy = by) }

    /** Two dull dinners by the recipe, then two very good ones with other amounts. */
    private fun RecipeDetails.betterWith(vararg changes: Pair<String, Double>) = cooked("a", 5.0, mode = TrialMode.BEST).cooked("b", 5.5, mode = TrialMode.BEST)
        .cooked("c", 9.0, "", emptyMap(), TrialMode.EXPLORE, *changes).cooked("d", 9.0, "", emptyMap(), TrialMode.EXPLORE, *changes)

    /** The amounts the recipe gets that it did not have before; null when it stays as it is. */
    private fun RecipeDetails.change(): Map<String, Double>? = Lab().winner(this)?.let { winner ->
        RecipeText.amounts(version(winner.run.versionId)!!.steps).filter { it.value != winner.values[it.index] }.associate { it.knobId to winner.values[it.index] }
    }

    // ---------------------------------------------------------------- decisions

    @Test
    fun whatSomebodyHasFixedStays() {
        val better = bread.betterWith("water" to 390.0, "salt" to 12.0)
        assertEquals("nobody minds", mapOf("water" to 390.0, "salt" to 12.0), better.change())
        assertEquals(mapOf("water" to 390.0), better.fix("salt").change())
        assertEquals("“No more changes to: salt.”", mapOf("water" to 390.0), better.fix("salt", DecidedBy.CHEF).change())
        assertNull("there is nothing left of it", better.fix("salt").fix("water").change())
    }

    /** The app picks a main ingredient, so that experiments have a measure. If the cook takes more of it and likes that, it is no decision against it. */
    @Test
    fun theMeasureOfTheAppIsNoDecision() {
        val better = MainIngredient.hold(bread, Pantry()).betterWith("flour" to 460.0)
        assertEquals(false, better.knob("flour")!!.tuning)
        assertEquals(mapOf("flour" to 460.0), better.change())
        assertNull(better.fix("flour").change())
    }

    /** The oven is preheated in one step and used in another. If the cook has fixed it in one of them, it is fixed. */
    @Test
    fun anOvenHasOneTemperature() {
        val cake = recipe(Step.Text("Preheat the oven to 180[°C]"), Step.Text("Mix 250[g] flour with 200[g] sugar"), Step.Text("Bake at 180[°C] for 50[min]"))
        val (preheat, bake) = RecipeText.amounts(cake.current!!.steps).filter { it.unit == "°C" }.map { it.knobId }
        val better = cake.betterWith(preheat to 200.0, bake to 200.0)
        assertEquals(mapOf(preheat to 200.0, bake to 200.0), better.change())
        assertNull(better.fix(bake).change())
        assertNull(better.fix(preheat).change())
        fun limited(id: String) = better.withKnob(id) { it.copy(min = 170.0, max = 190.0, decidedBy = DecidedBy.COOK) }
        assertEquals(mapOf(preheat to 190.0, bake to 190.0), limited(bake).change())
        assertEquals(mapOf(preheat to 190.0, bake to 190.0), limited(preheat).change())
    }

    /** The page lists what was used, and the cook has corrected only the line of the baking. The word about the oven holds all the same. */
    @Test
    fun oneCorrectedLineIsNoWayAroundTheCooksWord() {
        val cake = recipe(Step.Text("Preheat the oven to 180[°C]"), Step.Text("Mix 250[g] flour with 200[g] sugar"), Step.Text("Bake at 180[°C] for 50[min]"))
        val (preheat, bake) = RecipeText.amounts(cake.current!!.steps).filter { it.unit == "°C" }.map { it.knobId }
        val better = cake.betterWith(bake to 200.0)
        assertEquals("nobody minds", mapOf(bake to 200.0), better.change())
        for (place in listOf(preheat, bake)) {
            assertNull(better.fix(place).change())
            assertNull("Sous Chef may say so as well", better.fix(place, DecidedBy.CHEF).change())
            assertEquals(mapOf(bake to 185.0), better.withKnob(place) { it.copy(min = 170.0, max = 185.0, decidedBy = DecidedBy.COOK) }.change())
        }
    }

    @Test
    fun aLockOfTheFirstAppHolds() {
        val rice = recipe(Step.Text("Put 200[g] rice into a bowl"), Step.Text("Add 400[g] water and 3[shakes] of salt", locked = listOf(1)), Step.Wait("Microwave", 900))
        assertEquals(mapOf("water" to 500.0), rice.betterWith("water" to 500.0, "salt" to 3.5).change())
    }

    @Test
    fun amountsStopAtTheirLimits() {
        fun limited(min: Double?, max: Double?) = bread.withKnob("water") { it.copy(min = min, max = max, decidedBy = DecidedBy.COOK) }
        assertEquals(mapOf("water" to 390.0), limited(null, 400.0).betterWith("water" to 390.0).change())
        assertEquals(mapOf("water" to 380.0), limited(300.0, 380.0).betterWith("water" to 420.0).change())
        assertEquals(mapOf("water" to 330.0), limited(330.0, null).betterWith("water" to 300.0).change())
        assertNull("the recipe itself is the limit", limited(300.0, 350.0).betterWith("water" to 420.0).change())
        assertNull("today's amount is always allowed, but no more", limited(200.0, 300.0).betterWith("water" to 420.0).change())
        assertEquals("nobody has set a limit", mapOf("water" to 750.0), bread.betterWith("water" to 750.0).change())
    }

    @Test
    fun limitsCountInTheUnitTheyWereSetIn() {
        val inCups = bread.withKnob("water") { it.copy(unit = "cups", min = 1.0, max = 1.5, decidedBy = DecidedBy.COOK) }
        assertEquals(mapOf("water" to 360.0), inCups.betterWith("water" to 420.0).change())
    }

    // ---------------------------------------------------------------- is what is left of it still better?

    /** The dinners were good because of the salt. More water alone was tried before, and it was awful. */
    @Test
    fun onlyWhatIsStillBelievedToBeBetterBecomesTheRecipe() {
        val runs = bread.cooked("w1", 3.0, "", emptyMap(), TrialMode.EXPLORE, "water" to 420.0).cooked("w2", 3.0, "", emptyMap(), TrialMode.EXPLORE, "water" to 420.0)
            .betterWith("water" to 420.0, "salt" to 13.0)
        assertEquals(mapOf("water" to 420.0, "salt" to 13.0), runs.change())
        assertNull("without the salt it is the awful one", runs.fix("salt").change())
    }

    /** Bread for eight is another matter than bread for two. The recipe gets the best that was cooked in its own size. */
    @Test
    fun aBatchOfAnotherSizeIsNotCarriedOver() {
        val better = bread.cooked("a", 5.0, mode = TrialMode.BEST).cooked("b", 5.5, mode = TrialMode.BEST)
            .cooked("c", 7.5, "", emptyMap(), TrialMode.EXPLORE, "water" to 375.0).cooked("d", 7.5, "", emptyMap(), TrialMode.EXPLORE, "water" to 375.0)
            .cooked("e", 9.0, "", emptyMap(), TrialMode.EXPLORE, "water" to 400.0)
        assertEquals(mapOf("water" to 400.0), better.change())
        val big = better.copy(trials = better.trials.map { if (it.id == "e") it.copy(scale = 4.0) else it })
        assertEquals(mapOf("water" to 375.0), big.change())
    }

    // ---------------------------------------------------------------- food safety

    private val chicken = recipe(Step.Text("Season 1000[g] chicken thighs with 2[tsp] salt"), Step.Text("Roast the chicken at 200[°C] for 45[min]"), Step.Text("Serve"))

    @Test
    fun noRatingMakesFoodUnsafe() {
        val (_, salt, heat, time) = RecipeText.amounts(chicken.current!!.steps).map { it.knobId }
        assertNull("the thighs were small that day", chicken.betterWith(time to 33.0).change())
        assertNull(chicken.betterWith(heat to 170.0).change())
        assertEquals("the salt was the reason", mapOf(salt to 2.5), chicken.betterWith(time to 33.0, salt to 2.5).change())
        assertEquals("longer and hotter is always safe", mapOf(heat to 220.0, time to 50.0), chicken.betterWith(heat to 220.0, time to 50.0).change())
    }

    @Test
    fun onlyTheCookMayGoLower() {
        val before = listOf(Step.Text("Roast the chicken for 45[min]"))
        val byHand = recipe(Step.Text("Roast the chicken for 38[min]"), original = before)
        assertNull("the cook's own number is the limit now", byHand.betterWith("roast_time" to 33.0).change())
        val longer = recipe(Step.Text("Roast the chicken for 55[min]"), original = before)
        assertEquals("an improvement is not", mapOf("roast_time" to 45.0), longer.betterWith("roast_time" to 40.0).change())
    }

    /** Times are rounded before they are written into a recipe, and 47 seconds would become 45. */
    @Test
    fun roundingIsNoWayAroundTheLimit() {
        assertNull(recipe(Step.Text("Fry the shrimps in the pan for 47[s]")).betterWith("fry_time" to 50.0).change())
        assertEquals("17 min 12 s", mapOf("bake_time" to 17.0), recipe(Step.Text("Bake the cookies for 15[min]")).betterWith("bake_time" to 17.2).change())
    }

    // ---------------------------------------------------------------- another version

    /** The bread and another way to make it, which turned out better. */
    private fun overnight(mix: String): RecipeDetails {
        val other = RecipeVersion(
            id = "cold", recipeId = "bread", name = "Overnight", createdAt = Kitchen.START + 1, parentVersionId = "original",
            steps = listOf(Step.Text(mix), Step.Wait("Leave it in the fridge", 36_000), Step.Text("Bake at 230[°C] for 40[min]")),
        )
        val (recipe, versions) = Knobs.sync(bread.recipe, bread.versions + other)
        val usual = RecipeDetails(recipe, versions, emptyList()).cooked("a", 5.0, mode = TrialMode.BEST).cooked("b", 5.5, mode = TrialMode.BEST)
        fun run(id: String, day: Int) = Trial(
            id, "bread", "cold", RecipeText.values(versions.last().steps), TrialStatus.DONE, TrialMode.EXPLORE, Kitchen.START + day * Kitchen.DAY,
            Kitchen.START + day * Kitchen.DAY, overallScore = 9.0,
        )
        return usual.copy(trials = usual.trials + run("c", 3) + run("d", 4))
    }

    private fun RecipeDetails.next() = Lab().winner(this)?.run?.versionId

    /** It was written the way it is. To squeeze today's salt into it would make a third dish that nobody has thought of. */
    @Test
    fun aVersionAgainstTheCooksWordIsLeftToTheCook() {
        val saltier = overnight("Mix 500[g] flour, 380[g] water and 13[g] salt")
        assertEquals("cold", saltier.next())
        assertNull(saltier.fix("salt").next())
        assertEquals("Sous Chef only means the experiments", "cold", saltier.fix("salt", DecidedBy.CHEF).next())
        assertNull(saltier.withKnob("salt") { it.copy(max = 12.0, decidedBy = DecidedBy.COOK) }.next())
        assertEquals("cold", saltier.withKnob("salt") { it.copy(max = 14.0, decidedBy = DecidedBy.COOK) }.next())
        assertEquals("it says nothing else about the salt", "cold", overnight("Mix 500[g] flour, 380[g] water and 10[g] salt").fix("salt").next())
    }

    @Test
    fun theSameAmountInAnotherUnitIsTheSame() {
        assertEquals("cold", overnight("Mix 500[g] flour, 1.5[cups] water and 10[g] salt").fix("water").next())
        assertNull(overnight("Mix 500[g] flour, 2[cups] water and 10[g] salt").fix("water").next())
        assertNull("nobody can tell", overnight("Mix 500[g] flour, 380[g] water and 3[shakes] of salt").fix("salt").next())
    }
}
