package com.lioravrahami.souschef.brain

import android.util.Log
import com.lioravrahami.souschef.core.chef.Asked
import com.lioravrahami.souschef.core.chef.ChefMessenger
import com.lioravrahami.souschef.core.chef.Errand
import com.lioravrahami.souschef.core.chef.LlmException
import com.lioravrahami.souschef.core.chef.LlmRequest
import com.lioravrahami.souschef.data.settings.AppSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject

/** Why the AI did not answer. */
data class LineProblem(
    /** Null when something quite unexpected happened. */
    val kind: LlmException.Kind?,
    /** A sentence for the cook. */
    val message: String,
    /** Where the cook can see what the AI did instead. */
    val watchUrl: String? = null,
)

/** A test call: "are you there?" */
sealed interface Hello {
    /** Nobody has asked, or the answer was seen. */
    data object None : Hello

    data class Waiting(
        val since: Long,
        /** The question has arrived; now the AI thinks. */
        val arrived: Boolean = false,
        /** Where it can be watched while it thinks. */
        val watchUrl: String? = null,
    ) : Hello

    data class Answered(val words: String) : Hello

    data class Failed(val problem: LineProblem, val watchUrl: String? = null) : Hello
}

data class LineState(
    val hello: Hello = Hello.None,
    /** When the AI last took a question that it answers later; null = not since it was connected. */
    val lastQuestion: Long? = null,
    /** When the AI last answered, a test or a real question; null = not since it was connected. */
    val lastAnswer: Long? = null,
    /** What has to be put right before it can answer again; null when nothing is known to be wrong. */
    val problem: LineProblem? = null,
)

/**
 * Keeps an eye on the line to the connected AI: when it last answered, and whether it needs the cook's help. Without this a
 * withdrawn token or a deleted task would go unnoticed, because everything else works on without an AI.
 *
 * It also makes the test calls, in the app's own scope: an answer can take minutes, and nobody has to watch one page that long.
 */
class BrainLine(
    private val settings: AppSettings,
    private val scope: CoroutineScope,
    private val now: () -> Long = System::currentTimeMillis,
    /** Called when another AI, another key or another task is used from now on. */
    private val onNewLine: suspend () -> Unit = {},
    /** Asks "are you there?" and waits for the answer; calls `onAsked` as soon as the question has arrived. */
    private val ask: suspend (onAsked: (watchUrl: String?) -> Unit) -> String,
) {
    private val _state = MutableStateFlow(
        LineState(lastQuestion = settings.memo(ASKED)?.toLongOrNull(), lastAnswer = settings.memo(ANSWERED)?.toLongOrNull(), problem = storedProblem()),
    )
    val state: StateFlow<LineState> = _state.asStateFlow()

    private var call: Job? = null

    /** The same messenger, but every answer and every refusal is noted here. */
    fun watched(messenger: ChefMessenger): ChefMessenger = object : ChefMessenger {
        override suspend fun ask(errand: Errand, request: LlmRequest): Asked =
            noted { messenger.ask(errand, request) }.also { if (it.answer != null) answered() else taken() }

        override suspend fun collect(errand: Errand): JsonObject? = noted { messenger.collect(errand) }?.also { answered() }
    }

    private suspend fun <T> noted(block: suspend () -> T): T = try {
        block()
    } catch (e: LlmException) {
        // Being offline or busy passes, and an answer that is of no use says nothing about the next one. The rest stays until the cook does something about it.
        if (!e.retryLater && !e.wasPaidFor) note(LineProblem(e.kind, e.message.orEmpty()))
        throw e
    }

    /** The question of [errand] was taken, but in all this time no answer has come back. */
    fun unanswered(errand: Errand) {
        if ((state.value.lastAnswer ?: 0) < errand.sentAt) note(LineProblem(LlmException.Kind.NO_ANSWER, SILENT, errand.watchUrl))
    }

    /** Makes a test call unless one is going on. */
    @Synchronized
    fun sayHello() {
        if (call?.isActive == true) return
        _state.update { it.copy(hello = Hello.Waiting(now())) }
        call = scope.launch {
            val result = try {
                val words = noted { ask { watchUrl -> whileWaiting { it.copy(arrived = true, watchUrl = watchUrl) } } }
                answered()
                Hello.Answered(words)
            } catch (e: CancellationException) {
                throw e
            } catch (e: LlmException) {
                failed(LineProblem(e.kind, e.message.orEmpty())).also {
                    // Whoever does not answer "are you there?" will not read a comment either.
                    if (e.kind == LlmException.Kind.NO_ANSWER) note(LineProblem(e.kind, SILENT, it.watchUrl))
                }
            } catch (e: Exception) {
                Log.e("SousChefBrain", "The test call failed", e)
                failed(LineProblem(null, "Something unexpected got in the way."))
            }
            whileWaiting { result }
        }
    }

    private fun failed(problem: LineProblem) = Hello.Failed(problem, (state.value.hello as? Hello.Waiting)?.watchUrl)

    /** Nobody waits any more after [hangUp]: what comes in later must not pop up on some other page. */
    private fun whileWaiting(next: (Hello.Waiting) -> Hello) =
        _state.update { s -> (s.hello as? Hello.Waiting)?.let { s.copy(hello = next(it)) } ?: s }

    /** Ends the test call, or puts its result away. */
    @Synchronized
    fun hangUp() {
        call?.cancel()
        call = null
        _state.update { it.copy(hello = Hello.None) }
    }

    /** Another AI, another key or another task: what was known does not count any more. */
    fun startAfresh() {
        hangUp()
        settings.memo(ASKED, null)
        settings.memo(ANSWERED, null)
        note(null)
        _state.update { it.copy(lastQuestion = null, lastAnswer = null) }
        scope.launch { onNewLine() }
    }

    /** A question has arrived. That proves the token right, but not that answers come back. */
    private fun taken() {
        val time = now()
        settings.memo(ASKED, time.toString())
        _state.update { it.copy(lastQuestion = time) }
        if (state.value.problem?.kind != LlmException.Kind.NO_ANSWER) note(null)
    }

    private fun answered() {
        val time = now()
        settings.memo(ANSWERED, time.toString())
        note(null)
        _state.update { it.copy(lastAnswer = time) }
    }

    private fun note(problem: LineProblem?) {
        if (problem == state.value.problem) return
        settings.memo(PROBLEM, problem?.let { "${it.kind?.name.orEmpty()} ${it.message}" })
        settings.memo(WATCH, problem?.watchUrl)
        _state.update { it.copy(problem = problem) }
    }

    private fun storedProblem(): LineProblem? = settings.memo(PROBLEM)?.let { text ->
        LineProblem(LlmException.Kind.entries.firstOrNull { it.name == text.substringBefore(' ') }, text.substringAfter(' '), settings.memo(WATCH))
    }

    private companion object {
        const val ASKED = "brain_asked"
        const val ANSWERED = "brain_answered"
        const val PROBLEM = "brain_problem"
        const val WATCH = "brain_watch"
        const val SILENT = "Claude takes my questions, but its answers do not reach me."
    }
}
