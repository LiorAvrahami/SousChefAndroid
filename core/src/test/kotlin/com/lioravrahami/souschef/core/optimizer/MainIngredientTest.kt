package com.lioravrahami.souschef.core.optimizer

import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.units.Pantry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test

class MainIngredientTest {
    private val pantry = Pantry()

    private fun recipe(vararg steps: Step): RecipeDetails {
        val (recipe, versions) = Knobs.sync(Recipe(id = "r", name = "R", createdAt = 0), listOf(RecipeVersion(id = "v", recipeId = "r", name = "Original", steps = steps.toList(), createdAt = 0)))
        return RecipeDetails(recipe, versions, emptyList())
    }

    private fun RecipeDetails.fixed() = brain.knobs.filter { !it.tuning }.map { it.id }

    @Test
    fun theOthersAreMeasuredAgainstIt() {
        fun held(vararg texts: String) = MainIngredient.hold(recipe(*texts.map { Step.Text(it) }.toTypedArray()), pantry).fixed()
        assertEquals(listOf("flour"), held("Mix 500[g] flour, 350[g] water and 10[g] salt", "Bake at 230[°C] for 40[min]"))
        assertEquals(listOf("rice"), held("Put 1[cups] rice into a bowl", "Add 1.75[cups] water", "Microwave for 15[min]"))
        assertEquals(listOf("flour"), held("Whisk 2[] eggs with 300[ml] milk", "Add 200[g] flour"))
        assertEquals("tea is water", listOf("water"), held("Boil 300[ml] water", "Add 1[tsp] jasmine leaves"))
        assertEquals("salt belongs to a steak nobody has weighed", emptyList<String>(), held("Rub the steak with 5[g] salt", "Fry it for 3[min]"))
        assertEquals(emptyList<String>(), held("Wait 3[min]"))
        assertEquals(listOf("קמח"), held("מערבבים 500[g] קמח עם 300[ml] מים"))
    }

    @Test
    fun whoeverHasDecidedIsRight() {
        val bread = recipe(Step.Text("Mix 500[g] flour and 350[g] water"))
        val decided = bread.copy(recipe = bread.recipe.copy(brain = bread.brain.copy(knobs = bread.brain.knobs.map { if (it.id == "flour") it.copy(decidedBy = DecidedBy.COOK) else it })))
        assertSame(decided, MainIngredient.hold(decided, pantry))
        val held = MainIngredient.hold(bread, pantry)
        assertSame("once is enough", held, MainIngredient.hold(held, pantry))
    }

    @Test
    fun aRewrittenRecipeGetsANewOne() {
        val held = MainIngredient.hold(recipe(Step.Text("Mix 500[g] flour and 350[g] water")), pantry)
        val steps = Knobs.assign(listOf(Step.Text("Mix 400[g] semolina and 350[g] water")), held.brain.knobs, held.versions[0].steps)
        val rewritten = held.copy(recipe = held.recipe.copy(brain = held.brain.copy(knobs = steps.knobs)), versions = listOf(held.versions[0].copy(steps = steps.steps)))
        val main = MainIngredient.hold(rewritten, pantry)
        val heldNow = main.fixed()
        assertEquals(1, heldNow.size)
        assertEquals("the semolina", 400.0, com.lioravrahami.souschef.core.recipe.RecipeText.amounts(main.current!!.steps).first { it.knobId == heldNow[0] }.value, 0.0)
    }
}
