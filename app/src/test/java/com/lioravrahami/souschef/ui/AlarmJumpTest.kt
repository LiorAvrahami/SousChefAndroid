package com.lioravrahami.souschef.ui

import android.content.Intent
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.MainActivity
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.patientlyWaitUntil
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.util.concurrent.TimeUnit

/** An alarm brings up the dish it belongs to, whatever is on the screen, and there it can be stopped. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.PHONE)
class AlarmJumpTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val app get() = AppContainer.from(rule.activity)

    @After
    fun quiet() = app.timers.timers.value.forEach { app.timers.stop(it.id) }

    private fun isThere(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(text: String) = rule.patientlyWaitUntil { isThere(text) }

    /** What the full-screen intent of an alarm, and a tap on its notification, do to an app that is open. */
    private fun alarmOpens(trialId: String) = rule.runOnUiThread {
        // The extras of MainActivity.intent(...), but on the intent the test has started the app with: it cannot close the app otherwise.
        val intent = Intent(rule.activity.intent).putExtra("trialId", trialId).putExtra("rate", false)
        InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(rule.activity, intent)
    }

    private fun cooking(name: String, page: Int, vararg steps: Step): String = runBlocking {
        val recipe = app.repository.create(name, steps.toList())
        val version = app.repository.details(recipe.id)!!.current!!
        val trial = app.sessions.start(recipe.id, version.id, RecipeText.values(version.steps), TrialMode.BEST)
        app.sessions.turnTo(trial.id, page)
        trial.id
    }

    private fun pageOf(trialId: String) = runBlocking { app.repository.trial(trialId)!!.currentStep }

    /** Everything that is still going to happen has happened. */
    private fun settle() = repeat(20) { rule.waitForIdle(); Thread.sleep(50) }

    @Test
    fun eachDishGoesOnWhereTheCookLeftIt() {
        waitFor("Nothing on the menu yet")
        val rice = cooking(
            "Rice", 3, Step.Text("Rinse the rice"), Step.Text("Pour the water"), Step.Text("Close the lid"),
            Step.Text("Switch the cooker on"), Step.Text("Fluff the rice"),
        )
        val eggs = cooking("Eggs", 1, Step.Text("Boil a pot"), Step.Text("Put the eggs in"), Step.Text("Peel the eggs"))
        alarmOpens(rice)
        waitFor("Switch the cooker on")

        // The database of a phone may need longer than a frame, so that the page is seen loading in between.
        repeat(Runtime.getRuntime().availableProcessors().coerceAtLeast(2)) { app.scope.launch { Thread.sleep(700) } }
        alarmOpens(eggs)
        waitFor("Put the eggs in")
        settle()
        assertEquals("the place in the eggs", 1, pageOf(eggs))

        alarmOpens(rice)
        waitFor("Switch the cooker on")
        settle()
        assertEquals("the place in the rice", 3, pageOf(rice))
        assertEquals(1, pageOf(eggs))
    }

    @Test
    fun theAlarmOfADeletedRecipeCanBeStoppedToo() {
        waitFor("Nothing on the menu yet")
        val soup = cooking("Soup", 0, Step.Text("Stir the soup"), Step.Wait("Simmer", 5))
        app.timers.start(soup, "wait-1-0", "Soup", "Simmer", "", 5)
        runBlocking { app.repository.deleteForever(app.repository.trial(soup)!!.recipeId) }
        ShadowSystemClock.advanceBy(6, TimeUnit.SECONDS)
        app.timers.sync("test")
        alarmOpens(soup)
        waitFor("This cooking is over")
        waitFor("STOP")
        rule.onAllNodesWithText("STOP").onFirst().performClick()
        rule.patientlyWaitUntil { app.timers.timers.value.isEmpty() }
    }
}
