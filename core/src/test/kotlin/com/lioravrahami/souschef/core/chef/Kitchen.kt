package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.Knob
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

    fun bread(vararg extra: Step): RecipeDetails = recipe(
        "bread",
        Step.Text("Mix 500[g] flour, 350[g] water and 10[g] salt"),
        Step.Wait("Let the dough rise", 3600),
        Step.Text("Bake at 230[°C] for 40[min]"),
        *extra,
    )

    /** A recipe nobody has cooked yet. Its only version is called "original". */
    fun recipe(id: String, vararg steps: Step): RecipeDetails {
        val (recipe, versions) = Knobs.sync(
            Recipe(id = id, name = id.replaceFirstChar { it.uppercase() }, createdAt = START),
            listOf(RecipeVersion(id = "original", recipeId = id, name = "Original", steps = steps.toList(), createdAt = START)),
        )
        return RecipeDetails(recipe, versions, emptyList())
    }

    fun RecipeDetails.withKnob(id: String, change: (Knob) -> Knob): RecipeDetails {
        checkNotNull(knob(id)) { "$id is not one of ${brain.knobs.map { it.id }}" }
        return copy(recipe = recipe.copy(brain = brain.copy(knobs = brain.knobs.map { if (it.id == id) change(it) else it })))
    }

    /** The cook has switched the tweaks of an amount off. */
    fun RecipeDetails.fixed(id: String) = withKnob(id) { it.copy(tuning = false, decidedBy = DecidedBy.COOK, reason = "") }

    /** The cook has said how far experiments may go, in the unit of the recipe. */
    fun RecipeDetails.limited(id: String, low: Double, high: Double) =
        withKnob(id) { it.copy(min = low, max = high, unit = amount(id).unit, decidedBy = DecidedBy.COOK, reason = "") }

    private fun RecipeDetails.amount(knobId: String) = RecipeText.amounts(current!!.steps).first { it.knobId == knobId }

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

    fun RecipeDetails.now(knobId: String): Double = amount(knobId).value

    fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject
}
