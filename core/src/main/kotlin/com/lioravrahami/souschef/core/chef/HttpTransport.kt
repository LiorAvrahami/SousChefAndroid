package com.lioravrahami.souschef.core.chef

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okio.BufferedSink
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

/**
 * One request: a GET, or a POST of JSON when there is a [body]. Not a data class on purpose: printing one would show
 * the API key in [headers].
 */
class HttpCall(val url: String, val headers: Map<String, String>, val body: String? = null)

/** What the server answered, whether it was happy or not. */
class HttpAnswer(val status: Int, val body: String)

/** The connection broke after the body of a request had left: it may well have arrived, but nobody will hear about it. */
class AnswerLostException(cause: IOException) : IOException(cause.message, cause)

/** Carries requests to a server. Swappable, so tests never touch the network. */
fun interface HttpTransport {
    /** Throws [IOException] when no complete answer arrives, [AnswerLostException] when a body has left before. */
    suspend fun send(call: HttpCall): HttpAnswer
}

/** The real transport. Cancelling the coroutine aborts the request. */
class OkHttpTransport internal constructor(client: Lazy<OkHttpClient>) : HttpTransport {
    /** Created on first use: loading the certificates is too slow for the start of an app. */
    private val client by client

    constructor() : this(lazy { patientClient() })

    override suspend fun send(call: HttpCall): HttpAnswer {
        val body = call.body?.let(::Question)
        return try {
            execute(request(call, body))
        } catch (e: IOException) {
            throw if (body?.hasLeft == true) AnswerLostException(e) else e
        }
    }

    private suspend fun execute(request: Request): HttpAnswer = suspendCancellableCoroutine { continuation ->
        val running = client.newCall(request)
        continuation.invokeOnCancellation { running.cancel() }
        running.enqueue(object : Callback {
            override fun onResponse(call: Call, response: Response) =
                continuation.resumeWith(runCatching { response.use { HttpAnswer(it.code, it.body?.string().orEmpty()) } })

            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)
        })
    }

    private fun request(call: HttpCall, body: RequestBody?): Request {
        val builder = Request.Builder().url(call.url)
        call.headers.forEach { (name, value) -> builder.header(name, value) }
        body?.let(builder::post)
        return builder.build()
    }

    /** A question costs the cook something, so it leaves only once. By itself, the client would send it again when the connection breaks. */
    private class Question(json: String) : RequestBody() {
        private val bytes = json.toByteArray()

        @Volatile
        var hasLeft = false
            private set

        override fun contentType() = JSON
        override fun contentLength() = bytes.size.toLong()
        override fun isOneShot() = true

        override fun writeTo(sink: BufferedSink) {
            sink.write(bytes)
            hasLeft = true
        }
    }

    private companion object {
        val JSON = "application/json; charset=utf-8".toMediaType()

        /** Models think before they answer, and nothing arrives while they do. */
        fun patientClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(180, TimeUnit.SECONDS)
            .build()
    }
}
