package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.Kitchen.fixed
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialExtra
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

/** Sous Chef has an idea with 14 g of salt, and only then the cook says that the 10 g of today's recipe stay as they are. */
class IdeasAfterwardsTest {
    private val now = Kitchen.START + 100 * Kitchen.DAY
    private val bread = Kitchen.bread().cooked("run1", 7.0, "bland", mode = TrialMode.BEST)

    private fun RecipeDetails.withIdea(salt: String, last: String = "Let it cool"): RecipeDetails {
        val steps = listOf(Step.Text("Mix 500[g] flour, 350[g] water and $salt[g] salt"), Step.Wait("Let the dough rise", 3600), Step.Text("Bake at 230[°C] for 40[min]"), Step.Text(last))
        return DecisionRules.apply(this, Decisions(newVersion = listOf(VersionIdea("original", "Another bread", steps, "Bland."))), setOf("run1"), now).details
    }

    private fun RecipeDetails.begun(status: TrialStatus, score: Double? = null, trust: Double = 1.0, scale: Double = 1.0) = versions.last().let { idea ->
        copy(
            trials = trials + Trial(
                id = "of-the-idea", recipeId = "bread", versionId = idea.id, values = RecipeText.values(idea.steps), status = status, mode = TrialMode.EXPLORE,
                createdAt = now + 1, finishedAt = now + 2, overallScore = score, scale = scale, extra = TrialExtra(trust = trust),
            ),
        )
    }

    private suspend fun saltOfTheNextExperiment(recipe: RecipeDetails): Double {
        val store = MapStore(recipe)
        val lab = Laboratory(store, { Lab() }, { null }, { Boldness.BALANCED }, { now + Kitchen.DAY })
        lab.afterEdit("bread")
        val next = lab.nextExperiment("bread")!!
        val salt = RecipeText.amounts(store.all["bread"]!!.version(next.versionId)!!.steps).first { it.name == "salt" }
        return next.values[salt.index]
    }

    @Test
    fun itIsPassedOver() = runTest {
        val saltier = bread.withIdea("14")
        assertEquals("the idea comes next", 14.0, saltOfTheNextExperiment(saltier), 0.0)
        assertEquals(10.0, saltOfTheNextExperiment(saltier.fixed("salt")), 0.0)
        assertEquals("begun and thrown away", 10.0, saltOfTheNextExperiment(saltier.begun(TrialStatus.ABORTED).fixed("salt")), 0.0)
        assertEquals("a run that does not count", 10.0, saltOfTheNextExperiment(saltier.begun(TrialStatus.DONE, 2.0, trust = 0.0).fixed("salt")), 0.0)
        assertEquals("three times as much", 10.0, saltOfTheNextExperiment(saltier.begun(TrialStatus.DONE, 6.0, scale = 3.0).fixed("salt")), 0.0)
    }

    /** The cook has written 8 g into the recipe since, and that is what stays. */
    @Test
    fun whatStaysIsTheAmountOfToday() = runTest {
        val original = bread.version("original")!!
        val rewritten = bread.withIdea("10").let { d ->
            val new = Knobs.assign(listOf(Step.Text("Mix 500[g] flour, 350[g] water, 5[g] cumin and 8[g] salt")) + original.steps.drop(1), d.brain.knobs, original.steps)
            d.copy(
                recipe = d.recipe.copy(currentVersionId = "new", brain = d.brain.copy(knobs = new.knobs, rewritten = mapOf("original" to "new"))),
                versions = d.versions.map { if (it.id == "original") it.copy(archived = true) else it } +
                    original.copy(id = "new", name = "With cumin", steps = new.steps, parentVersionId = "original", createdAt = now + 1),
            )
        }
        assertEquals(8.0, saltOfTheNextExperiment(rewritten.fixed("salt")), 0.0)
    }

    /** Two ways to bake it, each with its own salt. An idea about the other one leaves its salt as it is, so nobody minds. */
    @Test
    fun theOtherWayHasItsOwnAmounts() = runTest {
        val idea = bread.withIdea("10")
        val original = bread.version("original")!!
        val lessSalt = RecipeText.values(original.steps).toMutableList().also { it[2] = 8.0 }
        val today = original.copy(id = "today", name = "Less salt", steps = RecipeText.withValues(original.steps, lessSalt), createdAt = now + 1)
        val two = idea.copy(recipe = idea.recipe.copy(currentVersionId = "today"), versions = idea.versions + today).cooked("run2", 7.0, "fine")
        assertEquals(10.0, saltOfTheNextExperiment(two.fixed("salt")), 0.0)
    }
}
