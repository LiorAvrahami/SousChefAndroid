package com.lioravrahami.souschef.ui

import android.content.Intent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.MainActivity
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.patientlyWaitUntil
import com.lioravrahami.souschef.session.Rating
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

/** A timer brings up the dish it belongs to, whatever is on the screen and even when that dish is long over, and there it can be stopped. */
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

    /** What the full-screen intent of an alarm, and a tap on the notification of any timer, do to an app that is open. */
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

    /** On its last page, with "Bake the cookies" still running. */
    private fun cookiesInTheOven(): String {
        val cookies = cooking("Cookies", 0, Step.Text("Bake the cookies for 25[min]"))
        alarmOpens(cookies)
        waitFor("Start 25:00")
        rule.onNodeWithText("Start 25:00").performClick()
        waitFor("Go on")
        rule.onNodeWithTag(TestTags.COOK_NEXT).performClick()
        waitFor("Almost there!")
        return cookies
    }

    private fun timer() = app.timers.timers.value.single()

    /** The cooking is over, its timer is not. */
    private fun canBeProlongedAndStopped() {
        waitFor("This cooking is over.")
        rule.onNodeWithTag(TestTags.COUNTDOWN).assertIsDisplayed()
        rule.onNodeWithText("Bake the cookies").assertIsDisplayed()
        val before = timer().totalMs
        rule.onNodeWithText("+1 min").performClick()
        assertEquals(before + 60_000, timer().totalMs)
        rule.onNodeWithText("Stop").performClick()
        rule.onNodeWithText("Keep it running").performClick()
        assertEquals(TimerState.RUNNING, timer().state)
        rule.onNodeWithText("Stop").performClick()
        rule.onNodeWithText("Stop it").performClick()
        rule.patientlyWaitUntil { app.timers.timers.value.isEmpty() }
        waitFor("All done")
    }

    @Test
    fun theOvenStaysOnWhenTheRatingIsThrownAway() {
        waitFor("Nothing on the menu yet")
        val cookies = cookiesInTheOven()
        rule.onNodeWithText("Rate it now").performClick()
        waitFor("How was it?")
        rule.onNodeWithText("Throw away this cooking").performScrollTo().performClick()
        rule.onNodeWithText("Its timer keeps running.", substring = true).assertExists()
        rule.onNodeWithText("Throw away").performClick()
        waitFor("What are we cooking?")
        rule.patientlyWaitUntil { runBlocking { app.repository.trial(cookies)!!.status == TrialStatus.ABORTED } }
        settle()
        assertEquals("the cookies are still in the oven", TimerState.RUNNING, timer().state)
        rule.onNodeWithText("Bake the cookies", substring = true).performClick()
        canBeProlongedAndStopped()
    }

    @Test
    fun aTimerThatRunsAfterTheRatingCanBeStopped() {
        waitFor("Nothing on the menu yet")
        val cookies = cookiesInTheOven()
        runBlocking { app.sessions.finish(cookies); app.sessions.rate(cookies, Rating(8.0, emptyMap(), "")) }
        assertEquals(TimerState.RUNNING, timer().state)
        alarmOpens(cookies)
        canBeProlongedAndStopped()
    }

    @Test
    fun aTimerThatRunsAfterItsRecipeWasDeletedCanBeStopped() {
        waitFor("Nothing on the menu yet")
        val cookies = cookiesInTheOven()
        runBlocking { app.repository.deleteForever(app.repository.trial(cookies)!!.recipeId) }
        alarmOpens(cookies)
        waitFor("This cooking is over.")
        rule.onNodeWithText("Back").performClick()
        waitFor("Nothing on the menu yet")
        Shots.save(rule, "flow-7-only-a-timer")
        rule.onNodeWithText("Bake the cookies", substring = true).performClick()
        canBeProlongedAndStopped()
    }

    /** Rung after the rating, while the cook is somewhere else in the app: the banner leads to the page of the timer. */
    @Test
    fun theBannerOfARatedDishLeadsToItsTimer() {
        waitFor("Nothing on the menu yet")
        val cookies = cookiesInTheOven()
        runBlocking { app.sessions.finish(cookies); app.sessions.rate(cookies, Rating(8.0, emptyMap(), "")) }
        alarmOpens(cookies)
        waitFor("This cooking is over.")
        rule.onNodeWithText("Back").performClick()
        waitFor("What are we cooking?")
        rule.onNodeWithTag(TestTags.TAB_WORKSHOP).performClick()
        ShadowSystemClock.advanceBy(26, TimeUnit.MINUTES)
        app.timers.sync("test")
        waitFor("Bake the cookies is done!")
        rule.onNodeWithText("Bake the cookies is done!").performClick()
        waitFor("1 more minute")
        rule.patientlyWaitUntil { rule.onAllNodesWithText("STOP").fetchSemanticsNodes().size == 1 }
        rule.onNodeWithText("1 more minute").performClick()
        canBeProlongedAndStopped()
    }

    /** Started before the update of the app that gave the pages other names. */
    @Test
    fun aTimerWithoutAPageCanBeStopped() {
        waitFor("Nothing on the menu yet")
        val soup = cooking("Soup", 0, Step.Text("Stir the soup"), Step.Wait("Simmer", 1200))
        app.timers.start(soup, "wait-9-9", "Soup", "Simmer", "", 1200)
        alarmOpens(soup)
        waitFor("Stir the soup")
        rule.onNodeWithText("Simmer").performClick()
        rule.onNodeWithText("Stop it").performClick()
        rule.patientlyWaitUntil { app.timers.timers.value.isEmpty() }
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
