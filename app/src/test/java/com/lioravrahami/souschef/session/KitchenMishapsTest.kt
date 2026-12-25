package com.lioravrahami.souschef.session

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.CookPlanner
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.data.RecipeRepository
import com.lioravrahami.souschef.data.db.AppDatabase
import com.lioravrahami.souschef.timer.KitchenTimers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.util.concurrent.TimeUnit

/** Cooking does not go by the book. What the app does with the timers then, and what it writes down. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class KitchenMishapsTest {
    private val db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
    private val repository = RecipeRepository(db)
    private val timers = KitchenTimers(ApplicationProvider.getApplicationContext())
    private val sessions = CookingSessions(repository, timers, onRated = {})

    @After
    fun tearDown() {
        timers.timers.value.forEach { timers.stop(it.id) }
        db.close()
    }

    /** A cooking of these steps, and its waits. */
    private fun cook(vararg typed: String): Pair<Trial, List<CookPage.Wait>> = runBlocking {
        val recipe = repository.create("Dinner", typed.map { Step.Text(RecipeText.bracket(it)) })
        val version = repository.details(recipe.id)!!.current!!
        sessions.start(recipe.id, version.id, RecipeText.values(version.steps), TrialMode.BEST) to
            CookPlanner.plan(version.steps).pages.filterIsInstance<CookPage.Wait>()
    }

    private fun Trial.now() = runBlocking { repository.trial(id) }!!

    /** Starts the timer and stops it after [seconds]. With [more], the wait was over already. */
    private fun time(trial: Trial, wait: CookPage.Wait, seconds: Long, more: Int? = null) = runBlocking {
        sessions.startWait(trial.id, "Dinner", wait, "", more)
        ShadowSystemClock.advanceBy(seconds, TimeUnit.SECONDS)
        timers.sync("test")
        sessions.endWait(trial.id, wait)
    }

    @Test
    fun ofSeveralTimingsTheLongestCounts() {
        val (trial, waits) = cook("Fry the 600 g of chicken in batches for 3 minutes")
        val minutes = { trial.now().values.last() }
        time(trial, waits.single(), 90)
        assertEquals("that is how long it was", 1.5, minutes(), 0.05)
        time(trial, waits.single(), 180)
        assertEquals("the second batch took the full time", 3.0, minutes(), 0.0)
        time(trial, waits.single(), 100)
        assertEquals("the last one was small", 3.0, minutes(), 0.0)
        time(trial, waits.single(), 5)
        assertEquals("pressed by mistake", 3.0, minutes(), 0.0)
    }

    @Test
    fun whatIsNotDoneYetGetsMoreTimeAndTheTimesAddUp() {
        val (trial, waits) = cook("Microwave the rice for 15 minutes")
        val minutes = { trial.now().values.last() }
        time(trial, waits.single(), 905)
        assertEquals(15.0, minutes(), 0.0)
        time(trial, waits.single(), 185, more = 180)
        assertEquals("tasted, and put back in", 18.0, minutes(), 0.0)
        time(trial, waits.single(), 120, more = 180)
        assertEquals("and once more", 20.0, minutes(), 0.05)
        assertEquals("what was planned is not forgotten", 15.0, trial.now().plannedValues.last(), 0.0)
    }

    /** What "Not done" offers right now. */
    private fun offered(trial: Trial, wait: CookPage.Wait) = TimerLogic.someMore(wait.seconds, trial.now().extra.lastBatch[wait.key])

    @Test
    fun bothSidesOfTheSteakNeedHalfAMinuteMore() {
        val (trial, sides) = cook("Fry the steaks for 3 minutes on each side")
        assertEquals(2, sides.size)
        for (side in sides) {
            time(trial, side, 180)
            assertEquals(30, offered(trial, side))
            time(trial, side, 30, more = 30)
        }
        assertEquals("3:30 on either side", 3.5, trial.now().values.last(), 0.01)
    }

    @Test
    fun everyBatchOfPancakesNeedsHalfAMinuteMore() {
        val (trial, waits) = cook("Fry the pancakes in batches for 3 minutes")
        val minutes = { trial.now().values.last() }
        repeat(5) {
            time(trial, waits.single(), 180)
            time(trial, waits.single(), 30, more = 30)
        }
        assertEquals("no batch took longer than 3:30", 3.5, minutes(), 0.01)
        time(trial, waits.single(), 30, more = 30)
        assertEquals("the last one was thick", 4.0, minutes(), 0.01)

        time(trial, waits.single(), 100)
        assertEquals("a batch that was stopped by accident gets its own rest", 80.0, offered(trial, waits.single()).toDouble(), 1.0)
        time(trial, waits.single(), 5)
        time(trial, waits.single(), 30, more = 30)
        assertEquals("timed by a glance at the pan, so as long as planned, and half a minute more", 210, trial.now().extra.lastBatch[waits.single().key])
        assertEquals(4.0, minutes(), 0.01)
    }

    /** It has written down no batches yet, and its timer may still run. */
    @Test
    fun aCookingFromBeforeTheUpdateGoesOnAsItBegan() {
        val (trial, waits) = cook("Microwave the rice for 15 minutes")
        time(trial, waits.single(), 480)
        runBlocking { repository.updateTrial(trial.id) { it.copy(extra = it.extra.copy(lastBatch = emptyMap())) } }
        time(trial, waits.single(), 425, more = 420)
        assertEquals(15.0, trial.now().values.last(), 0.0)
    }

    @Test
    fun stoppedByAccidentAndGoneOnWith() {
        val (trial, waits) = cook("Microwave the rice for 15 minutes")
        time(trial, waits.single(), 480)
        assertEquals(8.0, trial.now().values.last(), 0.05)
        time(trial, waits.single(), 425, more = 420)
        assertEquals("15 minutes in all, as the recipe says", 15.0, trial.now().values.last(), 0.0)
    }

    /** "15 min, 8.0" and "1:45, 8.5" would make a recipe of 1:45. */
    @Test
    fun aTimerEndedLongBeforeWasNotNeeded() {
        val (trial, waits) = cook("Microwave the rice for 15 minutes")
        time(trial, waits.single(), 105)
        assertEquals("the microwave has a clock of its own", 15.0, trial.now().values.last(), 0.0)
        time(trial, waits.single(), 800, more = 795)
        assertEquals("but if it was stopped by accident, the times add up", 15.0, trial.now().values.last(), 0.0)
        time(trial, waits.single(), 300, more = 300)
        assertEquals(20.0, trial.now().values.last(), 0.1)
    }

    @Test
    fun theTimeAnAlarmWasIgnoredCountsIfTheFoodGoesOnCooking() = runBlocking {
        val (trial, waits) = cook("Microwave the rice for 15 minutes")
        val timer = sessions.startWait(trial.id, "Dinner", waits.single(), "")
        ShadowSystemClock.advanceBy(18, TimeUnit.MINUTES)
        timers.sync("test")
        timers.extend(timer.id, 60)
        ShadowSystemClock.advanceBy(61, TimeUnit.SECONDS)
        timers.sync("test")
        sessions.endWait(trial.id, waits.single())
        assertEquals("15 until it rang, 3 that nobody came, 1 more", 19.0, trial.now().values.last(), 0.1)
    }

    @Test
    fun aRunningTimerSurvivesTheEndOfTheRecipe() = runBlocking {
        val (trial, waits) = cook("Shape the cookies", "Bake for 12 minutes")
        sessions.startWait(trial.id, "Cookies", waits.single(), "Enjoy!")
        sessions.finish(trial.id)
        assertEquals("the cookies are still in the oven", TimerState.RUNNING, timers.timers.value.single().state)
        sessions.rate(trial.id, Rating(9.0, emptyMap(), "Great dough"))
        assertEquals(1, timers.timers.value.size)

        ShadowSystemClock.advanceBy(13, TimeUnit.MINUTES)
        timers.sync("test")
        val rated = trial.now()
        sessions.stopTimer(timers.timers.value.single().also { assertEquals(TimerState.RINGING, it.state) }.id)
        assertTrue(timers.timers.value.isEmpty())
        assertEquals("a rated run is not changed any more", rated, trial.now())
    }

    @Test
    fun whatHasRungIsQuietWhenTheMealIsOver() = runBlocking {
        val (trial, waits) = cook("Boil the eggs for 7 minutes", "Peel them")
        sessions.startWait(trial.id, "Eggs", waits.single(), "Peel them")
        ShadowSystemClock.advanceBy(8, TimeUnit.MINUTES)
        timers.sync("test")
        sessions.finish(trial.id)
        assertTrue(timers.timers.value.isEmpty())
    }

    @Test
    fun whatRingsWhenTheMealIsOverHasTakenItsTime() = runBlocking {
        val (trial, waits) = cook("Bake the cake for 25 minutes")
        val timer = sessions.startWait(trial.id, "Cake", waits.single(), "Enjoy!")
        sessions.finish(trial.id)
        ShadowSystemClock.advanceBy(25, TimeUnit.MINUTES)
        timers.sync("test")
        timers.extend(timer.id, 300)
        ShadowSystemClock.advanceBy(301, TimeUnit.SECONDS)
        timers.sync("test")
        assertEquals(TimerState.RINGING, timers.timers.value.single().state)
        sessions.rate(trial.id, Rating(8.0, emptyMap(), ""))
        assertTrue(timers.timers.value.isEmpty())
        assertEquals("saved while it rang, without pressing STOP", 30.0, trial.now().values.single(), 0.0)
    }

    @Test
    fun theCookKnowsBetterThanTheTimer() {
        val (trial, waits) = cook("Bake the cake for 25 minutes")
        runBlocking { repository.updateTrial(trial.id) { it.copy(values = listOf(28.0), extra = it.extra.copy(planned = it.values)) } }
        time(trial, waits.single(), 1800)
        assertEquals("corrected on the rating page, with the timer still running", 28.0, trial.now().values.single(), 0.0)
    }

    @Test
    fun aMealThatIsNotRatedLeavesTheOvenAlone() = runBlocking {
        val (trial, waits) = cook("Boil the eggs for 7 minutes", "Bake for 12 minutes")
        waits.forEach { sessions.startWait(trial.id, "Cookies", it, "") }
        ShadowSystemClock.advanceBy(8, TimeUnit.MINUTES)
        timers.sync("test")
        sessions.skipRating(trial.id)
        assertEquals(TrialStatus.ABORTED, trial.now().status)
        assertEquals("what has rung is quiet, the rest goes on", listOf(waits[1].key to TimerState.RUNNING), timers.timers.value.map { it.pageKey to it.state })
        ShadowSystemClock.advanceBy(5, TimeUnit.MINUTES)
        timers.sync("test")
        assertEquals(TimerState.RINGING, timers.timers.value.single().state)
    }

    /** Only the page that says so does this. */
    @Test
    fun throwingACookingAwayStopsEverything() = runBlocking {
        val (trial, waits) = cook("Bake for 12 minutes")
        sessions.startWait(trial.id, "Cookies", waits.single(), "")
        sessions.discard(trial.id)
        assertTrue(timers.timers.value.isEmpty())
    }
}
