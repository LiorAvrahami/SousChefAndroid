package com.lioravrahami.souschef.brain

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.chef.LabReport
import com.lioravrahami.souschef.core.chef.Laboratory
import com.lioravrahami.souschef.core.chef.LlmException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

/**
 * Keeps the laboratory going in the background: runs its rounds outside of any screen, looks for Claude's answers every few
 * seconds while the app is alive, and hands over to a background job when it is not.
 */
class BrainRunner(private val context: Context, private val laboratory: Laboratory, private val scope: CoroutineScope) {
    private var waiting: Job? = null

    @Volatile
    private var looksLeft = 0
    private val lastProblem = MutableStateFlow<LlmException?>(null)

    /** Why Sous Chef could not be asked the last time; null when nothing went wrong, or only with one recipe, whose page says so. */
    val problem: StateFlow<LlmException?> = lastProblem.asStateFlow()

    /** Runs one round (after a rating, an edit ...), then waits for the answer. */
    fun run(round: suspend Laboratory.() -> LabReport) {
        lastProblem.value = null
        scope.launch {
            val report = guarded { laboratory.round() }
            note(report?.aiProblem)
            // No network in the kitchen: the comment is read as soon as there is one.
            if (report?.aiProblem?.retryLater == true || guarded { laboratory.isWaiting() } == true) BrainWorker.schedule(context, isNew = true)
            waitForAnswers()
        }
    }

    /** Takes back what a lab note says was changed. */
    fun undo(recipeId: String, noteId: String) {
        scope.launch { guarded { laboratory.undo(recipeId, noteId) } }
    }

    /** App start, or ([afresh]) a test call was answered: fetch answers, ask about whatever was left unread. */
    fun catchUp(afresh: Boolean = false) {
        scope.launch {
            if (guarded { catchUpNow(afresh) } == true) BrainWorker.schedule(context)
            waitForAnswers()
        }
    }

    /** The same for a background job. Returns whether to come back later. */
    suspend fun catchUpNow(afresh: Boolean = false): Boolean {
        val problem = laboratory.catchUp(afresh)
        note(problem)
        return problem?.retryLater == true || laboratory.isWaiting()
    }

    private fun note(problem: LlmException?) {
        lastProblem.value = problem?.takeIf { !it.wasPaidFor }
    }

    /** Polls while there is something to wait for. Claude usually needs a minute or two. */
    @Synchronized
    fun waitForAnswers() {
        looksLeft = LOOKS
        if (waiting?.isActive == true) return
        waiting = scope.launch {
            var open = guarded { laboratory.collectAnswers(alsoLate = true) } ?: false
            if (open) BrainWorker.schedule(context)
            while (open && looksLeft-- > 0) {
                delay(LOOK_EVERY_MS)
                open = guarded { laboratory.collectAnswers() } ?: open
            }
        }
    }

    private suspend fun <T> guarded(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("SousChefBrain", "Thinking failed", e)
        null
    }

    private companion object {
        const val LOOK_EVERY_MS = 8_000L
        const val LOOKS = 60 // eight minutes; after that the background job is enough
    }
}

/** Collects answers (and asks what is still unread) while the app is not running. */
class BrainWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        val comeBack = AppContainer.from(applicationContext).brain.catchUpNow()
        if (comeBack && runAttemptCount < ATTEMPTS) Result.retry() else Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e("SousChefBrain", "Background round failed", e)
        if (runAttemptCount < ATTEMPTS_IN_TROUBLE) Result.retry() else Result.failure()
    }

    companion object {
        /** The pauses double, so this is enough for more than a day: until a lost question was asked for the last time. */
        private const val ATTEMPTS = 12
        private const val ATTEMPTS_IN_TROUBLE = 5

        /**
         * Comes back in two minutes, then after longer and longer pauses. Only for something [isNew] it begins from the start: the app itself is started by this
         * job, and would otherwise put it off for ever.
         */
        fun schedule(context: Context, isNew: Boolean = false) {
            val request = OneTimeWorkRequestBuilder<BrainWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(2, TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("brain", if (isNew) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, request)
        }
    }
}
