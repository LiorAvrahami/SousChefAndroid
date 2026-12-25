package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.chef.Laboratory
import com.lioravrahami.souschef.core.chef.MapStore
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.recipe.RecipeText
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What the experiments are for: the food gets better, and dinner stays dinner on the way there. Cooks many meals in
 * [SimulatedKitchen]s, whose perfect recipes nobody knows. Everything is repeatable, so if this fails after a change of the
 * optimizer, the change made it worse.
 */
class ManyDinnersTest {
    private class Season(
        /** How much of the possible improvement was found: 0 is the recipe as it was, 1 the best there is. */
        val found: Double,
        /** Points of the final recipe, compared with the first. */
        val gain: Double,
        /** Points of the meals on the way, on average, compared with the first recipe. */
        val meals: Double,
    )

    private fun season(family: SimulatedKitchen.Family, seed: Int): Season = runBlocking {
        val kitchen = SimulatedKitchen(family, seed)
        val id = kitchen.recipe.recipe.id
        val store = MapStore(kitchen.recipe)
        var clock = 0L
        val laboratory = Laboratory(store, { Lab() }, { null }, { Boldness.BALANCED }, { clock })
        val meals = List(DINNERS) {
            clock = (it + 1) * 86_400_000L
            val plan = checkNotNull(laboratory.nextExperiment(id))
            val trial = kitchen.cook(store.all.getValue(id), plan.values)
            store.update(id) { details -> details.copy(trials = details.trials + trial) }
            laboratory.afterRun(id)
            kitchen.trueScore(plan.values)
        }
        val now = kitchen.trueScore(RecipeText.values(store.all.getValue(id).current!!.steps))
        Season((now - kitchen.written) / (kitchen.best - kitchen.written), now - kitchen.written, meals.average() - kitchen.written)
    }

    @Test
    fun theFoodGetsBetter() {
        val seasons = listOf(SimulatedKitchen.Family.FAULTS, SimulatedKitchen.Family.CLIFF, SimulatedKitchen.Family.RATIO)
            .flatMap { family -> (1..2).map { seed -> season(family, seed).also { println("$family $seed: found %.2f, gain %.2f, meals %.2f".format(it.found, it.gain, it.meals)) } } }
        assertTrue("found only ${seasons.map { it.found }}", seasons.map { it.found }.average() > 0.5)
        assertTrue("the meals were ${seasons.map { it.meals }}", seasons.map { it.meals }.average() > 0.0)
    }

    @Test
    fun aGoodRecipeIsNotSpoiled() {
        val seasons = (1..3).map { seed -> season(SimulatedKitchen.Family.ALREADY_GOOD, seed).also { println("$seed: gain %.2f, meals %.2f".format(it.gain, it.meals)) } }
        assertTrue("now ${seasons.map { it.gain }}", seasons.all { it.gain > -0.7 })
        assertTrue("the meals were ${seasons.map { it.meals }}", seasons.map { it.meals }.average() > -1.5)
    }

    private companion object {
        const val DINNERS = 8
    }
}
