package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.WeightEstimates.Companion.withWeights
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
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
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

    /** Forgets the estimated weight of an ingredient. */
    suspend fun forget(ingredient: String) = Unit

    /** Questions without a (useful) answer. */
    suspend fun errands(): List<Errand>

    suspend fun saveErrand(errand: Errand)

    suspend fun removeErrand(errandId: String)

    /** [update] and [removeErrand] in one go: an answer must neither be lost nor be applied twice, whatever happens in between. */
    suspend fun settle(errandId: String, recipeId: String, change: (RecipeDetails) -> RecipeDetails) {
        update(recipeId, change)
        removeErrand(errandId)
    }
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
 *
 * Every question costs the cook a bit of their plan; the [ErrandBook] sees to it that there are not too many.
 */
class Laboratory(
    private val store: LabStore,
    /** Asked for anew each time, because the pantry it works with can change. */
    private val lab: () -> Lab,
    /** Null while no AI is connected. */
    private val messenger: () -> ChefMessenger?,
    private val boldness: () -> Boldness,
    private val now: () -> Long = System::currentTimeMillis,
    /** Told about every question that was taken but not answered in all this time. */
    private val onSilence: (Errand) -> Unit = {},
    /** Hears of what went wrong while an experiment was worked out. Nobody has to do anything about it: cooking goes on without. */
    private val onTrouble: (Exception) -> Unit = {},
) {
    private val errands = ErrandBook(store, lab, now)

    /** Changes of recipes and errands must not interleave. Never held while an AI thinks, or "undo" would have to wait for it. */
    private val turn = Mutex()

    /** To be called after a run was rated, edited or deleted. Never throws except for cancellation. */
    suspend fun afterRun(recipeId: String): LabReport = round(recipeId)

    /** To be called after the recipe itself changed (created, edited, knobs changed by hand, wishes changed). */
    suspend fun afterEdit(recipeId: String): LabReport = round(recipeId)

    /** "Think again", even when nothing is unread. */
    suspend fun thinkAgain(recipeId: String): LabReport = round(recipeId, isAsked = true)

    private suspend fun round(recipeId: String, isAsked: Boolean = false): LabReport {
        val (newBest, plan) = turn.withLock { promoteWinner(recipeId) to plan(recipeId) }
        return try {
            LabReport(newBest, plan, thinking = askChef(recipeId, isAsked))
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

    /**
     * The next experiment if it is ready and still fits the recipe; never computes one. For screens that watch the recipe. What the cook has
     * asked for is adjusted to the recipe of today.
     */
    fun prepared(details: RecipeDetails): ExperimentPlan? {
        val plan = details.brain.next ?: return null
        return if (plan.kind == PlanKind.REQUESTED) WishRules(details, lab().formatter.pantry).today(plan) else plan.takeIf { isUpToDate(details) }
    }

    /** Whether the last round has seen the recipe, its runs and its knobs as they are now: the plan it leaves behind carries their fingerprint. */
    private fun isUpToDate(details: RecipeDetails): Boolean = details.brain.next?.basis == basisOf(details, boldness())

    private fun basisOf(details: RecipeDetails, daring: Boldness): String =
        lab().let { it.basis(details.withoutIdeasAgainstTheCook(it.formatter.pantry), daring) }

    /**
     * Computes and stores the next experiment, unless there is one that fits, or the cook has asked for a certain one that was not cooked
     * yet. Null when that is not possible.
     */
    private suspend fun plan(recipeId: String): ExperimentPlan? = attempt {
        val planner = lab()
        val pantry = planner.formatter.pantry
        val details = store.update(recipeId) { MainIngredient.hold(it, pantry) } ?: return@attempt null
        if (details.current?.steps.isNullOrEmpty()) return@attempt null
        val daring = boldness()
        val basis = basisOf(details, daring)
        val ready = prepared(details)?.copy(basis = basis)
        // Takes a second or two, so it happens outside of the transaction; a plan for an outdated state is not stored. A wish is kept as it
        // was made, not only what is possible of it today.
        val plan = details.brain.next?.takeIf { ready != null }?.copy(basis = basis)
            ?: planner.plan(details.withoutIdeasAgainstTheCook(pantry), daring).copy(madeAt = now())
        store.update(recipeId) { fresh ->
            if (fresh.brain.next == details.brain.next && basisOf(fresh, daring) == basis) fresh.withPlan(plan) else fresh
        }
        ready ?: plan
    }

    private fun RecipeDetails.withPlan(plan: ExperimentPlan?) = copy(recipe = recipe.copy(brain = brain.copy(next = plan)))

    /** Makes the amounts of a better run the recipe. Returns the id of that run. */
    private suspend fun promoteWinner(recipeId: String): String? = attempt {
        repeat(TRIES) {
            val details = store.details(recipeId) ?: return@attempt null
            val winner = lab().winner(details) ?: return@attempt null
            val daring = boldness()
            val seen = basisOf(details, daring)
            var isStillTrue = false
            store.update(recipeId) { fresh ->
                // While it was worked out, the cook may have written something else. That stands, and the question is a new one.
                isStillTrue = basisOf(fresh, daring) == seen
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
    private suspend fun askChef(recipeId: String, isAsked: Boolean): Errand? {
        val messenger = messenger() ?: return null
        // Whoever has asked may be stopped in the middle. A question that has left costs something all the same, so it is always seen through.
        return withContext(NonCancellable) {
            val question = turn.withLock {
                errands.tidyUp()
                errands.next(recipeId, isAsked)
            } ?: return@withContext null
            val request = question.request ?: return@withContext question.errand
            val asked = try {
                messenger.ask(question.errand, request)
            } catch (e: LlmException) {
                turn.withLock { errands.failed(question, e) }
                throw e
            }
            turn.withLock {
                if (!errands.taken(question, asked.watchUrl)) return@withContext null
                if (asked.answer == null) return@withContext question.errand.copy(watchUrl = asked.watchUrl)
                digest(question.errand, asked.answer)
                null
            }
        }
    }

    /** Applies an answer and plans again within it. */
    private suspend fun digest(errand: Errand, answer: JsonObject) {
        val recipeId = errand.recipeId
        val before = recipeId?.let { store.details(it) } ?: return store.removeErrand(errand.id)
        val decisions = try {
            SousChef.decisions(answer, before)
        } catch (e: LlmException) {
            return errands.useless(errand, e)
        }
        var weights = emptyList<WeightEstimate>()
        store.settle(errand.id, recipeId) { d ->
            val formatter = lab().formatter
            // Whoever asks to think again wants a new opinion, about an old wish as well.
            val start = if (errand.occasion == Occasion.ASKED && d.brain.next?.kind == PlanKind.REQUESTED) d.withPlan(null) else d
            // An opinion about an experiment that is no longer planned would only confuse; its limits are good advice all the same.
            val timely = decisions.copy(planReview = decisions.planReview.filter { it.limits.isNotEmpty() || d.brain.next.isSameAs(errand.draft) })
            val read = errand.matter?.let(d::unchangedSince) ?: errand.trialIds.toSet()
            val applied = DecisionRules.apply(start, timely, read, now(), formatter.pantry, errand.matter?.steps ?: d.stepsFingerprint(), errand.seen)
            weights = WeightEstimates(d, formatter).useful(applied.weights)
            applied.details.withWeights(weights, errand.trialIds.lastOrNull(), now() + applied.details.labNotes.size - d.labNotes.size)
        }
        if (weights.isNotEmpty()) store.remember(weights)
        promoteWinner(recipeId)
        val plan = plan(recipeId) ?: return
        if (plan.isSameAs(errand.draft)) decisions.planReview.firstOrNull()?.let { comment(recipeId, it, plan) }
    }

    /** Puts Sous Chef's words next to the experiment it has seen. */
    private suspend fun comment(recipeId: String, review: PlanReview, plan: ExperimentPlan) {
        if (review.why.isBlank()) return
        val why = if (review.ok) review.why else "${plan.why} But Sous Chef has doubts: ${review.why}"
        store.update(recipeId) { d -> if (d.brain.next?.basis != plan.basis) d else d.withPlan(plan.copy(why = why, checked = review.ok)) }
    }

    private fun ExperimentPlan?.isSameAs(other: ExperimentPlan?): Boolean =
        this != null && kind == PlanKind.EXPERIMENT && kind == other?.kind && versionId == other.versionId && values == other.values

    /**
     * Looks for answers to open questions and applies them, with [alsoLate] also to those nobody waits for any more. Returns true while some are
     * still open. Cheap; call it every few seconds while the app is open and an errand is out, and from a background job otherwise. A question
     * is only given up after a look that has found nothing: without a network the answer may be there all the same.
     */
    suspend fun collectAnswers(alsoLate: Boolean = false): Boolean = collectAnswers(alsoLate, patience = GIVE_UP_MS)

    private suspend fun collectAnswers(alsoLate: Boolean, patience: Long): Boolean {
        val messenger = messenger() ?: return false
        store.errands().filter { it.isOpen || alsoLate && it.state == ErrandState.OVERDUE }.forEach { look(messenger, it, patience) }
        return store.errands().any { it.isOpen }
    }

    private suspend fun look(messenger: ChefMessenger, errand: Errand, patience: Long) {
        val (answer, useless) = try {
            messenger.collect(errand) to null
        } catch (e: LlmException) {
            if (e.kind == LlmException.Kind.BAD_REPLY) null to e else return
        }
        withContext(NonCancellable) {
            turn.withLock {
                when {
                    !errands.isStored(errand) -> Unit
                    answer != null -> digest(errand, answer)
                    useless != null -> errands.useless(errand, useless)
                    errand.isOpen && now() - errand.sentAt > patience -> errands.overdue(errand).also { onSilence(errand) }
                }
            }
        }
    }

    /**
     * Collects answers, then asks about what is still unread (app start, network back, a test call was answered). Never about more than [AT_ONCE]
     * recipes at a time: every question costs the cook a bit of their plan, and the others get their turn.
     *
     * With [afresh] the AI has just shown that it answers. What has had no answer for longer than that takes was lost, and is asked anew.
     *
     * Returns why it could not ask; null when all went well.
     */
    suspend fun catchUp(afresh: Boolean = false): LlmException? {
        makeUpForMissedRounds()
        if (messenger() == null) return null
        collectAnswers(alsoLate = true, patience = if (afresh) PATIENCE_MS else GIVE_UP_MS)
        turn.withLock {
            errands.tidyUp()
            if (afresh) errands.startAfresh()
        }
        var places = AT_ONCE - store.errands().count { it.isOpen }
        for (recipeId in errands.candidates()) {
            if (places <= 0) break
            if (store.details(recipeId)?.let { errands.isDue(it) } != true) continue
            val problem = round(recipeId).aiProblem
            // The next one would fail the same way, unless it was about this recipe alone.
            if (problem != null && !problem.wasPaidFor) return problem
            places--
        }
        return null
    }

    /** Whether there is a reason to [catchUp] again before long: an answer is on its way, or a lost question will be repeated. */
    suspend fun isWaiting(): Boolean = errands.isWaiting()

    /** Another AI, another key or another task: nobody will answer what the old one was asked, so [catchUp] may ask again. */
    suspend fun forgetQuestions() {
        val moment = now()
        turn.withLock { errands.forget { it.sentAt <= moment } }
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
        val note = store.details(recipeId)?.labNotes?.firstOrNull { it.id == noteId && !it.undone }
        store.update(recipeId) { DecisionRules.undo(it, noteId, now()) }
        (note?.change as? LabChange.WeightLearned)?.let { store.forget(it.ingredient) }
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
        throw LlmException("No answer yet. Look at the run on claude.ai to see what is going on.", LlmException.Kind.NO_ANSWER)
    }

    companion object {
        /** An answer that takes longer than this is lost (usage limit reached, task paused ...). */
        const val GIVE_UP_MS: Long = 3L * 60 * 60 * 1000

        /** How long somebody waits in front of the screen. */
        const val PATIENCE_MS: Long = 6L * 60 * 1000
        private const val POLL_MS: Long = 5_000

        /** So many questions may be open at the same time. */
        const val AT_ONCE = 3

        /** How often the best run is looked for when the recipe changes at the same time. The change brings a round of its own. */
        private const val TRIES = 3
    }
}
