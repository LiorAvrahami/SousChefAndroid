package com.lioravrahami.souschef.ui.workshop

import com.lioravrahami.souschef.core.chef.Errand
import com.lioravrahami.souschef.core.chef.ErrandPurpose
import com.lioravrahami.souschef.core.chef.ErrandState
import com.lioravrahami.souschef.core.chef.LlmException
import com.lioravrahami.souschef.core.chef.matter
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.data.settings.BrainKind
import com.lioravrahami.souschef.data.settings.Choices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The page of a recipe never claims that somebody is thinking when nobody is, and always knows a way out. */
class ChefDescriberTest {
    private val url = "https://claude.ai/code/session_1"
    private val connected = Choices(brain = BrainKind.OPENROUTER, openRouterKey = "sk-or-1")

    private fun rice(vararg comments: String) = RecipeDetails(
        Recipe("rice", "Rice", currentVersionId = "v"),
        listOf(RecipeVersion("v", "rice", "Original", listOf(Step.Text("Add 400[g] water")))),
        comments.mapIndexed { i, words -> Trial("run$i", "rice", "v", listOf(400.0), TrialStatus.DONE, TrialMode.BEST, i.toLong(), i.toLong(), 7.0, notes = words) },
    )

    private fun question(recipe: RecipeDetails) =
        Errand.create(ErrandPurpose.ORGANIZE, 5, "rice", trialIds = recipe.trials.map { it.id }).copy(matter = recipe.matter(), watchUrl = url)

    @Test
    fun nobodyIsReadingWhenNoAiIsConnected() {
        val recipe = rice("too dry")
        val open = question(recipe)
        assertEquals("no AI, thanks", ChefState(), describeChef(recipe, open, Choices(brain = BrainKind.OFF), null))
        assertEquals("Claude was disconnected", ChefState(offerClaude = true), describeChef(recipe, open, Choices(), null))
        assertEquals("and must not be offered again", ChefState(), describeChef(recipe, null, Choices(), null, isOfferHidden = true))
    }

    @Test
    fun whileItThinks() {
        fun words(recipe: RecipeDetails) = describeChef(recipe, question(recipe), connected, LlmException("old trouble", LlmException.Kind.BUSY)).thinking!!
        assertEquals(Thinking("Sous Chef is reading your comment …", url), words(rice("too dry")))
        assertEquals("Sous Chef is reading your comments …", words(rice("too dry", "better")).text)
        assertEquals("Sous Chef is looking at your last run …", words(rice("")).text)
        assertEquals("Sous Chef is thinking about this recipe …", words(rice()).text)
        assertEquals("Asking Sous Chef …", describeChef(rice(), null, connected, null, isAsking = true).thinking!!.text)
    }

    @Test
    fun aLostQuestionIsToldWithAWayOut() {
        val recipe = rice("too dry")
        fun page(question: Errand) = describeChef(recipe, question, connected, null)
        val lost = question(recipe).copy(state = ErrandState.OVERDUE)
        assertEquals(
            "the app goes on by itself",
            ChefState(true, problem = "No answer has come back so far. I will ask once more later.", watchUrl = url, needsSettings = true), page(lost),
        )
        assertEquals(
            "until it stops",
            "I have asked 3 times, but no answer came back. So I have stopped asking. Ask again with the button above, or look into the settings.",
            page(lost.copy(tries = 3)).problem,
        )
        assertEquals(
            "the settings are fine when there was an answer",
            ChefState(true, problem = "An answer arrived damaged. Ask again with the button above.", watchUrl = url),
            page(lost.copy(state = ErrandState.USELESS, trouble = "An answer arrived damaged.")),
        )
        assertEquals("it could not even leave", "Are you online?", page(lost.copy(tries = 0, trouble = "Are you online?")).problem)
    }

    @Test
    fun anOldTroubleIsForgottenWhenSomethingNewHappens() {
        val lost = question(rice("too dry")).copy(state = ErrandState.OVERDUE, tries = 3)
        assertNull(describeChef(rice("too dry", "better"), lost, connected, null).problem)
        assertNull("the comment was changed", describeChef(rice("too wet"), lost, connected, null).problem)
    }

    @Test
    fun whatKeepsItFromAsking() {
        val token = LlmException("The token does not fit this task.", LlmException.Kind.BAD_KEY)
        assertEquals(ChefState(true, problem = token.message, needsSettings = true), describeChef(rice(), null, connected, token))
        val busy = LlmException("Claude has been asked a lot in the last hour.", LlmException.Kind.BUSY)
        assertEquals("this passes by itself", ChefState(true, problem = busy.message), describeChef(rice(), null, connected, busy))
    }
}
