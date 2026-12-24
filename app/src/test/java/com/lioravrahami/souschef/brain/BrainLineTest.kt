package com.lioravrahami.souschef.brain

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.core.chef.Asked
import com.lioravrahami.souschef.core.chef.ChefMessenger
import com.lioravrahami.souschef.core.chef.Errand
import com.lioravrahami.souschef.core.chef.ErrandPurpose
import com.lioravrahami.souschef.core.chef.LlmException
import com.lioravrahami.souschef.core.chef.LlmException.Kind
import com.lioravrahami.souschef.core.chef.LlmRequest
import com.lioravrahami.souschef.core.chef.SousChef
import com.lioravrahami.souschef.data.settings.AppSettings
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BrainLineTest {
    private val settings = AppSettings(ApplicationProvider.getApplicationContext<Context>())
    private var time = 1_000L
    private var arrival = CompletableDeferred<String?>()
    private var answer = CompletableDeferred<String>()
    private var calls = 0

    private var newLines = 0

    /** Everything happens at once, on this thread, as soon as a test lets it. */
    private fun line() = BrainLine(settings, CoroutineScope(Dispatchers.Unconfined), { time }, onNewLine = { newLines++ }) { onAsked ->
        calls++
        onAsked(arrival.await())
        answer.await()
    }

    @Test
    fun aTestCallTellsWhereItIs() {
        val line = line()
        line.sayHello()
        assertEquals(Hello.Waiting(1_000), line.state.value.hello)
        line.sayHello()
        assertEquals("one call at a time", 1, calls)

        arrival.complete("https://claude.ai/code/session_1")
        assertEquals(Hello.Waiting(1_000, arrived = true, watchUrl = "https://claude.ai/code/session_1"), line.state.value.hello)

        time = 90_000
        answer.complete("Hello, cook!")
        assertEquals(LineState(Hello.Answered("Hello, cook!"), lastAnswer = 90_000), line.state.value)
        assertEquals("remembered for the next start", 90_000L, line().state.value.lastAnswer)

        line.hangUp()
        assertEquals(Hello.None, line.state.value.hello)
        assertEquals(90_000L, line.state.value.lastAnswer)
    }

    @Test
    fun aFailedCallSaysWhy() {
        val line = line()
        line.sayHello()
        arrival.complete("https://claude.ai/code/session_1")
        answer.completeExceptionally(LlmException("No answer yet.", Kind.BUSY))
        assertEquals(Hello.Failed(LineProblem(Kind.BUSY, "No answer yet."), "https://claude.ai/code/session_1"), line.state.value.hello)
        assertNull("this passes by itself", line.state.value.problem)

        arrival = CompletableDeferred()
        line.sayHello()
        arrival.completeExceptionally(IllegalStateException("oops"))
        val failed = line.state.value.hello as Hello.Failed
        assertNull(failed.problem.kind)
        assertTrue("no technical words", "oops" !in failed.problem.message)
    }

    @Test
    fun nothingPopsUpAfterHangingUp() {
        val line = line()
        line.sayHello()
        line.hangUp()
        arrival.complete(null)
        answer.complete("Too late")
        assertEquals(LineState(), line.state.value)
    }

    /** A messenger that does what the test says. */
    private class Script(var act: () -> JsonObject?) : ChefMessenger {
        override suspend fun ask(errand: Errand, request: LlmRequest) = Asked(answer = act())
        override suspend fun collect(errand: Errand) = act()
    }

    @Test
    fun realQuestionsCountToo() = runBlocking {
        val line = line()
        val script = Script { null }
        val messenger = line.watched(script)
        val errand = Errand.create(ErrandPurpose.ORGANIZE, 5)

        script.act = { throw LlmException("The token does not fit this task.", Kind.BAD_KEY) }
        runCatching { messenger.ask(errand, SousChef.testQuestion()) }
        val problem = LineProblem(Kind.BAD_KEY, "The token does not fit this task.")
        assertEquals(problem, line.state.value.problem)
        assertEquals("still known after a restart", problem, line().state.value.problem)

        script.act = { throw LlmException("Are you online?", Kind.OFFLINE) }
        runCatching { messenger.ask(errand, SousChef.testQuestion()) }
        assertEquals("being offline hides nothing and proves nothing", problem, line.state.value.problem)

        script.act = { null }
        messenger.ask(errand, SousChef.testQuestion())
        assertNull("the question was accepted: all is well again", line.state.value.problem)
        assertNull(messenger.collect(errand))
        assertNull(line.state.value.lastAnswer)

        time = 7_000
        script.act = { JsonObject(emptyMap()) }
        messenger.collect(errand)
        assertEquals(7_000L, line.state.value.lastAnswer)

        line.startAfresh()
        assertEquals(LineState(), line.state.value)
        assertEquals(LineState(), line().state.value)
    }

    /** The task has no repository, say: Claude starts, but its answer has no way back. */
    @Test
    fun questionsThatAreTakenButNeverAnswered() = runBlocking {
        val line = line()
        val messenger = line.watched(Script { null })
        val errand = Errand.create(ErrandPurpose.ORGANIZE, 5).copy(watchUrl = "https://claude.ai/code/session_1")
        messenger.ask(errand, SousChef.testQuestion())
        assertEquals("on its way", 1_000L, line.state.value.lastQuestion)
        line.unanswered(errand)
        val problem = line.state.value.problem!!
        assertEquals(Kind.NO_ANSWER, problem.kind)
        assertEquals("the cook can see what Claude did", errand.watchUrl, problem.watchUrl)
        assertEquals("still known after a restart", problem, line().state.value.problem)

        messenger.ask(errand, SousChef.testQuestion())
        assertEquals("that another question is taken proves nothing", problem, line.state.value.problem)
        time = 9_000
        line.watched(Script { JsonObject(emptyMap()) }).collect(errand)
        assertNull("an answer does", line.state.value.problem)
        line.unanswered(errand)
        assertNull("an old question that got lost says nothing about the line of today", line.state.value.problem)
    }

    @Test
    fun aTestCallWithoutAnAnswerIsMoreThanAHiccup() {
        val line = line()
        line.sayHello()
        arrival.complete("https://claude.ai/code/session_1")
        answer.completeExceptionally(LlmException("No answer yet.", Kind.NO_ANSWER))
        assertEquals(Hello.Failed(LineProblem(Kind.NO_ANSWER, "No answer yet."), "https://claude.ai/code/session_1"), line.state.value.hello)
        line.hangUp()
        assertEquals("the settings go on about it", "https://claude.ai/code/session_1", line.state.value.problem!!.watchUrl)
    }

    @Test
    fun anotherAiIsToldApart() {
        val line = line()
        line.unanswered(Errand.create(ErrandPurpose.ORGANIZE, 5))
        line.startAfresh()
        assertEquals("nobody waits for the old one any more", 1, newLines)
        assertEquals(LineState(), line().state.value)
    }
}
