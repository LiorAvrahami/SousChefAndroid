package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.optimizer.Lab

/** Where recipes live. The app implements it with the database, tests with a map. */
interface LabStore {
    suspend fun details(recipeId: String): RecipeDetails?

    /** Ids of recipes with something Sous Chef has not read yet (unread rated runs, unstudied steps). */
    suspend fun unfinished(): List<String>

    /**
     * Atomically replaces a recipe's state: reads it fresh, applies [change] and stores the difference.
     * Returns the new state, or null when the recipe is gone. [change] must be quick and may run twice.
     */
    suspend fun update(recipeId: String, change: (RecipeDetails) -> RecipeDetails): RecipeDetails?

    /** Remembers ingredient weights estimated by the AI. */
    suspend fun remember(weights: List<WeightEstimate>)
}

/** What a round of thinking brought, for a short message on screen. */
data class LabReport(
    /** The run that just became the recipe, if any. */
    val newBestTrialId: String? = null,
    val plan: ExperimentPlan? = null,
    /** Set when the AI could not be asked; everything else still worked. */
    val aiProblem: LlmException? = null,
)

/**
 * The hybrid loop: the optimizer does the numbers, Sous Chef does the understanding.
 *
 * After every rated run: 1. better numbers become the recipe; 2. Sous Chef reads the comment and tidies
 * up what may be tweaked; 3. the optimizer plans the next experiment; 4. Sous Chef double-checks the plan (one
 * correction round at most) and explains it. Without an API key or network, 2 and 4 are skipped and made up for
 * later by [catchUp].
 */
class Laboratory(
    private val store: LabStore,
    private val lab: Lab,
    /** Null while the AI is switched off. */
    private val chef: () -> SousChef?,
    private val boldness: () -> Boldness,
    private val now: () -> Long = System::currentTimeMillis,
) {
    /** To be called after a run was rated, edited or deleted. Never throws except for cancellation. */
    suspend fun afterRun(recipeId: String): LabReport = TODO()

    /** To be called after the recipe itself changed (created, edited, knobs changed by hand, wishes changed). */
    suspend fun afterEdit(recipeId: String): LabReport = TODO()

    /** "Think again", even when nothing is unread. */
    suspend fun thinkAgain(recipeId: String): LabReport = TODO()

    /**
     * The experiment to cook right now: the prepared plan if it still fits, else a fresh one computed on the
     * spot (without waiting for the AI). Null when the recipe does not exist or has no steps.
     */
    suspend fun nextExperiment(recipeId: String): ExperimentPlan? = TODO()

    /** Works off everything that was left unread (called when the app starts and when the network is back). */
    suspend fun catchUp(): Unit = TODO()

    /** Takes back a lab note's change and re-plans. */
    suspend fun undo(recipeId: String, noteId: String): Unit = TODO()
}
