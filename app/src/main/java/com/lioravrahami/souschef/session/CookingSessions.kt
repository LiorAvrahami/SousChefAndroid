package com.lioravrahami.souschef.session

import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.CookPlanner
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.data.RecipeRepository
import com.lioravrahami.souschef.timer.KitchenTimers
import kotlin.math.abs

/** What the cook says about a finished cooking. */
data class Rating(
    val score: Double,
    /** Only the taste scales that were answered. */
    val axes: Map<String, Double>,
    val comment: String,
    /** What was really used, when the cook corrected it; else null. */
    val values: List<Double>? = null,
)

/**
 * The life of a cooking session: start, turn pages, wait, finish, rate. Everything is stored in the run's database row
 * and in the timers' own store, so a session survives anything. Several recipes can be cooked at the same time.
 */
class CookingSessions(
    private val repository: RecipeRepository,
    private val timers: KitchenTimers,
    /** Called after a run was rated: time for the laboratory to think. */
    private val onRated: (recipeId: String) -> Unit,
    private val now: () -> Long = System::currentTimeMillis,
) {
    suspend fun start(
        recipeId: String,
        versionId: String,
        values: List<Double>,
        mode: TrialMode,
        scale: Double = 1.0,
        rationale: String = "",
    ): Trial {
        val trial = Trial(
            recipeId = recipeId,
            versionId = versionId,
            values = values,
            status = TrialStatus.IN_PROGRESS,
            mode = mode,
            rationale = rationale,
            scale = scale,
            createdAt = now(),
        )
        repository.saveTrial(trial)
        return trial
    }

    /** Remembers the page the cook is on. */
    suspend fun turnTo(trialId: String, page: Int) {
        repository.updateTrial(trialId) { it.copy(currentStep = page) }
    }

    /**
     * Starts the timer of a wait page. [next] is what the cook will do afterwards. [more]: the wait was over, but the food was
     * not done, so it gets these seconds in addition.
     */
    fun startWait(trialId: String, recipeName: String, page: CookPage.Wait, next: String, more: Int? = null): KitchenTimer =
        timers.start(trialId, page.key, recipeName, page.label, next, more ?: page.seconds, isMore = more != null)

    /**
     * Ends a wait: silences the alarm (or cuts the wait short) and notes how long it really took, because the
     * optimizer must learn from what happened, not from what was planned.
     */
    suspend fun endWait(trialId: String, page: CookPage.Wait) {
        val timer = timers.find(trialId, page.key)?.let { timers.stop(it.id) }
        noteWait(trialId, page, timer, stoppedAt = now())
    }

    /**
     * The same for a timer whose page is not on the screen: silenced from the notification, the alarm page or while
     * cooking something else.
     */
    suspend fun stopTimer(timerId: String) {
        val stoppedAt = now()
        // Silence first; everything else can wait.
        val timer = timers.stop(timerId) ?: return
        val trial = repository.trial(timer.trialId) ?: return
        val steps = repository.details(trial.recipeId)?.version(trial.versionId)?.steps ?: return
        val page = CookPlanner.plan(steps, trial.plannedValues, trial.scale).pages.firstOrNull { it.key == timer.pageKey }
        if (page is CookPage.Wait) noteWait(trial.id, page, timer, stoppedAt)
    }

    /**
     * A wait can be timed more than once. If the food was not done yet, the times add up. Otherwise it was the next batch of
     * pancakes, and the longest time counts, not the last one.
     */
    private suspend fun noteWait(trialId: String, page: CookPage.Wait, timer: KitchenTimer?, stoppedAt: Long) {
        repository.updateTrial(trialId) { old ->
            // Once the run is rated, what the cook said counts.
            if (old.status != TrialStatus.IN_PROGRESS) return@updateTrial old
            val trial = old.copy(extra = old.extra.copy(waited = old.extra.waited + page.key))
            if (timer == null || page.amountIndex !in trial.values.indices || page.seconds <= 0) return@updateTrial trial
            val finished = timer.state != TimerState.RUNNING
            val total = (timer.totalMs / 1000).toInt()
            val ran = if (finished) total else (total - (timer.endWall - stoppedAt) / 1000).toInt()
            // Pressed "done" right after starting: the cook timed it some other way.
            if (!finished && ran < maxOf(20, if (timer.isMore) 0 else page.seconds / 10)) return@updateTrial trial
            val before = trial.extra.timed[page.amountIndex]
            val longest = if (timer.isMore) ran + (before ?: page.seconds) else maxOf(ran, before ?: 0)
            // Ended long before: more likely the microwave has a clock of its own than that dinner was ready in a third of the time.
            // If it was, the cook can say so when rating.
            if (!finished && longest < page.seconds / 2) return@updateTrial trial.copy(extra = trial.extra.copy(timed = trial.extra.timed + (page.amountIndex to longest)))
            val overrun = if (finished) ((stoppedAt - timer.endWall) / 1000).toInt() else 0
            val asPlanned = abs(longest - page.seconds) <= maxOf(15, page.seconds / 33)
            val planned = trial.plannedValues
            val values = trial.values.toMutableList().also {
                it[page.amountIndex] = planned[page.amountIndex].let { plan -> if (asPlanned) plan else plan * longest / page.seconds }
            }
            trial.copy(
                values = values,
                extra = trial.extra.copy(
                    planned = if (values != planned || overrun >= NOTICEABLE_OVERRUN) planned else trial.extra.planned,
                    timed = trial.extra.timed + (page.amountIndex to longest),
                    overrun = if (overrun >= NOTICEABLE_OVERRUN) trial.extra.overrun + (page.amountIndex to overrun) else trial.extra.overrun,
                ),
            )
        }
    }

    /** A wait that was over starts again. */
    suspend fun forgetWait(trialId: String, page: CookPage.Wait) {
        repository.updateTrial(trialId) { it.copy(extra = it.extra.copy(waited = it.extra.waited - page.key)) }
    }

    /** The food is ready. The run stays open until it is rated, now or after the meal. A timer that still runs will ring. */
    suspend fun finish(trialId: String) {
        timers.stopFinishedOf(trialId)
        repository.updateTrial(trialId) { it.copy(finishedAt = it.finishedAt ?: now()) }
    }

    /** That was too early: back to the stove. */
    suspend fun goOnCooking(trialId: String) {
        repository.updateTrial(trialId) { if (it.status == TrialStatus.IN_PROGRESS) it.copy(finishedAt = null) else it }
    }

    suspend fun rate(trialId: String, rating: Rating): Trial? {
        timers.stopFinishedOf(trialId)
        val trial = repository.updateTrial(trialId) { old ->
            val values = rating.values?.takeIf { it.size == old.values.size } ?: old.values
            old.copy(
                status = TrialStatus.DONE,
                finishedAt = old.finishedAt ?: now(),
                overallScore = rating.score.coerceIn(0.0, 10.0),
                axes = rating.axes,
                notes = rating.comment.trim(),
                values = values,
                extra = old.extra.copy(
                    planned = old.extra.planned ?: old.values.takeIf { it != values },
                    readAt = null,
                    readAxes = emptyMap(),
                ),
            )
        } ?: return null
        onRated(trial.recipeId)
        return trial
    }

    /** Throws the session away; it stays in the history as "not finished" and teaches nothing. */
    suspend fun discard(trialId: String) {
        timers.stopAllOf(trialId)
        repository.updateTrial(trialId) {
            if (it.status == TrialStatus.IN_PROGRESS) it.copy(status = TrialStatus.ABORTED, finishedAt = now()) else it
        }
    }

    companion object {
        /** Leaving the pot this long after the alarm is worth remembering. */
        private const val NOTICEABLE_OVERRUN = 60
    }
}

/** What this run set out to cook; its [Trial.values] say what really happened. */
val Trial.plannedValues: List<Double> get() = extra.planned?.takeIf { it.size == values.size } ?: values
