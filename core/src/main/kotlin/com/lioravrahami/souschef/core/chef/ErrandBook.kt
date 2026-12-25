package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.Matter
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.optimizer.Lab

/**
 * So long after it was sent, a question without an answer is asked once more: after three hours, and then after a day. Whatever has kept
 * Claude from answering has had time to pass by then.
 */
private val REPEAT_AFTER_MS = listOf(Laboratory.GIVE_UP_MS, 24L * 60 * 60 * 1000)

/** Whether the app will ask this lost question once more by itself. */
val Errand.willBeRepeated: Boolean get() = state == ErrandState.OVERDUE && tries <= REPEAT_AFTER_MS.size

/**
 * Keeps the questions to Sous Chef and decides which one may go out. Every question is a run on the cook's own plan, so there is only one
 * about the same [Matter], and [Laboratory.AT_ONCE] are out at a time. One that gets no answer is repeated only twice, after a long and
 * after a much longer wait. Then the matter is set aside until there is something new, or until the cook asks to think again.
 *
 * Its functions belong together in pairs and triples, so whoever calls them has to see to it that nobody else does at the same time.
 */
internal class ErrandBook(private val store: LabStore, private val lab: () -> Lab, private val now: () -> Long) {
    /** A question that goes out now, or went out before ([request] is null then). It takes the place of the older ones it [replaces]. */
    class Question(val errand: Errand, val request: LlmRequest? = null, val replaces: List<Errand> = emptyList())

    // ---------------------------------------------------------------- before a question goes out

    /**
     * What to ask about a recipe right now, already written down. Null when there is nothing to ask, or when it has to wait. With [isAsked] the
     * cook has asked to think again, whatever was asked before.
     */
    suspend fun next(recipeId: String, isAsked: Boolean): Question? {
        val details = store.details(recipeId)?.takeIf { it.isInUse } ?: return null
        val errands = store.errands()
        val before = if (isAsked) emptyList() else errands.filter { it.isAbout(details) }
        before.firstOrNull { it.isOpen }?.let { return Question(it) }
        if (!isAsked && !isDue(details)) return null
        if (errands.count { it.isOpen && it.recipeId != recipeId } >= Laboratory.AT_ONCE) {
            if (isAsked) throw LlmException("Sous Chef is still busy with other recipes. Ask again in a few minutes.", LlmException.Kind.BUSY)
            return null // Its turn comes with Laboratory.catchUp().
        }
        val occasion = when {
            isAsked || before.any { it.occasion == Occasion.ASKED } -> Occasion.ASKED
            details.unreadTrials.isEmpty() -> Occasion.NEW_RECIPE
            else -> Occasion.AFTER_RUN
        }
        val planner = lab()
        val request = SousChef.question(details, occasion, planner.insight(details), details.brain.next, planner.formatter)
        val errand = Errand.create(ErrandPurpose.ORGANIZE, now(), recipeId, occasion, details.unreadTrials.map { it.id }).copy(
            matter = details.matter(),
            seen = details.activeVersions.map { it.steps.fingerprint() },
            draft = details.brain.next,
            tries = 1 + (before.maxOfOrNull { it.tries } ?: 0),
        )
        // Stored before it leaves: if the app dies while asking, the answer can still be found.
        store.saveErrand(errand)
        return Question(errand, request, replaces = errands.filter { it.recipeId == recipeId })
    }

    /** Whether [next] would have a question about this recipe if there was a free place. */
    suspend fun isDue(details: RecipeDetails): Boolean {
        val before = store.errands().filter { it.isAbout(details) }
        return isWanted(details, before) && before.all(::mayBeRepeated)
    }

    /** The recipes [isDue] can be true for. */
    suspend fun candidates(): List<String> =
        (store.unread() + store.errands().filter { it.willBeRepeated }.mapNotNull { it.recipeId }).distinct()

    /** Somebody who has asked to think again waits for an answer even if there is nothing new. */
    private fun isWanted(details: RecipeDetails, before: List<Errand>): Boolean =
        details.needsReading || details.isInUse && before.any { it.occasion == Occasion.ASKED }

    private fun mayBeRepeated(errand: Errand): Boolean =
        errand.willBeRepeated && now() - errand.sentAt >= (REPEAT_AFTER_MS.getOrNull(errand.tries - 1) ?: 0)

    // ---------------------------------------------------------------- when it has left

    /** False when the errand is not wanted any more: the cook has asked anew or switched the AI off, or somebody else has seen to the answer. */
    suspend fun isStored(errand: Errand): Boolean = store.errands().any { it.id == errand.id }

    /** The AI has taken the question. False when it is not wanted any more. */
    suspend fun taken(question: Question, watchUrl: String?): Boolean {
        val errand = question.errand
        if (!isStored(errand)) return false
        question.replaces.forEach { store.removeErrand(it.id) }
        errand.recipeId?.let { mark(it, setAside = null) }
        store.saveErrand(errand.copy(watchUrl = watchUrl))
        return true
    }

    /** The question could not be asked, or nothing useful came back at once. */
    suspend fun failed(question: Question, why: LlmException) {
        val errand = question.errand
        when {
            !isStored(errand) -> Unit
            why.wasPaidFor -> {
                taken(question, watchUrl = null)
                if (why.kind == LlmException.Kind.NO_ANSWER) overdue(errand) else useless(errand, why)
            }
            // An unread comment is found again by itself, but nobody else would remember that the cook wants to have it thought over.
            errand.occasion == Occasion.ASKED && why.retryLater -> {
                val older = question.replaces.mapTo(HashSet()) { it.id }
                forget { it.id in older && !it.isOpen }
                store.saveErrand(errand.unasked(why.message.orEmpty()))
            }
            // An older question, if there is one, may still be answered.
            else -> store.removeErrand(errand.id)
        }
    }

    /** Nobody waits for the answer any more. After the last try the app stops asking. */
    suspend fun overdue(errand: Errand) {
        val lost = errand.copy(state = ErrandState.OVERDUE)
        if (lost.willBeRepeated) store.saveErrand(lost) else setAside(lost)
    }

    /** The answer is of no use. The comments stay unread, but another question would cost as much again, so that is up to the cook. */
    suspend fun useless(errand: Errand, why: LlmException) = setAside(errand.copy(state = ErrandState.USELESS, trouble = why.message.orEmpty()))

    private suspend fun setAside(errand: Errand) {
        errand.recipeId?.let { mark(it, errand.matter) }
        store.saveErrand(errand)
    }

    private suspend fun mark(recipeId: String, setAside: Matter?) {
        store.update(recipeId) { d -> d.copy(recipe = d.recipe.copy(brain = d.brain.copy(setAside = setAside))) }
    }

    /** Whether an answer is on its way, or a lost question will be repeated. */
    suspend fun isWaiting(): Boolean = store.errands().any { it.isOpen || it.willBeRepeated }

    // ---------------------------------------------------------------- starting afresh

    /** A lost question is not worth a word any more when something has happened since, or when nobody needs its answer now. */
    suspend fun tidyUp() = forget { errand ->
        !errand.isOpen && errand.recipeId?.let { store.details(it) }?.let { errand.isAbout(it) && (it.hasNews || errand.occasion == Occasion.ASKED) } != true
    }

    /** Whatever was lost may go out again at once, as if for the first time. */
    suspend fun startAfresh() = store.errands().filter { !it.isOpen }.forEach { errand ->
        errand.recipeId?.let { mark(it, setAside = null) }
        store.saveErrand(errand.unasked())
    }

    private fun Errand.unasked(trouble: String = "") = copy(state = ErrandState.OVERDUE, tries = 0, trouble = trouble)

    /** As if it had never been asked. */
    suspend fun forget(which: suspend (Errand) -> Boolean) = store.errands().filter { which(it) }.forEach { errand ->
        errand.recipeId?.let { mark(it, setAside = null) }
        store.removeErrand(errand.id)
    }
}
