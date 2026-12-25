package com.lioravrahami.souschef.ui.workshop

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.lifecycle.SavedStateHandle
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.patientlyWaitUntil
import com.lioravrahami.souschef.session.Rating
import com.lioravrahami.souschef.show
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.rate.Ruler
import com.lioravrahami.souschef.ui.rate.movedToDay
import com.lioravrahami.souschef.ui.rate.pickerDay
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The page of a single run with the real app behind it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.PHONE)
class RunFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = AppContainer.from(rule.activity)
    private var left = 0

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

    private fun rated(score: Double, water: Double = 400.0, comment: String = "", mode: TrialMode = TrialMode.EXPLORE): String = runBlocking {
        val trial = app.sessions.start(recipe.id, details().current!!.id, usual().toMutableList().also { it[1] = water }, mode)
        app.sessions.rate(trial.id, Rating(score, mapOf("salt" to 0.0), comment))
        trial.id
    }

    private fun open(id: String?) {
        rule.show { if (left == 0) RunScreen(app, recipe.id, id, onBack = { left++ }) }
        waitUntil { rule.onAllNodes(hasTestTag(TestTags.RATE_SCORE)).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitFor(text: String) = waitUntil { rule.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }
    private fun waitUntil(condition: () -> Boolean) = rule.patientlyWaitUntil(condition)

    private fun score(score: Float) = rule.onNodeWithTag(TestTags.RATE_SCORE).performScrollTo().performTouchInput {
        click(Offset(Ruler(width.toFloat(), height.toFloat()).x(score), centerY))
    }

    @Test
    fun anEarlierCookingFromMemory() {
        open(null)
        waitFor("An earlier cooking")
        rule.onNodeWithText("Cooked today").assertIsDisplayed()
        score(7f)
        rule.onNodeWithTag(TestTags.RATE_COMMENT).performScrollTo().performTextInput("That's how my mother makes it")
        rule.onNodeWithTag(TestTags.RATE_SAVE).performClick()
        waitUntil { left == 1 }
        val run = details().trials.single()
        assertEquals(TrialMode.MEMORY, run.mode)
        assertEquals(TrialStatus.DONE, run.status)
        assertEquals(7.0, run.overallScore!!, 0.0)
        assertEquals("the recipe as it is", usual(), run.values)
        waitUntil { app.laboratory.prepared(details()) != null }
    }

    @Test
    fun rememberedAmountsStayWithTheStepsTheyWereEnteredFor() {
        val old = details().current!!
        open(null)
        score(7f)
        // Meanwhile another way of cooking it, with as many amounts, becomes the recipe.
        val other = old.copy(id = "other", name = "Salt first", steps = old.steps.reversed(), createdAt = old.createdAt + 1)
        runBlocking { app.repository.update(recipe.id) { it.copy(versions = it.versions + other, recipe = it.recipe.copy(currentVersionId = other.id)) } }
        rule.waitForIdle()
        rule.onNodeWithTag(TestTags.RATE_SAVE).performClick()
        waitUntil { left == 1 }
        val run = details().trials.single()
        assertEquals(old.id, run.versionId)
        assertEquals(RecipeText.values(old.steps), run.values)
    }

    @Test
    fun correctingARun() {
        val id = rated(6.0, comment = "Fine")
        waitUntil { details().brain.next != null }
        runBlocking { app.repository.updateTrial(id) { it.copy(extra = it.extra.copy(readAt = 5, readAxes = mapOf("moisture" to -1.0))) } }
        open(id)
        rule.onNodeWithText("Sous Chef read in your comment: “A bit too dry”").assertExists()
        score(8f)
        rule.onNodeWithTag(TestTags.RATE_SAVE).performClick()
        waitUntil { left == 1 }
        assertEquals(8.0, run(id).overallScore!!, 0.0)
        assertEquals("the comment is the same and need not be read again", 5L, run(id).extra.readAt)
        assertEquals(mapOf("moisture" to -1.0), run(id).extra.readAxes)
    }

    @Test
    fun anotherCommentIsReadAgainAndTheCookDecidesWhatCounts() {
        val id = rated(3.0, comment = "Fine")
        runBlocking { app.repository.updateTrial(id) { it.copy(extra = it.extra.copy(readAt = 5, readAxes = mapOf("moisture" to -1.0))) } }
        open(id)
        rule.onNodeWithTag(TestTags.RATE_COMMENT).performScrollTo().performTextReplacement("The power went out half way")
        rule.onNodeWithText("This run counts").performScrollTo().performClick()
        rule.onNodeWithText("Experiments ignore it.").assertExists()
        rule.onNodeWithTag(TestTags.RATE_SAVE).performClick()
        waitUntil { left == 1 }
        val extra = run(id).extra
        assertNull(extra.readAt)
        assertTrue(extra.readAxes.isEmpty())
        assertEquals(0.0 to DecidedBy.COOK, extra.trust to extra.trustBy)
    }

    @Test
    fun whatSousChefDecidesMeanwhileStays() {
        val id = rated(3.0, comment = "Forgot it in the microwave")
        open(id)
        score(4f)
        runBlocking { app.repository.updateTrial(id) { it.copy(extra = it.extra.copy(trust = 0.0, trustBy = DecidedBy.CHEF, trustReason = "You forgot it.")) } }
        waitFor("Sous Chef: You forgot it.")
        rule.onNodeWithTag(TestTags.RATE_SAVE).performClick()
        waitUntil { left == 1 }
        assertEquals(4.0, run(id).overallScore!!, 0.0)
        assertEquals("the cook has only changed the score", 0.0 to DecidedBy.CHEF, run(id).extra.let { it.trust to it.trustBy })
    }

    @Test
    fun thatWasTheOne() {
        rated(8.0, mode = TrialMode.BEST)
        val id = rated(7.0, water = 440.0)
        waitUntil { app.laboratory.prepared(details()) != null }
        open(id)
        rule.onNodeWithText("Water 440\u00A0g instead of 400\u00A0g").assertExists()
        rule.onNodeWithText("Make this my recipe").performScrollTo().performClick()
        waitFor("This is your recipe today.")
        assertEquals(440.0, usual()[1], 0.0)
        assertEquals("the first wording is kept", 400.0, RecipeText.values(details().current!!.original!!)[1], 0.0)
        val note = details().labNotes.last()
        assertEquals(DecidedBy.COOK, note.by)
        assertEquals(id, note.trialId)
        assertEquals(listOf(400.0, 440.0), (note.change as LabChange.RecipeImproved).let { listOf(it.before[1], it.after[1]) })
        waitUntil { app.laboratory.prepared(details()) != null }
        assertEquals("the better score of another run does not overrule the cook", 440.0, usual()[1], 0.0)

        rule.onNodeWithText("Undo").performScrollTo().performClick()
        waitFor("Make this my recipe")
        assertEquals(400.0, usual()[1], 0.0)
    }

    @Test
    fun deletingAsksFirst() {
        val id = rated(6.0)
        open(id)
        rule.onNodeWithText("Delete this run").performScrollTo().performClick()
        rule.onNodeWithText("Keep it").performClick()
        assertEquals(1, details().trials.size)
        rule.onNodeWithText("Delete this run").performClick()
        rule.onNodeWithText("Delete").performClick()
        waitUntil { left == 1 }
        assertTrue(details().trials.isEmpty())
    }

    /** A run whose dish is still in the microwave. */
    private fun stillCooking(): String = rated(6.0).also { app.timers.start(it, "wait", "Microwaved Rice", "Microwave", "", 900) }

    private fun assertItWillRing(id: String) {
        assertEquals(TimerState.RUNNING, app.timers.timers.value.single().state)
        app.timers.stopAllOf(id)
    }

    @Test
    fun deletingARunLeavesTheMicrowaveOn() {
        val id = stillCooking()
        open(id)
        rule.onNodeWithText("Delete this run").performScrollTo().performClick()
        rule.onNodeWithText("Delete").performClick()
        waitUntil { left == 1 }
        assertTrue(details().trials.isEmpty())
        assertItWillRing(id)
    }

    @Test
    fun correctingARunLeavesTheMicrowaveOn() {
        val id = stillCooking()
        open(id)
        score(9f)
        rule.onNodeWithTag(TestTags.RATE_SAVE).performClick()
        waitUntil { left == 1 }
        assertItWillRing(id)
    }

    @Test
    fun leavingWithUnsavedChangesAsksFirst() {
        val id = rated(6.0)
        open(id)
        score(9f)
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Leave without saving?").assertIsDisplayed()
        rule.onNodeWithText("Stay").performClick()
        assertEquals(0, left)
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithText("Leave").performClick()
        waitUntil { left == 1 }
        assertEquals(6.0, run(id).overallScore!!, 0.0)
    }

    @Test
    fun unsavedAnswersSurviveTheAppBeingClosedByTheSystem() {
        recipe
        fun page(memory: SavedStateHandle) = rule.runOnUiThread<RunViewModel> { RunViewModel(app, recipe.id, null, memory) }
            .also { vm -> waitUntil { vm.answers.draft != null } }

        val memory = SavedStateHandle()
        val before = page(memory)
        rule.runOnUiThread {
            before.answers.score(8.5)
            before.answers.comment("With coconut milk instead of wat")
        }
        val stored: Bundle = rule.runOnUiThread<Bundle> { memory.savedStateProvider().saveState() }
        val after = page(SavedStateHandle.createHandle(stored, null))
        assertEquals(before.answers.draft, after.answers.draft)
    }

    @Test
    fun datePickersCountInUtc() {
        val zone = ZoneId.of("Asia/Jerusalem")
        fun moment(day: LocalDate, hour: Int) = day.atTime(LocalTime.of(hour, 30)).atZone(zone).toInstant().toEpochMilli()
        val day = LocalDate.of(2026, 11, 12)
        val lateEvening = moment(day, 23)
        assertEquals(day.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(), lateEvening.pickerDay(zone))
        val now = moment(day.plusDays(30), 12)
        assertEquals("another day, the same time", moment(day.minusDays(3), 23), lateEvening.movedToDay(moment(day.minusDays(3), 0).pickerDay(zone), zone, now))
        assertEquals("never in the future", now, lateEvening.movedToDay(now.pickerDay(zone), zone, now))
        assertNotEquals(lateEvening, lateEvening.movedToDay(lateEvening.pickerDay(zone) - 1, zone, now))
    }
}
