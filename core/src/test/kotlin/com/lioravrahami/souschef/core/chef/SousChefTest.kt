package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.json
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Step
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SousChefTest {
    private val bread = Kitchen.bread().let { it.copy(recipe = it.recipe.copy(wishes = "Crusty please")) }
        .cooked("5f1a0000-1", 6.5, "a bit dry\nbut nice crust", axes = mapOf("salt" to 0.0))
        .cooked("5f1b0000-2", 8.0, "", emptyMap(), com.lioravrahami.souschef.core.model.TrialMode.EXPLORE, "water" to 380.0)

    @Test
    fun theQuestionTellsEverythingThatMatters() {
        val draft = ExperimentPlan("original", listOf(500.0, 400.0, 10.0, 3600.0, 230.0, 40.0), "why", expected = 8.2, spread = 0.7)
        val text = SousChef.question(bread, Occasion.AFTER_RUN, null, draft).user
        listOf(
            "RECIPE: Bread", "The cook's wishes: Crusty please", "moisture: Too dry … Too wet", "water | water | 350 g", "UNREAD", "score 6.5/10",
            "the cook answered salt 0", "comment: \"a bit dry but nice crust\"", "with water 380 g, the rest as now", "amounts as in the current recipe",
            "water: 350 g → 400 g", "expected score 8.2 ± 0.7", "1. Mix 500[g] flour, 350[g] water and 10[g] salt",
        ).forEach { assertTrue("missing: $it\n\n$text", it in text) }
    }

    @Test
    fun aLongHistoryIsCutFromTheOldEnd() {
        val long = (1..400).fold(Kitchen.bread()) { d, i -> d.cooked("run%04d".format(i), 7.0, "comment number $i " + "x".repeat(300)) }
        val text = SousChef.question(long, Occasion.AFTER_RUN, null, null).user
        assertTrue(text.length <= 48_000)
        assertTrue("comment number 400 " in text)
        assertTrue("comment number 1 " !in text)
        assertTrue("YOUR TASK NOW" in text)
    }

    @Test
    fun schemasAreStrictEnoughForEveryProvider() {
        fun check(e: JsonElement, path: String) {
            when (e) {
                is JsonObject -> {
                    if (e["type"].toString() == "\"object\"") {
                        assertEquals(path, (e["properties"] as JsonObject).keys, (e["required"] as JsonArray).map { it.toString().trim('"') }.toSet())
                        assertEquals(path, "false", e["additionalProperties"].toString())
                    }
                    e.forEach { (k, v) -> check(v, "$path.$k") }
                }
                is JsonArray -> e.forEach { check(it, path) }
                else -> Unit
            }
        }
        listOf(SousChef.question(bread, Occasion.ASKED, null, null), SousChef.importQuestion("x"), SousChef.testQuestion()).forEach { check(it.schema, it.schemaName) }
    }

    @Test
    fun readsACompleteAnswer() {
        val d = SousChef.decisions(
            json(
                """{"runs":[{"run":"r5f1a","scales":[{"scale":"moisture","value":-1}],"trust":1,"why":""}],
                "knobs":[{"knob":"salt","tweak":false,"range":[],"why":"perfect"},{"knob":"water","tweak":true,"range":[340,420],"why":"drier"}],
                "links":[{"scale":"moisture","knob":"water","effect":1.5}],
                "beliefs":[{"knob":"water","better":"more","sure":"quite","run":"r5f1a","why":"dry"}],
                "new_scales":[{"id":"crust","low":"Soft","high":"Hard","why":""}],
                "next_try":[{"values":[{"knob":"water","value":400}],"why":"asked"}],
                "new_version":[{"based_on":"vorig","name":"Two rises","steps":[{"kind":"do","text":"Mix 500 g flour","seconds":0},{"kind":"wait","text":"Rise","seconds":600}],"why":"x"}],
                "plan_review":[{"ok":true,"limits":[],"why":"More water."}],
                "weights":[{"ingredient":"za'atar","grams_per_cup":90,"grams_per_piece":0}],"message":"Hi"}""",
            ),
            bread,
        )
        assertEquals(RunReading("5f1a0000-1", mapOf("moisture" to -1.0)), d.runs.single())
        assertEquals(KnobDecision("salt", false, why = "perfect"), d.knobs[0])
        assertEquals(KnobDecision("water", true, 340.0, 420.0, "drier"), d.knobs[1])
        assertEquals(BeliefDecision("water", 1.0, 0.6, "dry", "5f1a0000-1"), d.beliefs.single())
        assertEquals("original", d.newVersion.single().basedOnVersionId)
        assertEquals(listOf(Step.Text("Mix 500[g] flour"), Step.Wait("Rise", 600)), d.newVersion.single().steps)
        assertEquals(mapOf("water" to 400.0), d.nextTry.single().values)
        assertEquals(WeightEstimate("za'atar", 90.0, null), d.weights.single())
        assertTrue(d.planReview.single().ok)
    }

    @Test
    fun brokenPartsAreLeftOutAndGarbageIsRefused() {
        val d = SousChef.decisions(json("""{"runs":[{"run":"r999"},5],"knobs":[{"knob":"salt"}],"links":"no","message":7}"""), bread)
        assertEquals(Decisions(message = "7"), d)
        assertThrows(LlmException::class.java) { SousChef.decisions(json("""{"hello":"world"}"""), bread) }
        assertThrows(LlmException::class.java) { SousChef.importedRecipe(json("""{"name":"x","steps":[],"notes":""}""")) }
    }
}
