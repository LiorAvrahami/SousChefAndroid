package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.fixed
import com.lioravrahami.souschef.core.chef.Kitchen.json
import com.lioravrahami.souschef.core.chef.Kitchen.limited
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.Safety
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.KitchenUnits
import com.lioravrahami.souschef.core.units.Pantry
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Next time 400 g of water, please": the cook gets it, unless it goes against something else the cook has decided, or against safety. */
class NextTimeExactlyThisTest {
    private val bread = Kitchen.bread().cooked("run1", 7.0, "next time 400 g of water please", mode = TrialMode.BEST)
    private val rise = bread.brain.knobs.first { it.unit == "s" }.id
    private var time = Kitchen.START + 100 * Kitchen.DAY

    private fun RecipeDetails.wish(vararg values: Pair<String, Double>) =
        DecisionRules.apply(this, Decisions(nextTry = listOf(NextTry(mapOf(*values), "You asked for it."))), setOf("run1"), time).details

    private val RecipeDetails.next: ExperimentPlan? get() = brain.next
    private val RecipeDetails.said: List<String> get() = labNotes.filter { it.by == DecidedBy.APP }.map { it.text }

    @Test
    fun onlyTheWishedAmountsAreRemembered() {
        val next = bread.wish("water" to 401.0, "flour" to 500.0).next!!
        assertEquals("as a cook would measure it", listOf(500.0, 400.0, 10.0, 3600.0, 230.0, 40.0), next.values)
        assertEquals(listOf("water"), next.wish.map { it.knobId })
        assertEquals("You asked for it.", next.why)
        assertNull("nothing new", bread.wish("water" to 350.0).next)
    }

    @Test
    fun whatTheCookHasFixedIsNotChanged() {
        val after = bread.fixed("salt").wish("salt" to 25.0)
        assertNull(after.next)
        assertEquals("Salt: 10 g and not 25 g, because you want that to stay as it is.", after.said.single())
        val both = bread.fixed("salt").wish("salt" to 25.0, "water" to 400.0)
        assertEquals(listOf(500.0, 400.0, 10.0, 3600.0, 230.0, 40.0), both.next!!.values)
        assertEquals("the reason must not promise more salt", WishRules.IN_PART, both.next!!.why)
    }

    @Test
    fun theLimitsOfTheCookHold() {
        val after = bread.limited("salt", 8.0, 12.0).wish("salt" to 25.0)
        assertEquals(12.0, after.next!!.values[2], 0.0)
        assertEquals("Salt: 12 g and not 25 g, because that is the limit you have set.", after.said.single())
        val chefs = DecisionRules.apply(bread, Decisions(knobs = listOf(KnobDecision("salt", true, 9.0, 11.0, "Just a little."))), emptySet(), time).details
        assertEquals("a limit of Sous Chef gives way to a wish of the cook", 15.0, chefs.wish("salt" to 15.0).next!!.values[2], 0.0)
    }

    @Test
    fun aNumberInTheWrongUnitIsNoExperiment() {
        // The knobs count seconds, grams and °C; this is in minutes, cups and °F.
        val after = bread.wish(rise to 120.0, "flour" to 4.0, "oven_temperature" to 450.0)
        assertNull(after.next)
        val sorry = "cannot be right for the"
        assertEquals(
            listOf("4 g $sorry flour, so I have left that wish out.", "2 min $sorry rise time, so I have left that wish out.", "450 °C $sorry oven temperature, so I have left that wish out."),
            after.said,
        )
        assertEquals("two hours are fine", 7200.0, bread.wish(rise to 7200.0).next!!.values[3], 0.0)
        listOf(-5.0, 0.0, Double.NaN, Double.POSITIVE_INFINITY).forEach { assertNull("$it", bread.wish("water" to it).next) }
    }

    @Test
    fun somethingTheRecipeDoesNotHaveIsToldToTheCook() {
        val after = bread.wish("sesame_oil" to 5.0)
        assertNull(after.next)
        assertEquals("This recipe has no “sesame oil”, so I could not plan that.", after.said.single())
        val more = bread.wish("sesame_oil" to 5.0, "water" to 400.0, *(1..50).map { "spice $it" to 1.0 }.toTypedArray())
        assertEquals("the rest is possible", 400.0, more.next!!.values[1], 0.0)
        assertEquals("and the notebook is no shopping list", "This recipe has no “sesame oil”, “spice 1”, “spice 2”, so I could not plan that.", more.said.single())
    }

    /** "Preheat the oven to 180 °C ... bake at 180 °C": two places in the text, one oven. */
    @Test
    fun aWishForTheOvenIsForTheWholeOven() {
        val cake = Kitchen.recipe("cake", Step.Text("Preheat the oven to 180[°C]"), Step.Text("Mix 200[g] flour with 100[g] sugar"), Step.Text("Bake at 180[°C] for 40[min]"))
            .cooked("run1", 7.0, "next time at 200 degrees")
        val (preheat, bake) = RecipeText.amounts(cake.current!!.steps).filter { it.unit == "°C" }.map { it.knobId }
        fun RecipeDetails.oven() = next?.values?.let { listOf(it[0], it[3]) }
        listOf(preheat, bake).forEach { assertEquals(it, listOf(200.0, 200.0), cake.wish(it to 200.0).oven()) }
        assertEquals("unless both are named", listOf(200.0, 180.0), cake.wish(preheat to 200.0, bake to 180.0).oven())
        val mine = cake.fixed(bake).wish(preheat to 200.0)
        assertNull("an oven has only one temperature", mine.next)
        assertEquals("Oven temperature: 180 °C and not 200 °C, because you want that to stay as it is.", mine.said.single())
        assertEquals(listOf(190.0, 190.0), cake.limited(bake, 170.0, 190.0).wish(preheat to 200.0).oven())
    }

    @Test
    fun aWishDoesNotMakeFoodUnsafe() {
        val chicken = Kitchen.recipe("chicken", Step.Text("Add 2[] lemons to the chicken"), Step.Text("Roast the chicken until its core temperature is 72[°C]"))
            .cooked("run1", 7.0, "next time 3 lemons")
        val core = RecipeText.amounts(chicken.current!!.steps).last()
        assertEquals("there is a limit", 72.0, Safety.floors(chicken.current!!).getValue(core.index), 0.0)
        assertEquals("not even by rounding", listOf(3.0, 72.0), chicken.wish("lemons" to 3.0, core.knobId to 72.0).next!!.values)
        assertEquals("71 is rounded up, not down", listOf(3.0, 72.0), chicken.wish("lemons" to 3.0, core.knobId to 71.0).next!!.values)
        val rarer = chicken.wish(core.knobId to 60.0)
        assertNull(rarer.next)
        assertEquals("Core temperature: 72 °C and not 60 °C, because less may not be safe to eat.", rarer.said.single())
    }

    // ---------------------------------------------------------------- until it is cooked

    private class Chef(var answer: JsonObject?) : ChefMessenger {
        val questions = mutableListOf<LlmRequest>()
        override suspend fun ask(errand: Errand, request: LlmRequest) = Asked().also { questions += request }
        override suspend fun collect(errand: Errand) = answer
    }

    private val wish = json("""{"next_try":[{"values":[{"knob":"water","value":400}],"why":"You asked for it."}]}""")
    private fun laboratory(store: LabStore, chef: ChefMessenger?) = Laboratory(store, { Lab() }, { chef }, { Boldness.BALANCED }, { time })

    @Test
    fun theRestIsAsInTheRecipeOfTheDay() = runTest {
        val store = MapStore(bread)
        val lab = laboratory(store, Chef(wish))
        lab.afterRun("bread")
        lab.collectAnswers()
        assertEquals(listOf(500.0, 400.0, 10.0, 3600.0, 230.0, 40.0), lab.nextExperiment("bread")!!.values)

        // The cook writes 8 g of salt into the recipe.
        store.update("bread") { d ->
            d.copy(versions = d.versions.map { v -> v.copy(steps = RecipeText.withValues(v.steps, RecipeText.values(v.steps).toMutableList().also { it[2] = 8.0 })) })
        }
        val next = lab.afterEdit("bread").plan!!
        assertEquals(PlanKind.REQUESTED, next.kind)
        assertEquals(listOf(500.0, 400.0, 8.0, 3600.0, 230.0, 40.0), next.values)
        assertEquals("screens see the same", next, lab.prepared(store.all["bread"]!!))
    }

    @Test
    fun theWishMovesOnToTheNextVersion() = runTest {
        val wished = bread.wish("water" to 400.0)
        val old = wished.current!!
        // The cook adds a step; the old version goes to the archive, and water is measured in kg from now on.
        val steps = listOf(Step.Text("Add 5[g] cumin")) + old.steps.map { if (it is Step.Text) it.copy(text = it.text.replace("350[g] water", "0.35[kg] water")) else it }
        val new = Knobs.assign(steps, wished.brain.knobs, old.steps)
        val store = MapStore(
            wished.copy(
                recipe = wished.recipe.copy(currentVersionId = "new", brain = wished.brain.copy(knobs = new.knobs)),
                versions = listOf(old.copy(archived = true), old.copy(id = "new", steps = new.steps, parentVersionId = old.id)),
            ),
        )
        val next = laboratory(store, null).nextExperiment("bread")!!
        assertEquals("new", next.versionId)
        assertEquals(listOf(5.0, 500.0, 0.4, 10.0, 3600.0, 230.0, 40.0), next.values)
    }

    @Test
    fun whatTheCookFixesAfterwardsIsStronger() = runTest {
        val store = MapStore(bread.wish("water" to 400.0, "salt" to 12.0))
        val lab = laboratory(store, null)
        store.update("bread") { it.fixed("salt") }
        val next = lab.nextExperiment("bread")!!
        assertEquals(listOf(400.0, 10.0), next.values.subList(1, 3))
        assertEquals(WishRules.IN_PART, next.why)
        store.update("bread") { it.fixed("water") }
        assertEquals("nothing is left of it", PlanKind.EXPERIMENT, lab.nextExperiment("bread")!!.kind)
    }

    @Test
    fun thinkingAgainReplacesTheWish() = runTest {
        val store = MapStore(bread)
        val chef = Chef(wish)
        val lab = laboratory(store, chef)
        lab.afterRun("bread")
        lab.collectAnswers()
        chef.answer = json("""{"message":"All is well."}""")
        store.update("bread") { it.cooked("run2", 7.0, "once more as usual", mode = TrialMode.BEST) }
        lab.afterRun("bread")
        lab.collectAnswers()
        assertEquals("an answer about something else does not forget it", PlanKind.REQUESTED, lab.nextExperiment("bread")!!.kind)

        lab.thinkAgain("bread")
        val question = chef.questions.last().user
        assertTrue(question, "THE COOK'S WISH FOR THE NEXT COOKING, not cooked yet\nwater: 350 g → 400 g" in question)
        assertTrue("Repeat the wish" in question.substringAfter("YOUR TASK NOW"))
        lab.collectAnswers()
        assertEquals(PlanKind.EXPERIMENT, lab.nextExperiment("bread")!!.kind)
    }

    /** A cup is what the cook has chosen in the settings. Written down in grams, the wish is still the same amount of water. */
    @Test
    fun aWishInCupsIsMeantInTheCupOfTheCook() = runTest {
        val metric = AmountFormatter(Pantry(), KitchenUnits(cupMl = 250.0))
        val rice = Kitchen.recipe("rice", Step.Text("Mix 2[cups] water with 200[g] rice")).cooked("run1", 7.0, "next time 2.5 cups of water", mode = TrialMode.BEST)
        val wished = DecisionRules.apply(rice, Decisions(nextTry = listOf(NextTry(mapOf("water" to 2.5), "You asked for it."))), setOf("run1"), Kitchen.START + 100 * Kitchen.DAY, metric).details
        val inGrams = wished.copy(versions = wished.versions.map { v -> v.copy(steps = v.steps.map { (it as Step.Text).copy(text = it.text.replace("2[cups] water", "500[g] water")) }) })
        val lab = Laboratory(MapStore(inGrams), { Lab(metric.pantry, metric) }, { null }, { Boldness.BALANCED }, { Kitchen.START + 101 * Kitchen.DAY })
        assertEquals(625.0, lab.nextExperiment("rice")!!.values[0], 1e-6)
    }
}
