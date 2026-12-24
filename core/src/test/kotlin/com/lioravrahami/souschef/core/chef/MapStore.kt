package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.RecipeDetails

/** A pretend database. */
internal class MapStore(vararg recipes: RecipeDetails) : LabStore {
    val all = recipes.associateBy { it.recipe.id }.toMutableMap()
    val open = mutableListOf<Errand>()
    val weights = mutableListOf<WeightEstimate>()
    override suspend fun details(recipeId: String) = all[recipeId]
    override suspend fun unread() = all.values.filter { it.needsReading }.map { it.recipe.id }
    override suspend fun update(recipeId: String, change: (RecipeDetails) -> RecipeDetails) = all[recipeId]?.let(change)?.also { all[recipeId] = it }
    override suspend fun remember(weights: List<WeightEstimate>) { this.weights += weights }
    override suspend fun forget(ingredient: String) { weights.removeAll { it.ingredient == ingredient } }
    override suspend fun errands() = open.toList()
    override suspend fun saveErrand(errand: Errand) { open.removeAll { it.id == errand.id }; open += errand }
    override suspend fun removeErrand(errandId: String) { open.removeAll { it.id == errandId } }
}
