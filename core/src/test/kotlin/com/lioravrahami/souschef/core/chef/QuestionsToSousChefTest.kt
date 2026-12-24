package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.fixed
import com.lioravrahami.souschef.core.chef.Kitchen.json
import com.lioravrahami.souschef.core.chef.Kitchen.now
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.optimizer.Lab
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every question is a run on the cook's own Claude plan, which is precious. So one rated meal is one question, whatever happens; and when no answer comes, the app
 * tries a little longer, but not for ever.
 */
class QuestionsToSousChefTest {
    private var time = Kitchen.START + 50 * Kitchen.DAY

    /** Takes every question unless there is a [problem], and has the [answer] ready when somebody looks for one. */
    private class Chef(
        var answer: JsonObject? = null,
        var problem: (Errand) -> LlmException? = { null },
        /** What gets in the way of looking for an answer. */
        var trouble: LlmException? = null,
    ) : ChefMessenger {
        val asked = mutableListOf<Errand>()

        override suspend fun ask(errand: Errand, request: LlmRequest): Asked {
            asked += errand
            problem(errand)?.let { throw it }
            return Asked(watchUrl = "https://claude.ai/code/session_${asked.size}")
        }

        override suspend fun collect(errand: Errand): JsonObject? {
            trouble?.let { throw it }
            return answer
        }
    }

    private val silent = mutableListOf<Errand>()

    private fun laboratory(store: LabStore, chef: () -> ChefMessenger?) =
        Laboratory(store, { Lab() }, chef, { Boldness.BALANCED }, { time }, onSilence = { silent += it })

    /** Cooked once and commented. Nothing may be tweaked unless it [hasExperiments], so that no time is spent on planning them. */
    private fun bread(id: String = "bread", comment: String = "too dry", hasExperiments: Boolean = false) = Kitchen.bread().cooked("run-$id", 7.0, comment).let { d ->
        val knobs = d.brain.knobs.map { it.copy(tuning = hasExperiments) }
        d.copy(
            recipe = d.recipe.copy(id = id, brain = d.brain.copy(knobs = knobs)),
            versions = d.versions.map { it.copy(recipeId = id) }, trials = d.trials.map { it.copy(recipeId = id) },
        )
    }

    private fun hours(count: Int) = count * 3_600_000L

    /** The app looks after its questions every hour. */
    private suspend fun Laboratory.liveThrough(hours: Int) = repeat(hours) {
        time += hours(1)
        catchUp()
    }

    // ---------------------------------------------------------------- one meal, one question

    @Test
    fun whateverTheCookSwitchesWhileClaudeThinksCostsNothing() = runTest {
        val store = MapStore(bread(hasExperiments = true))
        val chef = Chef()
        val lab = laboratory(store) { chef }
        val question = lab.afterRun("bread").thinking!!
        store.all["bread"]!!.brain.knobs.filter { it.tuning }.take(4).forEach { knob ->
            store.update("bread") { it.fixed(knob.id) }
            assertEquals("the same question is still on its way", question.id, lab.afterEdit("bread").thinking!!.id)
        }
        assertEquals(1, chef.asked.size)

        chef.answer = json("""{"knobs":[{"knob":"water","tweak":true,"range":[330,500],"why":"It was dry."}],"message":"More water."}""")
        assertFalse(lab.collectAnswers())
        val after = store.all["bread"]!!
        assertFalse("the answer is checked against what the cook has decided meanwhile", after.knob("water")!!.tuning)
        assertNotNull(after.trial("run-bread")!!.extra.readAt)
    }

    @Test
    fun deletingAMealWhileClaudeThinksCostsNothing() = runTest {
        val store = MapStore(bread().cooked("run2", 8.0, "better"))
        val chef = Chef()
        val lab = laboratory(store) { chef }
        val question = lab.afterRun("bread").thinking!!
        store.update("bread") { d -> d.copy(trials = d.trials.filter { it.id != "run2" }) }
        assertEquals("the question is about what is left as well", question.id, lab.afterRun("bread").thinking!!.id)
        store.update("bread") { it.copy(trials = emptyList()) }
        lab.afterRun("bread")
        assertEquals(1, chef.asked.size)
    }

    @Test
    fun theStartingAppAndItsBackgroundJobAskOnce() = runTest {
        val map = MapStore(bread())
        val store = object : LabStore by map {
            // Reading a cookbook takes a moment.
            override suspend fun unread(): List<String> {
                delay(50)
                return map.unread()
            }
        }
        val chef = Chef()
        val lab = laboratory(store) { chef }
        coroutineScope {
            repeat(3) { launch { lab.catchUp() } }
            launch { lab.afterRun("bread") }
        }
        assertEquals(1, chef.asked.size)
    }

    @Test
    fun aNewMealOrOtherWordsAreANewQuestion() = runTest {
        val store = MapStore(bread())
        val chef = Chef()
        val lab = laboratory(store) { chef }
        lab.afterRun("bread")
        store.update("bread") { it.cooked("run2", 8.0, "better") }
        lab.afterRun("bread")
        assertEquals("both comments in one question", listOf("run-bread", "run2"), chef.asked.last().trialIds)
        assertEquals("the newer question takes the place of the older one", listOf(chef.asked.last().id), store.open.map { it.id })

        store.update("bread") { d -> d.copy(trials = d.trials.map { if (it.id == "run2") it.copy(notes = "better, but too salty") else it }) }
        lab.afterRun("bread")
        store.update("bread") { d -> d.copy(trials = d.trials.map { it.copy(overallScore = 7.5) }) }
        lab.afterRun("bread")
        assertEquals("a corrected comment is read, a corrected score is not worth a question", 3, chef.asked.size)
    }

    @Test
    fun goingBackToAKnownVersionIsNothingNew() = runTest {
        val first = bread()
        val second = first.current!!.copy(id = "second", name = "Overnight", steps = first.current!!.steps.dropLast(1), createdAt = Kitchen.START + 1)
        val store = MapStore(first.copy(recipe = first.recipe.copy(currentVersionId = "original"), versions = first.versions + second))
        val chef = Chef(answer = json("""{"message":""}"""))
        val lab = laboratory(store) { chef }
        lab.afterRun("bread")
        lab.collectAnswers()
        repeat(4) { i ->
            store.update("bread") { it.copy(recipe = it.recipe.copy(currentVersionId = if (i % 2 == 0) "second" else "original")) }
            lab.afterEdit("bread")
        }
        assertEquals("both versions were in the question", 1, chef.asked.size)

        store.update("bread") { d -> d.copy(versions = d.versions.map { if (it.id == "original") it.copy(steps = it.steps + Step.Text("Let it cool")) else it }) }
        lab.afterEdit("bread")
        assertEquals("other steps are new", 2, chef.asked.size)
    }

    @Test
    fun anIdeaOfItsOwnIsNothingNewForSousChef() = runTest {
        val store = MapStore(bread())
        val chef = Chef(
            answer = json(
                """{"new_version":[{"based_on":"voriginal","name":"Soak first","why":"Easier to knead.","steps":[
                {"kind":"do","text":"Mix 500[g] flour and 350[g] water","seconds":0},{"kind":"do","text":"Knead in 10[g] salt","seconds":0},
                {"kind":"wait","text":"Let the dough rise","seconds":3600},{"kind":"do","text":"Bake at 230[°C] for 40[min]","seconds":0}]}]}""",
            ),
        )
        val lab = laboratory(store) { chef }
        lab.afterRun("bread")
        lab.collectAnswers()
        val idea = store.all["bread"]!!.versions.last()
        assertEquals("Soak first", idea.name)
        store.update("bread") { it.copy(recipe = it.recipe.copy(currentVersionId = idea.id)) }
        assertFalse(store.all["bread"]!!.needsReading)
    }

    @Test
    fun threeQuestionsAreOutAtMost() = runTest {
        val store = MapStore(*(1..5).map { bread("bread$it") }.toTypedArray())
        val chef = Chef()
        val lab = laboratory(store) { chef }
        val reports = (1..5).map { lab.afterRun("bread$it") }
        assertEquals("also when all of them are rated in a row", Laboratory.AT_ONCE, chef.asked.size)
        assertEquals(listOf(true, true, true, false, false), reports.map { it.thinking != null })
        assertTrue("that is no problem to tell the cook about", reports.all { it.aiProblem == null })

        val refused = lab.thinkAgain("bread5").aiProblem!!
        assertTrue(refused.message!!, "Ask again in a few minutes" in refused.message!!)
        assertNull("a recipe may take its own place", lab.thinkAgain("bread1").aiProblem)
        assertEquals(Laboratory.AT_ONCE, store.open.size)

        chef.answer = json("""{"message":"Hi"}""")
        lab.collectAnswers()
        chef.answer = null
        lab.catchUp()
        assertEquals("the others get their turn", setOf("bread4", "bread5"), store.open.mapTo(HashSet()) { it.recipeId })
    }

    // ---------------------------------------------------------------- no answer

    @Test
    fun aLostAnswerIsAskedForTwiceMoreAndThenTheAppStops() = runTest {
        val store = MapStore(bread())
        val chef = Chef()
        val lab = laboratory(store) { chef }
        lab.afterRun("bread")
        val start = time
        lab.liveThrough(hours = 10 * 24)
        val waits = chef.asked.map { (it.sentAt - start) / hours(1) }
        assertEquals("first after more than three hours, then after a day", listOf(0L, 4L, 28L), waits)
        assertEquals(listOf(1, 2, 3), chef.asked.map { it.tries })
        assertEquals("somebody hears about each of them", 3, silent.size)

        val recipe = store.all["bread"]!!
        assertFalse("the app has stopped asking", recipe.needsReading)
        assertNull("but nobody claims that the comment was read", recipe.trial("run-bread")!!.extra.readAt)
        assertFalse(lab.isWaiting())
        val last = store.open.single()
        assertEquals(ErrandState.OVERDUE, last.state)
        assertEquals("the cook can see what became of it", "https://claude.ai/code/session_3", last.watchUrl)
        assertNull("a switch of the cook does not start it again", lab.afterEdit("bread").thinking)
        assertEquals(3, chef.asked.size)
    }

    @Test
    fun aNewMealThinkingAgainOrATestCallStartAfresh() = runTest {
        suspend fun afterGivingUp(wayOut: suspend Laboratory.(MapStore) -> Unit): Pair<Errand, Int> {
            val store = MapStore(bread())
            val chef = Chef()
            val lab = laboratory(store) { chef }
            lab.afterRun("bread")
            lab.liveThrough(hours = 48)
            assertEquals(3, chef.asked.size)
            lab.wayOut(store)
            assertEquals("the old question is gone", listOf(chef.asked[3].id), store.open.map { it.id })
            val fourth = chef.asked[3]
            lab.liveThrough(hours = 48)
            return fourth to chef.asked.size
        }
        val afterMeal = afterGivingUp { store ->
            store.update("bread") { it.cooked("run2", 8.0, "better") }
            afterRun("bread")
        }
        assertEquals("the forgotten comment goes along", listOf("run-bread", "run2"), afterMeal.first.trialIds)
        listOf(afterMeal, afterGivingUp { thinkAgain("bread") }, afterGivingUp { catchUp(afresh = true) }).forEach { (question, all) ->
            assertEquals(1, question.tries)
            assertEquals("and three questions once more", 6, all)
        }
    }

    /** The run was deleted, or the whole recipe thrown away. */
    @Test
    fun whatNobodyNeedsAnyMoreIsNotAskedAgain() = runTest {
        listOf<(RecipeDetails) -> RecipeDetails>(
            { it.copy(trials = emptyList(), recipe = it.recipe.copy(brain = it.brain.copy(studied = it.stepsFingerprint()))) },
            { it.copy(recipe = it.recipe.copy(deletedAt = time)) },
        ).forEach { change ->
            val store = MapStore(bread())
            val chef = Chef()
            val lab = laboratory(store) { chef }
            lab.afterRun("bread")
            lab.liveThrough(hours = 3)
            store.update("bread", change)
            lab.liveThrough(hours = 48)
            assertEquals(1, chef.asked.size)
            assertTrue("there is nothing to be sorry about", store.open.isEmpty())
            assertFalse(lab.isWaiting())
        }
    }

    @Test
    fun aLateAnswerIsWelcome() = runTest {
        val store = MapStore(bread())
        val chef = Chef()
        val lab = laboratory(store) { chef }
        lab.afterRun("bread")
        lab.liveThrough(hours = 48)
        // The run has waited for a permission, and the cook has found it at last.
        chef.answer = json("""{"message":"More water next time."}""")
        assertFalse("polling goes easy on lost questions", lab.collectAnswers().also { assertNull(store.all["bread"]!!.trial("run-bread")!!.extra.readAt) })
        lab.collectAnswers(alsoLate = true)
        val recipe = store.all["bread"]!!
        assertNotNull(recipe.trial("run-bread")!!.extra.readAt)
        assertEquals("More water next time.", recipe.labNotes.last().text)
        assertNull(recipe.brain.setAside)
        assertTrue(store.open.isEmpty())
        assertEquals(3, chef.asked.size)
    }

    @Test
    fun withoutANetworkNothingIsGivenUp() = runTest {
        val store = MapStore(bread())
        val chef = Chef()
        val lab = laboratory(store) { chef }
        lab.afterRun("bread")
        // Claude answers after two minutes, but the phone has no network until the next evening.
        chef.answer = json("""{"message":"More water next time."}""")
        chef.trouble = LlmException("GitHub cannot be reached. Are you online?", LlmException.Kind.OFFLINE)
        lab.liveThrough(hours = 20)
        assertTrue("the answer may be there all the time", store.open.single().isOpen)
        chef.trouble = null
        lab.catchUp()
        assertEquals("More water next time.", store.all["bread"]!!.labNotes.last().text)
        assertEquals("one meal, one question", 1, chef.asked.size)
    }

    @Test
    fun aRecipeWithoutAnswersDoesNotHoldUpTheOthers() = runTest {
        val store = MapStore(bread("long"), bread("other"))
        val cutOff = LlmException("The AI's answer got too long and was cut off.", LlmException.Kind.BAD_REPLY)
        val chef = Chef(problem = { if (it.recipeId == "long") cutOff else null })
        val lab = laboratory(store) { chef }
        assertNull("it is told on the page of that recipe, not everywhere", lab.catchUp())
        assertEquals(listOf("long", "other"), chef.asked.map { it.recipeId })
        repeat(6) {
            time += Kitchen.DAY
            lab.catchUp()
        }
        assertEquals("what was cut off once is not paid for again", 1, chef.asked.count { it.recipeId == "long" })
        val errand = store.open.first { it.recipeId == "long" }
        assertEquals(ErrandState.USELESS, errand.state)
        assertEquals(cutOff.message, errand.trouble)
    }

    // ---------------------------------------------------------------- answers nobody can use

    @Test
    fun aCommentNobodyCouldReadIsNotCalledRead() = runTest {
        val nonsense = Chef(answer = json("""{"hello":"world"}"""))
        val damaged = Chef(trouble = LlmException("An answer arrived damaged.", LlmException.Kind.BAD_REPLY))
        listOf(nonsense, damaged).forEach { chef ->
            val store = MapStore(bread(comment = "far too salty"))
            val lab = laboratory(store) { chef }
            lab.afterRun("bread")
            assertFalse(lab.collectAnswers())
            val recipe = store.all["bread"]!!
            assertNull(recipe.trial("run-bread")!!.extra.readAt)
            assertEquals(ErrandState.USELESS, store.open.single().state)
            assertTrue("the cook hears why", store.open.single().trouble.isNotBlank())
            lab.liveThrough(hours = 100)
            assertEquals("an answer that was paid for is not paid for again", 1, chef.asked.size)

            chef.trouble = null
            chef.answer = json("""{"runs":[{"run":"run-bread","scales":[{"scale":"salt","value":2}],"trust":1,"why":""}]}""")
            store.update("bread") { it.cooked("run2", 8.0, "better") }
            lab.afterRun("bread")
            lab.collectAnswers()
            assertEquals("the next question brings it up again", 2.0, store.all["bread"]!!.trials.first().axis("salt") ?: Double.NaN, 0.0)
            assertTrue(store.open.isEmpty())
        }
    }

    // ---------------------------------------------------------------- trouble, and the time after it

    @Test
    fun aBusyClaudeIsAskedAgainLater() = runTest {
        val store = MapStore(bread(), bread("cake"))
        val busy = LlmException("Claude has been asked a lot in the last hour.", LlmException.Kind.BUSY)
        val chef = Chef(problem = { busy })
        val lab = laboratory(store) { chef }
        assertEquals(busy, lab.afterRun("bread").aiProblem)
        time += 2 * 60_000
        assertEquals("whoever looks after it knows that it is not done", busy, lab.catchUp())
        assertEquals("the next recipe would fail the same way", 2, chef.asked.size)
        assertTrue("nothing was taken, so nothing is waited for", store.open.isEmpty())
        chef.problem = { null }
        assertNull(lab.catchUp())
        assertTrue(lab.isWaiting())
        assertEquals(2, store.open.size)
    }

    /** Nothing is unread, so nobody else would remember that the cook has pressed "Think again". */
    @Test
    fun thinkingAgainIsMadeUpForToo() = runTest {
        val store = MapStore(bread())
        val chef = Chef(answer = json("""{"message":""}"""))
        val lab = laboratory(store) { chef }
        lab.afterRun("bread")
        lab.collectAnswers()
        assertFalse(store.all["bread"]!!.needsReading)

        chef.answer = null
        val offline = LlmException("Claude cannot be reached. Are you online?", LlmException.Kind.OFFLINE)
        chef.problem = { offline }
        assertEquals(offline, lab.thinkAgain("bread").aiProblem)
        assertEquals("the page can say why", offline.message, store.open.single().trouble)
        assertTrue("somebody has to come back for it", lab.isWaiting())
        chef.problem = { null }
        val attempts = chef.asked.size
        lab.liveThrough(hours = 1)
        assertEquals(Occasion.ASKED, store.open.single().occasion)
        assertTrue(store.open.single().isOpen)

        lab.liveThrough(hours = 100)
        assertEquals("and like every other question when it gets lost", listOf(1, 2, 3), chef.asked.drop(attempts).map { it.tries })
        lab.catchUp(afresh = true)
        assertEquals("until the AI shows that it answers", Occasion.ASKED to 1, chef.asked.last().let { it.occasion to it.tries })

        chef.problem = { LlmException("The token does not fit this task.", LlmException.Kind.BAD_KEY) }
        lab.forgetQuestions()
        lab.thinkAgain("bread")
        assertTrue("only the cook can put this right", store.open.isEmpty())
    }

    @Test
    fun anotherAiIsAskedAtOnce() = runTest {
        val store = MapStore(bread())
        val broken = Chef()
        val repaired = Chef()
        var chef = broken
        val lab = laboratory(store) { chef }
        lab.afterRun("bread")
        time += 60_000
        chef = repaired
        lab.forgetQuestions()
        assertTrue("nobody reads it any more", store.open.isEmpty())
        lab.catchUp()
        assertEquals(1, repaired.asked.size)
    }

    @Test
    fun aTestCallThatWasAnsweredShowsWhatIsLost() = runTest {
        val store = MapStore(bread("old"), bread("new"))
        val chef = Chef()
        val lab = laboratory(store) { chef }
        lab.afterRun("old")
        time += 20 * 60_000
        lab.afterRun("new")
        time += 60_000
        lab.catchUp(afresh = true)
        assertEquals("an answer does not take twenty minutes, but it may take one", listOf("old", "new", "old"), chef.asked.map { it.recipeId })
        assertTrue("the line works, so nobody is worried", store.open.all { it.isOpen && it.tries == 1 })
    }

    @Test
    fun aQuestionThatCouldNotLeaveTakesNobodysPlace() = runTest {
        val store = MapStore(bread())
        val chef = Chef()
        val lab = laboratory(store) { chef }
        lab.afterRun("bread")
        val first = store.open.single()
        chef.problem = { LlmException("Are you online?", LlmException.Kind.OFFLINE) }
        store.update("bread") { it.cooked("run2", 8.0, "better") }
        lab.afterRun("bread")
        assertEquals("the older question may still be answered", listOf(first.id), store.open.map { it.id })
        chef.answer = json("""{"message":"Hi"}""")
        lab.collectAnswers()
        val recipe = store.all["bread"]!!
        assertEquals("and then only the newer comment is unread", listOf("run2"), recipe.unreadTrials.map { it.id })
    }

    @Test
    fun wordsThatWereChangedMeanwhileStayUnread() = runTest {
        val store = MapStore(bread())
        val chef = Chef()
        val lab = laboratory(store) { chef }
        lab.afterRun("bread")
        store.update("bread") { d -> d.copy(trials = d.trials.map { it.copy(notes = "too dry, and burnt at the edges") }) }
        chef.answer = json("""{"message":"Hi"}""")
        lab.collectAnswers()
        assertTrue(store.all["bread"]!!.needsReading)
    }

    // ---------------------------------------------------------------- an AI that answers on the spot

    /** An AI behind an API: whoever asks has to wait until it is done. */
    private class Slow(private val answer: CompletableDeferred<JsonObject> = CompletableDeferred()) : ChefMessenger {
        var asked = 0
        override suspend fun ask(errand: Errand, request: LlmRequest): Asked {
            asked++
            return Asked(answer = answer.await())
        }

        override suspend fun collect(errand: Errand): JsonObject? = null
        fun done(text: String) = answer.complete(json(text))
    }

    private val wetter: RecipeDetails = Kitchen.bread().cooked("a", 6.0, mode = TrialMode.BEST)
        .cooked("b", 9.0, "wow", emptyMap(), TrialMode.EXPLORE, "water" to 390.0).cooked("c", 9.0, "again!", emptyMap(), TrialMode.EXPLORE, "water" to 390.0)

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun undoDoesNotWaitForTheAi() = runTest {
        val store = MapStore(wetter)
        val chef = Slow()
        val lab = laboratory(store) { chef }
        launch { lab.afterRun("bread") }
        runCurrent()
        assertEquals("new best", 390.0, store.all["bread"]!!.now("water"), 0.0)
        launch { lab.undo("bread", store.all["bread"]!!.labNotes.first { it.change != null }.id) }
        launch { lab.afterEdit("bread") }
        runCurrent()
        assertEquals(350.0, store.all["bread"]!!.now("water"), 0.0)
        chef.done("""{"message":"Hi"}""")
        runCurrent()
        assertEquals("nobody else has asked in the meantime", 1, chef.asked)
        assertEquals("Hi", store.all["bread"]!!.labNotes.last().text)
        assertTrue(store.open.isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun anAnswerThatWasPaidForIsUsedEvenIfNobodyWaitsForIt() = runTest {
        val store = MapStore(bread())
        val chef = Slow()
        val lab = laboratory(store) { chef }
        val job = launch { lab.afterRun("bread") }
        runCurrent()
        // The system stops the background job.
        val stop = launch { job.cancelAndJoin() }
        runCurrent()
        chef.done("""{"message":"Hi"}""")
        stop.join()
        assertEquals("Hi", store.all["bread"]!!.labNotes.last().text)
        assertTrue(store.open.isEmpty())
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun whoeverSwitchesTheAiOffHearsNoMoreOfIt() = runTest {
        val store = MapStore(bread())
        val chef = Slow()
        val lab = laboratory(store) { chef }
        launch { lab.afterRun("bread") }
        runCurrent()
        lab.forgetQuestions()
        chef.done("""{"message":"Hi"}""")
        runCurrent()
        assertTrue(store.all["bread"]!!.labNotes.isEmpty())
        assertTrue(store.open.isEmpty())
    }

    @Test
    fun aBrokenConnectionCountsAsNoAnswer() = runTest {
        val store = MapStore(bread())
        val chef = Chef(problem = { LlmException("The connection broke.", LlmException.Kind.NO_ANSWER) })
        val lab = laboratory(store) { chef }
        lab.afterRun("bread")
        lab.liveThrough(hours = 100)
        assertEquals("it was paid for every time", 3, chef.asked.size)
        assertTrue("one recipe says nothing about the line", silent.isEmpty())
    }
}
