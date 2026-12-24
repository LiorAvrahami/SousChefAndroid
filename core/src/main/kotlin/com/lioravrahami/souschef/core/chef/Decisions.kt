package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import kotlinx.serialization.Serializable

/**
 * What Sous Chef (the AI) wants to change after reading a recipe and its runs. Plain data: it is
 * produced from a model's reply, checked by [DecisionRules] and only then applied to the recipe.
 */
@Serializable
data class Decisions(
    val runs: List<RunReading> = emptyList(),
    val knobs: List<KnobDecision> = emptyList(),
    val links: List<LinkDecision> = emptyList(),
    val beliefs: List<BeliefDecision> = emptyList(),
    val newAxes: List<AxisDecision> = emptyList(),
    /** At most one: the cook asked to try exactly this next time. */
    val nextTry: List<NextTry> = emptyList(),
    /** At most one: a structural idea (reorder, add, remove a step). */
    val newVersion: List<VersionIdea> = emptyList(),
    /** Weights of ingredients the app does not know. */
    val weights: List<WeightEstimate> = emptyList(),
    /** At most one: the opinion about the experiment the optimizer has drafted. */
    val planReview: List<PlanReview> = emptyList(),
    /** One or two friendly sentences for the cook; may be blank. */
    val message: String = "",
)

/** What a comment really says about a run. */
@Serializable
data class RunReading(
    val trialId: String,
    /** Axis id -> -2..+2 as far as the comment tells. */
    val axes: Map<String, Double> = emptyMap(),
    /** 1 = fine; 0 = ignore, something went wrong that has nothing to do with the amounts. */
    val trust: Double = 1.0,
    val why: String = "",
)

/** Start or stop tweaking a knob, or change how far it may go. */
@Serializable
data class KnobDecision(
    val knobId: String,
    val tuning: Boolean,
    /** Both or neither; in the knob's unit. */
    val min: Double? = null,
    val max: Double? = null,
    val why: String,
)

@Serializable
data class LinkDecision(val axisId: String, val knobId: String, val effect: Double)

@Serializable
data class BeliefDecision(
    val knobId: String,
    /** -1 less, 0 keep, +1 more. */
    val direction: Double,
    /** 0..1 */
    val strength: Double,
    val why: String,
    val trialId: String? = null,
)

@Serializable
data class AxisDecision(val id: String, val lowLabel: String, val highLabel: String, val why: String)

@Serializable
data class NextTry(
    /** Knob id -> value in the knob's unit; all other knobs as in the current recipe. */
    val values: Map<String, Double>,
    val why: String,
)

/** The AI as second pair of eyes: is the optimizer's draft edible, safe and not too much at once? */
@Serializable
data class PlanReview(
    val ok: Boolean,
    /** Tighter limits that would make the plan sensible; only when not [ok]. */
    val limits: List<KnobLimit> = emptyList(),
    /** One or two sentences for the cook: what this experiment is about. */
    val why: String = "",
)

@Serializable
data class KnobLimit(val knobId: String, val min: Double, val max: Double)

@Serializable
data class VersionIdea(val basedOnVersionId: String, val name: String, val steps: List<Step>, val why: String)

@Serializable
data class WeightEstimate(val ingredient: String, val gramsPerCup: Double? = null, val gramsPerPiece: Double? = null)

/**
 * The AI is never trusted: every decision is checked against the recipe before it counts.
 *
 * Applying is a pure function on the *current* state, so decisions made while the cook was editing
 * are re-checked against what the recipe looks like now.
 */
object DecisionRules {
    data class Applied(
        /** The new state, including new lab notes (and `readAt` set on the runs that were read). */
        val details: RecipeDetails,
        /** Decisions that were dropped and why, for logs and tests. */
        val rejected: List<String>,
        /** Ingredient weights to remember, already sanity-checked. */
        val weights: List<WeightEstimate>,
    )

    /**
     * Rules:
     * - anything the cook decided ([com.lioravrahami.souschef.core.model.DecidedBy.COOK]) is never overridden;
     * - unknown ids are dropped; effects are limited to -2..2, trust and strength to 0..1;
     * - a range must be positive, ordered, contain the current value (it is widened to) and stay within a fifth to
     *   five times the current value; food-safety limits (`Safety`) cannot be loosened;
     * - decisions that change nothing leave no note; at least one knob stays tunable unless the reply fixes them all with reasons;
     * - a new version keeps every knob the cook fixed, changes at least one step, and is not a duplicate of an existing version;
     * - trust 0 needs a reason; the cook's own axis answers are never overwritten;
     * - limits of a [PlanReview] become knob ranges under the same rules (its text is used by [Laboratory], not here);
     * - every applied change gets one lab note in plain words with the `LabChange` needed to undo it.
     */
    fun apply(details: RecipeDetails, decisions: Decisions, readTrialIds: Set<String>, now: Long): Applied = TODO()

    /**
     * Takes back the change of lab note [noteId] and marks it undone. What the cook takes back counts as decided
     * by the cook. Returns the unchanged details when it cannot be undone any more.
     */
    fun undo(details: RecipeDetails, noteId: String): RecipeDetails = TODO()
}
