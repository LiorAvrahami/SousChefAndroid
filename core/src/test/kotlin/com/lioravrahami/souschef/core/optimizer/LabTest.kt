package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.chef.Kitchen
import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.model.AxisLink
import com.lioravrahami.souschef.core.model.Belief
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialExtra
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LabTest {
    private val lab = Lab()
    private val bread = Kitchen.bread()

    private fun RecipeDetails.turnKnobs(change: (Knob) -> Knob) =
        copy(recipe = recipe.copy(brain = brain.copy(knobs = brain.knobs.map(change))))

    private fun RecipeDetails.usual(): Map<String, Double> = RecipeText.amounts(current!!.steps).associate { it.knobId to it.value }

    private fun RecipeDetails.planned(boldness: Boldness = Boldness.BALANCED): Map<String, Double> {
        val plan = lab.plan(this, boldness)
        return RecipeText.amounts(version(plan.versionId)!!.steps).associate { it.knobId to plan.values[it.index] }
    }

    @Test
    fun firstTheRecipeAsItIs() {
        val plan = lab.plan(bread)
        assertEquals(PlanKind.BASELINE, plan.kind)
        assertEquals(RecipeText.values(bread.current!!.steps), plan.values)
        assertEquals(lab.basis(bread, Boldness.BALANCED), plan.basis)
    }

    @Test
    fun tooDryMeansMoreWaterOrLessHeat() {
        val dry = bread.cooked("a", 5.5, "", mapOf("moisture" to -2.0, "doneness" to 0.0, "salt" to 0.0), TrialMode.BEST)
        val plan = lab.plan(dry)
        val now = dry.usual()
        val next = dry.planned()
        assertEquals(PlanKind.EXPERIMENT, plan.kind)
        assertTrue("$next", next.getValue("water") > now.getValue("water") || next.getValue("flour") < now.getValue("flour") || next.getValue("bake_time") < now.getValue("bake_time"))
        assertTrue(plan.why, "too dry" in plan.why)
        assertTrue("salt does not help against dryness: ${plan.why}", "salt" !in plan.why.substringAfter("too dry").substringBefore("."))
        assertTrue("an experiment is still a dinner: ${plan.expected}", plan.expected!! > 5.0)
        assertTrue(plan.values.zip(RecipeText.values(dry.current!!.steps)).count { (a, b) -> a != b } in 1..4)
    }

    @Test
    fun fixedAmountsNeverMoveAndRangesAreKept() {
        var recipe = bread.turnKnobs {
            when (it.id) {
                "water" -> it.copy(min = 340.0, max = 365.0)
                "bake_time" -> it.copy(min = 38.0, max = 44.0)
                else -> it.copy(tuning = false)
            }
        }
        repeat(4) { round ->
            recipe = recipe.cooked("r$round", 6.0 + round % 2, "", mapOf("moisture" to -1.0), if (round == 0) TrialMode.BEST else TrialMode.EXPLORE, "water" to 340.0 + 5 * round)
            val next = recipe.planned(Boldness.BOLD)
            val now = recipe.usual()
            for ((knob, value) in next) when (knob) {
                "water" -> assertTrue("$value", value in 340.0..365.0)
                "bake_time" -> assertTrue("$value", value in 38.0..44.0)
                else -> assertEquals(knob, now.getValue(knob), value, 0.0)
            }
        }
    }

    @Test
    fun nothingToTryWhenEverythingIsFixed() {
        val fixed = bread.turnKnobs { it.copy(tuning = false) }.cooked("a", 7.0, mode = TrialMode.BEST)
        assertEquals(PlanKind.NOTHING_TO_TRY, lab.plan(fixed).kind)
        lab.insight(fixed) // must not fail either
    }

    @Test
    fun theSameStateGetsTheSamePlan() {
        val recipe = bread.cooked("a", 6.0, "", mapOf("salt" to -1.0), TrialMode.BEST).cooked("b", 7.0, "", mapOf("salt" to 0.0), TrialMode.EXPLORE, "salt" to 12.0)
        val first = lab.plan(recipe)
        lab.insight(recipe)
        lab.winner(recipe)
        assertEquals(first.copy(madeAt = 0), Lab().plan(recipe).copy(madeAt = 0))
        assertNotEquals(first.basis, lab.basis(recipe, Boldness.BOLD))
    }

    @Test
    fun chickenIsNeverCookedShorterThanWritten() {
        val steps = listOf(Step.Text("Season 600[g] chicken breast with 5[g] salt"), Step.Text("Bake the chicken at 200[°C] for 25[min]"))
        val (recipe, versions) = Knobs.sync(Recipe(id = "chicken", name = "Chicken", createdAt = 0), listOf(RecipeVersion(id = "v", recipeId = "chicken", name = "Original", steps = steps, createdAt = 0)))
        var details = RecipeDetails(recipe, versions, emptyList())
        repeat(3) {
            details = details.cooked("r$it", 5.0, "", mapOf("moisture" to -2.0, "doneness" to 2.0), if (it == 0) TrialMode.BEST else TrialMode.EXPLORE)
            val next = details.planned(Boldness.BOLD)
            val now = details.usual()
            now.filterKeys { "time" in it || "temperature" in it }.forEach { (knob, value) -> assertTrue("$knob ${next[knob]}", next.getValue(knob) >= value) }
        }
    }

    /** A layered cake has forty amounts and more. Whatever the dice say, there is a next experiment for it. */
    @Test
    fun aBigRecipeCanBePlanned() {
        val steps = List(40) { Step.Text("Add ${(it + 2) * 10}[g] ingredient${'a' + it % 26}${'a' + it / 26}") }
        val (recipe, versions) = Knobs.sync(
            Recipe(id = "cake", name = "Cake", createdAt = 0),
            listOf(RecipeVersion(id = "original", recipeId = "cake", name = "Original", steps = steps, createdAt = 0)),
        )
        var cake = RecipeDetails(recipe, versions, emptyList())
        repeat(6) { i ->
            cake = cake.cooked("run$i", 6.0 + i % 3, "", emptyMap(), TrialMode.BEST)
            assertEquals("after ${i + 1} runs", 40, lab.plan(cake)!!.values.size)
        }
    }

    /** The cook stopped the timer early and loved it. That may be written into the recipe by the cook, not by the app. */
    @Test
    fun lessThanSafeNeverBecomesTheRecipeByItself() {
        val steps = listOf(Step.Text("Fry 600[g] chicken breast for 3[min] on each side"), Step.Text("Add 5[g] salt"))
        val (recipe, versions) = Knobs.sync(
            Recipe(id = "bread", name = "Schnitzel", createdAt = 0),
            listOf(RecipeVersion(id = "original", recipeId = "bread", name = "Original", steps = steps, createdAt = 0)),
        )
        val time = RecipeText.amounts(versions[0].steps)[1].knobId
        val salt = RecipeText.amounts(versions[0].steps)[2].knobId
        val usual = RecipeDetails(recipe, versions, emptyList()).cooked("a", 5.0, "", emptyMap(), TrialMode.BEST).cooked("b", 5.0, "", emptyMap(), TrialMode.BEST)
        fun loved(knob: String, value: Double) = (1..3).fold(usual) { d, i -> d.cooked("c$i", 10.0, "", emptyMap(), TrialMode.EXPLORE, knob to value) }
        assertNull(lab.winner(loved(time, 1.5)))
        assertEquals(6.5, lab.winner(loved(salt, 6.5))!!.values[2], 0.0)
    }

    @Test
    fun aNewVersionIsTriedAsItWasWritten() {
        val other = RecipeVersion(id = "new", recipeId = "bread", name = "Hot start", steps = bread.current!!.steps.dropLast(1) + Step.Text("Bake at 250[°C] for 30[min]"), createdAt = Kitchen.START + 1)
        val recipe = bread.copy(versions = bread.versions + other).cooked("a", 7.0, mode = TrialMode.BEST)
        val plan = lab.plan(recipe)
        assertEquals("new", plan.versionId)
        assertEquals(RecipeText.values(other.steps), plan.values)
        assertTrue(plan.why, "Hot start" in plan.why)
    }

    @Test
    fun ratingsAreNoisySoOneLuckyDayIsNotEnough() {
        val usual = bread.cooked("a", 7.0, mode = TrialMode.BEST).cooked("b", 7.5, "", emptyMap(), TrialMode.EXPLORE, "salt" to 11.0)
        assertNull(lab.winner(usual))
        val better = bread.cooked("a", 5.0, "", mapOf("moisture" to -2.0), TrialMode.BEST).cooked("b", 8.5, "", mapOf("moisture" to 0.0), TrialMode.EXPLORE, "water" to 400.0)
        assertEquals("b", lab.winner(better)?.id)
        val ignored = better.copy(trials = better.trials.map { if (it.id == "b") it.copy(extra = TrialExtra(trust = 0.0)) else it })
        assertNull("a run that does not count cannot win", lab.winner(ignored))
    }

    @Test
    fun theCooksWordIsFinal() {
        val better = bread.cooked("a", 5.0, "", mapOf("moisture" to -2.0), TrialMode.BEST).cooked("b", 9.0, "", mapOf("moisture" to 0.0), TrialMode.EXPLORE, "water" to 400.0)
        val now = RecipeText.values(better.current!!.steps)
        val change = LabChange.RecipeImproved("original", now, better.trial("b")!!.values)
        val takenBack = LabNote(recipeId = "bread", trialId = "b", createdAt = Kitchen.START + 9 * Kitchen.DAY, by = DecidedBy.APP, text = "", change = change, undone = true)
        assertNull(lab.winner(better.copy(labNotes = listOf(takenBack))))
        val setByHand = takenBack.copy(trialId = null, by = DecidedBy.COOK, undone = false)
        assertNull("older runs were known when the cook set the amounts", lab.winner(better.copy(labNotes = listOf(setByHand))))
    }

    @Test
    fun hunchesAndLinksPointTheWay() {
        // Nothing but the overall score is known; the hunch decides where to look for more salt or less.
        val plain = bread.turnKnobs { it.copy(tuning = it.id == "salt") }.cooked("a", 6.5, mode = TrialMode.BEST)
        fun with(direction: Double) = plain.copy(recipe = plain.recipe.copy(brain = plain.brain.copy(beliefs = listOf(Belief("salt", direction, 0.9, trialId = "a")))))
        assertTrue(with(+1.0).planned().getValue("salt") > 10)
        assertTrue(with(-1.0).planned().getValue("salt") < 10)
        val linked = plain.copy(
            recipe = plain.recipe.copy(brain = plain.brain.copy(links = listOf(AxisLink("moisture", "salt", 1.0, DecidedBy.CHEF)))),
            trials = plain.trials.map { it.copy(axes = mapOf("moisture" to 2.0)) },
        )
        assertTrue("too wet, and salt is said to make it wetter", linked.planned().getValue("salt") < 10)
    }

    @Test
    fun whatIsShownMakesSense() {
        var recipe = bread
        assertEquals(0, lab.insight(recipe).runsUsed)
        listOf(350.0 to 6.0, 385.0 to 7.5, 420.0 to 8.0, 455.0 to 6.5).forEachIndexed { i, (water, score) ->
            recipe = recipe.cooked("r$i", score, "", mapOf("moisture" to (water - 415) / 35), if (i == 0) TrialMode.BEST else TrialMode.EXPLORE, "water" to water)
        }
        val insight = lab.insight(recipe)
        assertEquals(4, insight.runsUsed)
        assertTrue(insight.possible!!.mean >= insight.now!!.mean - 1e-9)
        assertEquals(1.0, insight.knobs.maxOf { it.importance }, 1e-9)
        for (knob in insight.knobs) {
            assertTrue(knob.knobId, knob.x.size >= 5 && knob.x.zipWithNext().all { (a, b) -> a < b })
            for (i in knob.x.indices) assertTrue(knob.knobId, knob.low[i] - 1e-9 <= knob.mean[i] && knob.mean[i] <= knob.high[i] + 1e-9 || knob.high[i] - knob.low[i] < 0.5)
            assertTrue(knob.sweetFrom <= knob.sweetTo && knob.sweetFrom >= knob.x.first() && knob.sweetTo <= knob.x.last())
            assertTrue((knob.mean + knob.low + knob.high).all { it in 0.0..10.0 })
        }
        val water = insight.knobs.first { it.knobId == "water" }
        assertTrue("${water.sweetFrom} .. ${water.sweetTo}", water.sweetFrom <= 420 && water.sweetTo >= 385)
        assertEquals("water matters most here", "water", insight.knobs.maxBy { it.importance }.knobId)
    }

    @Test
    fun strangeHistoriesDoNoHarm() {
        val steps = listOf(Step.Text("Add 0[g] sugar, 3[shakes] of salt, 2[] eggs and 0.5[g] saffron"), Step.Text("Warm at 100[°F] for 90[s]"))
        val (recipe, versions) = Knobs.sync(Recipe(id = "odd", name = "Odd", createdAt = 0), listOf(RecipeVersion(id = "v", recipeId = "odd", name = "Original", steps = steps, createdAt = 0)))
        var odd = RecipeDetails(recipe, versions, emptyList())
        val salt = RecipeText.amounts(steps)[1].let { a -> RecipeText.amounts(versions[0].steps)[a.index].knobId }
        repeat(12) { odd = odd.cooked("r$it", 10.0, "", emptyMap(), if (it == 0) TrialMode.BEST else TrialMode.EXPLORE, salt to if (it % 2 == 0) 0.0 else 40.0) }
        val plan = lab.plan(odd)
        assertTrue(plan.values.all { it.isFinite() && it >= 0 })
        assertTrue(plan.expected!! in 0.0..10.0)
        lab.insight(odd)
        lab.winner(odd)
    }
}
