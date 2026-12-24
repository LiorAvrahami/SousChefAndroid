package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Insight
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.recipe.PastedRecipe
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/** Why Sous Chef is asked to think. */
@Serializable
enum class Occasion {
    /** The recipe is new or its steps changed: decide what is worth tweaking, sensible ranges, links, weights. */
    NEW_RECIPE,

    /** One or more runs were rated and commented. */
    AFTER_RUN,

    /** The cook pressed "think again" (after changing the wishes, for example). */
    ASKED,
}

/**
 * The language model behind the scenes, as pure text in, data out: this object words the questions and reads the answers;
 * a [ChefMessenger] carries them.
 *
 * The model never invents the numbers of an experiment, that is the optimizer's job. It reads comments and wishes, decides what is
 * worth tweaking and how far, and looks over the optimizer's draft. One question per cooking has to be enough: it runs on the
 * cook's own Claude plan.
 */
object SousChef {
    /**
     * The question about a recipe: steps, knobs with ranges and who decided them, all runs with amounts, scores, answers and
     * comments (unread ones marked), what the optimizer has learned, its [draft] for the next experiment, earlier decisions
     * including those the cook took back, and the cook's wishes. At most about 50 000 characters, dropping the oldest runs first.
     */
    fun question(details: RecipeDetails, occasion: Occasion, insight: Insight?, draft: ExperimentPlan?): LlmRequest = TODO()

    /** Reads the answer to [question]. Tolerant: unusable parts are left out. Throws [LlmException] when nothing is usable. */
    fun decisions(answer: JsonObject, details: RecipeDetails): Decisions = TODO()

    /** The question that turns any pasted recipe text (any language, any layout) into clean steps with amounts and waits. */
    fun importQuestion(text: String): LlmRequest = TODO()

    fun importedRecipe(answer: JsonObject): PastedRecipe = TODO()

    /** A tiny question to check the connection; the answer has a friendly `message`. */
    fun testQuestion(): LlmRequest = TODO()

    fun testMessage(answer: JsonObject): String = TODO()
}
