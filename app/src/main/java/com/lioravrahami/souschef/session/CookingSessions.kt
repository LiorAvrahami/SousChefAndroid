package com.lioravrahami.souschef.session

import com.lioravrahami.souschef.core.model.AmountKind
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.CookPage
import com.lioravrahami.souschef.core.recipe.CookPlanner
import com.lioravrahami.souschef.core.recipe.Knobs
import com.lioravrahami.souschef.core.recipe.RecipeText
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
    /** What was really used, by amount index, but only what the cook has corrected: a timer may know the rest better by now. */
    val corrected: Map<Int, Double> = emptyMap(),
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
        timers.stop(timerId)?.let { noteEnd(it, stoppedAt) }
    }

    /** The meal is over: what rings is stopped as by the cook. What still runs goes on, because something may be in the oven. */
    private suspend fun silence(trialId: String) {
        val stoppedAt = now()
        val ringing = timers.timers.value.filter { it.trialId == trialId && it.state == TimerState.RINGING }
        timers.stopFinishedOf(trialId)
        ringing.forEach { noteEnd(it, stoppedAt) }
    }

    private suspend fun noteEnd(timer: KitchenTimer, stoppedAt: Long) {
        val trial = repository.trial(timer.trialId) ?: return
        val page = CookPlanner.plan(stepsOf(trial), trial.plannedValues, trial.scale).pages.firstOrNull { it.key == timer.pageKey }
        if (page is CookPage.Wait) noteWait(trial.id, page, timer, stoppedAt)
    }

    private suspend fun stepsOf(trial: Trial): List<Step> = repository.details(trial.recipeId)?.version(trial.versionId)?.steps.orEmpty()

    /**
     * A wait can be timed more than once. What was not done yet gets more time, on top of what the same batch (or side of the
     * steak) has had. Otherwise it was the next batch of pancakes. Of all batches the longest time counts, not the last one.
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
            val extra = trial.extra
            val before = extra.timed[page.amountIndex]
            // A cooking from before the last update of the app only knows the longest of all batches.
            val had = if (timer.isMore) extra.lastBatch[page.key] ?: before ?: page.seconds else 0
            fun batchTook(seconds: Int) = extra.copy(lastBatch = extra.lastBatch + (page.key to seconds))
            // Pressed "done" right after starting: the cook timed it some other way.
            if (!finished && ran < maxOf(20, if (timer.isMore) 0 else page.seconds / 10)) {
                return@updateTrial trial.copy(extra = batchTook(if (timer.isMore) had else page.seconds))
            }
            val planned = trial.plannedValues
            // The cook has already said on the rating page how long it was.
            if (before == null && trial.values[page.amountIndex] != planned[page.amountIndex]) return@updateTrial trial
            val longest = maxOf(had + ran, before ?: 0)
            val timed = batchTook(had + ran).copy(timed = extra.timed + (page.amountIndex to longest))
            // Ended long before: more likely the microwave has a clock of its own than that dinner was ready in a third of the time.
            // If it was, the cook can say so when rating.
            if (!finished && longest < page.seconds / 2) return@updateTrial trial.copy(extra = timed)
            val overrun = if (finished) ((stoppedAt - timer.endWall) / 1000).toInt() else 0
            val asPlanned = abs(longest - page.seconds) <= maxOf(15, page.seconds / 33)
            val values = trial.values.toMutableList().also {
                it[page.amountIndex] = planned[page.amountIndex].let { plan -> if (asPlanned) plan else plan * longest / page.seconds }
            }
            trial.copy(
                values = values,
                extra = timed.copy(
                    planned = if (values != planned || overrun >= NOTICEABLE_OVERRUN) planned else extra.planned,
                    overrun = if (overrun >= NOTICEABLE_OVERRUN) extra.overrun + (page.amountIndex to overrun) else extra.overrun,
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
        silence(trialId)
        repository.updateTrial(trialId) { it.copy(finishedAt = it.finishedAt ?: now()) }
    }

    /** That was too early: back to the stove. */
    suspend fun goOnCooking(trialId: String) {
        repository.updateTrial(trialId) { if (it.status == TrialStatus.IN_PROGRESS) it.copy(finishedAt = null) else it }
    }

    suspend fun rate(trialId: String, rating: Rating): Trial? {
        silence(trialId)
        val steps = repository.trial(trialId)?.let { stepsOf(it) }.orEmpty()
        val trial = repository.updateTrial(trialId) { old ->
            val values = old.measuredValues(steps).correctedBy(rating.corrected)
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

    /** Throws the session away, its timers too; it stays in the history as "not finished" and teaches nothing. */
    suspend fun discard(trialId: String) {
        timers.stopAllOf(trialId)
        abort(trialId)
    }

    /** The same for a meal that is not going to be rated. Nobody has said a word about its timers, so one that still runs will ring. */
    suspend fun skipRating(trialId: String) {
        timers.stopFinishedOf(trialId)
        abort(trialId)
    }

    private suspend fun abort(trialId: String) {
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

/**
 * What was really used. Times measured by a timer are rounded to what one would write into a recipe (17 min, not 17 min 8 s),
 * because they become the recipe if this turns out to be the best run.
 */
fun Trial.measuredValues(steps: List<Step>): List<Double> {
    val written = RecipeText.amounts(steps)
    if (written.size != values.size) return values
    val planned = plannedValues
    return written.map { a -> values[a.index].let { if (a.kind != AmountKind.TIME || it == planned[a.index]) it else Knobs.snap(it, a.unit, a.kind) } }
}

/** These amounts with those the cook has [corrected], by index. */
fun List<Double>.correctedBy(corrected: Map<Int, Double>): List<Double> = mapIndexed { i, value -> corrected[i] ?: value }
