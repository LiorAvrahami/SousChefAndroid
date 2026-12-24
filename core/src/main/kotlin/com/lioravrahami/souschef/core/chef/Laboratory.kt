package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.optimizer.MainIngredient
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.recipe.PastedRecipe
import com.lioravrahami.souschef.core.recipe.RecipeText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

/** Where recipes live. The app implements it with the database, tests with a map. */
interface LabStore {
    suspend fun details(recipeId: String): RecipeDetails?

    /** Ids of all recipes outside of the trash, the one that was used last first. */
    suspend fun recipes(): List<String>

    /** Ids of the recipes whose [RecipeDetails.needsReading] is true, the most recently cooked first. */
    suspend fun unread(): List<String>

    /**
     * Atomically replaces a recipe's state: reads it fresh, applies [change], puts the result in order
     * ([com.lioravrahami.souschef.core.recipe.Knobs.settle]) and stores the difference.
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
    /** Hears of what went wrong while an experiment was worked out. Nobody has to do anything about it: cooking goes on without. */
    private val onTrouble: (Exception) -> Unit = {},
) {
    /** Rounds of different recipes and polling must not interleave. */
    private val turn = Mutex()

    /** To be called after a run was rated, edited or deleted. Never throws except for cancellation. */
    suspend fun afterRun(recipeId: String): LabReport = turn.withLock { round(recipeId, Occasion.AFTER_RUN) }

    /** To be called after the recipe itself changed (created, edited, knobs changed by hand, wishes changed). */
    suspend fun afterEdit(recipeId: String): LabReport = turn.withLock { round(recipeId, Occasion.NEW_RECIPE) }

    /** "Think again", even when nothing is unread. */
    suspend fun thinkAgain(recipeId: String): LabReport = turn.withLock { round(recipeId, Occasion.ASKED) }

    private suspend fun round(recipeId: String, occasion: Occasion): LabReport {
        val newBest = promoteWinner(recipeId)
        val plan = plan(recipeId)
        return try {
            LabReport(newBest, plan, thinking = askChef(recipeId, occasion))
        } catch (e: LlmException) {
            LabReport(newBest, plan, aiProblem = e)
        }
    }

    /**
     * The experiment to cook right now: the prepared plan if it still fits, else a fresh one computed on the
     * spot (never waits for the AI). Null when the recipe does not exist or has no steps. Never throws except for cancellation: when
     * nothing can be worked out, there is always the recipe as it is.
     */
    suspend fun nextExperiment(recipeId: String): ExperimentPlan? {
        val details = store.details(recipeId) ?: return null
        val current = details.current?.takeIf { it.steps.isNotEmpty() } ?: return null
        prepared(details)?.let { return it }
        // Without a plan that fits, a round is missing: the app was closed too early.
        promoteWinner(recipeId)
        return plan(recipeId) ?: noExperiment(current)
    }

    private fun noExperiment(recipe: RecipeVersion) =
        ExperimentPlan(recipe.id, RecipeText.values(recipe.steps), "I could not work out an experiment this time.", PlanKind.NOTHING_TO_TRY, madeAt = now())

    /** The next experiment if it is ready and still fits the recipe; never computes one. For screens that watch the recipe. */
    fun prepared(details: RecipeDetails): ExperimentPlan? = details.brain.next?.takeIf { stillFits(it, details) }

    private fun stillFits(plan: ExperimentPlan, details: RecipeDetails): Boolean {
        val version = details.version(plan.versionId)?.takeIf(details::isInUse) ?: return false
        return if (plan.kind == PlanKind.REQUESTED) {
            RecipeText.amounts(version.steps).size == plan.values.size &&
                details.trials.none { it.mode.isExperiment && it.createdAt > plan.madeAt }
        } else {
            isUpToDate(details)
        }
    }

    /** Whether the last round has seen the recipe, its runs and its knobs as they are now: the plan it leaves behind carries their fingerprint. */
    private fun isUpToDate(details: RecipeDetails): Boolean = details.brain.next?.basis == lab().basis(details, boldness())

    /**
     * Computes and stores the next experiment, unless there is one that fits, or the cook has asked for a certain one that was not cooked
     * yet. Null when that is not possible.
     */
    private suspend fun plan(recipeId: String): ExperimentPlan? = attempt {
        val details = store.update(recipeId) { MainIngredient.hold(it, lab().formatter.pantry) } ?: return@attempt null
        if (details.current?.steps.isNullOrEmpty()) return@attempt null
        val daring = boldness()
        val planner = lab()
        val basis = planner.basis(details, daring)
        val ready = prepared(details)
        // Every write wakes up the pages that watch the recipe, so the same plan is not stored twice.
        if (ready?.basis == basis) return@attempt ready
        // Takes a second or two, so it happens outside of the transaction; a plan for an outdated state is not stored.
        val plan = ready?.copy(basis = basis) ?: planner.plan(details, daring).copy(madeAt = now())
        store.update(recipeId) { fresh ->
            if (fresh.brain.next == details.brain.next && planner.basis(fresh, daring) == basis) fresh.withPlan(plan) else fresh
        }
        plan
    }

    private fun RecipeDetails.withPlan(plan: ExperimentPlan?) = copy(recipe = recipe.copy(brain = brain.copy(next = plan)))

    /** Makes the amounts of a better run the recipe. Returns the id of that run. */
    private suspend fun promoteWinner(recipeId: String): String? = attempt {
        repeat(TRIES) {
            val details = store.details(recipeId) ?: return@attempt null
            val planner = lab()
            val winner = planner.winner(details) ?: return@attempt null
            val seen = planner.basis(details, boldness())
            var isStillTrue = false
            store.update(recipeId) { fresh ->
                // While it was worked out, the cook may have written something else. That stands, and the question is a new one.
                isStillTrue = planner.basis(fresh, boldness()) == seen
                if (isStillTrue) fresh.withAmountsOf(winner) else fresh
            }
            if (isStillTrue) return@attempt winner.id
        }
        null
    }

    private fun RecipeDetails.withAmountsOf(winner: Lab.Winner): RecipeDetails {
        val version = checkNotNull(version(winner.run.versionId))
        val improved = version.copy(steps = RecipeText.withValues(version.steps, winner.values), original = version.original ?: version.steps)
        return copy(
            recipe = recipe.copy(currentVersionId = version.id),
            versions = versions.map { if (it.id == improved.id) improved else it },
            labNotes = labNotes + LabNote(
                recipeId = recipe.id,
                trialId = winner.id,
                createdAt = now(),
                by = DecidedBy.APP,
                text = improvement(this, winner.run, winner.values),
                change = LabChange.RecipeImproved(version.id, RecipeText.values(version.steps), winner.values, current?.id?.takeIf { it != version.id }),
            ),
        )
    }

    /** What the optimizer cannot do must not keep anybody from cooking. */
    private suspend fun <T> attempt(work: suspend () -> T?): T? = try {
        work()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        onTrouble(e)
        null
    }

    private fun improvement(d: RecipeDetails, winner: Trial, after: List<Double>): String {
        val version = d.version(winner.versionId)!!
        val day = DecisionRules.day(winner.finishedAt ?: winner.createdAt)
        val changes = Changes().between(version.steps, null, after).joinToString(", ") { it.text }
        val what = when {
            d.current?.id != version.id && changes.isEmpty() -> "“${version.name}” is now your recipe."
            d.current?.id != version.id -> "“${version.name}” is now your recipe, with $changes."
            else -> "Your recipe now has $changes."
        }
        return "New best: the run of $day. $what"
    }

    // ---------------------------------------------------------------- asking the AI

    /** Returns the errand when the answer is still on its way, null when there was nothing to ask or it is already dealt with. */
    private suspend fun askChef(recipeId: String, occasion: Occasion): Errand? {
        val messenger = messenger() ?: return null
        val details = store.details(recipeId) ?: return null
        if (occasion != Occasion.ASKED && !details.needsReading) return null
        // A newer question covers everything an older one asked.
        store.errands().filter { it.recipeId == recipeId }.forEach { store.removeErrand(it.id) }
        val errand = Errand.create(ErrandPurpose.ORGANIZE, now(), recipeId, occasion, details.unreadTrials.map { it.id })
        val planner = lab()
        val question = SousChef.question(details, occasion, planner.insight(details), details.brain.next, planner.formatter)
        // Stored first: if the app dies while asking, the answer can still be found.
        store.saveErrand(errand)
        val asked = try {
            messenger.ask(errand, question)
        } catch (e: LlmException) {
            store.removeErrand(errand.id)
            throw e
        }
        if (asked.answer != null) {
            digest(errand, asked.answer)
            return null
        }
        return errand.copy(watchUrl = asked.watchUrl).also { store.saveErrand(it) }
    }

    /** Applies an answer and plans again within it. */
    private suspend fun digest(errand: Errand, answer: JsonObject) {
        store.removeErrand(errand.id)
        val recipeId = errand.recipeId ?: return
        val draft = store.details(recipeId)?.brain?.next
        var decisions = Decisions()
        var weights = emptyList<WeightEstimate>()
        store.update(recipeId) { d ->
            decisions = try {
                SousChef.decisions(answer, d)
            } catch (e: LlmException) {
                Decisions() // unusable: count the runs as read, or the same question would be asked forever
            }
            val applied = DecisionRules.apply(d, decisions, errand.trialIds.toSet(), now())
            weights = applied.weights
            applied.details
        }
        if (weights.isNotEmpty()) store.remember(weights)
        promoteWinner(recipeId)
        val plan = plan(recipeId) ?: return
        val review = decisions.planReview.firstOrNull() ?: return
        // Sous Chef's words fit only the experiment it has seen.
        if (review.ok && draft != null && draft.values == plan.values && draft.versionId == plan.versionId) {
            store.update(recipeId) { d ->
                if (d.brain.next?.basis != plan.basis) d else d.withPlan(plan.copy(why = review.why.ifBlank { plan.why }, checked = true))
            }
        }
    }

    /**
     * Looks for answers to all open questions and applies them. Returns true while some are still open. Cheap; call it every
     * few seconds while the app is open and an errand is out, and from a background job otherwise. Questions without an
     * answer for [GIVE_UP_MS] are dropped, so that [catchUp] can ask again.
     */
    suspend fun collectAnswers(): Boolean = turn.withLock {
        val open = store.errands()
        val messenger = messenger()
        var waiting = false
        open.forEach { errand ->
            val answer = try {
                messenger?.collect(errand)
            } catch (e: LlmException) {
                if (!e.retryLater || e.kind == LlmException.Kind.BAD_REPLY) {
                    digest(errand, JsonObject(emptyMap()))
                    return@forEach
                }
                null
            }
            when {
                answer != null -> digest(errand, answer)
                now() - errand.sentAt > GIVE_UP_MS -> store.removeErrand(errand.id)
                else -> waiting = true
            }
        }
        waiting
    }

    /**
     * Collects answers, then asks about what is still unread and has no open question (app start, network back). Never about
     * more than [AT_ONCE] recipes at a time: every question costs the cook a bit of their plan, and the others get their turn.
     */
    suspend fun catchUp() {
        makeUpForMissedRounds()
        if (messenger() == null) return
        collectAnswers()
        val asked = store.errands().mapNotNullTo(HashSet()) { it.recipeId }
        for (recipeId in store.unread().filter { it !in asked }.take(maxOf(0, AT_ONCE - asked.size))) {
            val problem = turn.withLock { round(recipeId, Occasion.AFTER_RUN) }.aiProblem
            if (problem != null) return // the next one would fail the same way
        }
    }

    /**
     * The app may have been closed before the round after a rating was over, updated from the first app, or filled from a backup. Then
     * the best amounts are not in the recipe yet, and only this brings them there, with or without an AI. One recipe after the
     * other, so that nobody who has just rated a meal has to wait for all of them.
     */
    private suspend fun makeUpForMissedRounds() = store.recipes().forEach { recipeId ->
        turn.withLock {
            attempt {
                val details = store.details(recipeId)
                if (details != null && !isUpToDate(details)) {
                    promoteWinner(recipeId)
                    plan(recipeId)
                }
            }
        }
    }

    /** Takes back a lab note's change, then looks at the recipe again as it is now. */
    suspend fun undo(recipeId: String, noteId: String) = turn.withLock {
        store.update(recipeId) { DecisionRules.undo(it, noteId, now()) }
        promoteWinner(recipeId)
        plan(recipeId)
        Unit
    }

    // ---------------------------------------------------------------- short errands somebody is waiting for

    /** Turns pasted text into clean steps. Waits for the answer, up to [PATIENCE_MS]. Throws [LlmException]. */
    suspend fun importRecipe(text: String): PastedRecipe =
        SousChef.importedRecipe(askAndWait(ErrandPurpose.IMPORT, SousChef.importQuestion(text)))

    /**
     * Checks the connection; returns a friendly sentence from the AI. [onAsked] is called when the question has arrived and the
     * answer is still on its way, with the page where the AI can be watched, if there is one. Throws [LlmException].
     */
    suspend fun sayHello(onAsked: (watchUrl: String?) -> Unit = {}): String =
        SousChef.testMessage(askAndWait(ErrandPurpose.TEST, SousChef.testQuestion(), onAsked))

    private suspend fun askAndWait(purpose: ErrandPurpose, question: LlmRequest, onAsked: (watchUrl: String?) -> Unit = {}): JsonObject {
        val messenger = messenger() ?: throw LlmException("Connect Claude in the settings first.", LlmException.Kind.NOT_CONNECTED)
        val errand = Errand.create(purpose, now())
        val asked = messenger.ask(errand, question)
        asked.answer?.let { return it }
        onAsked(asked.watchUrl)
        repeat((PATIENCE_MS / POLL_MS).toInt()) {
            delay(POLL_MS)
            val answer = try {
                messenger.collect(errand)
            } catch (e: LlmException) {
                if (e.kind == LlmException.Kind.OFFLINE || e.kind == LlmException.Kind.BUSY) null else throw e
            }
            if (answer != null) return answer
        }
        throw LlmException("No answer yet. Look at the run on claude.ai to see what is going on.", LlmException.Kind.BUSY)
    }

    companion object {
        /** An answer that takes longer than this is lost (usage limit reached, task paused ...). */
        const val GIVE_UP_MS: Long = 3L * 60 * 60 * 1000

        /** How long somebody waits in front of the screen. */
        const val PATIENCE_MS: Long = 6L * 60 * 1000
        private const val POLL_MS: Long = 5_000

        /** So many questions may be open at the same time after the app has been without an AI for a while. */
        const val AT_ONCE = 3

        /** How often the best run is looked for when the recipe changes at the same time. The change brings a round of its own. */
        private const val TRIES = 3
    }
}
