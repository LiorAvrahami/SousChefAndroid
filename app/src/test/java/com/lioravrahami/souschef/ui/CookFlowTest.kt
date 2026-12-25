package com.lioravrahami.souschef.ui

import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.MainActivity
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.patientlyWaitUntil
import com.lioravrahami.souschef.session.Rating
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.util.concurrent.TimeUnit

/** The real app with its real database: from an empty cookbook to the first experiment. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.PHONE)
class CookFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val app get() = AppContainer.from(rule.activity)

    private fun waitFor(text: String) = rule.patientlyWaitUntil { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun recipe(name: String) = runBlocking { app.repository.summaries.first().first { it.recipe.name == name }.recipe }

    private fun openSamples() {
        waitFor("Nothing on the menu yet")
        Shots.save(rule, "flow-1-empty")
        rule.onNodeWithText("Try the two recipes of the first SousChef").performClick()
        waitFor("Microwaved Rice")
    }

    private fun cook(recipe: String, experiment: Boolean = false) {
        val card = hasTestTag(if (experiment) TestTags.COOK_EXPERIMENT else TestTags.COOK_RECIPE)
        rule.patientlyWaitUntil { rule.onAllNodes(hasTestTag(TestTags.COOK_RECIPE)).fetchSemanticsNodes().isNotEmpty() }
        if (experiment) {
            // The flask next to the recipe's name.
            val index = runBlocking { app.repository.summaries.first() }.indexOfFirst { it.recipe.name == recipe }
            rule.onAllNodes(card)[index].performClick()
        } else {
            rule.onNode(card and hasText(recipe, substring = true)).performClick()
        }
        rule.patientlyWaitUntil { rule.onAllNodes(hasTestTag(TestTags.START)).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test
    fun cookRateAndGetAnExperiment() {
        openSamples()
        Shots.save(rule, "flow-2-recipes")

        // 1. Tapping a recipe leads to "get ready", then to one page per thing to do.
        cook("Microwaved Rice")
        waitFor("Get this ready")
        Shots.save(rule, "flow-3-get-ready")
        rule.onNodeWithTag(TestTags.START).performClick()
        waitFor("Next")
        val trial = runBlocking { app.repository.openTrials.first().single() }
        assertEquals(TrialMode.BEST, trial.mode)
        while (rule.onAllNodesWithText("Next").fetchSemanticsNodes().isNotEmpty()) {
            rule.onNodeWithTag(TestTags.COOK_NEXT).performClick()
            rule.waitForIdle()
        }

        // 2. The step before the wait starts the timer.
        rule.onNodeWithText("Start\n15:00").performClick()
        rule.patientlyWaitUntil { app.timers.timers.value.isNotEmpty() }
        rule.onNodeWithTag(TestTags.COUNTDOWN).assertIsDisplayed()
        val timer = app.timers.timers.value.single()
        assertEquals(trial.id, timer.trialId)
        assertEquals("Microwaved Rice", timer.title)
        assertEquals(15 * 60_000L, timer.totalMs)
        assertTrue(timer.next.contains("Fluff"))

        // 3. Going on leaves it running; it stays visible at the top.
        rule.onNodeWithTag(TestTags.COOK_NEXT).performClick()
        waitFor(timer.label)
        assertEquals(1, app.timers.timers.value.size)
        rule.onNodeWithText("Done").performClick()

        // 4. The meal is not ready while the timer runs. When it is, the app asks for the rating.
        waitFor("Almost there!")
        rule.onNodeWithText("Rate later").performClick()
        waitFor("Cooking now")
        assertEquals("something is still in the microwave", 1, app.timers.timers.value.size)
        ShadowSystemClock.advanceBy(16, TimeUnit.MINUTES)
        app.timers.sync("test")
        waitFor("${timer.label} is done!")
        rule.onAllNodesWithText("STOP").onFirst().performClick()
        waitFor("How was the Microwaved Rice?")
        Shots.save(rule, "flow-4-rate-later")

        // 5. After the rating, an experiment is ready and differs from the recipe.
        runBlocking { app.sessions.rate(trial.id, Rating(6.5, mapOf("moisture" to -1.0), "A bit dry.")) }
        val rice = recipe("Microwaved Rice")
        rule.patientlyWaitUntil { runBlocking { app.repository.details(rice.id)!!.brain.next?.basis?.isNotEmpty() == true } }
        cook("Microwaved Rice", experiment = true)
        waitFor("Today's experiment")
        rule.waitForIdle()
        Shots.save(rule, "flow-5-experiment")
        rule.onNodeWithTag(TestTags.START).performClick()
        waitFor("Next")
        val second = runBlocking { app.repository.openTrials.first().single() }
        assertEquals(TrialMode.EXPLORE, second.mode)
        assertNotEquals(trial.values, second.values)
        assertTrue(second.rationale.isNotBlank())
        assertEquals(TrialStatus.DONE, runBlocking { app.repository.trial(trial.id) }!!.status)
    }

    @Test
    fun anExperimentCanBeTrimmedAndScaled() {
        openSamples()
        val rice = recipe("Microwaved Rice")
        val usual = runBlocking { RecipeText.values(app.repository.details(rice.id)!!.current!!.steps) }
        cook("Microwaved Rice", experiment = true)
        waitFor("First, your recipe as it is")
        rule.onNodeWithText("I know how it tastes").assertIsDisplayed()
        rule.onNodeWithText("2×").performScrollTo().performClick()
        rule.onNodeWithText("My recipe").performScrollTo().performClick()
        rule.onAllNodesWithText("Rice", substring = true).onFirst().assertExists()
        rule.onNodeWithTag(TestTags.START).performClick()
        waitFor("Next")
        val trial = runBlocking { app.repository.openTrials.first().single() }
        assertEquals(2.0, trial.scale, 0.0)
        assertEquals(usual, trial.values)

        // The session survives being left and is offered again.
        rule.onNodeWithTag(TestTags.COOK_OVERVIEW).performClick()
        waitFor("Leave, I'll come back")
        rule.onNodeWithText("Leave, I'll come back").performClick()
        waitFor("Cooking now")
        assertNotNull(runBlocking { app.repository.trial(trial.id) })
    }

    @Test
    fun aWetFingerTapsTwice() {
        waitFor("Nothing on the menu yet")
        twice("Try the two recipes of the first SousChef") { rule.onNodeWithText("Try the two recipes of the first SousChef") }
        waitFor("Microwaved Rice")
        rule.onNodeWithText("Microwaved Rice").performClick()
        waitFor("Get this ready")
        twice("Back") { rule.onNodeWithContentDescription("Back") }
        waitFor("What are we cooking?")
        assertEquals("not four recipes", 2, runBlocking { app.repository.summaries.first() }.size)

        rule.onNodeWithTag(TestTags.TAB_WORKSHOP).performClick()
        waitFor("New recipe")
        rule.onNodeWithContentDescription("Settings").performClick()
        waitFor("How daring are experiments?")
        twice("Back") { rule.onNodeWithContentDescription("Back") }
        waitFor("New recipe")
        rule.onNodeWithText("New recipe").assertIsDisplayed()
    }

    /** The second tap lands while the page is still fading out. */
    private fun twice(what: String, node: () -> SemanticsNodeInteraction) {
        rule.mainClock.autoAdvance = false
        node().performClick()
        rule.mainClock.advanceTimeBy(150)
        runCatching { node().performClick() }.onFailure { println("$what was gone already") }
        rule.mainClock.advanceTimeBy(2_000)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
    }

    @Test
    fun whoFinishesTooEarlyCanGoOnCooking() {
        openSamples()
        cook("Nerve-calming jasmine tea")
        rule.onNodeWithTag(TestTags.START).performClick()
        waitFor("Next")
        val trial = runBlocking { app.repository.openTrials.first().single() }
        rule.onNodeWithTag(TestTags.COOK_NEXT).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(TestTags.COOK_OVERVIEW).performClick()
        waitFor("Finish and rate")
        rule.onNodeWithText("Finish and rate").performClick()
        waitFor("How was it?")
        rule.onNodeWithContentDescription("Back").performClick()
        waitFor("Still cooking")
        rule.onNodeWithText("Still cooking").performClick()
        rule.patientlyWaitUntil { rule.onAllNodes(hasTestTag(TestTags.COOK_NEXT)).fetchSemanticsNodes().isNotEmpty() }
        val now = runBlocking { app.repository.trial(trial.id) }!!
        assertNull(now.finishedAt)
        assertEquals("on the page where it was left", 1, now.currentStep)
    }

    @Test
    fun anAlarmCanBeStoppedOnAnyPage() {
        openSamples()
        rule.onNodeWithTag(TestTags.TAB_WORKSHOP).performClick()
        app.timers.start(trialId = "", pageKey = "eggs", title = "Breakfast", label = "Eggs", next = "", seconds = 5)
        rule.onAllNodesWithText("STOP").assertCountEquals(0)
        ShadowSystemClock.advanceBy(6, TimeUnit.SECONDS)
        app.timers.sync("test")
        waitFor("Eggs is done!")
        Shots.save(rule, "flow-6-alarm-banner")
        rule.onNodeWithText("STOP").performClick()
        rule.patientlyWaitUntil { app.timers.timers.value.isEmpty() }
        rule.patientlyWaitUntil { rule.onAllNodesWithText("Eggs is done!").fetchSemanticsNodes().isEmpty() }
    }
}
