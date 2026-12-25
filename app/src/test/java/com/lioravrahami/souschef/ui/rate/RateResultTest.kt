package com.lioravrahami.souschef.ui.rate

import com.lioravrahami.souschef.core.chef.ClaudeTaskLink
import com.lioravrahami.souschef.core.chef.Errand
import com.lioravrahami.souschef.core.chef.ErrandPurpose
import com.lioravrahami.souschef.core.chef.ErrandState
import com.lioravrahami.souschef.core.chef.LlmException
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialExtra
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.data.settings.BrainKind
import com.lioravrahami.souschef.data.settings.Choices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** What the page says after a rating, whoever is or is not connected. The rating was saved at 1000. */
class RateResultTest {
    private val original = RecipeVersion("v", "rice", "Original", listOf(Step.Text("Add 400[g] water"), Step.Wait("Microwave", 900)), createdAt = 1)
    private val soaked = original.copy(id = "w", name = "Soaked first", createdAt = 2)
    private val before = Trial("old", "rice", "v", listOf(440.0, 900.0), TrialStatus.DONE, TrialMode.EXPLORE, 100, 200, overallScore = 9.0)
    private val rated = Trial("t", "rice", "v", listOf(420.0, 900.0), TrialStatus.DONE, TrialMode.EXPLORE, 800, 900, overallScore = 8.5, notes = "Lovely")
    private val connected = Choices(brain = BrainKind.CLAUDE, claude = ClaudeTaskLink("https://example.com/fire", "token"))
    private val errand =
        Errand("1-x", "secret", ErrandPurpose.ORGANIZE, "rice", trialIds = listOf("t"), sentAt = 1100, watchUrl = "https://claude.ai/code/session_1")

    private fun result(
        trial: Trial = rated,
        notes: List<LabNote> = emptyList(),
        plan: ExperimentPlan? = null,
        choices: Choices = connected,
        errands: List<Errand> = emptyList(),
        problem: LlmException? = null,
    ) = rateResult(
        RecipeDetails(Recipe("rice", "Rice", currentVersionId = "v"), listOf(original, soaked), listOf(before, trial), notes),
        trial, since = 1000, plan, ChefLine(errands, choices, problem), AmountFormatter(),
    )

    private fun improved(id: String, trialId: String, at: Long = 1050, by: DecidedBy = DecidedBy.APP, version: String = "v", undone: Boolean = false) = LabNote(
        id, "rice", trialId, at, by, "New best",
        LabChange.RecipeImproved(version, listOf(400.0, 900.0), listOf(420.0, 900.0), previousVersionId = "v".takeIf { version != "v" }), undone,
    )

    // ---------------------------------------------------------------- the recipe

    @Test
    fun theRecipeGotBetter() {
        val news = result(notes = listOf(improved("n", "t"))).improvement!!
        assertEquals("n", news.noteId)
        assertNull("it was the run just rated", news.earlierRun)
        assertNull(news.otherVersion)
        assertEquals(listOf("400 g" to "420 g"), news.changes.map { it.fromText to it.toText })
        assertTrue(result(notes = listOf(improved("n", "t", undone = true))).improvement!!.undone)
    }

    /** Undo would only touch what is no longer cooked. So it is not offered. */
    @Test
    fun whatIsNoLongerInTheRecipeCannotBeTakenBack() {
        val better = original.copy(steps = listOf(Step.Text("Add 420[g] water"), Step.Wait("Microwave", 900)))
        fun news(current: String) = rateResult(
            RecipeDetails(Recipe("rice", "Rice", currentVersionId = current), listOf(better, soaked), listOf(before, rated), listOf(improved("n", "t"))),
            rated, since = 1000, null, ChefLine(emptyList(), connected, null), AmountFormatter(),
        ).improvement!!
        assertTrue(news("v").canUndo)
        assertFalse("another version is the recipe now", news("w").canUndo)
        assertFalse("the amounts were changed again", result(notes = listOf(improved("n", "t"))).improvement!!.canUndo)
    }

    @Test
    fun aRatingCanShowThatAnotherRunWasTheBestOrThatAnotherWayIsBetter() {
        val otherAmounts = rated.copy(values = listOf(380.0, 900.0))
        assertEquals(200L, result(otherAmounts, notes = listOf(improved("n", "old"))).improvement!!.earlierRun)
        assertNull("the same amounts once more", result(notes = listOf(improved("n", "old"))).improvement!!.earlierRun)
        assertEquals("Soaked first", result(notes = listOf(improved("n", "t", version = "w"))).improvement!!.otherVersion)
    }

    @Test
    fun oldNewsIsNoNews() {
        assertNull("an improvement of last week", result(notes = listOf(improved("n", "old", at = 300))).improvement)
        assertNull("the cook's own decision", result(notes = listOf(improved("n", "t", by = DecidedBy.COOK))).improvement)
        assertNull(result().improvement)
    }

    // ---------------------------------------------------------------- the next experiment

    @Test
    fun theNextExperiment() {
        assertNull("still being worked out", result().next)
        val next = result(plan = ExperimentPlan("v", listOf(440.0, 900.0), "More water")).next!!
        assertEquals(listOf("water"), next.changes.map { it.name })
        assertNull(next.otherVersion)
        assertEquals("Soaked first", result(plan = ExperimentPlan("w", listOf(400.0, 900.0), "Another way")).next!!.otherVersion)
    }

    // ---------------------------------------------------------------- Sous Chef

    @Test
    fun withoutSousChef() {
        assertEquals(ChefNews.NotConnected, result(choices = Choices()).chef)
        assertNull("nobody misses a reader without a comment", result(rated.copy(notes = " "), choices = Choices()).chef)
        assertNull("switched off on purpose", result(choices = Choices(brain = BrainKind.OFF)).chef)
    }

    @Test
    fun fromAskingToTheAnswer() {
        assertEquals(ChefNews.Waiting, result().chef)
        assertEquals("a question about something else", ChefNews.Waiting, result(errands = listOf(errand.copy(trialIds = listOf("old")))).chef)
        assertEquals(ChefNews.Reading(true, errand.watchUrl), result(errands = listOf(errand)).chef)
        assertEquals(ChefNews.Reading(false, errand.watchUrl), result(rated.copy(notes = ""), errands = listOf(errand)).chef)

        val read = rated.copy(extra = TrialExtra(readAt = 2000))
        val earlier = LabNote("a", "rice", "old", 300, DecidedBy.CHEF, "Said long ago")
        val message = LabNote("b", "rice", "t", 2000, DecidedBy.CHEF, "The water seems right now.")
        assertEquals(ChefNews.Answered(listOf(message)), result(read, listOf(earlier, message, improved("n", "t", at = 2001))).chef)
        assertEquals("nothing to add", ChefNews.Answered(emptyList()), result(read, listOf(earlier)).chef)
    }

    @Test
    fun theAppSaysWhatCouldNotBeDone() {
        val read = rated.copy(extra = TrialExtra(readAt = 2000))
        val refusal = LabNote("c", "rice", "t", 2000, DecidedBy.APP, "Sous Chef had an idea, but it changes the salt.")
        assertEquals(ChefNews.Answered(listOf(refusal)), result(read, listOf(refusal, improved("n", "t", at = 2001))).chef)
    }

    @Test
    fun aLostQuestionIsNotCalledRead() {
        val lost = errand.copy(state = ErrandState.OVERDUE)
        assertEquals(ChefNews.Unreachable("No answer has come back so far. I will ask once more later.", errand.watchUrl), result(errands = listOf(lost)).chef)
        fun why(errand: Errand) = (result(errands = listOf(errand)).chef as ChefNews.Unreachable).why
        assertEquals(
            "I have asked 3 times, but no answer came back. So I have stopped asking. You can ask again on the page of the recipe.",
            why(lost.copy(tries = 3)),
        )
        assertEquals(
            "An answer arrived damaged. You can ask again on the page of the recipe.",
            why(lost.copy(state = ErrandState.USELESS, trouble = "An answer arrived damaged.")),
        )
        assertEquals("it could not even leave", "Claude is having trouble.", why(lost.copy(tries = 0, trouble = "Claude is having trouble.")))
    }

    @Test
    fun whenSousChefCannotBeReached() {
        fun words(kind: LlmException.Kind, message: String = "", trial: Trial = rated) =
            (result(trial, problem = LlmException(message, kind)).chef as ChefNews.Unreachable).why
        assertTrue("your comment as soon as" in words(LlmException.Kind.OFFLINE))
        assertTrue("your rating as soon as" in words(LlmException.Kind.OFFLINE, trial = rated.copy(notes = "")))
        assertTrue("a little later" in words(LlmException.Kind.BAD_REPLY, "HTTP 400: schema"))
        assertEquals("what to do about it", "The task is paused.", words(LlmException.Kind.BAD_KEY, "The task is paused."))
        val busy = LlmException("", LlmException.Kind.BUSY)
        assertEquals("an open question is more than an old problem", ChefNews.Reading(true, errand.watchUrl), result(errands = listOf(errand), problem = busy).chef)
    }
}
