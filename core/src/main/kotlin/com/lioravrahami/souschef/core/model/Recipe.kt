package com.lioravrahami.souschef.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.util.UUID

fun newId(): String = UUID.randomUUID().toString()

/**
 * One step of a recipe, as the cook wrote it.
 *
 * Amounts are written inside the text as a number followed by its unit in square brackets:
 * `Add 1.75[cups] water`. Every amount (and every wait) is a *knob* the app may tweak; the knob
 * ids stored next to the text keep an amount recognisable when the recipe is edited, reordered
 * or turned into another version. See `RecipeText` (parsing) and `Knobs` (id assignment).
 */
@Serializable
sealed class Step {
    /** An instruction. A time amount in it ("Bake 20[min]") also gives the step a timer. */
    @Serializable
    @SerialName("text")
    data class Text(
        val text: String,
        /** Old data only: positions of amounts the cook had locked. `Knobs.sync` turns them into fixed knobs. */
        val locked: List<Int> = emptyList(),
        /** Knob id of every bracketed amount in [text], in order. Empty until `Knobs.sync` has run. */
        val knobs: List<String> = emptyList(),
    ) : Step()

    /** A pure wait with a timer, e.g. "Let the dough rise". */
    @Serializable
    @SerialName("wait")
    data class Wait(
        val label: String = "",
        val seconds: Int,
        /** Old data only, see [Text.locked]. */
        val locked: Boolean = false,
        val knob: String = "",
    ) : Step()
}

/** A taste scale from -2 ([lowLabel]) to +2 ([highLabel]); 0 means "just right". */
@Serializable
data class RatingAxis(val id: String, val lowLabel: String, val highLabel: String)

object DefaultAxes {
    val all: List<RatingAxis> = listOf(
        RatingAxis("moisture", "Too dry", "Too wet"),
        RatingAxis("doneness", "Undercooked", "Burnt"),
        RatingAxis("salt", "Bland", "Too salty"),
    )
}

/** Who made a decision. The cook always wins: nothing decided by [COOK] is ever changed by [CHEF] or [APP]. */
@Serializable
enum class DecidedBy {
    /** A built-in default. */
    APP,

    /** The AI ("Sous Chef"). */
    CHEF,

    /** The person using the app. */
    COOK,
}

@Serializable
data class Recipe(
    val id: String = newId(),
    val name: String,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    /** Non-null while the recipe sits in the trash. */
    val deletedAt: Long? = null,
    /** Extra taste scales of this recipe, on top of [DefaultAxes]. */
    val customAxes: List<RatingAxis> = emptyList(),
    val notes: String = "",
    /** Standing wishes for Sous Chef, in the cook's words: "I like it less sweet. Never touch the yeast." */
    val wishes: String = "",
    /** The version that normal cooking uses. Null (old data) = decide from the runs, see [RecipeDetails.current]. */
    val currentVersionId: String? = null,
    /** What the optimizer and Sous Chef know and have decided about this recipe. */
    val brain: Brain = Brain(),
)

enum class VersionOrigin { MANUAL, AI, IMPORT }

/**
 * A structural variant of a recipe: its own list of steps (other order, added or removed steps).
 * Runs of one version differ only in amounts and times.
 *
 * [steps] always holds the best known numbers: when an experiment turns out better, its values
 * are written into the text. [original] keeps the version as it was first written.
 */
@Serializable
data class RecipeVersion(
    val id: String = newId(),
    val recipeId: String,
    val name: String,
    val steps: List<Step>,
    val parentVersionId: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    /** Archived versions are kept for history (and as evidence) but never cooked as experiments. */
    val archived: Boolean = false,
    val origin: VersionOrigin = VersionOrigin.MANUAL,
    val note: String = "",
    /** The steps as first written; null while the numbers were never changed. */
    val original: List<Step>? = null,
)

enum class TrialStatus { IN_PROGRESS, DONE, ABORTED }

/** How a run was started. The names are stored in databases and backups: never rename them. */
enum class TrialMode {
    /** Normal cooking of the current recipe. */
    BEST,

    /** An experiment planned by the optimizer. */
    EXPLORE,

    /** Old data only: an experiment suggested directly by an AI. */
    AI,

    /** Old data only: a version cooked exactly as written. */
    AS_WRITTEN,

    /** Not cooked with the app: the cook entered an earlier cooking from memory. */
    MEMORY;

    val isExperiment: Boolean get() = this == EXPLORE || this == AI
}

/**
 * One cooking ("run") of a version. While IN_PROGRESS it also carries the cooking session, so the
 * app can resume after being killed.
 */
@Serializable
data class Trial(
    val id: String = newId(),
    val recipeId: String,
    val versionId: String,
    /**
     * The amounts that were cooked, one per amount of the version (same order as
     * `RecipeText.amounts`), in the units written there and for a single batch ([scale] = 1).
     */
    val values: List<Double>,
    val status: TrialStatus,
    val mode: TrialMode,
    val createdAt: Long = System.currentTimeMillis(),
    val finishedAt: Long? = null,
    /** 0..10, null until rated. */
    val overallScore: Double? = null,
    /** Axis id -> -2..+2, only the scales the cook actually answered. */
    val axes: Map<String, Double> = emptyMap(),
    /** The cook's comment. */
    val notes: String = "",
    /** Why these amounts were chosen. */
    val rationale: String = "",
    /** While IN_PROGRESS: the page of the cook plan the cook is on. */
    val currentStep: Int = 0,
    /** Batch size: 0.5 = half, 2 = double. Applies to ingredients, not to times or temperatures. */
    val scale: Double = 1.0,
    val extra: TrialExtra = TrialExtra(),
) {
    /** The cook's answer on an axis, else what Sous Chef read in the comment, else null. */
    fun axis(axisId: String): Double? = axes[axisId] ?: extra.readAxes[axisId]
}

@Serializable
data class TrialExtra(
    /** What had been planned, when the cook reported different [Trial.values]. */
    val planned: List<Double>? = null,
    /** Axis feedback Sous Chef read out of the comment. The cook's own answers win over it. */
    val readAxes: Map<String, Double> = emptyMap(),
    /** 1 = a normal run; 0 = ignored by the optimizer ("I forgot it in the oven"); in between = shaky. */
    val trust: Double = 1.0,
    val trustReason: String = "",
    val trustBy: DecidedBy = DecidedBy.APP,
    /** When Sous Chef read this run; null = still unread. */
    val readAt: Long? = null,
    /** Seconds a wait kept running after its alarm before the cook stopped it, by amount index. */
    val overrun: Map<Int, Int> = emptyMap(),
    /** Pages of the cooking session whose wait is over (see `CookPage.key`). */
    val waited: Set<String> = emptySet(),
    /** The longest time a wait really took, in seconds, by amount index. "3 minutes on each side" is timed more than once. */
    val timed: Map<Int, Int> = emptyMap(),
    /** How long the last batch (or this side of the steak) has had so far, in seconds, by page: "not done yet" adds to that. */
    val lastBatch: Map<String, Int> = emptyMap(),
)

/** A recipe with everything that belongs to it. */
data class RecipeDetails(
    val recipe: Recipe,
    val versions: List<RecipeVersion>,
    val trials: List<Trial>,
    val labNotes: List<LabNote> = emptyList(),
) {
    val axes: List<RatingAxis> get() = DefaultAxes.all + recipe.customAxes

    val brain: Brain get() = recipe.brain

    fun version(id: String?): RecipeVersion? = versions.firstOrNull { it.id == id }

    fun trial(id: String?): Trial? = trials.firstOrNull { it.id == id }

    fun knob(id: String): Knob? = brain.knobs.firstOrNull { it.id == id }

    val activeVersions: List<RecipeVersion> get() = versions.filter { !it.archived }

    /** The version that has taken the place of [version] since, where the cook has rewritten it; otherwise [version]. */
    fun asRewritten(version: RecipeVersion): RecipeVersion =
        generateSequence(version) { old -> brain.rewritten[old.id]?.takeIf { old.archived }?.let(::version) }.take(versions.size).last()

    /** Whether [version] may be cooked. Today's recipe always may, whatever else was decided about it. */
    fun mayBeCooked(version: RecipeVersion): Boolean = !version.archived || version.id == current?.id

    /** Rated, finished runs, oldest first. */
    val doneTrials: List<Trial>
        get() = trials
            .filter { it.status == TrialStatus.DONE && it.overallScore != null }
            .sortedBy { it.finishedAt ?: it.createdAt }

    /** The version normal cooking uses: the chosen one, else the newest active one, else the newest. */
    val current: RecipeVersion?
        get() = version(recipe.currentVersionId)
            ?: activeVersions.maxByOrNull { it.createdAt }
            ?: versions.maxByOrNull { it.createdAt }
}

/** Row of the recipe lists. */
data class RecipeSummary(
    val recipe: Recipe,
    val runCount: Int,
    val experimentCount: Int,
    val bestScore: Double?,
    val lastCookedAt: Long?,
    /** Scores of the rated runs, oldest first (for the little trend line). */
    val scores: List<Double> = emptyList(),
)
