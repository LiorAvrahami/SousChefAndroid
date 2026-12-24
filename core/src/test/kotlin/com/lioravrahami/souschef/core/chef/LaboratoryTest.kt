package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.json
import com.lioravrahami.souschef.core.chef.Kitchen.now
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.recipe.RecipeText
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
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
