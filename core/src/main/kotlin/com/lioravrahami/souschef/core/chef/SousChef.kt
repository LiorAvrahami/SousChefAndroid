package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Insight
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.recipe.PastedRecipe

/** Why Sous Chef is asked to think. */
enum class Occasion {
    /** The recipe is new or its steps changed: decide what is worth tweaking, sensible ranges, links, weights. */
    NEW_RECIPE,

    /** One or more runs were rated and commented. */
    AFTER_RUN,

    /** The cook pressed "think again" (after changing the wishes, for example). */
    ASKED,
}

/** The AI's opinion about a planned experiment. */
data class PlanReview(
    val ok: Boolean,
    /** Knob id -> tighter limits (in the knob's unit) that would make the plan sensible; only when not [ok]. */
    val limits: Map<String, ClosedFloatingPointRange<Double>> = emptyMap(),
    /** One or two sentences for the cook: what this experiment is about. Blank = keep the app's own text. */
    val why: String = "",
)

/**
 * The language model behind the scenes. It never invents the numbers of an experiment (that is the optimizer's job);
 * it reads comments and wishes, decides what is worth tweaking, and double-checks the optimizer's plans.
 */
class SousChef(private val llm: LlmClient) {
    /** Reads the recipe, all runs and the unread comments, and returns what should change. */
    suspend fun organize(details: RecipeDetails, occasion: Occasion, insight: Insight?): Decisions = TODO()

    /** Second pair of eyes: is [plan] edible, safe and not too much at once? Also words it for the cook. */
    suspend fun review(details: RecipeDetails, plan: ExperimentPlan, insight: Insight?): PlanReview = TODO()

    /** Turns any pasted recipe text (any language, any layout) into clean steps with amounts and waits. */
    suspend fun importRecipe(text: String): PastedRecipe = TODO()
}
