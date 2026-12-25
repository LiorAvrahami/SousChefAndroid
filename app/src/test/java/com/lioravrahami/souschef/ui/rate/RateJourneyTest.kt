package com.lioravrahami.souschef.ui.rate

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.MainActivity
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.patientlyWaitUntil
import com.lioravrahami.souschef.ui.TestTags
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** To the rating pages and back again, through the real app. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.PHONE)
class RateJourneyTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val app get() = AppContainer.from(rule.activity)

    private fun newRecipe(): Recipe = runBlocking {
        app.repository.create("Microwaved Rice", listOf(Step.Text("Add 200[g] rice and 400[g] water"), Step.Wait("Microwave", 900)))
    }

    private fun runs(recipe: Recipe) = runBlocking { app.repository.details(recipe.id)!!.trials }
    private fun isThere(text: String) = rule.onAllNodes(hasText(text)).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.patientlyWaitUntil { isThere(text) }

    private fun score(score: Float) {
        rule.patientlyWaitUntil { rule.onAllNodes(hasTestTag(TestTags.RATE_SCORE)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(TestTags.RATE_SCORE).performScrollTo().performTouchInput {
            click(Offset(Ruler(width.toFloat(), height.toFloat()).x(score), centerY))
        }
    }

    @Test
    fun afterTheMeal() {
        val recipe = newRecipe()
        runBlocking {
            val steps = app.repository.details(recipe.id)!!.current!!
            app.sessions.finish(app.sessions.start(recipe.id, steps.id, RecipeText.values(steps.steps), TrialMode.BEST).id)
        }
        waitFor("How was the Microwaved Rice?")
        rule.onNodeWithText("Rate it").performClick()
        score(8f)
        rule.onNodeWithTag(TestTags.RATE_SAVE).performClick()
        waitFor("Saved")
        waitFor("Next experiment")
        rule.onNodeWithText("Done").performClick()
        waitFor("What are we cooking?")
        rule.onAllNodesWithText("How was the Microwaved Rice?").assertCountEquals(0)
        assertEquals(8.0, runs(recipe).single().overallScore!!, 0.0)
    }

    @Test
    fun whoKnowsHowItTastesNeedNotCookItFirst() {
        val recipe = newRecipe()
        waitFor("Microwaved Rice")
        rule.onNodeWithTag(TestTags.COOK_EXPERIMENT).performClick()
        waitFor("I know how it tastes")
        rule.onNodeWithText("I know how it tastes").performScrollTo().performClick()
        waitFor("An earlier cooking")
        score(6.5f)
        rule.onNodeWithTag(TestTags.RATE_SAVE).performClick()
        rule.patientlyWaitUntil { !isThere("An earlier cooking") }
        waitFor("Get this ready")
        assertEquals(listOf(TrialMode.MEMORY to 6.5), runs(recipe).map { it.mode to it.overallScore })
        waitFor("Today's experiment")
    }
}
