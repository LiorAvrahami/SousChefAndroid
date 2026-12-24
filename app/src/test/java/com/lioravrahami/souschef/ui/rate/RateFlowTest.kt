package com.lioravrahami.souschef.ui.rate

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.work.Configuration
import androidx.work.WorkManager
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.show
import com.lioravrahami.souschef.ui.TestTags
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** Android starts WorkManager through a content provider, which Robolectric does not run. */
internal fun startWorkManager(context: Context) {
    if (!WorkManager.isInitialized()) WorkManager.initialize(context.applicationContext, Configuration.Builder().build())
}

/**
 * Also lets the main thread go on, which Robolectric only does when it is asked to. Planning an experiment takes seconds, on a
 * busy machine many of them.
 */
internal fun ComposeTestRule.patientlyWaitUntil(condition: () -> Boolean) = waitUntil(90_000) {
    waitForIdle()
    condition()
}

/** The rating page with the real app behind it: what is stored, what comes of it, and what happens when the cook just leaves. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.PHONE)
class RateFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = AppContainer.from(rule.activity)
    private var trialId by mutableStateOf<String?>(null)
    private val left = mutableListOf<String>()

    private val recipe: Recipe by lazy {
        runBlocking {
            app.repository.create(
                "Microwaved Rice",
                listOf(Step.Text("Put 200[g] rice into a bowl"), Step.Text("Add 400[g] water and 3[shakes] of salt"), Step.Wait("Microwave", 900)),
            )
        }
    }

    private fun details(): RecipeDetails = runBlocking { app.repository.details(recipe.id)!! }
    private fun run(id: String): Trial = runBlocking { app.repository.trial(id)!! }
    private fun usual() = RecipeText.values(details().current!!.steps)

    private fun cooked(mode: TrialMode = TrialMode.BEST, change: (MutableList<Double>) -> Unit = {}): String = runBlocking {
        val trial = app.sessions.start(recipe.id, details().current!!.id, usual().toMutableList().also(change), mode)
        app.sessions.finish(trial.id)
        trial.id
    }

    /** An earlier run, put straight into the notebook. */
    private fun past(daysAgo: Int, score: Double, water: Double) = runBlocking {
        val at = System.currentTimeMillis() - daysAgo * 24L * 3600 * 1000
        app.repository.saveTrial(
            Trial(
                recipeId = recipe.id, versionId = details().current!!.id, values = usual().toMutableList().also { it[1] = water },
                status = TrialStatus.DONE, mode = if (water == 400.0) TrialMode.BEST else TrialMode.EXPLORE,
                createdAt = at, finishedAt = at, overallScore = score,
            ),
        )
    }

    private fun open(id: String) {
        trialId = id
        rule.show { trialId?.let { RateScreen(app, it, onDone = { left += "done"; trialId = null }, onOpenRecipe = { r -> left += r }) } }
        waitFor("How was it?")
    }

    private fun waitFor(text: String) = waitUntil { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    private fun waitUntil(condition: () -> Boolean) = rule.patientlyWaitUntil(condition)

    private fun score(score: Float) = rule.onNodeWithTag(TestTags.RATE_SCORE).performScrollTo().performTouchInput {
        click(Offset(Ruler(width.toFloat(), height.toFloat()).x(score), centerY))
    }

    @Before
    fun setUp() = startWorkManager(rule.activity)

    /** The page is gone for good, as after pressing back. */
    private fun forgetPage() {
        waitUntil { trialId == null }
        rule.runOnUiThread { rule.activity.viewModelStore.clear() }
    }

    @Test
    fun aRatingIsStoredAndTheNextExperimentAppears() {
        val id = cooked()
        open(id)
        score(6.5f)
        rule.onNodeWithText("Too dry").performScrollTo().performClick()
        rule.onNodeWithTag(TestTags.RATE_COMMENT).performScrollTo().performTextInput("A bit dry at the top. ")
        rule.onNodeWithText("I did something differently").performScrollTo().performClick()
        rule.onNodeWithContentDescription("More: Water").performScrollTo().performClick()
        waitFor("instead of 400\u00A0g")
        rule.onNodeWithTag(TestTags.RATE_SAVE).assertIsEnabled().performClick()

        waitFor("Saved")
        val trial = run(id)
        assertEquals(TrialStatus.DONE, trial.status)
        assertEquals(6.5, trial.overallScore!!, 0.0)
        assertEquals("only what was answered", mapOf("moisture" to -1.0), trial.axes)
        assertEquals("A bit dry at the top.", trial.notes)
        assertEquals(405.0, trial.values[1], 0.0)
        assertEquals("what had been planned is kept", usual(), trial.extra.planned)

        waitFor("Next experiment")
        waitFor("Connect Claude in the settings")
        assertEquals("nothing better yet", emptyList<Any>(), details().labNotes)
        Shots.save(rule, "rate-flow-result")
        rule.onNodeWithText("Done").performClick()
        rule.waitForIdle()
        assertEquals(listOf("done"), left)
    }

    @Test
    fun aBetterRunBecomesTheRecipeAndCanBeTakenBack() {
        listOf(9, 7, 5).forEach { past(it, score = 5.0, water = 400.0) }
        listOf(3, 2).forEach { past(it, score = 9.0, water = 440.0) }
        val id = cooked(TrialMode.EXPLORE) { it[1] = 440.0 }
        open(id)
        waitFor("440\u00A0g instead of 400\u00A0g")
        score(9.5f)
        rule.onNodeWithTag(TestTags.RATE_SAVE).performClick()
        waitFor("New best!")
        waitFor("Next experiment")
        assertEquals(440.0, usual()[1], 0.0)
        rule.onNodeWithText("Undo").performScrollTo().performClick()
        waitFor("Taken back")
        assertEquals(400.0, usual()[1], 0.0)
        waitFor("Next experiment")
    }

    @Test
    fun leavingRightAfterSavingLosesNothing() {
        val id = cooked()
        open(id)
        score(8f)
        rule.onNodeWithTag(TestTags.RATE_SAVE).performClick()
        rule.runOnUiThread { trialId = null }
        forgetPage()
        waitUntil { run(id).status == TrialStatus.DONE }
        waitUntil { app.laboratory.prepared(details()) != null }
    }

    @Test
    fun aPageOpenedOnARatedRunMakesUpForWhatIsMissing() {
        past(3, score = 6.0, water = 400.0)
        val id = details().trials.single().id
        assertNull("the app was closed before the next experiment was planned", app.laboratory.prepared(details()))
        trialId = id
        rule.show { RateScreen(app, id, onDone = {}, onOpenRecipe = {}) }
        waitFor("Saved")
        waitFor("Next experiment")
    }

    @Test
    fun halfFinishedAnswersWaitForTheCook() {
        val id = cooked()
        open(id)
        score(7f)
        rule.onNodeWithTag(TestTags.RATE_COMMENT).performScrollTo().performTextInput("The phone is ringing")
        rule.onNodeWithText("Not now").performScrollTo().performClick()
        forgetPage()
        waitUntil { run(id).notes == "The phone is ringing" }
        assertEquals("still waiting for its rating", TrialStatus.IN_PROGRESS, run(id).status)
        assertTrue("and no evidence yet", details().doneTrials.isEmpty())

        rule.runOnUiThread { trialId = id }
        waitUntil { rule.onAllNodes(hasTestTag(TestTags.RATE_COMMENT)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Good").assertIsDisplayed()
        rule.onNodeWithTag(TestTags.RATE_COMMENT).assertTextContains("The phone is ringing")
    }

    @Test
    fun aCookingCanBeThrownAway() {
        val id = cooked()
        open(id)
        rule.onNodeWithText("Throw away this cooking").performScrollTo().performClick()
        rule.onNodeWithText("Throw away").performClick()
        waitUntil { left == listOf("done") }
        assertEquals(TrialStatus.ABORTED, run(id).status)
        forgetPage()
        rule.runOnUiThread { trialId = id }
        waitFor("This cooking is over")
    }

    @Test
    fun whatTheKitchenTimerMeasuredIsAlreadyThere() {
        val id = cooked()
        runBlocking { app.repository.updateTrial(id) { it.copy(values = it.values.dropLast(1) + 1028.0, extra = it.extra.copy(planned = it.values)) } }
        open(id)
        rule.onNodeWithText("Microwave: 17\u00A0min instead of 15\u00A0min").performScrollTo().assertIsDisplayed()
        score(7f)
        rule.onNodeWithTag(TestTags.RATE_SAVE).performClick()
        waitFor("Saved")
        assertEquals("rounded to what one would write into a recipe", 1020.0, run(id).values.last(), 0.0)
        assertEquals(900.0, run(id).extra.planned!!.last(), 0.0)
    }
}
