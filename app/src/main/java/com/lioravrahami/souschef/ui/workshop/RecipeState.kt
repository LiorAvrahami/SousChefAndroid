package com.lioravrahami.souschef.ui.workshop

import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.KnobInsight
import com.lioravrahami.souschef.core.recipe.Amount
import com.lioravrahami.souschef.core.recipe.AmountCard
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.recipe.TextPiece
import com.lioravrahami.souschef.core.units.AmountView
import com.lioravrahami.souschef.ui.rate.NextExperiment

/** The page of one recipe. */
internal sealed interface RecipeState {
    data object Loading : RecipeState

    /** In the trash or deleted. */
    data object Gone : RecipeState

    data class Ready(
        val name: String,
        val experiments: ExperimentsState,
        val tweaks: TweaksState,
        val written: WrittenState,
    ) : RecipeState
}

// -------------------------------------------------------------------- Experiments

/** How it went, what comes next, what was noticed. */
internal data class ExperimentsState(
    /** Every rated run, oldest first. */
    val runs: List<ScoredRun>,
    /** Null while it is being worked out. */
    val next: NextExperiment?,
    val chef: ChefState,
    /** Runs and lab notes, newest first. */
    val notebook: List<NotebookEntry>,
)

/** A rated run as a mark in the chart. */
internal data class ScoredRun(
    val trialId: String,
    val at: Long,
    val score: Double,
    val isExperiment: Boolean,
    /** Counts neither for the experiments nor for "best so far". */
    val ignored: Boolean = false,
)

/** What the AI behind Sous Chef is up to. */
internal data class ChefState(
    val connected: Boolean = false,
    /** Nobody reads the comments yet, and the cook has not waved the offer away. */
    val offerClaude: Boolean = false,
    val thinking: Thinking? = null,
    /** Why it could not be asked the last time, or what became of the question, in words for the cook. */
    val problem: String? = null,
    /** Where one can see what it did instead of answering. */
    val watchUrl: String? = null,
    /** Something in the settings may have to be put right. */
    val needsSettings: Boolean = false,
)

internal data class Thinking(
    /** "Sous Chef is reading your comment …" */
    val text: String,
    /** Where one can watch it, if there is such a page. */
    val watchUrl: String?,
)

internal sealed interface NotebookEntry {
    val key: String
    val at: Long

    data class Run(
        val trialId: String,
        override val at: Long,
        val score: Double?,
        val isExperiment: Boolean,
        /** Name of the version when it was not today's. */
        val version: String?,
        /** What it did differently from today's recipe ([Changes.Change.from] is today); null when they cannot be compared. */
        val differences: List<Changes.Change>?,
        val comment: String,
        val tastes: List<Taste>,
        /** "Doesn't count: forgot it in the oven"; null for a normal run. */
        val doubt: String?,
    ) : NotebookEntry {
        override val key get() = trialId
    }

    data class Note(
        val noteId: String,
        override val at: Long,
        val by: DecidedBy,
        val text: String,
        val undone: Boolean,
        val canUndo: Boolean,
        /** False when the note above was said by the same one on the same day. */
        val introduced: Boolean = true,
        /** A run was better than the recipe. That is worth a trophy, unlike everything else the app has to say. */
        val isNewBest: Boolean = false,
    ) : NotebookEntry {
        override val key get() = noteId
    }
}

/** One answer about the taste: "A bit too dry". */
internal data class Taste(
    val text: String,
    /** The cook did not tick it: Sous Chef read it in the comment. */
    val readByChef: Boolean = false,
)

// -------------------------------------------------------------------- Tweaks

/** What experiments may change, and what they have taught about every amount. */
internal data class TweaksState(
    val wishes: String,
    /** Whether somebody reads the wishes. */
    val chefConnected: Boolean,
    val chefThinking: Boolean,
    /** What was learned so far, in one or two sentences. */
    val outlook: String,
    /** One per amount of today's recipe. */
    val tweaks: List<Tweak>,
    val questions: List<TasteQuestion> = emptyList(),
)

/** "Too dry or too wet?" [isOwn]: only this recipe has it, so the cook can take it away again. */
internal data class TasteQuestion(val id: String, val low: String, val high: String, val isOwn: Boolean)

internal data class Tweak(
    /** The amount as it is in today's recipe. */
    val amount: Amount,
    /** "Water", "Bake time"; "Salt (step 5)" if there is more than one. */
    val name: String,
    val view: AmountView,
    /** Whether experiments may change it. */
    val tuning: Boolean,
    val range: TweakRange,
    val decidedBy: DecidedBy,
    /** Why it was decided so; may be blank. */
    val reason: String,
    /** The curve in one plain sentence. */
    val story: String,
    val picture: Picture,
    /** What is done in the step of this amount, when another one has the same name. */
    val where: String? = null,
)

/** How far experiments may go, in the unit of the amount. */
internal data class TweakRange(
    val low: Double,
    val high: Double,
    val lowText: String,
    val highText: String,
    /** Somebody has moved the ends; otherwise it is the usual range around today's amount. */
    val chosen: Boolean = false,
    /** Going lower would not be safe to eat ... */
    val floor: Double? = null,
    /** ... because of this. */
    val floorReason: String? = null,
)

/** The picture on the card of an amount. */
internal sealed interface Picture {
    /** Nothing to draw: no runs yet, or experiments leave the amount alone. */
    data object None : Picture

    /** Still being worked out. */
    data object Pending : Picture

    /** The predicted score over the range, and what really happened. */
    data class Curve(
        val insight: KnobInsight,
        val today: Double,
        val dots: List<Dot>,
        /** False when the best amount could be anywhere: a zone as wide as the picture would say nothing. */
        val showBest: Boolean = true,
    ) : Picture
}

/** A real run: so much was used, and this was its score. */
internal data class Dot(val amount: Double, val score: Double)

// -------------------------------------------------------------------- Recipe

/** The recipe itself. */
internal data class WrittenState(
    val versionId: String?,
    val steps: List<WrittenStep>,
    /** The steps as they were first written; null while no number was ever changed. */
    val original: List<WrittenStep>?,
    /** All versions, today's first; empty when there is only one. */
    val versions: List<VersionLine>,
    val notes: String,
)

internal data class WrittenStep(
    /** The sentence without the amounts listed in [amounts]. */
    val text: List<TextPiece>,
    val amounts: List<AmountCard> = emptyList(),
    /** Nothing to do but to wait. */
    val isWait: Boolean = false,
)

internal data class VersionLine(
    val id: String,
    val name: String,
    val note: String,
    val runs: Int,
    val best: Double?,
    val isCurrent: Boolean,
    val archived: Boolean,
    val steps: List<WrittenStep>,
)
