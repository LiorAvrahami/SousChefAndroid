package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.optimizer.Lab

/** Where recipes live. The app implements it with the database, tests with a map. */
interface LabStore {
    suspend fun details(recipeId: String): RecipeDetails?

    /** Recipes (not in the trash) that Sous Chef has something to read in: rated runs with `readAt == null`, or unstudied steps. */
    suspend fun unread(): List<String>

    /**
     * Atomically replaces a recipe's state: reads it fresh, applies [change] and stores the difference.
     * Returns the new state, or null when the recipe is gone. [change] must be quick and may run twice.
     */
    suspend fun update(recipeId: String, change: (RecipeDetails) -> RecipeDetails): RecipeDetails?

    /** Remembers ingredient weights estimated by the AI. */
    suspend fun remember(weights: List<WeightEstimate>)

    /** Questions whose answers have not arrived yet. */
    suspend fun errands(): List<Errand>

    suspend fun saveErrand(errand: Errand)

    suspend fun removeErrand(errandId: String)
}

/** What a round brought, for a short message on screen. */
data class LabReport(
    /** The run that just became the recipe, if any. */
    val newBestTrialId: String? = null,
    val plan: ExperimentPlan? = null,
    /** The question Sous Chef is still thinking about, if any. */
    val thinking: Errand? = null,
    /** Set when the AI could not be asked; everything else still worked. */
    val aiProblem: LlmException? = null,
)

/**
 * The hybrid loop: the optimizer does the numbers, Sous Chef does the understanding.
 *
 * After every rated run: 1. better numbers become the recipe; 2. the optimizer plans the next experiment, so there is always
 * one ready; 3. Sous Chef is asked, once, about the comment, the knobs and that draft; 4. when the answer arrives (seconds or minutes later)
 * its decisions are checked and applied, and the optimizer plans again within them. Without an AI, steps 3 and 4 are skipped
 * and made up for later by [catchUp].
 */
class Laboratory(
    private val store: LabStore,
    /** Asked for anew each time, because the pantry it works with can change. */
    private val lab: () -> Lab,
    /** Null while no AI is connected. */
    private val messenger: () -> ChefMessenger?,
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
     * spot (never waits for the AI). Null when the recipe does not exist or has no steps.
     */
    suspend fun nextExperiment(recipeId: String): ExperimentPlan? = TODO()

    /**
     * Looks for answers to all open questions and applies them. Returns true while some are still open. Cheap; call it every
     * few seconds while the app is open and an errand is out, and from a background job otherwise. Questions without an
     * answer for [GIVE_UP_MS] are dropped, so that [catchUp] can ask again.
     */
    suspend fun collectAnswers(): Boolean = TODO()

    /**
     * Collects answers, then asks about everything that is still unread and has no open question (app start, network back).
     */
    suspend fun catchUp(): Unit = TODO()

    /** Takes back a lab note's change and plans again. */
    suspend fun undo(recipeId: String, noteId: String): Unit = TODO()

    companion object {
        /** An answer that takes longer than this is lost (usage limit reached, task paused ...). */
        const val GIVE_UP_MS: Long = 3L * 60 * 60 * 1000
    }
}
