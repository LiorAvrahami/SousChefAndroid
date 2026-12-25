package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.now
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.optimizer.Notebook
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.units.Pantry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The AI may propose anything. These are the limits of what it can do. */
class DecisionRulesTest {
    private val bread = Kitchen.bread().cooked("run1", 7.0, "a bit dry, the salt is perfect")
    private val now = Kitchen.START + 100 * Kitchen.DAY

    private fun apply(details: RecipeDetails, decisions: Decisions, read: Set<String> = setOf("run1")) =
        DecisionRules.apply(details, decisions, read, now)

    private fun RecipeDetails.withKnob(id: String, change: (com.lioravrahami.souschef.core.model.Knob) -> com.lioravrahami.souschef.core.model.Knob) =
        copy(recipe = recipe.copy(brain = brain.copy(knobs = brain.knobs.map { if (it.id == id) change(it) else it })))

    @Test
    fun stopsTweakingWhatIsPerfect() {
        val after = apply(bread, Decisions(knobs = listOf(KnobDecision("salt", tuning = false, why = "You said the salt is perfect.")))).details
        val salt = after.knob("salt")!!
        assertFalse(salt.tuning)
        assertEquals(DecidedBy.CHEF, salt.decidedBy)
        val note = after.labNotes.single()
        assertEquals("No more changes to: salt. You said the salt is perfect.", note.text)
        assertEquals("run1", note.trialId)

        val undone = DecisionRules.undo(after, note.id)
        assertTrue(undone.knob("salt")!!.tuning)
        assertEquals("what the cook takes back is the cook's decision", DecidedBy.COOK, undone.knob("salt")!!.decidedBy)
        assertTrue(undone.labNotes.single().undone)
        val again = apply(undone, Decisions(knobs = listOf(KnobDecision("salt", tuning = false, why = "Really."))))
        assertTrue("and stays that way", again.details.knob("salt")!!.tuning)
        assertEquals(1, again.rejected.size)
    }

    @Test
    fun theCookAlwaysWins() {
        val mine = bread.withKnob("water") { it.copy(tuning = false, decidedBy = DecidedBy.COOK) }
        val result = apply(mine, Decisions(knobs = listOf(KnobDecision("water", tuning = true, min = 300.0, max = 400.0, why = "It was dry."))))
        assertEquals(mine.knob("water"), result.details.knob("water"))
        assertTrue(result.details.labNotes.isEmpty())
        val rated = Kitchen.bread().cooked("run1", 7.0, "dry", axes = mapOf("moisture" to 0.0))
        val read = apply(rated, Decisions(runs = listOf(RunReading("run1", mapOf("moisture" to -2.0, "salt" to 1.0))))).details.trial("run1")!!
        assertEquals("the cook's own answer stays", 0.0, read.axis("moisture")!!, 0.0)
        assertEquals("what the cook did not answer is filled in", 1.0, read.axis("salt")!!, 0.0)
        assertEquals(now, read.extra.readAt)
    }

    @Test
    fun rangesAreKeptSensible() {
        fun range(min: Double, max: Double, knob: String = "water") =
            apply(bread, Decisions(knobs = listOf(KnobDecision(knob, true, min, max, "because")))).details.let { d ->
                d.knob(knob)!!.let { k -> k.min to k.max }
            }
        assertEquals(330.0 to 400.0, range(330.0, 400.0))
        assertEquals("always contains the current recipe", 350.0 to 400.0, range(360.0, 400.0))
        assertEquals("nothing absurd", 70.0 to 1750.0, range(1.0, 99_999.0))
        assertEquals("another unit (cups?) is no range at all", null to null, range(1.0, 2.0))
        assertEquals(null to null, range(400.0, 300.0))
        assertEquals(null to null, range(Double.NaN, 300.0))
    }

    /** The first app made a version of every edit, so an old recipe may exist in cups and in grams. The best runs were those in cups. */
    @Test
    fun aRangeCountsInTheUnitOfTodaysRecipe() = runTest {
        fun version(id: String, water: String, n: Int) = RecipeVersion(
            id, "r", id, listOf(Step.Text("Put 1[cups] rice into a bowl"), Step.Text("Add $water water"), Step.Wait("Microwave", 900)), createdAt = Kitchen.START + n * Kitchen.DAY,
        )
        val cups = version("cups", "1.75[cups]", 0)
        val grams = version("grams", "480[g]", 5)
        fun run(n: Int, v: RecipeVersion, score: Double, water: Double) = (Kitchen.START + n * Kitchen.DAY).let { at ->
            Trial("$n", "r", v.id, listOf(1.0, water, 900.0), TrialStatus.DONE, TrialMode.EXPLORE, at, at, score, mapOf("moisture" to if (v == cups) -1.0 else 0.0))
        }
        val (recipe, versions) = Knobs.sync(Recipe("r", "Rice", createdAt = Kitchen.START), listOf(cups, grams))
        val store = MapStore(RecipeDetails(recipe, versions, listOf(run(1, cups, 7.0, 1.75), run(2, cups, 8.5, 1.8), run(3, cups, 8.5, 1.8), run(6, grams, 5.0, 480.0))))
        Laboratory(store, { Lab() }, { null }, { Boldness.BALANCED }, { now }).afterEdit("r")
        assertEquals("cups", store.all["r"]!!.current!!.id)

        val decided = apply(store.all["r"]!!, Decisions(knobs = listOf(KnobDecision("water", true, 1.6, 2.4, "It was a bit dry.")))).details
        assertEquals("Water may now go from 1.6 cups to 2.4 cups. It was a bit dry.", decided.labNotes.last().text)
        assertEquals(Triple("cups", 1.6, 2.4), decided.knob("water")!!.run { Triple(unit, min, max) })
        val dial = Notebook(decided, Pantry()).current!!.dials[1]
        assertEquals("the experiments", 1.6, dial.values.first(), 0.07)
        assertEquals("the experiments", 2.4, dial.values.last(), 0.07)
    }

    /** The recipe once said teaspoons and says shakes now. Nobody can convert the old limits, but Claude has seen the shakes. */
    @Test
    fun newLimitsReplaceThoseThatCannotBeConverted() {
        val soup = Kitchen.bread(Step.Text("Add 3[shakes] of pepper")).cooked("run1", 7.0)
            .withKnob("pepper") { it.copy(unit = "tsp", min = 0.5, max = 1.0, decidedBy = DecidedBy.CHEF) }
        fun limits(decisions: Decisions) = apply(soup, decisions).details.knob("pepper")!!.run { listOf(unit, min, max) }
        assertEquals(listOf("shakes", 2.0, 5.0), limits(Decisions(knobs = listOf(KnobDecision("pepper", tuning = true, min = 2.0, max = 5.0, why = "It was bland.")))))
        val objection = PlanReview(ok = false, limits = listOf(KnobLimit("pepper", 2.0, 4.0)), why = "Six shakes are too many.")
        assertEquals(listOf("shakes", 2.0, 4.0), limits(Decisions(planReview = listOf(objection))))
    }

    /** Claude may propose to measure in spoons what the recipe measures in shakes. As long as that is only an idea, the limits stay as they are. */
    @Test
    fun anIdeaInOtherUnitsDoesNotTouchTheLimits() {
        val limited = Kitchen.bread(Step.Text("Add 3[shakes] of pepper")).cooked("run1", 7.0)
            .withKnob("pepper") { it.copy(min = 2.0, max = 4.0, decidedBy = DecidedBy.CHEF) }.withKnob("water") { it.copy(min = 300.0, max = 400.0, decidedBy = DecidedBy.COOK) }
        val steps = listOf(
            Step.Text("Mix 500[g] spelt flour, 1.5[cups] water and 10[g] salt"), Step.Wait("Let the dough rise", 3600), Step.Text("Bake at 230[°C] for 40[min]"),
            Step.Text("Add 1[tsp] of pepper"), Step.Text("Brush it with 1[tbsp] oil"),
        )
        val wider = KnobDecision("salt", tuning = true, min = 8.0, max = 12.0, why = "It was bland.")
        val after = apply(limited, Decisions(knobs = listOf(wider), newVersion = listOf(VersionIdea("original", "With oil", steps, "You asked for it.")))).details
        assertEquals(2, after.versions.size)
        val names = limited.brain.knobs.map { it.id }
        assertEquals(limited.brain.knobs.filter { it.id != "salt" }, after.brain.knobs.filter { it.id in names && it.id != "salt" })
        assertEquals("a decision in the same answer counts", 8.0 to 12.0, after.knob("salt")!!.run { min to max })
        assertEquals("the oil is new", "tbsp", after.knob("oil")!!.unit)
    }

    @Test
    fun foodSafetyCannotBeTalkedAway() {
        val chicken = Kitchen.bread(Step.Text("Roast the chicken at 200[°C] for 50[min]")).cooked("run1", 7.0, "a bit dry")
        val time = RecipeText.amounts(chicken.current!!.steps).last()
        assertEquals("min", time.unit)
        val after = apply(chicken, Decisions(knobs = listOf(KnobDecision(time.knobId, true, 25.0, 60.0, "It was dry.")))).details
        val range = Knobs.range(after.knob(time.knobId)!!, time.value)
        assertTrue("$range", range.start >= 50.0 - 1e-9)
        val wish = apply(chicken, Decisions(nextTry = listOf(NextTry(mapOf(time.knobId to 20.0), "You asked for 20 minutes.")))).details
        assertTrue("not even on request", (wish.brain.next?.values?.last() ?: 50.0) >= 50.0)
    }

    @Test
    fun spoiledRunsDoNotCount() {
        val reading = RunReading("run1", trust = 0.0, why = "You forgot it in the oven.")
        val after = apply(bread, Decisions(runs = listOf(reading))).details
        assertEquals(0.0, after.trial("run1")!!.extra.trust, 0.0)
        val note = after.labNotes.single()
        assertTrue(note.text, note.text.endsWith("does not count. You forgot it in the oven."))
        val undone = DecisionRules.undo(after, note.id)
        assertEquals(1.0, undone.trial("run1")!!.extra.trust, 0.0)
        assertEquals("not again", 1.0, apply(undone, Decisions(runs = listOf(reading))).details.trial("run1")!!.extra.trust, 0.0)
        assertEquals("needs a reason", 1.0, apply(bread, Decisions(runs = listOf(reading.copy(why = "")))).details.trial("run1")!!.extra.trust, 0.0)
    }

    @Test
    fun aNewVersionKeepsWhatTheCookFixed() {
        val mine = bread.withKnob("salt") { it.copy(tuning = false, decidedBy = DecidedBy.COOK) }
        val good = listOf(
            Step.Text("Mix 500[g] flour and 350[g] water"), Step.Wait("Let it soak", 1200), Step.Text("Knead in 10[g] salt"),
            Step.Wait("Let the dough rise", 3600), Step.Text("Bake at 230[°C] for 40[min]"),
        )
        val after = apply(mine, Decisions(newVersion = listOf(VersionIdea("original", "Soak first", good, "You said it is hard to knead.")))).details
        val version = after.versions.last()
        assertEquals("Soak first", version.name)
        assertEquals("original", version.parentVersionId)
        assertEquals("the same water is still the same knob", listOf("flour", "water", "salt"), RecipeText.amounts(version.steps).map { it.knobId }.filter { it in setOf("flour", "water", "salt") })
        assertEquals("the recipe itself did not change", "original", after.current!!.id)
        assertTrue(DecisionRules.undo(after, after.labNotes.last().id).version(version.id)!!.archived)

        val saltier = good.map { if (it == good[2]) Step.Text("Knead in 14[g] salt") else it }
        assertEquals(1, apply(mine, Decisions(newVersion = listOf(VersionIdea("original", "x", saltier, "")))).details.versions.size)
        val same = mine.current!!.steps
        assertEquals("a copy is no idea", 1, apply(mine, Decisions(newVersion = listOf(VersionIdea("original", "x", same, "")))).details.versions.size)
    }

    @Test
    fun askedForIsPlanned() {
        val after = apply(bread, Decisions(nextTry = listOf(NextTry(mapOf("water" to 381.0), "You want to try 380 g.")))).details
        val next = after.brain.next!!
        assertEquals(PlanKind.REQUESTED, next.kind)
        assertEquals(listOf(500.0, 380.0, 10.0, 3600.0, 230.0, 40.0), next.values)
        assertNull(apply(bread, Decisions(nextTry = listOf(NextTry(mapOf("water" to -5.0), ""))).also { }).details.brain.next)
    }

    @Test
    fun priorKnowledgeIsLimitedAndTidy() {
        val once = apply(
            bread,
            Decisions(
                links = listOf(LinkDecision("moisture", "water", 9.0), LinkDecision("nonsense", "water", 1.0), LinkDecision("salt", "nothing", 1.0)),
                beliefs = listOf(BeliefDecision("water", 1.0, 5.0, "It was dry.", "run1"), BeliefDecision("nothing", 1.0, 1.0, "")),
            ),
        )
        assertEquals(2.0, once.details.brain.links.single().effect, 0.0)
        assertEquals(1.0, once.details.brain.beliefs.single().strength, 0.0)
        assertEquals(3, once.rejected.size)
        val twice = apply(once.details, Decisions(links = listOf(LinkDecision("moisture", "water", 1.0)), beliefs = listOf(BeliefDecision("water", -1.0, 0.5, "", "run1"))))
        assertEquals("a new opinion replaces the old one", 1.0, twice.details.brain.links.single().effect, 0.0)
        assertEquals(-1.0, twice.details.brain.beliefs.single().direction, 0.0)
    }

    @Test
    fun newScalesAndWeights() {
        val result = apply(
            bread,
            Decisions(
                newAxes = listOf(AxisDecision("Crust colour", "Too pale", "Too dark", "You mention the crust every time.")),
                runs = listOf(RunReading("run1", mapOf("crust_colour" to -1.0))),
                weights = listOf(WeightEstimate("za'atar", 90.0), WeightEstimate("lead", 5000.0), WeightEstimate("", 100.0), WeightEstimate("nothing")),
                message = "The crust could use some colour.",
            ),
        )
        assertEquals(listOf("crust_colour"), result.details.recipe.customAxes.map { it.id })
        assertEquals("a new scale can be used at once", -1.0, result.details.trial("run1")!!.axis("crust_colour")!!, 0.0)
        assertEquals(listOf("za'atar"), result.weights.map { it.ingredient })
        assertEquals("The crust could use some colour.", result.details.labNotes.last().text)
        val undone = DecisionRules.undo(result.details, result.details.labNotes.first().id)
        assertTrue(undone.recipe.customAxes.isEmpty())
        assertTrue("a removed scale does not come back", apply(undone, Decisions(newAxes = listOf(AxisDecision("crust colour", "a", "b", "")))).details.recipe.customAxes.isEmpty())
    }

    @Test
    fun aTimidReviewNarrowsTheRange() {
        val review = PlanReview(ok = false, limits = listOf(KnobLimit("water", 300.0, 380.0)), why = "More than that and the dough runs away.")
        val after = apply(bread, Decisions(planReview = listOf(review))).details
        assertEquals(380.0, after.knob("water")!!.max!!, 1e-9)
        assertTrue(after.knob("water")!!.tuning)
        assertNotNull((after.labNotes.single().change as LabChange.KnobChanged).before)
        assertEquals("an approved plan changes nothing", 0, apply(bread, Decisions(planReview = listOf(review.copy(ok = true)))).details.labNotes.size)
    }

    @Test
    fun aDecisionAndAnObjectionToTheDraftAreOneThing() {
        val decisions = Decisions(
            knobs = listOf(
                KnobDecision("water", tuning = true, min = 330.0, max = 420.0, why = "It was dry."),
                KnobDecision("salt", tuning = false, why = "You said it is perfect."),
                KnobDecision("bake_time", tuning = true, min = 35.0, max = 50.0, why = "The crust."),
            ),
            planReview = listOf(PlanReview(ok = false, limits = listOf(KnobLimit("water", 350.0, 380.0), KnobLimit("salt", 9.0, 11.0)), why = "Too much at once.")),
        )
        val after = apply(bread, decisions).details
        assertEquals(350.0..380.0, after.knob("water")!!.let { it.min!!..it.max!! })
        assertFalse(after.knob("salt")!!.tuning)
        assertEquals(
            listOf(
                "Water may now go from 350 g to 380 g. It was dry.",
                "No more changes to: salt. You said it is perfect.",
                "Bake time may now go from 35 min to 50 min. The crust.",
            ),
            after.labNotes.map { it.text },
        )
    }

    @Test
    fun undoingAnImprovementRestoresTheRecipe() {
        val version = bread.current!!
        val better = version.copy(steps = RecipeText.withValues(version.steps, listOf(500.0, 380.0, 10.0, 3600.0, 230.0, 40.0)), original = version.steps)
        val note = com.lioravrahami.souschef.core.model.LabNote(
            recipeId = "bread", by = DecidedBy.APP, text = "New best",
            change = LabChange.RecipeImproved(version.id, RecipeText.values(version.steps), RecipeText.values(better.steps)),
        )
        val improved = bread.copy(versions = listOf(better), labNotes = listOf(note))
        assertEquals(380.0, improved.now("water"), 0.0)
        assertEquals(350.0, DecisionRules.undo(improved, note.id).now("water"), 0.0)
        assertEquals("only once", DecisionRules.undo(improved, note.id), DecisionRules.undo(DecisionRules.undo(improved, note.id), note.id))
    }

    @Test
    fun undoingOneImprovementKeepsTheOther() {
        val first = RecipeText.values(bread.current!!.steps)
        val second = first.toMutableList().also { it[1] = 380.0 }
        val third = second.toMutableList().also { it[2] = 11.0 }
        fun note(id: String, before: List<Double>, after: List<Double>) = com.lioravrahami.souschef.core.model.LabNote(
            id = id, recipeId = "bread", by = DecidedBy.APP, text = "New best", change = LabChange.RecipeImproved("original", before, after),
        )
        val improved = bread.copy(
            versions = bread.versions.map { it.copy(steps = RecipeText.withValues(it.steps, third)) },
            labNotes = listOf(note("water", first, second), note("salt", second, third)),
        )
        val after = DecisionRules.undo(improved, "water")
        assertEquals(350.0, after.now("water"), 0.0)
        assertEquals("the salt had nothing to do with it", 11.0, after.now("salt"), 0.0)
        assertEquals(10.0, DecisionRules.undo(after, "salt").now("salt"), 0.0)
    }

    @Test
    fun nonsenseChangesNothingButIsRemembered() {
        val result = apply(bread, Decisions(knobs = listOf(KnobDecision("moon", true, why = "x"), KnobDecision("salt", false, why = " ")), runs = listOf(RunReading("nobody"))))
        assertEquals(3, result.rejected.size)
        assertEquals(bread.recipe.brain.knobs, result.details.brain.knobs)
        assertTrue(result.details.labNotes.isEmpty())
        assertFalse("the run was read nevertheless", result.details.needsReading)
    }
}
