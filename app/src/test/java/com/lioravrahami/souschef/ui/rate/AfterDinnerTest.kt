package com.lioravrahami.souschef.ui.rate

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.CookPlanner
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.recipe.Safety
import com.lioravrahami.souschef.session.CookingSessions
import com.lioravrahami.souschef.session.Rating
import com.lioravrahami.souschef.timer.FakeClock
import com.lioravrahami.souschef.timer.KitchenTimers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** What real dinners make of a recipe: cooked with the timer, rated, and looked at by the laboratory. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AfterDinnerTest {
    private val app = AppContainer.from(ApplicationProvider.getApplicationContext<Application>())
    private val clock = FakeClock()
    private val sessions = CookingSessions(app.repository, KitchenTimers(ApplicationProvider.getApplicationContext(), clock), onRated = {}, now = clock::wall)

    private fun roasted(what: String): String = runBlocking {
        app.repository.create(what, listOf(Step.Text("Season 1000[g] $what with 2[tsp] salt"), Step.Text("Roast the $what at 200[°C] for 45[min]"), Step.Text("Serve"))).id
    }

    private fun today(id: String): RecipeVersion = runBlocking { app.repository.details(id)!!.current!! }

    private fun roastingTime(id: String) = RecipeText.amounts(today(id).steps).first { it.unit == "min" }

    /** The recipe as it is, but taken out of the oven after so many [minutes]. */
    private fun dinner(id: String, minutes: Int, score: Double) = runBlocking {
        val version = today(id)
        val usual = RecipeText.values(version.steps)
        val trial = sessions.start(id, version.id, usual, TrialMode.BEST)
        val oven = CookPlanner.plan(version.steps, usual).pages.filterIsInstance<CookPage.Wait>().single()
        sessions.startWait(trial.id, "Dinner", oven, "Serve")
        clock.pass(minutes * 60_000L)
        sessions.endWait(trial.id, oven)
        sessions.finish(trial.id)
        sessions.rate(trial.id, Rating(score, emptyMap(), ""))
        app.laboratory.afterRun(id)
        clock.pass(24 * 3600 * 1000L)
    }

    /** The thighs were small that evening, and good after 33 minutes. The next ones may not be. */
    @Test
    fun chickenIsNeverRoastedShorterBecauseItWasGoodOnce() {
        val chicken = roasted("chicken thighs")
        dinner(chicken, minutes = 45, score = 7.0)
        dinner(chicken, minutes = 33, score = 8.5)
        assertEquals(45.0, roastingTime(chicken).value, 0.0)
        assertEquals("the limit has not moved either", 45.0, Safety.floors(today(chicken)).getValue(roastingTime(chicken).index), 0.0)
        assertEquals("the run itself says how it was", 33.0, runBlocking { app.repository.details(chicken)!! }.doneTrials.last().values[roastingTime(chicken).index], 0.1)
    }

    /** The same dinners with something that is only a matter of taste. */
    @Test
    fun carrotsAre() {
        val carrots = roasted("carrots")
        dinner(carrots, minutes = 45, score = 7.0)
        assertEquals("as planned, so nothing to learn", 45.0, roastingTime(carrots).value, 0.0)
        dinner(carrots, minutes = 33, score = 8.5)
        assertEquals(33.0, roastingTime(carrots).value, 0.0)
        assertNull(Safety.floors(today(carrots))[roastingTime(carrots).index])
    }
}
