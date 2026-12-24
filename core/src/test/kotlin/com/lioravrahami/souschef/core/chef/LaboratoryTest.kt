package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.json
import com.lioravrahami.souschef.core.chef.Kitchen.now
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.Brain
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Knob
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** The whole hybrid loop with a pretend database and a scripted AI, but the real optimizer. */
class LaboratoryTest {
    /** An AI that answers when the test says so. */
    private class SlowChef : ChefMessenger {
        val questions = mutableListOf<LlmRequest>()
        var answer: JsonObject? = null
        var problem: LlmException? = null
        override suspend fun ask(errand: Errand, request: LlmRequest): Asked {
            problem?.let { throw it }
            questions += request
            return Asked(watchUrl = "https://claude.ai/code/session_1")
        }
        override suspend fun collect(errand: Errand): JsonObject? { problem?.let { throw it }; return answer }
    }

    private var time = Kitchen.START + 50 * Kitchen.DAY
    private fun laboratory(store: LabStore, chef: ChefMessenger?) = Laboratory(store, { Lab() }, { chef }, { Boldness.BALANCED }, { time })

    private fun answer(vararg parts: String) = json("{" + parts.joinToString(",") + "}")

    @Test
    fun everythingWorksWithoutAnAi() = runTest {
        val store = MapStore(Kitchen.bread())
        val lab = laboratory(store, null)
        assertEquals("first the recipe as it is", PlanKind.BASELINE, lab.nextExperiment("bread")!!.kind)
        store.all["bread"] = store.all["bread"]!!.cooked("run1", 6.5, "dry", mapOf("moisture" to -1.0), TrialMode.BEST)
        val report = lab.afterRun("bread")
        assertEquals(PlanKind.EXPERIMENT, report.plan!!.kind)
        assertNull(report.thinking)
        assertNull(report.aiProblem)
        val plan = lab.nextExperiment("bread")!!
        assertEquals("the prepared plan is used as it is", store.all["bread"]!!.brain.next, plan)
        assertTrue(plan.values != RecipeText.values(store.all["bread"]!!.current!!.steps))
        assertTrue(plan.why.isNotBlank())
        assertNull(lab.nextExperiment("no such recipe"))
    }

    @Test
    fun oneQuestionPerCookingAndTheAnswerMayTakeItsTime() = runTest {
        val store = MapStore(Kitchen.bread().cooked("run1", 6.5, "a bit dry, salt is perfect", mode = TrialMode.BEST))
        val chef = SlowChef()
        val lab = laboratory(store, chef)
        val report = lab.afterRun("bread")
        assertNotNull("there is an experiment at once", report.plan)
        assertEquals("https://claude.ai/code/session_1", report.thinking!!.watchUrl)
        assertTrue(lab.collectAnswers())
        assertEquals(1, chef.questions.size)
        assertTrue("salt is perfect" in chef.questions[0].user)

        chef.answer = answer(
            """"runs":[{"run":"rrun1","scales":[{"scale":"moisture","value":-1}],"trust":1,"why":""}]""",
            """"knobs":[{"knob":"salt","tweak":false,"range":[],"why":"You said it is perfect."}]""",
            """"message":"More water next time."""",
        )
        assertFalse("nothing left to wait for", lab.collectAnswers())
        val after = store.all["bread"]!!
        assertFalse(after.knob("salt")!!.tuning)
        assertEquals(-1.0, after.trial("run1")!!.axis("moisture")!!, 0.0)
        assertFalse(after.needsReading)
        val salt = RecipeText.amounts(after.current!!.steps).first { it.knobId == "salt" }
        assertEquals("the new plan respects the decision", salt.value, after.brain.next!!.values[salt.index], 0.0)
        assertEquals(after.brain.next, lab.nextExperiment("bread"))

        lab.catchUp()
        assertEquals("no second question about the same thing", 1, chef.questions.size)
    }

    @Test
    fun claudesWordsAreUsedWhenThePlanStays() = runTest {
        val store = MapStore(Kitchen.bread().cooked("run1", 6.5, "", mapOf("moisture" to -1.0), TrialMode.BEST))
        val chef = SlowChef()
        val lab = laboratory(store, chef)
        val draft = lab.afterRun("bread").plan!!
        chef.answer = answer(""""plan_review":[{"ok":true,"limits":[],"why":"Let's see what more water does."}]""")
        lab.collectAnswers()
        val next = store.all["bread"]!!.brain.next!!
        if (next.values == draft.values) {
            assertEquals("Let's see what more water does.", next.why)
            assertTrue(next.checked)
        }
        assertEquals("a plan that was not changed by any decision stays", draft.values, next.values)
    }

    @Test
    fun aBetterRunBecomesTheRecipeUntilTheCookSaysNo() = runTest {
        val bread = Kitchen.bread().cooked("a", 6.0, mode = TrialMode.BEST).cooked("b", 9.0, "wow", emptyMap(), TrialMode.EXPLORE, "water" to 390.0)
            .cooked("c", 9.0, "again!", emptyMap(), TrialMode.EXPLORE, "water" to 390.0)
        val store = MapStore(bread)
        val lab = laboratory(store, null)
        val report = lab.afterRun("bread")
        assertTrue(report.newBestTrialId in setOf("b", "c"))
        val better = store.all["bread"]!!
        assertEquals(390.0, better.now("water"), 0.0)
        assertEquals("the first wording is kept", 350.0, RecipeText.amounts(better.current!!.original!!)[1].value, 0.0)
        val note = better.labNotes.single()
        assertTrue(note.text, "350 g → 390 g" in note.text)
        assertNull("only once", lab.afterRun("bread").newBestTrialId)

        lab.undo("bread", note.id)
        assertEquals(350.0, store.all["bread"]!!.now("water"), 0.0)
        assertEquals("the cook's no is final for this run", 350.0, store.all["bread"]!!.also { lab.afterRun("bread") }.now("water"), 0.0)
    }

    @Test
    fun whatTheCookChoosesByHandStandsUntilSomethingNewIsBetter() = runTest {
        fun RecipeDetails.wet(id: String, water: Double) = cooked(id, 9.0, "", emptyMap(), TrialMode.EXPLORE, "water" to water)
        val bread = Kitchen.bread().cooked("a", 6.0, mode = TrialMode.BEST).wet("b", 390.0).wet("c", 390.0)
        val now = RecipeText.values(bread.current!!.steps)
        val choice = LabNote(
            recipeId = "bread", trialId = "a", createdAt = Kitchen.START + 3 * Kitchen.DAY, by = DecidedBy.COOK,
            text = "You chose the first run.", change = LabChange.RecipeImproved("original", now, now),
        )
        val store = MapStore(bread.copy(labNotes = listOf(choice)))
        val lab = laboratory(store, null)
        assertNull(lab.afterEdit("bread").newBestTrialId)
        assertEquals("the cook's own amounts, although other runs had better scores", 350.0, store.all["bread"]!!.now("water"), 0.0)
        assertEquals("nothing is written down about it", listOf(choice), store.all["bread"]!!.labNotes)

        store.all["bread"] = store.all["bread"]!!.wet("d", 400.0).wet("e", 400.0)
        assertTrue(lab.afterRun("bread").newBestTrialId in setOf("d", "e"))
        assertEquals(400.0, store.all["bread"]!!.now("water"), 0.0)
    }

    /** 390 g of water were better, twice. */
    private fun betterWithMoreWater() = Kitchen.bread().cooked("a", 6.0, mode = TrialMode.BEST)
        .cooked("b", 9.0, "", emptyMap(), TrialMode.EXPLORE, "water" to 390.0).cooked("c", 9.0, "", emptyMap(), TrialMode.EXPLORE, "water" to 390.0)

    private fun day(n: Int) = Kitchen.START + n * Kitchen.DAY

    /** Another run with the same water was known by then. A plain dinner a day later must not bring the water back through it. */
    @Test
    fun whatTheCookTookBackDoesNotComeBackThroughAnotherRun() = runTest {
        val store = MapStore(betterWithMoreWater())
        val lab = laboratory(store, null)
        time = day(3) + 1
        lab.afterRun("bread")
        assertEquals(390.0, store.all["bread"]!!.now("water"), 0.0)
        store.all["bread"] = store.all["bread"]!!.cooked("d", 8.8, "", emptyMap(), TrialMode.EXPLORE, "salt" to 11.0)
        time = day(4) + 1
        lab.afterRun("bread")

        time = day(5)
        lab.undo("bread", store.all["bread"]!!.labNotes.first { it.change is LabChange.RecipeImproved }.id)
        assertEquals("taken back on day 5", 350.0, store.all["bread"]!!.now("water"), 0.0)
        val dinner = store.all["bread"]!!.cooked("e", 7.0, mode = TrialMode.BEST).trial("e")!!.copy(createdAt = day(6), finishedAt = day(6))
        store.all["bread"] = store.all["bread"]!!.let { it.copy(trials = it.trials + dinner) }
        time = day(6) + 1
        lab.afterRun("bread")
        assertEquals("day 6", 350.0, store.all["bread"]!!.now("water"), 0.0)

        fun later(id: String, n: Int) = store.all["bread"]!!.cooked(id, 9.5, "", emptyMap(), TrialMode.EXPLORE, "water" to 400.0).trial(id)!!.copy(createdAt = day(n), finishedAt = day(n))
        store.all["bread"] = store.all["bread"]!!.let { it.copy(trials = it.trials + later("f", 7) + later("g", 8)) }
        time = day(8) + 1
        lab.afterRun("bread")
        assertEquals("dinners after that day are new evidence", 400.0, store.all["bread"]!!.now("water"), 0.0)
    }

    /** The cook has had enough of the 390 g. Another good dinner with them does not make them the recipe, whatever else was in it. */
    @Test
    fun whatWasTakenBackOnlyReturnsByHand() = runTest {
        val store = MapStore(betterWithMoreWater())
        val lab = laboratory(store, null)
        suspend fun dinner(id: String, n: Int, score: Double, vararg changes: Pair<String, Double>) {
            val run = store.all["bread"]!!.cooked(id, score, "", emptyMap(), TrialMode.EXPLORE, *changes).trial(id)!!.copy(createdAt = day(n), finishedAt = day(n))
            store.update("bread") { it.copy(trials = it.trials + run) }
            time = day(n) + 1
            lab.afterRun("bread")
        }
        fun today() = store.all["bread"]!!.run { now("water") to now("salt") }
        time = day(3) + 1
        lab.afterRun("bread")
        val note = store.all["bread"]!!.labNotes.single()
        time = day(5)
        lab.undo("bread", note.id)
        dinner("e", 6, 8.0, "water" to 390.0)
        dinner("f", 7, 9.5, "water" to 390.0, "salt" to 12.0)
        assertEquals(350.0 to 10.0, today())

        val change = note.change as LabChange.RecipeImproved
        store.update("bread") { d ->
            val chosen = d.current!!.let { it.copy(steps = RecipeText.withValues(it.steps, change.after)) }
            d.copy(versions = listOf(chosen), labNotes = d.labNotes + note.copy(id = "by hand", createdAt = day(8), by = DecidedBy.COOK))
        }
        dinner("g", 9, 9.5, "water" to 390.0, "salt" to 12.0)
        assertEquals("the cook has thought better of it, so more salt is all that is new", 390.0 to 12.0, today())
    }

    /** A version is more than its numbers. If the cook goes back to the old one, no other numbers make the new one the recipe again. */
    @Test
    fun aVersionThatWasTakenBackOnlyReturnsByHand() = runTest {
        val overnight = RecipeVersion("v2", "bread", "Overnight", Kitchen.bread().current!!.steps + Step.Text("Bake it in a pot"), parentVersionId = "original", createdAt = day(0) + 1)
        val before = Kitchen.bread().cooked("a", 5.0, mode = TrialMode.BEST).cooked("b", 5.5, mode = TrialMode.BEST)
        val (recipe, versions) = Knobs.sync(before.recipe, before.versions + overnight)
        val store = MapStore(before.copy(recipe = recipe, versions = versions))
        val lab = laboratory(store, null)
        suspend fun dinner(id: String, n: Int, water: Double) {
            val values = RecipeText.values(store.all["bread"]!!.version("v2")!!.steps).toMutableList().also { it[1] = water }
            store.update("bread") { it.copy(trials = it.trials + Trial(id, "bread", "v2", values, TrialStatus.DONE, TrialMode.EXPLORE, day(n), day(n), 9.5)) }
            time = day(n) + 1
            lab.afterRun("bread")
        }
        dinner("c", 3, 350.0)
        dinner("d", 4, 350.0)
        assertEquals("Overnight", store.all["bread"]!!.current!!.name)
        time = day(5)
        lab.undo("bread", store.all["bread"]!!.labNotes.last { it.change is LabChange.RecipeImproved }.id)
        assertEquals("Original", store.all["bread"]!!.current!!.name)
        dinner("e", 6, 350.0)
        dinner("f", 7, 365.0)
        assertEquals("Original", store.all["bread"]!!.current!!.name)
    }

    /** Looking for the best run takes a moment, and the cook does not wait for it. */
    @Test
    fun numbersWrittenWhileTheBestRunIsLookedForStand() = runTest {
        val inner = MapStore(betterWithMoreWater())
        val store = object : LabStore by inner {
            private var isFirst = true
            override suspend fun details(recipeId: String): RecipeDetails? {
                val seen = inner.details(recipeId)
                if (isFirst) inner.update(recipeId) { it.written(water = 360.0) }
                isFirst = false
                return seen
            }
        }
        laboratory(store, null).afterRun("bread")
        assertEquals(inner.all["bread"]!!.labNotes.map { it.text }.toString(), 360.0, inner.all["bread"]!!.now("water"), 0.0)
    }

    /** The cook saves other numbers in the editor. */
    private fun RecipeDetails.written(water: Double): RecipeDetails {
        val version = current!!
        val before = RecipeText.values(version.steps)
        val after = before.toMutableList().also { it[1] = water }
        val note = LabNote("by hand", "bread", null, time, DecidedBy.COOK, "You changed the water.", LabChange.RecipeImproved(version.id, before, after))
        return copy(versions = listOf(version.copy(steps = RecipeText.withValues(version.steps, after), original = version.steps)), labNotes = labNotes + note)
    }

    /** Something harmless may change meanwhile, too. That is no reason to miss the best run. */
    @Test
    fun theBestRunIsFoundAlthoughTheRecipeChangesMeanwhile() = runTest {
        val inner = MapStore(betterWithMoreWater())
        val store = object : LabStore by inner {
            private var isFirst = true
            override suspend fun details(recipeId: String): RecipeDetails? {
                val seen = inner.details(recipeId)
                if (isFirst) inner.update(recipeId) { d -> d.withKnob("rise_time") { it.copy(tuning = false) } }
                isFirst = false
                return seen
            }
        }
        assertTrue(laboratory(store, null).afterRun("bread").newBestTrialId in setOf("b", "c"))
        assertEquals(390.0, inner.all["bread"]!!.now("water"), 0.0)
        assertFalse(inner.all["bread"]!!.knob("rise_time")!!.tuning)
    }

    private fun RecipeDetails.withKnob(id: String, change: (Knob) -> Knob) =
        copy(recipe = recipe.copy(brain = brain.copy(knobs = brain.knobs.map { if (it.id == id) change(it) else it })))

    /** The cook has written the recipe anew. That another version was better than the old one is no news to them. */
    @Test
    fun aRecipeWrittenByHandIsNotReplacedByWhatWasKnownBefore() = runTest {
        val old = betterWithMoreWater()
        val other = old.current!!.copy(id = "other", name = "Other", createdAt = Kitchen.START - 1)
        val steps = old.current!!.steps.dropLast(1) + Step.Text("Bake at 250[°C] for 60[min] with steam")
        val new = RecipeVersion("new", "bread", "By hand", steps, "original", createdAt = time)
        val (recipe, versions) = Knobs.sync(old.recipe.copy(currentVersionId = "new"), listOf(other, old.current!!.copy(archived = true), new))
        val rewritten = RecipeDetails(recipe, versions, old.trials.map { it.copy(versionId = "other") })
        fun after(brain: Brain) = MapStore(rewritten.copy(recipe = recipe.copy(brain = brain)))

        val told = after(recipe.brain.copy(rewritten = mapOf("original" to "new")))
        assertNull(laboratory(told, null).afterEdit("bread").newBestTrialId)
        assertEquals("new", told.all["bread"]!!.current!!.id)
        val fromTheFirstApp = after(recipe.brain)
        laboratory(fromTheFirstApp, null).afterEdit("bread")
        assertEquals("the first app always cooked the best run of all versions", "other", fromTheFirstApp.all["bread"]!!.current!!.id)
    }

    // ---------------------------------------------------------------- closed too early

    /** Rated and stored, but then the app was closed. What it does at every start has to be enough, with no AI at all. */
    @Test
    fun aMissedRoundIsMadeUpFor() = runTest {
        val trashed = betterWithMoreWater().let { d -> d.copy(recipe = d.recipe.copy(id = "trash", deletedAt = 1), versions = d.versions.map { it.copy(recipeId = "trash") }) }
        val store = MapStore(betterWithMoreWater(), trashed)
        val lab = laboratory(store, null)
        lab.catchUp()
        val after = store.all["bread"]!!
        assertEquals(390.0, after.now("water"), 0.0)
        assertNotNull(lab.prepared(after))
        assertEquals("nothing in the trash is thought about", 350.0, store.all["trash"]!!.now("water"), 0.0)

        lab.catchUp()
        assertSame("there is nothing left to do", after, store.all["bread"])
    }

    @Test
    fun aMissedRoundIsMadeUpForAlsoWhileAWishIsWaiting() = runTest {
        val store = MapStore(Kitchen.bread().cooked("a", 6.0, "next time with less salt please", mode = TrialMode.BEST))
        val lab = laboratory(store, null)
        store.update("bread") { DecisionRules.apply(it, Decisions(nextTry = listOf(NextTry(mapOf("salt" to 8.0), "You asked for it."))), setOf("a"), time).details }
        lab.afterRun("bread")
        // Two more dinners by the recipe, with a bit more water, and nobody has looked at them.
        fun RecipeDetails.dinner(id: String) = cooked(id, 9.0, "", emptyMap(), TrialMode.BEST, "water" to 390.0)
        store.update("bread") { it.dinner("b").dinner("c") }
        lab.catchUp()
        assertEquals(390.0, store.all["bread"]!!.now("water"), 0.0)
        assertEquals("the wish still waits", PlanKind.REQUESTED, lab.nextExperiment("bread")!!.kind)
    }

    /** Pages watch the recipe, and every write wakes them up: a plan that is stored again and again would never let them rest. */
    @Test
    fun aPlanIsWorkedOutAndStoredOnce() = runTest {
        val store = MapStore(betterWithMoreWater())
        val lab = laboratory(store, null)
        val plan = lab.nextExperiment("bread")!!
        val settled = store.all["bread"]
        time += Kitchen.DAY
        assertEquals(plan, lab.nextExperiment("bread"))
        assertEquals(plan, lab.afterEdit("bread").plan)
        assertEquals("not even with a newer date", settled, store.all["bread"])
    }

    @Test
    fun aWishThatArrivesWhileAnExperimentIsWorkedOutIsKept() = runTest {
        val inner = MapStore(Kitchen.bread().cooked("a", 6.0, mode = TrialMode.BEST))
        val wish = ExperimentPlan("original", RecipeText.values(Kitchen.bread().current!!.steps), "You asked for it.", PlanKind.REQUESTED, madeAt = time)
        val store = object : LabStore by inner {
            override suspend fun update(recipeId: String, change: (RecipeDetails) -> RecipeDetails) = inner.update(recipeId, change).also {
                // Claude answers right after the optimizer has begun.
                if (inner.all["bread"]!!.brain.next == null) inner.update("bread") { d -> d.copy(recipe = d.recipe.copy(brain = d.brain.copy(next = wish))) }
            }
        }
        laboratory(store, null).nextExperiment("bread")
        assertEquals(PlanKind.REQUESTED, inner.all["bread"]!!.brain.next!!.kind)
    }

    /** Dinner does not wait for the optimizer. */
    @Test
    fun whenTheOptimizerFailsTheRecipeCanStillBeCooked() = runTest {
        val store = MapStore(betterWithMoreWater())
        val trouble = mutableListOf<Exception>()
        val lab = Laboratory(store, { error("out of order") }, { null }, { Boldness.BALANCED }, { time }, onTrouble = { trouble += it })
        val plan = lab.nextExperiment("bread")!!
        assertEquals(PlanKind.NOTHING_TO_TRY, plan.kind)
        assertEquals("the recipe as it is", RecipeText.values(store.all["bread"]!!.current!!.steps), plan.values)
        assertTrue("somebody hears of it", trouble.isNotEmpty() && trouble.all { it.message == "out of order" })
        lab.afterRun("bread")
        lab.catchUp()
    }

    /** Today's recipe may have been put away by an earlier version of the app. It is cooked nevertheless, so it has experiments. */
    @Test
    fun todaysRecipeCanBeCookedEvenIfItWasPutAway() = runTest {
        val other = Kitchen.bread().current!!.copy(id = "plain", name = "Without salt", steps = listOf(Step.Text("Mix 500[g] flour and 350[g] water"), Step.Text("Bake at 230[°C] for 40[min]")), createdAt = Kitchen.START + 1)
        val (recipe, versions) = Knobs.sync(Kitchen.bread().recipe, Kitchen.bread().versions + other)
        val bread = Kitchen.bread().cooked("a", 7.0, mode = TrialMode.BEST).copy(recipe = recipe, versions = versions.map { it.copy(archived = it.id == "original") })
        val store = object : LabStore by MapStore(bread) {
            var now = bread
            override suspend fun details(recipeId: String) = now
            override suspend fun update(recipeId: String, change: (RecipeDetails) -> RecipeDetails) = change(now).also { now = it }
        }
        val lab = laboratory(store, null)
        val plan = lab.nextExperiment("bread")!!
        assertTrue(plan.kind != PlanKind.NOTHING_TO_TRY)
        assertEquals("the plan fits", plan, lab.prepared(store.now))
        Lab().insight(store.now)
    }

    @Test
    fun aScreenOnlySeesAPlanThatFits() = runTest {
        val store = MapStore(Kitchen.bread().cooked("run1", 6.5, mode = TrialMode.BEST))
        val lab = laboratory(store, null)
        assertNull("nothing prepared yet", lab.prepared(store.all["bread"]!!))
        val plan = lab.afterRun("bread").plan
        assertEquals(plan, lab.prepared(store.all["bread"]!!))
        assertNull("made for a recipe with one run", lab.prepared(store.all["bread"]!!.cooked("run2", 7.0)))
    }

    @Test
    fun aWishComesFirstUntilItIsCooked() = runTest {
        val store = MapStore(Kitchen.bread().cooked("run1", 7.0, "next time 400 g of water please", mode = TrialMode.BEST))
        val chef = SlowChef()
        val lab = laboratory(store, chef)
        lab.afterRun("bread")
        chef.answer = answer(""""next_try":[{"values":[{"knob":"water","value":400}],"why":"You asked for it."}]""")
        lab.collectAnswers()
        val wish = lab.nextExperiment("bread")!!
        assertEquals(PlanKind.REQUESTED, wish.kind)
        assertEquals(400.0, wish.values[1], 0.0)
        assertEquals("changing something else does not forget it", wish, lab.afterEdit("bread").plan)

        val version = store.all["bread"]!!.current!!
        store.all["bread"] = store.all["bread"]!!.let {
            it.copy(trials = it.trials + Trial("run2", "bread", version.id, wish.values, TrialStatus.DONE, TrialMode.EXPLORE, wish.madeAt + 10, wish.madeAt + 20, 7.5))
        }
        time += Kitchen.DAY
        assertEquals(PlanKind.EXPERIMENT, lab.afterRun("bread").plan!!.kind)
    }

    @Test
    fun troubleWithTheAiIsReportedAndMadeUpForLater() = runTest {
        val store = MapStore(Kitchen.bread().cooked("run1", 7.0, "fine"))
        val chef = SlowChef().apply { problem = LlmException("offline", LlmException.Kind.OFFLINE) }
        val lab = laboratory(store, chef)
        val report = lab.afterRun("bread")
        assertEquals(LlmException.Kind.OFFLINE, report.aiProblem!!.kind)
        assertNotNull(report.plan)
        assertTrue(store.open.isEmpty())
        chef.problem = null
        lab.catchUp()
        assertEquals("asked again as soon as possible", 1, chef.questions.size)
        assertEquals(1, store.open.size)

        time += Laboratory.GIVE_UP_MS + 1
        assertFalse("a lost question is given up", lab.collectAnswers())
        lab.catchUp()
        assertEquals("and asked anew", 2, chef.questions.size)
    }

    @Test
    fun aFullCookbookIsReadAFewRecipesAtATime() = runTest {
        val breads = (1..5).map { n ->
            Kitchen.bread().cooked("run1", 7.0, "fine").let { d ->
                d.copy(recipe = d.recipe.copy(id = "bread$n"), versions = d.versions.map { it.copy(recipeId = "bread$n") }, trials = d.trials.map { it.copy(id = "run$n", recipeId = "bread$n") })
            }
        }
        val store = MapStore(*breads.toTypedArray())
        val chef = SlowChef()
        val lab = laboratory(store, chef)
        lab.catchUp()
        assertEquals("the cook's plan is not used up at once", Laboratory.AT_ONCE, chef.questions.size)
        lab.catchUp()
        assertEquals("nothing new while these are open", Laboratory.AT_ONCE, chef.questions.size)
        chef.answer = answer("")
        lab.collectAnswers()
        chef.answer = null
        lab.catchUp()
        assertEquals("the others get their turn", 5, chef.questions.size)
    }

    @Test
    fun anUnreadableAnswerIsNotAskedForForever() = runTest {
        val store = MapStore(Kitchen.bread().cooked("run1", 7.0, "fine"))
        val chef = SlowChef().apply { answer = json("""{"hello":"world"}""") }
        val lab = laboratory(store, chef)
        lab.afterRun("bread")
        lab.collectAnswers()
        assertFalse(store.all["bread"]!!.needsReading)
        lab.catchUp()
        assertEquals(1, chef.questions.size)
    }

    @Test
    fun theCookMayEditWhileClaudeIsThinking() = runTest {
        val store = MapStore(Kitchen.bread().cooked("run1", 7.0, "fine"))
        val chef = SlowChef()
        val lab = laboratory(store, chef)
        lab.afterRun("bread")
        // Meanwhile the cook fixes the salt by hand and rates another run.
        store.update("bread") { d ->
            d.cooked("run2", 8.0, "better").let {
                it.copy(recipe = it.recipe.copy(brain = it.brain.copy(knobs = it.brain.knobs.map { k ->
                    if (k.id == "salt") k.copy(tuning = true, decidedBy = com.lioravrahami.souschef.core.model.DecidedBy.COOK) else k
                })))
            }
        }
        chef.answer = answer(""""knobs":[{"knob":"salt","tweak":false,"range":[],"why":"x"},{"knob":"flour","tweak":false,"range":[],"why":"y"}]""")
        lab.collectAnswers()
        val after = store.all["bread"]!!
        assertTrue("the cook was faster", after.knob("salt")!!.tuning)
        assertFalse(after.knob("flour")!!.tuning)
        assertNull("the new run is still unread", after.trial("run2")!!.extra.readAt)
        assertEquals(2, after.trials.size)
    }

    @Test
    fun helloAndImport() = runTest {
        val chef = SlowChef().apply { answer = json("""{"message":"Hello cook!"}""") }
        val watch = mutableListOf<String?>()
        assertEquals("Hello cook!", laboratory(MapStore(), chef).sayHello { watch += it })
        assertEquals("told where to watch, once", listOf<String?>("https://claude.ai/code/session_1"), watch)
        chef.answer = json("""{"name":"Tea","steps":[{"kind":"do","text":"Boil 250[ml] water","seconds":0},{"kind":"wait","text":"Steep","seconds":180}],"notes":""}""")
        val tea = laboratory(MapStore(), chef).importRecipe("Boil water, steep 3 min")
        assertEquals("Tea", tea.name)
        assertEquals(2, tea.steps.size)
        val kind = try { laboratory(MapStore(), null).sayHello(); null } catch (e: LlmException) { e.kind }
        assertEquals(LlmException.Kind.NOT_CONNECTED, kind)
    }
}
