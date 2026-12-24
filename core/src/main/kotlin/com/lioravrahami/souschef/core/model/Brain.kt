package com.lioravrahami.souschef.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max

/** What an amount measures. Decides how it is displayed, scaled and searched. */
@Serializable
enum class AmountKind { INGREDIENT, TIME, TEMPERATURE }

/**
 * One number of a recipe that can be turned: "water", "microwave time", "oven temperature".
 * Knobs belong to the recipe, not to a version, so what was learned about the water still counts
 * after the steps were reordered.
 */
@Serializable
data class Knob(
    /** Short readable id, unique within the recipe and stable forever: "water", "bake_time". */
    val id: String,
    val name: String,
    val kind: AmountKind,
    /**
     * Unit as written in today's recipe ("s" for waits), and always the unit of [min] and [max]. Limits that cannot be converted
     * (from cups to shakes) keep their own; they count again when the recipe does. See `Knobs.settle`.
     */
    val unit: String,
    /** True = experiments may change it; false = it always stays as in the current recipe. */
    val tuning: Boolean = true,
    /** Search range chosen for this knob; null = the default range around the current value. */
    val min: Double? = null,
    val max: Double? = null,
    val decidedBy: DecidedBy = DecidedBy.APP,
    /** Why it is fixed / why this range, shown to the cook. */
    val reason: String = "",
)

/**
 * "When this knob goes up by one notch (about 25 %, or 10 °C), this taste scale moves by [effect]."
 * +1 = clearly up, +2 = strongly up, negative = down. Soft prior knowledge for the optimizer.
 */
@Serializable
data class AxisLink(
    val axisId: String,
    val knobId: String,
    val effect: Double,
    val by: DecidedBy = DecidedBy.APP,
)

/** A hunch about where the sweet spot of a knob lies, e.g. from the comment "could use more lemon". */
@Serializable
data class Belief(
    val knobId: String,
    /** -1 = less would be better, +1 = more would be better, 0 = it is right as it is. */
    val direction: Double,
    /** 0..1 how sure. */
    val strength: Double,
    val reason: String = "",
    /** The run the hunch comes from; it is relative to the amounts of that run. Null = the current recipe. */
    val trialId: String? = null,
)

/** The next experiment, prepared in the background so that starting to cook never has to wait. */
@Serializable
data class ExperimentPlan(
    val versionId: String,
    /** One value per amount of the version, like [Trial.values]. */
    val values: List<Double>,
    /** One or two sentences for the cook: what this experiment tries to find out. */
    val why: String,
    val kind: PlanKind = PlanKind.EXPERIMENT,
    /** Predicted score and its uncertainty (one standard deviation), when the model can tell. */
    val expected: Double? = null,
    val spread: Double? = null,
    val madeAt: Long = System.currentTimeMillis(),
    /** Identifies the state of the recipe the plan was made for; a plan with another value is stale. */
    val basis: String = "",
    /** True when Sous Chef (the AI) has looked at the plan and approved or adjusted it. */
    val checked: Boolean = false,
    /** What the cook has asked for, when [kind] is [PlanKind.REQUESTED]. Everything else is as in the recipe on the day it is cooked. */
    val wish: List<WishedAmount> = emptyList(),
)

/** "Next time 400 g of water": one amount, in the unit the recipe had when it was said. */
@Serializable
data class WishedAmount(val knobId: String, val value: Double, val unit: String)

@Serializable
enum class PlanKind {
    /** The recipe as it is, because there is no rated run to compare with yet. */
    BASELINE,
    EXPERIMENT,

    /** The cook (or a comment) asked for exactly this. */
    REQUESTED,

    /** Everything is fixed, or nothing worth trying is left: just the current recipe. */
    NOTHING_TO_TRY,
}

/** Everything the app has worked out about a recipe. Stored as one JSON column, so it can grow freely. */
@Serializable
data class Brain(
    val knobs: List<Knob> = emptyList(),
    val links: List<AxisLink> = emptyList(),
    val beliefs: List<Belief> = emptyList(),
    val next: ExperimentPlan? = null,
    /** Fingerprint of the steps Sous Chef has already looked at (ranges, links, what not to touch); null = never. */
    val studied: String? = null,
    /** Versions the cook has rewritten: the id of the old one to the id of the one that took its place. */
    val rewritten: Map<String, String> = emptyMap(),
    /** The same for other steps it has seen, the latest first: older ones, and those of the other versions. They are not worth a question of their own. */
    val known: List<String> = emptyList(),
    /** What Sous Chef is not asked about any more, because no answer was of any use. Something new, or the cook, starts afresh. */
    val setAside: Matter? = null,
)

/**
 * What there is to ask Sous Chef about. Every question costs the cook a bit of their plan, so the same matter is not asked about
 * twice while there is hope for an answer.
 */
@Serializable
data class Matter(
    /** Fingerprint of the wording of the steps. */
    val steps: String,
    /** The runs nobody has read yet, each with a mark of its comment: other words are another matter. */
    val comments: Map<String, Int> = emptyMap(),
) {
    /** Whether whoever asks about this asks about all of [other] as well. A run may have been deleted since. */
    fun covers(other: Matter): Boolean = steps == other.steps && other.comments.all { (run, mark) -> comments[run] == mark }
}

/**
 * An entry of the recipe's lab notebook: something Sous Chef or the app decided, in one sentence,
 * with enough detail to undo it.
 */
@Serializable
data class LabNote(
    val id: String = newId(),
    val recipeId: String,
    /** The run that led to it, if any. */
    val trialId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val by: DecidedBy,
    val text: String,
    /** The change behind the note; null for a plain remark. */
    val change: LabChange? = null,
    val undone: Boolean = false,
)

/** A reversible change. Each one carries what was there before. */
@Serializable
sealed class LabChange {
    /** Fixed / released a knob or changed its range. */
    @Serializable
    @SerialName("knob")
    data class KnobChanged(val before: Knob, val after: Knob) : LabChange()

    /** New numbers became the recipe (a run beat it, or the cook edited it). */
    @Serializable
    @SerialName("recipe")
    data class RecipeImproved(
        val versionId: String,
        val before: List<Double>,
        val after: List<Double>,
        /** The version that was current before, when that changed too. */
        val previousVersionId: String? = null,
        /** The version had been put away before it became the recipe. */
        val wasPutAway: Boolean = false,
        /** When the cook took it back. Runs that were known by then do not bring it back. */
        val takenBackAt: Long? = null,
    ) : LabChange() {
        /** Whether [values] have everything that was changed. Other amounts may have moved on, and numbers in a text are rounded a little. */
        fun isIn(values: List<Double>): Boolean = values.size == before.size && values.size == after.size &&
            values.indices.all { before[it] == after[it] || abs(values[it] - after[it]) <= 1e-3 * max(1.0, abs(after[it])) }
    }

    /** A run is ignored or counts less. */
    @Serializable
    @SerialName("trust")
    data class TrustChanged(val trialId: String, val before: Double, val after: Double) : LabChange()

    /** Sous Chef wrote a new version of the steps. */
    @Serializable
    @SerialName("version")
    data class VersionAdded(val versionId: String) : LabChange()

    /** A new taste scale to rate. */
    @Serializable
    @SerialName("axis")
    data class AxisAdded(val axis: RatingAxis) : LabChange()

    /** The app has learned how much an ingredient weighs. It counts for all recipes, so the weight itself is not stored with this one. */
    @Serializable
    @SerialName("weight")
    data class WeightLearned(val ingredient: String) : LabChange()
}

/** A number with its uncertainty (one standard deviation). */
@Serializable
data class Estimate(val mean: Double, val sd: Double)

/** What the optimizer has learned about a recipe; everything the "what I learned" screen draws. */
@Serializable
data class Insight(
    val runsUsed: Int,
    /** Expected score of the recipe as it is now. */
    val now: Estimate?,
    /** Expected score of the best recipe the model can imagine within the ranges. */
    val possible: Estimate?,
    val knobs: List<KnobInsight> = emptyList(),
)

/** The predicted effect of one knob, everything else staying as in the current recipe. */
@Serializable
data class KnobInsight(
    val knobId: String,
    /** 0 = makes no difference, 1 = the knob that matters most. */
    val importance: Double,
    /** Grid over the knob's range, in the knob's unit, ascending. */
    val x: List<Double>,
    /** Predicted score at each [x] with an 80 % band. */
    val mean: List<Double>,
    val low: List<Double>,
    val high: List<Double>,
    /** The sweet spot lies in here with about 80 % probability. */
    val sweetFrom: Double,
    val sweetTo: Double,
)

/** How daring experiments are. */
@Serializable
enum class Boldness { CAREFUL, BALANCED, BOLD }
