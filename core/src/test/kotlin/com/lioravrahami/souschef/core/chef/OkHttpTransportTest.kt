package com.lioravrahami.souschef.core.chef

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

/** An interceptor answers in place of the network. */
class OkHttpTransportTest {
    private fun transport(server: Interceptor) = OkHttpTransport(lazyOf(OkHttpClient.Builder().addInterceptor(server).build()))

    private fun answer(request: Request, status: Int, body: String) = Response.Builder()
        .request(request).protocol(Protocol.HTTP_2).code(status).message("").body(body.toResponseBody()).build()

    @Test
    fun postsJsonWithTheGivenHeaders() {
        val seen = mutableListOf<Request>()
        val transport = transport { chain -> seen += chain.request(); answer(chain.request(), 200, "שלום") }
        val answer = runBlocking { transport.send(HttpCall("https://example.org/chat", mapOf("X-Title" to "Sous Chef"), """{"a":"ב"}""")) }
        assertEquals(200, answer.status)
        assertEquals("שלום", answer.body)
        val request = seen.single()
        assertEquals("POST", request.method)
        assertEquals("https://example.org/chat", request.url.toString())
        assertEquals("Sous Chef", request.header("X-Title"))
        assertEquals("application/json; charset=utf-8", request.body!!.contentType().toString())
        assertEquals("""{"a":"ב"}""", Buffer().also { request.body!!.writeTo(it) }.readUtf8())
    }

    @Test
    fun getsWithoutABodyAndReportsErrorsAsAnswers() {
        val seen = mutableListOf<Request>()
        val transport = transport { chain -> seen += chain.request(); answer(chain.request(), 503, "busy") }
        val answer = runBlocking { transport.send(HttpCall("https://example.org/models", emptyMap())) }
        assertEquals(503, answer.status)
        assertEquals("busy", answer.body)
        assertEquals("GET", seen.single().method)
        assertNull(seen.single().body)
    }

    @Test
    fun brokenConnectionsAreExceptions() {
        val transport = transport { throw IOException("reset") }
        assertThrows(IOException::class.java) { runBlocking { transport.send(HttpCall("https://example.org", emptyMap())) } }
    }

    /** The connection breaks before or after a question has left. */
    @Test
    fun aQuestionThatHasLeftMayHaveArrived() {
        fun lost(call: HttpCall, hasLeft: Boolean): Boolean {
            val transport = transport { chain ->
                if (hasLeft) chain.request().body?.writeTo(Buffer())
                throw IOException("reset")
            }
            return runCatching { runBlocking { transport.send(call) } }.exceptionOrNull() is AnswerLostException
        }
        val question = HttpCall("https://example.org/chat", emptyMap(), "{}")
        assertTrue(lost(question, hasLeft = true))
        assertFalse("nobody has seen it", lost(question, hasLeft = false))
        assertFalse("whoever only looks has nothing to lose", lost(HttpCall("https://example.org/models", emptyMap()), hasLeft = true))
    }

    /** By itself, the client sends a request once more when the connection breaks. A question would be paid for twice. */
    @Test
    fun aQuestionLeavesOnlyOnce() {
        val seen = mutableListOf<Request>()
        val transport = transport { chain -> seen += chain.request(); answer(chain.request(), 200, "") }
        runBlocking { transport.send(HttpCall("https://example.org/chat", emptyMap(), "{}")) }
        assertTrue(seen.single().body!!.isOneShot())
    }

    @Test
    fun cancellingAbortsTheRequest() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val aborted = CompletableDeferred<Unit>()
        val transport = transport { chain ->
            started.complete(Unit)
            while (!chain.call().isCanceled()) Thread.sleep(2)
            aborted.complete(Unit)
            throw IOException("Canceled")
        }
        val job = launch(Dispatchers.Default) { transport.send(HttpCall("https://example.org", emptyMap())) }
        withTimeout(10_000) {
            started.await()
            job.cancelAndJoin()
            aborted.await()
        }
    }
}
