package com.lioravrahami.souschef.session

import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.CookPage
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

    /** Starts the timer of a wait page. [next] is what the cook will do afterwards. */
    fun startWait(trialId: String, recipeName: String, page: CookPage.Wait, next: String): KitchenTimer =
        timers.start(trialId, page.key, recipeName, page.label, next, page.seconds)

    /**
     * Ends a wait: silences the alarm (or cuts the wait short) and notes how long it really took, because the
     * optimizer must learn from what happened, not from what was planned.
     */
    suspend fun endWait(trialId: String, page: CookPage.Wait) {
        val timer = timers.find(trialId, page.key) ?: return
        val end = timer.endWall
        timers.stop(timer.id)
        val finished = timer.state != TimerState.RUNNING
        val total = (timer.totalMs / 1000).toInt()
        val waited = if (finished) total else (total - (end - now()) / 1000).toInt()
        // Pressed "done" right after starting: the cook timed it some other way.
        if (!finished && waited < maxOf(20, page.seconds / 10)) return
        val overrun = if (finished) ((now() - end) / 1000).toInt() else 0
        if (abs(waited - page.seconds) <= maxOf(15, page.seconds / 33) && overrun < NOTICEABLE_OVERRUN) return
        repository.updateTrial(trialId) { trial ->
            if (page.amountIndex !in trial.values.indices) return@updateTrial trial
            trial.copy(
                values = trial.values.toMutableList().also { it[page.amountIndex] = it[page.amountIndex] * waited / page.seconds },
                extra = trial.extra.copy(
                    planned = trial.extra.planned ?: trial.values,
                    overrun = if (overrun >= NOTICEABLE_OVERRUN) trial.extra.overrun + (page.amountIndex to overrun) else trial.extra.overrun,
                ),
            )
        }
    }

    /** The food is ready. The run stays open until it is rated, now or after the meal. */
    suspend fun finish(trialId: String) {
        timers.stopAllOf(trialId)
        repository.updateTrial(trialId) { it.copy(finishedAt = it.finishedAt ?: now()) }
    }

    suspend fun rate(trialId: String, rating: Rating): Trial? {
        timers.stopAllOf(trialId)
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
