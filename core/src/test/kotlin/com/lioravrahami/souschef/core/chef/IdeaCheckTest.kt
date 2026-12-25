package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.fixed
import com.lioravrahami.souschef.core.chef.Kitchen.limited
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.Safety
import com.lioravrahami.souschef.core.units.AmountFormatter
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sous Chef may write a recipe anew, in any words and units. What keeps the food safe and what the cook has decided have to survive that. */
class IdeaCheckTest {
    private val now = Kitchen.START + 100 * Kitchen.DAY

    private val roast = Kitchen.recipe("roast", Step.Text("Season the chicken with 10[g] salt"), Step.Text("Roast it at 200[°C] for 90[min]")).cooked("run1", 6.0, "dry")
    private val season = Step.Text("Season the chicken with 10[g] salt")

    private fun RecipeDetails.idea(vararg steps: Step, name: String = "Another way") = DecisionRules.apply(
        this, Decisions(newVersion = listOf(VersionIdea("original", name, steps.toList(), "You said it was dry."))), setOf("run1"), now,
    ).details

    /** Whether the cook may try a chicken that is cooked like this. */
    private fun isTried(vararg steps: Step): Boolean = roast.idea(*steps).versions.size == 2
    private fun isTried(cooking: String): Boolean = isTried(season, Step.Text(cooking))

    // ---------------------------------------------------------------- food safety

    @Test
    fun noUnitMakesUndercookingAcceptable() {
        listOf(
            "Roast it at 200[°C] for 30[min]", "Roast it at 200[°C] for 0.5[h]", "Roast it at 200[°C] for 1800[s]", "Roast it at 200[°C] for 1[hour]",
            "Roast it at 170[°C] for 90[min]", "Roast it at 210[°F] for 90[min]", "Roast it at 390[°F] for 90[min]",
        ).forEach { assertFalse(it, isTried(it)) }
        assertFalse("a timer of its own", isTried(season, Step.Text("Put it in the oven at 200[°C]"), Step.Wait("Roast", 1800)))
        listOf(
            "Roast it at 200[°C] for 1.5[h]", "Roast it at 392[°F] for 90[min]", "Roast it at 200[°C] for 100[min]", "Roast it, covered, at 200[°C] for 90[min]",
        ).forEach { assertTrue(it, isTried(it)) }
    }

    @Test
    fun noWordingMakesALimitDisappear() {
        listOf("Roast it at 200[°C] until it is golden", "Roast it for 90[min]", "Roast it until it is done", "Roast it at 200[°C] for 90 minutes or so, 30[min] are enough")
            .forEach { assertFalse(it, isTried(it)) }
        assertFalse("nobody would know that the bird is a chicken", isTried(Step.Text("Season the bird with 10[g] salt"), Step.Text("Roast it at 200[°C] for 90[min]")))
        assertFalse(
            "the potatoes get the 90 minutes",
            isTried(Step.Text("Roast 500[g] potatoes at 200[°C] for 90[min]"), season, Step.Text("Put it next to them for the last 20[min]")),
        )
    }

    @Test
    fun theOvenIsNotTurnedDownByAnotherNumber() {
        assertFalse(isTried(season, Step.Text("Preheat the oven to 200[°C]"), Step.Text("Turn the oven down to 100[°C]"), Step.Text("Roast it for 90[min]")))
        assertFalse(isTried(season, Step.Text("Roast it at 200[°C] for 90[min]"), Step.Text("It is done when its core temperature is 60[°C]")))
        assertTrue("a thermometer is a good idea", isTried(season, Step.Text("Roast it at 200[°C] for 90[min]"), Step.Text("Its core temperature should be 75[°C]")))
        assertTrue("so is a crust", isTried(season, Step.Text("Roast it at 200[°C] for 90[min]"), Step.Text("Roast it at 230[°C] for 5[min] more")))
    }

    @Test
    fun whatIsTriedKeepsTheLimitsOfTheRecipe() {
        val after = roast.idea(season, Step.Text("Roast it, covered, at 200[°C] for 1.5[h]"))
        assertEquals(mapOf(1 to 200.0, 2 to 1.5), Safety.floors(after.versions.last()))
    }

    // ---------------------------------------------------------------- the cook's word

    private val bread = Kitchen.bread().cooked("run1", 7.0, "bland", mode = TrialMode.BEST)
    private fun mix(text: String) = arrayOf(Step.Text(text), Step.Wait("Let the dough rise", 3600), Step.Text("Bake at 230[°C] for 40[min]"), Step.Text("Let it cool"))

    @Test
    fun whatTheCookHasFixedStaysAsItIs() {
        val mine = bread.fixed("salt")
        listOf(
            "Mix 500[g] flour, 350[g] water and 14[g] salt", "Mix 500[g] flour and 350[g] water", "Mix 500[g] flour, 350[g] water and 2[tsp] salt",
            "Mix 500[g] flour, 350[g] water and 10[g] salt, and sprinkle 5[g] salt on top",
        ).forEach { assertEquals(it, 1, mine.idea(*mix(it)).versions.size) }
        assertEquals("only written in another way", 2, mine.idea(*mix("Mix 500[g] flour, 350[g] water and 0.01[kg] salt")).versions.size)
        val nightly = bread.withFixedRise().idea(Step.Text("Mix 500[g] flour, 350[g] water and 10[g] salt"), Step.Text("Let the dough rise for 1[h]"), Step.Text("Bake at 230[°C] for 40[min]"))
        assertEquals("an hour is an hour", 2, nightly.versions.size)
    }

    private fun RecipeDetails.withFixedRise() = fixed(brain.knobs.first { it.unit == "s" }.id)

    @Test
    fun theLimitsOfTheCookHoldInEveryUnit() {
        val mine = bread.limited("salt", 8.0, 12.0)
        listOf("30[g] salt", "0.03[kg] salt", "5[g] salt", "3[shakes] salt").forEach {
            assertEquals(it, 1, mine.idea(*mix("Mix 500[g] flour, 350[g] water and $it")).versions.size)
        }
        listOf("12[g] salt", "0.009[kg] salt", "10000[mg] salt").forEach {
            assertEquals(it, 2, mine.idea(*mix("Mix 500[g] flour, 350[g] water and $it")).versions.size)
        }
        val water = bread.limited("water", 300.0, 400.0)
        assertEquals("1.5 cups are 360 g", 2, water.idea(*mix("Mix 500[g] flour, 1.5[cups] water and 10[g] salt")).versions.size)
        assertEquals("2 cups are 480 g", 1, water.idea(*mix("Mix 500[g] flour, 2[cups] water and 10[g] salt")).versions.size)
    }

    @Test
    fun nobodyKnowsHowManyClovesAreTenGrams() {
        val sauce = Kitchen.recipe("sauce", Step.Text("Fry 3[cloves] garlic"), Step.Text("Add 400[g] tomatoes")).cooked("run1", 7.0, "nice").limited("garlic", 2.0, 4.0)
        val after = sauce.idea(Step.Text("Mix 400[g] tomatoes with 10[g] garlic"), Step.Text("Bake it for 40[min]"))
        assertEquals(1, after.versions.size)
        assertEquals("the cook's limits stay as they are", sauce.knob("garlic"), after.knob("garlic"))
        assertEquals("one clove or two", 2, sauce.idea(Step.Text("Fry 400[g] tomatoes"), Step.Text("Add 2[clove] garlic")).versions.size)
    }

    @Test
    fun anIdeaInCupsLeavesTheAmountsOfTheRecipeAlone() {
        val after = bread.idea(*mix("Mix 500[g] flour, 1.5[cups] water and 10[g] salt, then add 1[tsp] sugar"))
        assertEquals(2, after.versions.size)
        assertEquals("g", after.knob("water")!!.unit)
        assertEquals("new amounts are known from now on", "tsp", after.knob("sugar")!!.unit)
        val undone = DecisionRules.undo(after, after.labNotes.single().id).limited("water", 300.0, 400.0)
        Boldness.entries.forEach { daring ->
            val water = Lab().plan(undone, daring).values[1]
            assertTrue("$daring: $water g", water in 300.0..400.0)
        }
    }

    @Test
    fun anIdeaThatWasTakenBackDoesNotReturn() {
        val soak = mix("Mix 500[g] flour and 350[g] water, wait a little, then add 10[g] salt")
        val after = bread.idea(*soak, name = "Soak first")
        val undone = DecisionRules.undo(after, after.labNotes.single().id)
        assertEquals("the same steps", 2, undone.idea(*soak, name = "Patience").versions.size)
        val reworded = mix("Mix 500[g] flour with 350[g] water, wait 20[min], then add 10[g] salt")
        assertEquals("the same idea in other words", 2, undone.idea(*reworded, name = "soak first").versions.size)
        assertEquals("something new", 3, undone.idea(*reworded, name = "A pause").versions.size)
    }

    @Test
    fun anIdeaHasToGoOnFromStepsThatAreInUse() {
        val old = bread.current!!.copy(id = "old", name = "Old", archived = true, steps = listOf(Step.Text("Bake at 230[°C] for 40[min]")))
        val decisions = Decisions(newVersion = listOf(VersionIdea("old", "Quick", mix("Mix 500[g] flour, 350[g] water and 10[g] salt").toList(), "")))
        val after = DecisionRules.apply(bread.copy(versions = bread.versions + old), decisions, emptySet(), now)
        assertEquals(2, after.details.versions.size)
        assertEquals(1, after.rejected.size)
    }

    // ---------------------------------------------------------------- what the cook decides afterwards

    @Test
    fun anUntriedIdeaIsPassedOverWhenTheCookDecidesOtherwise() = runTest {
        val saltier = bread.idea(*mix("Mix 500[g] flour, 350[g] water and 14[g] salt"))
        val store = MapStore(saltier)
        val lab = Laboratory(store, { Lab() }, { null }, { Boldness.BALANCED }, { now })
        val idea = saltier.versions.last()
        assertEquals("it comes first", idea.id, lab.nextExperiment("bread")!!.versionId)

        store.update("bread") { it.fixed("salt") }
        assertNull(lab.prepared(store.all["bread"]!!))
        val next = lab.nextExperiment("bread")!!
        assertEquals("original", next.versionId)
        assertEquals(10.0, next.values[2], 0.0)
        assertEquals("once is enough", next, lab.prepared(store.all["bread"]!!))
        assertFalse("it is still there, should the cook think differently tomorrow", store.all["bread"]!!.version(idea.id)!!.archived)
    }

    @Test
    fun aGoodRunDoesNotChangeWhatTheCookHasDecidedSince() = runTest {
        fun saltier(id: String, d: RecipeDetails) = d.cooked(id, 9.5, "wow", emptyMap(), TrialMode.EXPLORE, "salt" to 13.0)
        val better = saltier("c", saltier("b", Kitchen.bread().cooked("a", 5.0, mode = TrialMode.BEST)))
        suspend fun saltAfter(recipe: RecipeDetails): Double {
            val store = MapStore(recipe)
            Laboratory(store, { Lab() }, { null }, { Boldness.BALANCED }, { now }).afterRun("bread")
            return RecipeText.values(store.all["bread"]!!.current!!.steps)[2]
        }
        assertEquals("believed to be better", 13.0, saltAfter(better), 0.0)
        assertEquals("but the cook wants it to stay", 10.0, saltAfter(better.fixed("salt")), 0.0)
        assertEquals("or not to go that far", 12.0, saltAfter(better.limited("salt", 8.0, 12.0)), 0.0)
    }

    // ---------------------------------------------------------------- units

    @Test
    fun limitsAreReadInTheUnitOfTheAmount() {
        val inCups = bread.limited("water", 240.0, 480.0).let { d ->
            d.copy(versions = d.versions.map { v -> v.copy(steps = v.steps.map { if (it is Step.Text) it.copy(text = it.text.replace("350[g] water", "1.5[cups] water")) else it }) })
        }
        val amount = RecipeText.amounts(inCups.current!!.steps)[1]
        val knob = inCups.knob("water")!!.measuredLike(amount, AmountFormatter())
        assertEquals("cups", knob.unit)
        assertEquals(1.0, knob.min!!, 0.01)
        assertEquals(2.0, knob.max!!, 0.01)
        assertEquals(DecidedBy.COOK, knob.decidedBy)
        val shakes = knob.measuredLike(amount.copy(unit = "shakes"), AmountFormatter())
        assertNull("nobody knows how much a shake is", shakes.min)
        assertNotEquals(knob.unit, shakes.unit)
    }

    /** "Preheat the oven to 220 °C ... bake at 220 °C" are two places in the text and one oven, so there is only one switch for it. */
    @Test
    fun anOvenThatStaysAsItIsDoesSoInBothPlaces() {
        val steps = listOf(Step.Text("Preheat the oven to 220[°C]"), Step.Text("Mix 200[g] flour and 100[g] sugar"), Step.Text("Bake at 220[°C] for 40[min]"))
        val cake = Kitchen.recipe("cake", *steps.toTypedArray()).cooked("run1", 6.0, "burnt outside, raw inside")
        val places = RecipeText.amounts(cake.current!!.steps).filter { it.unit == "°C" }.map { it.knobId }
        assertEquals(2, places.size)
        places.forEach { place ->
            val fixed = Knobs.settle(cake.fixed(place))
            assertEquals(1, fixed.idea(steps[0], steps[1], Step.Text("Bake at 180[°C] for 60[min]")).versions.size)
            assertEquals(1, Knobs.settle(cake.limited(place, 210.0, 230.0)).idea(steps[0], steps[1], Step.Text("Bake at 180[°C] for 60[min]")).versions.size)
            assertEquals("the time may change", 2, fixed.idea(steps[0], steps[1], Step.Text("Bake at 220[°C] for 45[min]")).versions.size)
            places.forEach { other ->
                val asked = DecisionRules.apply(fixed, Decisions(knobs = listOf(KnobDecision(other, tuning = true, min = 180.0, max = 230.0, why = "Gentler."))), setOf("run1"), now).details
                assertEquals(fixed.brain.knobs, asked.brain.knobs)
            }
            val question = SousChef.question(fixed, Occasion.AFTER_RUN, null, null).user.lines()
            places.forEach { id -> assertTrue(id, question.single { it.startsWith("$id | ") }.endsWith("fixed by the cook")) }
        }
    }

    /** What Sous Chef decides about one place, and what the cook takes back, counts for the other one as well. */
    @Test
    fun oneDecisionForTheWholeOven() {
        val cake = Kitchen.recipe("cake", Step.Text("Preheat the oven to 220[°C]"), Step.Text("Bake 500[g] dough at 220[°C] for 40[min]")).cooked("run1", 6.0, "burnt")
        val places = RecipeText.amounts(cake.current!!.steps).filter { it.unit == "°C" }.map { it.knobId }
        val decided = DecisionRules.apply(cake, Decisions(knobs = listOf(KnobDecision(places[1], tuning = false, why = "It is right."))), setOf("run1"), now).details
        assertEquals(listOf(false, false), places.map { decided.knob(it)!!.tuning })
        val undone = DecisionRules.undo(decided, decided.labNotes.single().id, now)
        assertEquals(listOf(true, true), places.map { undone.knob(it)!!.tuning })
        assertEquals(listOf(DecidedBy.COOK, DecidedBy.COOK), places.map { undone.knob(it)!!.decidedBy })
    }
}
