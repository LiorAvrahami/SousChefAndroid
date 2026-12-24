package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Rice for one was fine, rice for three stayed raw in the same time. That says little about rice for one. */
class BatchSizeTest {
    private fun rice(secondBatch: Double): RecipeDetails {
        val steps = listOf("Put 1 cup rice and 1.75 cups water into a bowl", "Microwave for 15 minutes").map { Step.Text(RecipeText.bracket(it)) }
        val (recipe, versions) = Knobs.sync(
            Recipe(id = "r", name = "Microwaved rice", createdAt = 0),
            listOf(RecipeVersion(id = "v", recipeId = "r", name = "Original", createdAt = 0, steps = steps)),
        )
        val values = RecipeText.values(versions[0].steps)
        fun run(id: String, day: Long, score: Double, doneness: Double, scale: Double) = Trial(
            id = id, recipeId = "r", versionId = "v", values = values, status = TrialStatus.DONE, mode = TrialMode.BEST, createdAt = day * 86_400_000,
            finishedAt = day * 86_400_000, overallScore = score, axes = mapOf("doneness" to doneness), scale = scale,
        )
        return RecipeDetails(recipe, versions, listOf(run("a", 1, 8.0, 0.0, 1.0), run("b", 2, 3.0, -2.0, secondBatch)))
    }

    @Test
    fun claudeHearsOfTheTripleBatch() {
        val question = SousChef.question(rice(3.0), Occasion.AFTER_RUN, null, null).user
        assertTrue(question, "3× batch" in question)
        assertFalse("× batch" in SousChef.question(rice(1.0), Occasion.AFTER_RUN, null, null).user)
    }

    @Test
    fun aTripleBatchCountsLess() {
        fun expected(batch: Double) = Lab().insight(rice(batch)).now!!.mean
        assertTrue("one bad dinner for guests: ${expected(3.0)}, at home: ${expected(1.0)}", expected(3.0) > expected(1.0) + 0.3)
    }

    @Test
    fun whoAlwaysCooksForManyIsUnderstood() {
        val family = rice(2.0).let { d -> d.copy(trials = d.trials.map { it.copy(scale = 2.0) }) }
        assertEquals("the usual batch is the measure", Lab().insight(rice(1.0)).now!!.mean, Lab().insight(family).now!!.mean, 1e-9)
    }
}
