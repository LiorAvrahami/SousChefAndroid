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
    private val lastProblem = MutableStateFlow<LlmException?>(null)

    /** Why Sous Chef could not be asked in the last round; null when nothing went wrong. */
    val problem: StateFlow<LlmException?> = lastProblem.asStateFlow()

    /** Runs one round (after a rating, an edit ...), then waits for the answer. */
    fun run(round: suspend Laboratory.() -> LabReport) {
        lastProblem.value = null
        scope.launch {
            val report = guarded { laboratory.round() }
            lastProblem.value = report?.aiProblem
            // No network in the kitchen: the comment is read as soon as there is one.
            if (report?.aiProblem?.retryLater == true) BrainWorker.schedule(context)
            waitForAnswers()
        }
    }

    /** Takes back what a lab note says was changed. */
    fun undo(recipeId: String, noteId: String) {
        scope.launch { guarded { laboratory.undo(recipeId, noteId) } }
    }

    /** App start: fetch answers, ask about whatever was left unread. */
    fun catchUp() {
        scope.launch {
            guarded { laboratory.catchUp() }
            waitForAnswers()
        }
    }

    /** Polls while there is something to wait for. Claude usually needs a minute or two. */
    @Synchronized
    fun waitForAnswers() {
        if (waiting?.isActive == true) return
        waiting = scope.launch {
            var open = guarded { laboratory.collectAnswers() } ?: false
            if (open) BrainWorker.schedule(context)
            repeat(POLLS) {
                if (!open) return@launch
                delay(POLL_MS)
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
        const val POLL_MS = 8_000L
        const val POLLS = 60 // eight minutes; after that the background job is enough
    }
}

/** Collects answers (and asks what is still unread) while the app is not running. */
class BrainWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val laboratory = AppContainer.from(applicationContext).laboratory
        return try {
            laboratory.catchUp()
            if (laboratory.collectAnswers() && runAttemptCount < 12) Result.retry() else Result.success()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("SousChefBrain", "Background round failed", e)
            if (runAttemptCount < 5) Result.retry() else Result.failure()
        }
    }

    companion object {
        fun schedule(context: Context) {
            val request = OneTimeWorkRequestBuilder<BrainWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setInitialDelay(2, TimeUnit.MINUTES)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork("brain", ExistingWorkPolicy.REPLACE, request)
        }
    }
}
