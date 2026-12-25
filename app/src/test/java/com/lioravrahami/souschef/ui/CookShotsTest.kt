package com.lioravrahami.souschef.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.recipe.AmountCard
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.TextPiece
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.core.units.AmountView
import com.lioravrahami.souschef.show
import com.lioravrahami.souschef.ui.cook.CookingActions
import com.lioravrahami.souschef.ui.cook.CookingSession
import com.lioravrahami.souschef.ui.cook.CookingState
import com.lioravrahami.souschef.ui.cook.OverPage
import com.lioravrahami.souschef.ui.cook.OverviewContent
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The cooking pages, looked at and pressed on phones of different size, by day and by night. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class CookShotsTest(private val phone: String, private val qualifiers: String) {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** 10:00:00 on some day; time stands still. */
    private val clock = object : TimerClock {
        var now = 1_765_000_000_000L
        override fun wall() = now
        override fun elapsed() = now - 1_764_000_000_000L
        override fun bootCount() = 1
    }

    private val done = mutableListOf<String>()
    private val actions = object : CookingActions {
        override fun turnedTo(page: Int) = Unit
        override fun startWait(page: CookPage.Wait, next: String, more: Int?) { done += "start ${page.key} then $next" + (more?.let { ", $it s more" } ?: "") }
        override fun endWait(page: CookPage.Wait) { done += "end ${page.key}" }
        override fun extend(timer: KitchenTimer, seconds: Int) { done += "extend $seconds" }
        override fun stop(timer: KitchenTimer) { done += "stop ${timer.label}" }
        override fun open(timer: KitchenTimer) { done += "open ${timer.title}" }
        override fun toggleReadAloud() { done += "read" }
        override fun rateNow() { done += "rate" }
        override fun rateLater() { done += "later" }
        override fun leave() { done += "leave" }
        override fun throwAway() { done += "throw" }
    }

    private val rice = AmountView(written = "1 cup", grams = "185 g", cups = "1 cup", gramsEstimated = true)
    private val water = AmountView(written = "1¾ cups", grams = "440 g", cups = "1¾ cups + 1 tbsp", gramsEstimated = true)
    private val usualWater = AmountView(written = "1¾ cups", grams = "414 g", cups = "1¾ cups", gramsEstimated = true)
    private val pages = listOf(
        CookPage.Do("do-0", 0, listOf(TextPiece("Put the rice into a microwave-safe bowl")), listOf(AmountCard(0, "rice", rice))),
        CookPage.Do("do-1", 1, listOf(TextPiece("Add the water")), listOf(AmountCard(1, "water", water, usualWater))),
        CookPage.Do(
            "do-2", 2, listOf(TextPiece("Add salt and soup powder")),
            listOf(
                AmountCard(2, "salt", AmountView("3 shakes", counted = true)),
                AmountCard(3, "soup powder", AmountView("1 tbsp", grams = "9 g", cups = "1 tbsp", gramsEstimated = true)),
            ),
        ),
        CookPage.Do(
            "do-3", 3,
            listOf(TextPiece("Microwave at "), TextPiece("800 W", strong = true), TextPiece(" for "), TextPiece("17 min", strong = true, changed = true)),
            emptyList(),
        ),
        CookPage.Wait("wait-3-0", 3, "Microwave", 17 * 60, 4, usualSeconds = 15 * 60),
        CookPage.Do("do-4", 4, listOf(TextPiece("Fluff it with a fork")), emptyList()),
    )
    private val session = CookingState.Ready("Microwaved Rice", isExperiment = true, pages, waited = emptySet(), timed = emptyMap(), currentPage = 0)

    private fun timer(secondsLeft: Int, title: String = "Microwaved Rice", trial: String = "t", key: String = "wait-3-0", label: String = "Microwave", total: Int = 17 * 60) =
        TimerLogic.start("$trial$key", trial, key, title, label, "Fluff it with a fork", total, clock).let {
            it.copy(
                endWall = clock.now + secondsLeft * 1000L,
                endElapsed = clock.elapsed() + secondsLeft * 1000L,
                state = if (secondsLeft <= 0) TimerState.RINGING else TimerState.RUNNING,
            )
        }

    private fun shoot(name: String, state: CookingState.Ready = session, timers: List<KitchenTimer> = emptyList()) {
        show { CookingSession(state, "t", timers, clock, readAloud = false, keepScreenOn = true, actions = actions) }
        Shots.save(rule, "cook-$name-$phone")
    }

    private fun show(content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        rule.activityRule.scenario.recreate()
        rule.show(content)
    }

    @Test
    fun doPages() {
        shoot("1-first")
        rule.onNodeWithTag(TestTags.COOK_NEXT).performClick()
        Shots.save(rule, "cook-2-experiment-$phone")
        rule.onNodeWithTag(TestTags.COOK_NEXT).performClick()
        Shots.save(rule, "cook-3-two-amounts-$phone")
        rule.onNodeWithTag(TestTags.COOK_NEXT).performClick()
        Shots.save(rule, "cook-4-before-wait-$phone")
        rule.onNodeWithText("Start\n17:00").performClick()
        assertEquals(listOf("start wait-3-0 then Fluff it with a fork"), done)
        rule.onNodeWithText("17 min").assertIsDisplayed()
        Shots.save(rule, "cook-5-wait-resting-$phone")
    }

    @Test
    fun waiting() {
        shoot("6-wait-running", session.copy(currentPage = 4), listOf(timer(11 * 60 + 38)))
        rule.onNodeWithText("11:38").assertIsDisplayed()
        rule.onNodeWithTag(TestTags.WAIT_SKIP).performClick()
        rule.onNodeWithText("Done already?").assertIsDisplayed()
        assertEquals(emptyList<String>(), done)
        rule.onNodeWithText("Stop it").performClick()
        assertEquals(listOf("end wait-3-0"), done)
    }

    @Test
    fun notDoneYet() {
        shoot("13-wait-is-over", session.copy(currentPage = 4, waited = setOf("wait-3-0"), timed = mapOf("wait-3-0" to 17 * 60)))
        rule.onNodeWithText("Not done", substring = true).performClick()
        rule.onNodeWithText("Next batch", substring = true).performClick()
        assertEquals(listOf("start wait-3-0 then Fluff it with a fork, 180 s more", "start wait-3-0 then Fluff it with a fork"), done)
    }

    @Test
    fun timeIsUp() {
        shoot("7-time-is-up", session.copy(currentPage = 4), listOf(timer(-130)))
        rule.onNodeWithText("Microwave is done!").assertIsDisplayed()
        rule.onNodeWithText("STOP").performClick()
        assertEquals(listOf("end wait-3-0"), done)
    }

    @Test
    fun otherTimers() {
        val soup = timer(42 * 60, "Tomato soup", "other", "wait-1-0", "Simmer")
        shoot("8-other-timers", session.copy(currentPage = 5), listOf(timer(-3), soup))
        rule.onNodeWithText("STOP").performClick()
        rule.onNodeWithText("Tomato soup: Simmer").performClick()
        assertEquals(listOf("stop Microwave", "open Tomato soup"), done)
        rule.onAllNodesWithText("Done").assertCountEquals(1)
    }

    @Test
    fun enjoyAndOverview() {
        shoot("9-enjoy", session.copy(currentPage = 6))
        rule.onNodeWithText("Later, I'm hungry").performClick()
        assertEquals(listOf("later"), done)
    }

    @Test
    fun theLastPageKnowsThatSomethingIsStillInTheOven() {
        shoot("12-almost-there", session.copy(currentPage = 6), listOf(timer(9 * 60 + 12)))
        rule.onNodeWithText("Rate later").performClick()
        assertEquals(listOf("later"), done)
        rule.onNodeWithText("Back to the timer").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Go on").assertIsDisplayed()
    }

    @Test
    fun aTimerOutlivesItsCooking() {
        val soup = timer(42 * 60, "Tomato soup", "other", "wait-1-0", "Simmer")
        val timers = mutableStateListOf(timer(11 * 60 + 38), soup)
        show {
            OverPage(
                "t", timers, clock, onExtend = { _, seconds -> done += "extend $seconds" }, onStop = { done += "stop ${it.label}" },
                onOpen = { done += "open ${it.title}" }, onLeave = { done += "leave" },
            )
        }
        Shots.save(rule, "cook-14-over-$phone")
        rule.onNodeWithText("11:38").assertIsDisplayed()
        rule.onNodeWithText("+1 min").performClick()
        rule.onNodeWithText("Stop").performClick()
        assertEquals("asks first", listOf("extend 60"), done)
        rule.onNodeWithText("Stop it").performClick()
        rule.onNodeWithText("Tomato soup: Simmer").performClick()
        rule.onNodeWithText("Back").performClick()
        assertEquals(listOf("extend 60", "stop Microwave", "open Tomato soup", "leave"), done)

        rule.runOnUiThread { timers[0] = timer(-130) }
        rule.mainClock.advanceTimeBy(1_000)
        Shots.save(rule, "cook-15-over-ringing-$phone")
        rule.onNodeWithText("STOP").performClick()
        assertEquals("stop Microwave", done.last())
        rule.runOnUiThread { timers.removeAt(0) }
        rule.onNodeWithText("All done").assertIsDisplayed()
    }

    @Test
    fun overview() {
        show {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                OverviewContent(session, current = 3, onJump = { done += "jump $it" }, onLeave = {}, onFinish = {}, onThrowAway = {})
            }
        }
        Shots.save(rule, "cook-10-overview-$phone")
        rule.onNodeWithText("Add the water").performClick()
        assertEquals(listOf("jump 1"), done)
    }

    @Test
    fun longHebrewStep() {
        val hebrew = CookPage.Do(
            "do-0", 0,
            listOf(TextPiece("מוסיפים את הקמח והשמרים לקערה ומערבבים היטב עד שאין גושים, ואז מוסיפים את המים בהדרגה תוך כדי לישה")),
            listOf(
                AmountCard(0, "קמח", AmountView("500 g", grams = "500 g", cups = "4 cups", cupsEstimated = true)),
                AmountCard(1, "שמרים", AmountView("7 g", grams = "7 g", cups = "2¼ tsp", cupsEstimated = true)),
                AmountCard(2, "מים", AmountView("350 ml", grams = "350 g", cups = "1½ cups", gramsEstimated = true)),
                AmountCard(3, "מלח", AmountView("10 g", grams = "10 g", cups = "1¾ tsp", cupsEstimated = true)),
            ),
        )
        shoot("11-hebrew", session.copy(recipeName = "חלה", pages = listOf(hebrew), isExperiment = false))
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun phones() = listOf(
            arrayOf("phone", Shots.PHONE),
            arrayOf("small", Shots.SMALL_PHONE),
            arrayOf("dark", Shots.PHONE_DARK),
            arrayOf("lying", Shots.LYING_PHONE),
        )
    }
}
