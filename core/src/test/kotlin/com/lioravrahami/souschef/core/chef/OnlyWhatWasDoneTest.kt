package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.fixed
import com.lioravrahami.souschef.core.chef.Kitchen.json
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.optimizer.Lab
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Sous Chef writes its message before anybody has checked its decisions. The cook reads only what is true afterwards. */
class OnlyWhatWasDoneTest {
    private val now = Kitchen.START + 100 * Kitchen.DAY
    private val bread = Kitchen.bread().cooked("run1", 7.0, "a bit dry")

    private fun RecipeDetails.notesAfter(decisions: Decisions) = DecisionRules.apply(this, decisions, setOf("run1"), now).details.labNotes

    @Test
    fun aRefusedIdeaIsExplainedAndNotAnnounced() {
        val chicken = Kitchen.recipe("chicken", Step.Text("Season the chicken with 10[g] salt"), Step.Text("Roast it at 200[°C] for 60[min]")).cooked("run1", 4.0, "burnt outside, raw inside")
        val slow = VersionIdea("original", "Low and slow", listOf(Step.Text("Season the chicken with 10[g] salt"), Step.Text("Roast it at 170[°C] for 90[min]")), "Lower heat and longer.")
        val note = chicken.notesAfter(Decisions(newVersion = listOf(slow), message = "There is a new version now, “Low and slow”: 170 °C for 90 minutes.")).single()
        assertEquals(DecidedBy.APP, note.by)
        assertEquals(
            "Sous Chef had an idea for another way to cook this, but it would cook the food less than your recipe does, and that may not be safe.",
            note.text,
        )
        assertEquals("also without a message", 1, chicken.notesAfter(Decisions(newVersion = listOf(slow))).size)
    }

    @Test
    fun everyReasonIsAPlainSentence() {
        fun idea(recipe: RecipeDetails, vararg steps: String) =
            recipe.notesAfter(Decisions(newVersion = listOf(VersionIdea("original", "x", steps.map { Step.Text(it) }, "")))).single().text.substringAfter("another way to cook this, but ")
        assertEquals("it changes the salt, and you want that to stay as it is.", idea(bread.fixed("salt"), "Mix 500[g] flour, 350[g] water and 12[g] salt"))
        assertEquals("it takes salt once more, and you have decided how much there should be.", idea(bread.fixed("salt"), "Mix 500[g] flour, 350[g] water and 10[g] salt", "Add 2[g] salt"))
        val busy = bread.copy(versions = (1..5).map { bread.current!!.copy(id = if (it == 1) "original" else "v$it") })
        assertEquals("there are enough versions to try already.", idea(busy, "Mix 500[g] flour"))
        val same = VersionIdea("original", "x", bread.current!!.steps, "")
        assertTrue("it is one you have already." in bread.notesAfter(Decisions(newVersion = listOf(same))).single().text)
    }

    @Test
    fun aMessageAboutSomethingTheCookHasDecidedIsReplaced() {
        val mine = bread.fixed("water")
        val wetter = KnobDecision("water", tuning = true, min = 330.0, max = 450.0, why = "It was dry.")
        val salt = KnobDecision("salt", tuning = false, why = "You said it is right.")
        val notes = mine.notesAfter(Decisions(knobs = listOf(wetter, salt), message = "The water may vary now, and the salt stays."))
        assertEquals(
            listOf(DecidedBy.CHEF to "No more changes to: salt. You said it is right.", DecidedBy.APP to "You have decided about “water” yourself, so that stays as it is."),
            notes.map { it.by to it.text },
        )
        val agreed = mine.notesAfter(Decisions(knobs = listOf(KnobDecision("water", tuning = false, why = "It is right.")), message = "The water stays."))
        assertEquals("to say the same as the cook is no contradiction", listOf("The water stays."), agreed.map { it.text })
    }

    @Test
    fun whatTheCookNeverSeesDoesNotSpoilTheMessage() {
        val message = "The crust seems right now."
        val decisions = Decisions(links = listOf(LinkDecision("crust", "water", 1.0)), beliefs = listOf(BeliefDecision("moon", 1.0, 1.0, "")), message = message)
        assertEquals(listOf(message), bread.notesAfter(decisions).map { it.text })
        val vague = bread.notesAfter(Decisions(knobs = listOf(KnobDecision("moon", tuning = false, why = "x")), message = "The moon stays."))
        assertEquals(listOf("Not everything Sous Chef had in mind was possible."), vague.map { it.text })
    }

    // ---------------------------------------------------------------- the next experiment

    private class Chef(private val answer: JsonObject) : ChefMessenger {
        val questions = mutableListOf<LlmRequest>()
        override suspend fun ask(errand: Errand, request: LlmRequest) = Asked().also { questions += request }
        override suspend fun collect(errand: Errand) = answer
    }

    private fun answered(answer: String, meanwhile: (RecipeDetails) -> RecipeDetails = { it }): RecipeDetails {
        lateinit var recipe: RecipeDetails
        runTest {
            val store = MapStore(Kitchen.bread().cooked("run1", 6.5, "a bit dry", mapOf("moisture" to -1.0), TrialMode.BEST))
            val lab = Laboratory(store, { Lab() }, { Chef(json(answer)) }, { Boldness.BALANCED }, { now })
            lab.afterRun("bread")
            store.update("bread", meanwhile)
            lab.afterEdit("bread")
            lab.collectAnswers()
            recipe = store.all["bread"]!!
        }
        return recipe
    }

    private val veto = """{"plan_review":[{"ok":false,"limits":[],"why":"This cannot be cooked as written."}]}"""

    @Test
    fun aDoubtWithoutNumbersReachesTheCook() {
        val after = answered(veto)
        assertEquals("I have my doubts about the next experiment. This cannot be cooked as written.", after.labNotes.single().text)
        val next = after.brain.next!!
        assertTrue("whoever starts it reads it once more: ${next.why}", next.why.endsWith("But Sous Chef has doubts: This cannot be cooked as written."))
        assertFalse(next.checked)
    }

    @Test
    fun aDoubtAboutAnotherExperimentIsNotPassedOn() {
        val after = answered(veto) { it.fixed("water") }
        assertTrue("the experiment has changed since", after.labNotes.isEmpty())
        assertFalse("doubts" in after.brain.next!!.why)
    }

    @Test
    fun aRefusalIsRememberedForTheNextQuestion() {
        val saltier = VersionIdea("original", "Salty", listOf(Step.Text("Mix 500[g] flour, 350[g] water and 14[g] salt")), "")
        val after = DecisionRules.apply(bread.fixed("salt"), Decisions(newVersion = listOf(saltier)), setOf("run1"), now).details
        val question = SousChef.question(after, Occasion.ASKED, null, null).user
        assertTrue(question, "the app: Sous Chef had an idea for another way to cook this, but it changes the salt" in question)
    }
}
