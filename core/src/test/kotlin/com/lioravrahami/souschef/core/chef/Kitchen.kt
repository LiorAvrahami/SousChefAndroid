package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject

/** A recipe to play with in tests. */
internal object Kitchen {
    const val DAY = 24L * 3600 * 1000
    const val START = 1_790_000_000_000

    fun bread(vararg extra: Step): RecipeDetails {
        val steps = listOf(
            Step.Text("Mix 500[g] flour, 350[g] water and 10[g] salt"),
            Step.Wait("Let the dough rise", 3600),
            Step.Text("Bake at 230[°C] for 40[min]"),
        ) + extra
        val (recipe, versions) = Knobs.sync(
            Recipe(id = "bread", name = "Bread", createdAt = START),
            listOf(RecipeVersion(id = "original", recipeId = "bread", name = "Original", steps = steps, createdAt = START)),
        )
        return RecipeDetails(recipe, versions, emptyList())
    }

    /** The recipe with one more rated run; [changes] are knob id to value, everything else as in the current recipe. */
    fun RecipeDetails.cooked(
        id: String,
        score: Double,
        comment: String = "",
        axes: Map<String, Double> = emptyMap(),
        mode: TrialMode = TrialMode.EXPLORE,
        vararg changes: Pair<String, Double>,
    ): RecipeDetails {
        val version = current!!
        val values = RecipeText.amounts(version.steps).map { a -> changes.toMap()[a.knobId] ?: a.value }
        val at = START + (trials.size + 1) * DAY
        return copy(
            trials = trials + Trial(
                id = id, recipeId = recipe.id, versionId = version.id, values = values, status = TrialStatus.DONE, mode = mode,
                createdAt = at, finishedAt = at, overallScore = score, axes = axes, notes = comment,
            ),
        )
    }

    fun RecipeDetails.now(knobId: String): Double = RecipeText.amounts(current!!.steps).first { it.knobId == knobId }.value

    fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject
}
