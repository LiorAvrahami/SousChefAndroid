package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.chef.Kitchen
import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.now
import com.lioravrahami.souschef.core.chef.Laboratory
import com.lioravrahami.souschef.core.chef.MapStore
import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.RatingAxis
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialExtra
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.Pantry
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Random
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.roundToInt

/** What anybody who can cook would expect of the next experiment. */
class SensibleExperimentsTest {
    private val fine = mapOf("moisture" to 0.0, "doneness" to 0.0, "salt" to 0.0)
    private var clock = Kitchen.START + 100 * Kitchen.DAY

    private fun recipe(vararg steps: String): RecipeDetails {
        val (recipe, versions) = Knobs.sync(
            Recipe(id = "r", name = "R", createdAt = Kitchen.START),
            listOf(RecipeVersion(id = "v", recipeId = "r", name = "Original", steps = steps.map { Step.Text(it) }, createdAt = Kitchen.START)),
        )
        return MainIngredient.hold(RecipeDetails(recipe, versions, emptyList()), Pantry())
    }

    private fun ownersRice() = recipe(
        "Put 1[cups] rice into a bowl", "Add 1.75[cups] water", "Add 3[shakes] of salt and 1[spoon] of soup-powder", "Add some olive oil",
        "Put it in the microwave for 15[min]", "Fluff it with a fork",
    )

    private fun RecipeDetails.turn(id: String, change: (Knob) -> Knob) =
        copy(recipe = recipe.copy(brain = brain.copy(knobs = brain.knobs.map { if (it.id == id) change(it) else it })))

    private fun RecipeDetails.last(change: (Trial) -> Trial) = copy(trials = trials.dropLast(1) + change(trials.last()))

    private fun RecipeDetails.says(plan: ExperimentPlan) =
        Changes().between(version(plan.versionId)!!.steps, null, plan.values).joinToString("; ") { it.text } + " | " + plan.why

    private fun RecipeDetails.next(knob: String, plan: ExperimentPlan) = plan.values[RecipeText.amounts(version(plan.versionId)!!.steps).first { it.knobId == knob }.index]

    /** What the app does after the last run was rated. */
    private fun RecipeDetails.afterRun(): RecipeDetails = runBlocking {
        val store = MapStore(this@afterRun)
        Laboratory(store, { Lab() }, { null }, { Boldness.BALANCED }, { ++clock }).afterRun(recipe.id)
        store.all.getValue(recipe.id)
    }

    @Test
    fun betweenTooLittleAndTooMuchLiesTheNextTry() {
        val wrong = mutableListOf<String>()
        fun ask(dish: RecipeDetails, knob: String, scale: String, low: Double, high: Double, first: Double, second: Double) {
            val written = dish.copy(versions = dish.versions.map { v -> v.copy(steps = RecipeText.withValues(v.steps, RecipeText.amounts(v.steps).map { if (it.knobId == knob) low else it.value })) })
            val details = written.cooked("a", if (first < -1) 5.0 else 6.5, "", fine + (scale to first), TrialMode.BEST)
                .cooked("b", if (second > 1) 4.5 else 6.5, "", fine + (scale to second), TrialMode.EXPLORE, knob to high)
            val plan = Lab().plan(details)
            val next = details.next(knob, plan)
            if (next < low || next >= high) wrong += "$knob $low was $first on “$scale”, $high was +$second, next is $next: ${details.says(plan)}"
        }
        val bread = MainIngredient.hold(Kitchen.bread(), Pantry())
        for ((first, second) in listOf(-1.0 to 2.0, -2.0 to 2.0, -2.0 to 1.0)) {
            ask(bread, "water", "moisture", 340.0, 400.0, first, second)
            ask(bread, "bake_time", "doneness", 40.0, 50.0, first, second)
            ask(ownersRice(), "water", "moisture", 1.75, 2.25, first, second)
        }
        assertTrue("${wrong.size} of 9 go the wrong way\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test
    fun aDoubleBatchSaysNothingAboutTheTimeOfASingleOne() {
        val rice = ownersRice()
        val after = rice.cooked("one", 8.5, "", fine, TrialMode.BEST)
            .cooked("double", 4.5, "", fine + ("doneness" to -2.0), TrialMode.BEST).last { it.copy(scale = 2.0) }
            .cooked("double, longer", 8.5, "", fine, TrialMode.BEST, "microwave_time" to 24.0).last { it.copy(scale = 2.0) }.afterRun()
        assertEquals("one portion was just right with 15 min; ${after.labNotes.map { it.text }}", 15.0, after.now("microwave_time"), 0.0)
    }

    @Test
    fun theSameExperimentIsNotCookedOverAndOver() = runBlocking {
        val rows = mutableListOf<String>()
        for (seed in 1..6) {
            val start = recipe("Mix 1[cups] rice with 1.75[cups] water and 0.5[tsp] salt", "Microwave for 15[min]", "Let it rest for 5[min]")
            val amounts = RecipeText.amounts(start.current!!.steps)
            val dice = Random(seed.toLong())
            val store = MapStore(start)
            val laboratory = Laboratory(store, { Lab() }, { null }, { Boldness.BALANCED }, { clock })
            repeat(10) { n ->
                clock = Kitchen.START + (n + 1) * Kitchen.DAY
                val details = store.all.getValue("r")
                val plan = laboratory.nextExperiment("r")!!
                val before = details.doneTrials.filter { it.values == plan.values }.map { it.overallScore }
                if (plan.kind == PlanKind.EXPERIMENT && before.size >= 2) rows += "rice $seed, dinner ${n + 1}: ${details.says(plan)} (cooked ${before.size} times already: $before)"
                // A good recipe: 8.6 points, a quarter more or less of anything costs half a point.
                val truth = 8.6 - 0.5 * amounts.sumOf { a -> (ln(plan.values[a.index] / a.value) / ln(1.25)).let { it * it } }
                val score = ((truth + 0.5 * dice.nextGaussian()) * 2).roundToInt().coerceIn(0, 20) / 2.0
                store.update("r") { d -> d.copy(trials = d.trials + Trial("t$n", "r", "v", plan.values, TrialStatus.DONE, TrialMode.EXPLORE, clock, clock, score, fine)) }
                laboratory.afterRun("r")
            }
        }
        assertTrue("${rows.size} of 54 experiments had been cooked at least twice already, for example\n" + rows.takeLast(4).joinToString("\n"), rows.isEmpty())
    }

    /** "Not sweet enough" and "Too sweet" are the app's own examples for a question of the cook. */
    @Test
    fun aCakeThatIsNotSweetEnoughGetsNoLessSugar() {
        val dishes = listOf(
            recipe("Whisk 3[] eggs with 200[g] sugar and 100[ml] oil", "Add 250[g] flour, 2[tsp] baking powder and 120[ml] milk", "Bake at 180[°C] for 45[min]"),
            recipe("Mix 1000[ml] water with 120[g] sugar and 150[ml] lemon juice"),
            recipe("Whisk 200[g] flour, 300[ml] milk, 2[] eggs and 30[g] sugar", "Fry each side for 2[min]"),
        ).map { it.copy(recipe = it.recipe.copy(customAxes = listOf(RatingAxis("too_sweet", "Not sweet enough", "Too sweet")))) }
        val wrong = dishes.flatMap { dish ->
            (1..3).flatMap { times ->
                listOf(-2.0, 2.0).mapNotNull { sweet ->
                    val details = (1..times).fold(dish) { d, i -> d.cooked("$i", 5.0, "", fine + ("too_sweet" to sweet), TrialMode.BEST) }
                    val plan = Lab().plan(details)
                    val more = details.next("sugar", plan) - details.now("sugar")
                    if (more * sweet > -1e-9) "$times x ${if (sweet < 0) "way not sweet enough" else "way too sweet"}: ${details.says(plan)}" else null
                }
            }
        }
        assertTrue("${wrong.size} of 18 do not go the right way\n" + wrong.joinToString("\n"), wrong.isEmpty())
    }

    @Test
    fun anOvenHasOneTemperature() {
        val pasted = RecipeText.parsePasted("Banana bread\n1. Preheat the oven to 180°C.\n2. Mix 250 g flour, 100 g sugar and 2 tsp baking powder.\n3. Add 3 eggs and 100 ml oil.\n4. Bake at 180°C for 50 minutes.")
        val cake = recipe(*pasted.steps.map { (it as Step.Text).text }.toTypedArray())
        val wrong = listOf(2.0, 1.0, -1.0, -2.0).mapNotNull { doneness ->
            val details = cake.cooked("a", 6.0, "", fine + ("doneness" to doneness), TrialMode.BEST)
            val plan = Lab().plan(details)
            val temperatures = RecipeText.amounts(details.current!!.steps).filter { it.kind == AmountKind.TEMPERATURE }.map { plan.values[it.index] }
            val pages = RecipeText.withValues(details.current!!.steps, plan.values).map { (it as Step.Text).text }.filter { "°C" in it }
            val listed = Changes().between(details.current!!.steps, null, plan.values).count { it.amount.kind == AmountKind.TEMPERATURE }
            if (temperatures.distinct().size > 1 || listed > 1) "doneness $doneness: $pages ${plan.why}" else null
        }
        assertTrue(wrong.joinToString("\n", prefix = "\n"), wrong.isEmpty())
    }

    @Test
    fun aRunThatDoesNotCountIsNoFirstRun() {
        val forgotten = Kitchen.bread().cooked("a", 2.0, "forgot it in the oven", mapOf("doneness" to 2.0), TrialMode.BEST).last { it.copy(extra = TrialExtra(trust = 0.0, trustReason = "Forgotten in the oven")) }
        val plan = Lab().plan(forgotten)
        assertEquals("nothing to compare with, but: ${forgotten.says(plan)}", PlanKind.BASELINE, plan.kind)
    }

    @Test
    fun nothingStaysNothing() {
        val bread = recipe("Mix 500[g] flour, 0[g] sugar, 350[g] water and 10[g] salt", "Bake at 230[°C] for 40[min]").turn("sugar") { it.copy(tuning = false, decidedBy = DecidedBy.COOK) }
        val details = bread.cooked("a", 7.0, "", emptyMap(), TrialMode.BEST)
        val plan = Lab().plan(details)
        assertEquals("fixed at 0 g, and nobody has said a word about taste: ${details.says(plan)}", 0.0, details.next("sugar", plan), 0.0)
    }

    @Test
    fun thereIsAWayUpForBigAmounts() {
        val pasta = recipe("Boil 4[l] water with 30[g] salt", "Cook 900[g] pasta for 10[min]").cooked("a", 6.0, "", fine, TrialMode.BEST)
        val water = pasta.brain.knobs.first { it.id == "water" }
        val curve = Lab().insight(pasta).knobs.first { it.knobId == "water" }
        assertEquals("the range goes up to", Knobs.range(water, 4.0).endInclusive, curve.x.last(), 0.1)
    }

    @Test
    fun aShakeIsAShake() {
        val rice = ownersRice().cooked("a", 6.0, "", fine + ("salt" to -1.0), TrialMode.BEST)
        val plan = Lab().plan(rice)
        assertEquals("half a shake? ${rice.says(plan)}", 0.0, abs(rice.next("salt", plan) % 1), 0.0)
    }

    /** "Let it rise for 59 minutes instead of an hour" is one more thing to watch, and nobody tastes it. */
    @Test
    fun everyChangeCanBeTasted() {
        val start = MainIngredient.hold(Kitchen.bread(), Pantry())
        val tiny = (1..12).flatMap { i ->
            val details = start.cooked("a$i", 5.0 + i % 4, "", fine + ("salt" to (i % 3 - 1.0)) + ("moisture" to (i % 5 - 2.0)), TrialMode.BEST)
            val plan = Lab().plan(details)
            Changes().between(details.current!!.steps, null, plan.values)
                .filter { it.amount.kind != AmountKind.TEMPERATURE && abs(it.relative) < 0.05 }.map { it.text + " in " + details.says(plan) }
        }
        assertTrue(tiny.joinToString("\n", prefix = "\n"), tiny.isEmpty())
    }

    @Test
    fun theReasonNamesNoFaultThatNobodyHasReported() {
        val bread = MainIngredient.hold(Kitchen.bread(), Pantry()).cooked("a", 5.5, "", emptyMap(), TrialMode.BEST)
        val first = Lab().plan(bread)
        val then = bread.copy(trials = bread.trials + bread.trials[0].copy(id = "b", values = first.values, overallScore = 7.5, createdAt = Kitchen.START + 9 * Kitchen.DAY, finishedAt = Kitchen.START + 9 * Kitchen.DAY))
        val plan = Lab().plan(then)
        assertFalse("two scores, no word about taste: ${then.says(plan)}", "Against" in plan.why)
    }
}
