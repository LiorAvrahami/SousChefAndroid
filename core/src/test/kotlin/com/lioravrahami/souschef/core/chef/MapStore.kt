package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.units.IngredientFact
import com.lioravrahami.souschef.core.units.Pantry

/** A pretend database. */
internal class MapStore(vararg recipes: RecipeDetails) : LabStore {
    val all = recipes.associateBy { it.recipe.id }.toMutableMap()
    val open = mutableListOf<Errand>()
    val weights = mutableListOf<WeightEstimate>()

    /** What there is to know about weights, as the app stores it. */
    val pantry get() = Pantry(weights.map { IngredientFact(it.ingredient, it.gramsPerCup?.div(236.6), it.gramsPerPiece) } + leftOpen.map { IngredientFact(it, measured = true) })
    private val leftOpen = mutableSetOf<String>()
    override suspend fun details(recipeId: String) = all[recipeId]
    override suspend fun recipes() = all.values.filter { it.recipe.deletedAt == null }.map { it.recipe.id }
    override suspend fun unread() = all.values.filter { it.needsReading }.map { it.recipe.id }
    override suspend fun update(recipeId: String, change: (RecipeDetails) -> RecipeDetails) =
        all[recipeId]?.let(change)?.let { Knobs.settle(it) }?.also { all[recipeId] = it }
    override suspend fun remember(weights: List<WeightEstimate>) { this.weights += weights }
    override suspend fun forget(ingredient: String) { if (weights.removeAll { it.ingredient == ingredient }) leftOpen += ingredient }
    override suspend fun errands() = open.toList()
    override suspend fun saveErrand(errand: Errand) { open.removeAll { it.id == errand.id }; open += errand }
    override suspend fun removeErrand(errandId: String) { open.removeAll { it.id == errandId } }
}
