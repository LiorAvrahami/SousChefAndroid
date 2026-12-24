package com.lioravrahami.souschef.ui.cook

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.chef.DecisionRules
import com.lioravrahami.souschef.core.chef.Decisions
import com.lioravrahami.souschef.core.chef.NextTry
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.patientlyWaitUntil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The cook stands at the scale while Sous Chef's answer arrives. What was weighed has to be what is cooked, and what is written down. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class GetReadyViewModelTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = AppContainer.from(rule.activity)
    private val eyes = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val pages = mutableListOf<Page>()
    private lateinit var id: String

    @Before
    fun riceWasCookedOnce() {
        // With nothing on the screen, the rule would wait two seconds for a page every time.
        rule.setContent {}
        runBlocking {
            val steps = listOf(Step.Text("Put 185[g] rice into a bowl"), Step.Text("Add 400[g] water"), Step.Text("Add 6[g] salt"), Step.Wait("Microwave", 900))
            id = app.repository.create("Rice", steps).id
            addRun()
            answer("water" to 450.0)
        }
    }

    @After
    fun closeThePages() {
        eyes.cancel()
        pages.forEach { it.vm.viewModelScope.cancel() }
    }

    private suspend fun addRun() {
        val version = app.repository.details(id)!!.current!!
        app.repository.saveTrial(Trial(recipeId = id, versionId = version.id, values = RecipeText.values(version.steps), status = TrialStatus.DONE, mode = TrialMode.BEST, overallScore = 6.5))
    }

    /** Sous Chef has read "next time …" and plans exactly that. */
    private suspend fun answer(vararg wish: Pair<String, Double>) = change {
        DecisionRules.apply(it, Decisions(nextTry = listOf(NextTry(mapOf(*wish), "You asked for it."))), emptySet(), System.currentTimeMillis()).details
    }

    private suspend fun change(what: (RecipeDetails) -> RecipeDetails) = app.repository.update(id, what)

    /** The page as it looks to somebody who has it open. */
    private inner class Page(experiment: Boolean = true) {
        val vm = GetReadyViewModel(app, id, experiment).also { vm -> eyes.launch { vm.state.collect {} } }
        val now get() = vm.state.value as GetReadyState.Ready
        val water get() = (vm.state.value as? GetReadyState.Ready)?.values?.get(1)

        init {
            pages += this
        }

        fun waitForWater(grams: Double) = rule.patientlyWaitUntil { water == grams }

        fun waitFor(vararg values: Double) = rule.patientlyWaitUntil { (vm.state.value as? GetReadyState.Ready)?.values == values.toList() }

        fun startCooking(): Trial {
            var started: String? = null
            rule.runOnUiThread { vm.start { started = it } }
            rule.patientlyWaitUntil { started != null }
            return runBlocking { app.repository.trial(started!!)!! }
        }
    }

    /** Gives the pages time to do what they should not. */
    private fun untouchedPageShows(grams: Double, witness: Page) {
        witness.waitForWater(grams)
        repeat(10) {
            Thread.sleep(50)
            rule.waitForIdle()
        }
    }

    @Test
    fun nothingChangesUnderTheCooksHands() {
        val page = Page()
        page.waitForWater(450.0)
        page.vm.tick("water")
        rule.patientlyWaitUntil { page.now.ticked == setOf("water") }

        val nobodyIsThere = Page()
        runBlocking { answer("water" to 500.0, "salt" to 8.0) }
        untouchedPageShows(500.0, nobodyIsThere)
        assertEquals("what stands on the counter", listOf(185.0, 450.0, 6.0, 900.0), page.now.values)
        assertEquals(setOf("water"), page.now.ticked)

        val run = page.startCooking()
        assertEquals("is cooked and written down", listOf(185.0, 450.0, 6.0, 900.0), run.values)
        assertEquals(TrialMode.EXPLORE, run.mode)
        assertEquals("You asked for it.", run.rationale)
    }

    @Test
    fun aChangeTheCookDoesNotWantStaysOut() {
        val page = Page()
        page.waitForWater(450.0)
        page.vm.toggleChange(1)
        page.waitForWater(400.0)
        runBlocking { answer("water" to 500.0, "salt" to 8.0) }
        untouchedPageShows(500.0, witness = Page())
        assertEquals(listOf(185.0, 400.0, 6.0, 900.0), page.now.values)
        page.vm.toggleChange(1)
        page.waitForWater(450.0)
    }

    /** The oven is preheated and used: two numbers in the recipe, but one change on the page. */
    @Test
    fun aChangeOfTheOvenIsLeftOutEverywhere() {
        runBlocking {
            val steps = listOf(Step.Text("Preheat the oven to 180[°C]"), Step.Text("Put 250[g] batter into a tin"), Step.Text("Bake at 180[°C] for 40[min]"))
            id = app.repository.create("Cake", steps).id
            addRun()
            answer(RecipeText.amounts(app.repository.details(id)!!.current!!.steps).first().knobId to 200.0)
        }
        val page = Page()
        page.waitFor(200.0, 250.0, 200.0, 40.0)
        page.vm.toggleChange(page.now.changes.single().amount.index)
        page.waitFor(180.0, 250.0, 180.0, 40.0)
    }

    @Test
    fun whoeverHasNotBegunSeesTheLatestIdea() {
        val page = Page()
        page.waitForWater(450.0)
        runBlocking { answer("water" to 500.0) }
        page.waitForWater(500.0)
        page.vm.tick("water")
        assertEquals(listOf(185.0, 500.0, 6.0, 900.0), page.startCooking().values)
    }

    /** "I know how it tastes" is pressed on this very page. */
    @Test
    fun whatTheCookDoesIsShownAtOnce() {
        val page = Page(experiment = false)
        page.waitForWater(400.0)
        page.vm.tick("rice")
        rule.patientlyWaitUntil { page.now.ticked == setOf("rice") }
        fun wetter(grams: Int, by: DecidedBy): (RecipeDetails) -> RecipeDetails = { d ->
            val steps = d.current!!.steps.toMutableList().also { it[1] = (it[1] as Step.Text).copy(text = "Add $grams[g] water") }
            d.copy(versions = d.versions.map { it.copy(steps = steps) }, labNotes = d.labNotes + LabNote(recipeId = id, by = by, text = "Your recipe now has $grams g of water."))
        }
        runBlocking { change(wetter(420, DecidedBy.APP)) }
        untouchedPageShows(420.0, witness = Page(experiment = false))
        assertEquals("the app has found a better recipe, but this one is on the counter", 400.0, page.water!!, 0.0)
        runBlocking { change(wetter(430, DecidedBy.COOK)) }
        page.waitForWater(430.0)
        assertEquals("rice is still rice", setOf("rice"), page.now.ticked)
    }

    @Test
    fun aTickCountsForWhatWasWeighed() {
        val page = Page()
        page.waitForWater(450.0)
        page.vm.tick("water")
        page.vm.tick("rice")
        rule.patientlyWaitUntil { page.now.ticked == setOf("water", "rice") }
        page.vm.chooseScale(2.0)
        rule.patientlyWaitUntil { page.now.scale == 2.0 }
        assertTrue("for twice as much there is not enough on the counter", page.now.ticked.isEmpty())
        page.vm.tick("rice")
        rule.patientlyWaitUntil { page.now.ticked == setOf("rice") }
        page.vm.chooseScale(1.0)
        rule.patientlyWaitUntil { page.now.ticked == setOf("water") }
    }

    @Test
    fun aRecipeThatIsThrownAwayIsGone() {
        val page = Page()
        page.waitForWater(450.0)
        page.vm.tick("water")
        runBlocking { app.repository.moveToTrash(id) }
        rule.patientlyWaitUntil { page.vm.state.value == GetReadyState.Gone }
    }
}
