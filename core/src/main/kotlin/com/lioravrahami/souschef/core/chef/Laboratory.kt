package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.LabChange
import com.lioravrahami.souschef.core.model.LabNote
import com.lioravrahami.souschef.core.model.PlanKind
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.optimizer.Lab
import com.lioravrahami.souschef.core.optimizer.MainIngredient
import com.lioravrahami.souschef.core.recipe.Changes
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.PastedRecipe
import com.lioravrahami.souschef.core.recipe.RecipeText
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.JsonObject

/** Where recipes live. The app implements it with the database, tests with a map. */
interface LabStore {
    suspend fun details(recipeId: String): RecipeDetails?

    /** Ids of the recipes whose [RecipeDetails.needsReading] is true, the most recently cooked first. */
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
     * spot (never waits for the AI). Null when the recipe does not exist or has no steps.
     */
    suspend fun nextExperiment(recipeId: String): ExperimentPlan? {
        val details = store.details(recipeId) ?: return null
        if (details.current?.steps.isNullOrEmpty()) return null
        return prepared(details) ?: plan(recipeId)
    }

    /** The next experiment if it is ready and still fits the recipe; never computes one. For screens that watch the recipe. */
    fun prepared(details: RecipeDetails): ExperimentPlan? = details.brain.next?.takeIf { stillFits(it, details) }

    private fun stillFits(plan: ExperimentPlan, details: RecipeDetails): Boolean = when {
        details.version(plan.versionId)?.archived != false -> false
        plan.kind == PlanKind.REQUESTED ->
            RecipeText.amounts(details.version(plan.versionId)!!.steps).size == plan.values.size &&
                details.trials.none { it.mode.isExperiment && it.createdAt > plan.madeAt }
        else -> plan.basis == lab().basis(details, boldness())
    }

    /** Computes and stores the next experiment, unless the cook has asked for a certain one that was not cooked yet. */
    private suspend fun plan(recipeId: String): ExperimentPlan? {
        val details = store.update(recipeId) { MainIngredient.hold(it, lab().formatter.pantry) } ?: return null
        if (details.current?.steps.isNullOrEmpty()) return null
        details.brain.next?.let { if (it.kind == PlanKind.REQUESTED && stillFits(it, details)) return it }
        val daring = boldness()
        val planner = lab()
        // Takes a second or two, so it happens outside of the transaction; a plan for an outdated state is not stored.
        val plan = planner.plan(details, daring).copy(madeAt = now())
        store.update(recipeId) { fresh -> if (planner.basis(fresh, daring) == plan.basis) fresh.withPlan(plan) else fresh }
        return plan
    }

    private fun RecipeDetails.withPlan(plan: ExperimentPlan?) = copy(recipe = recipe.copy(brain = brain.copy(next = plan)))

    /** Makes the amounts of a better run the recipe. Returns the id of that run. */
    private suspend fun promoteWinner(recipeId: String): String? {
        val winner = store.details(recipeId)?.let { lab().winner(it) } ?: return null
        var done = false
        store.update(recipeId) { d ->
            done = false
            val version = d.version(winner.versionId)
            if (version == null || d.trial(winner.id)?.values != winner.values) return@update d
            val before = RecipeText.values(version.steps)
            if (before.size != winner.values.size) return@update d
            val after = asWritten(version.steps, winner.values)
            if (before == after && d.current?.id == version.id) return@update d
            done = true
            val improved = version.copy(steps = RecipeText.withValues(version.steps, after), original = version.original ?: version.steps)
            d.copy(
                recipe = d.recipe.copy(currentVersionId = version.id),
                versions = d.versions.map { if (it.id == improved.id) improved else it },
                labNotes = d.labNotes + LabNote(
                    recipeId = recipeId,
                    trialId = winner.id,
                    createdAt = now(),
                    by = DecidedBy.APP,
                    text = improvement(d, winner, after),
                    change = LabChange.RecipeImproved(version.id, before, after, d.current?.id?.takeIf { it != version.id }),
                ),
            )
        }
        return winner.id.takeIf { done }
    }

    /** The timer may have counted 17:12, but a recipe says 17 minutes. */
    private fun asWritten(steps: List<Step>, values: List<Double>): List<Double> = RecipeText.amounts(steps).map { amount ->
        val value = values[amount.index]
        if (amount.kind == AmountKind.TIME && value != amount.value) Knobs.snap(value, amount.unit, amount.kind) else value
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
        if (messenger() == null) return
        collectAnswers()
        val asked = store.errands().mapNotNullTo(HashSet()) { it.recipeId }
        for (recipeId in store.unread().filter { it !in asked }.take(maxOf(0, AT_ONCE - asked.size))) {
            val problem = turn.withLock { round(recipeId, Occasion.AFTER_RUN) }.aiProblem
            if (problem != null) return // the next one would fail the same way
        }
    }

    /** Takes back a lab note's change and plans again. */
    suspend fun undo(recipeId: String, noteId: String) = turn.withLock {
        store.update(recipeId) { DecisionRules.undo(it, noteId) }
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
    }
}
