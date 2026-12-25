package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.json
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.core.units.IngredientFact
import com.lioravrahami.souschef.core.units.Pantry
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The weight of an ingredient counts for the whole cookbook, so an estimate has to be needed, and it can be taken back. */
class WeightEstimatesTest {
    private val stew = Kitchen.recipe(
        "stew", Step.Text("Mix 2[cups] flour with 1[tbsp] dukkah and 3[shakes] of salt"), Step.Text("Add 2[] kohlrabi and 100[g] sumac"),
    ).cooked("run1", 7.0, "fine")

    private fun useful(vararg estimates: WeightEstimate) = WeightEstimates(stew, AmountFormatter()).useful(estimates.toList())

    @Test
    fun onlyWhatTheRecipeLacksIsLearned() {
        assertEquals(listOf(WeightEstimate("dukkah", gramsPerCup = 90.0)), useful(WeightEstimate("Dukkah ", gramsPerCup = 90.0, gramsPerPiece = 3.0)))
        assertEquals("known from the table", emptyList<WeightEstimate>(), useful(WeightEstimate("flour", 500.0)))
        assertEquals("not in this recipe", emptyList<WeightEstimate>(), useful(WeightEstimate("ras el hanout", 100.0)))
        assertEquals("nobody weighs shakes", emptyList<WeightEstimate>(), useful(WeightEstimate("salt", 290.0, 0.5)))
        assertEquals("the recipe says how much it is", emptyList<WeightEstimate>(), useful(WeightEstimate("sumac", 120.0)))
        assertEquals("a cup of something that comes in pieces does not help", emptyList<WeightEstimate>(), useful(WeightEstimate("kohlrabi", 130.0)))
        val question = SousChef.question(stew, Occasion.AFTER_RUN, null, null).user
        fun knob(id: String) = question.lines().single { it.startsWith("$id | ") }
        assertTrue(question, "weight unknown" in knob("dukkah"))
        assertFalse(question, "weight unknown" in knob("salt") || "weight unknown" in knob("sumac"))
    }

    private class Chef(var answer: JsonObject) : ChefMessenger {
        override suspend fun ask(errand: Errand, request: LlmRequest) = Asked()
        override suspend fun collect(errand: Errand) = answer
    }

    @Test
    fun anEstimateIsToldAndCanBeTakenBack() = runTest {
        val eggs = Kitchen.recipe("eggs", Step.Text("Fry 2[] eggs and sprinkle them with 1[tsp] dukkah")).cooked("run2", 7.0, "fine")
        val store = MapStore(stew, eggs)
        // The way the app does it: what is stored counts for all recipes.
        fun formatter() = AmountFormatter(store.pantry)
        val chef = Chef(json("""{"weights":[{"ingredient":"flour","grams_per_cup":500,"grams_per_piece":0},{"ingredient":"dukkah","grams_per_cup":90,"grams_per_piece":0}]}"""))
        val lab = Laboratory(store, { Lab(formatter().pantry, formatter()) }, { chef }, { Boldness.BALANCED }, { Kitchen.START + 100 * Kitchen.DAY })
        lab.afterRun("stew")
        lab.collectAnswers()
        assertEquals("243 g", formatter().view(2.0, "cups", "all-purpose flour").grams)
        assertEquals("5.5 g", formatter().view(1.0, "tbsp", "dukkah").grams)
        val note = store.all["stew"]!!.labNotes.single()
        assertEquals("I count a cup of dukkah as 90 g.", note.text)
        assertEquals(LabChange.WeightLearned("dukkah"), note.change)

        lab.undo("stew", note.id)
        assertEquals(null, formatter().view(1.0, "tbsp", "dukkah").grams)
        assertTrue(store.all["stew"]!!.labNotes.single().undone)
        lab.thinkAgain("stew")
        lab.collectAnswers()
        assertTrue("it does not come back", store.weights.isEmpty())
        lab.afterRun("eggs")
        lab.collectAnswers()
        assertTrue("not through another recipe either", store.weights.isEmpty())
        assertEquals("and there is no word about it", emptyList<String>(), store.all["eggs"]!!.labNotes.map { it.text })
        assertFalse("nobody asks for it", "weight unknown" in SousChef.question(eggs, Occasion.AFTER_RUN, null, null, formatter()).user)
    }

    @Test
    fun theFirstEstimateStays() = runTest {
        val known = AmountFormatter(Pantry(listOf(IngredientFact("dukkah", gramsPerMl = 0.38))))
        assertEquals(emptyList<WeightEstimate>(), WeightEstimates(stew, known).useful(listOf(WeightEstimate("dukkah", 140.0))))
    }
}
