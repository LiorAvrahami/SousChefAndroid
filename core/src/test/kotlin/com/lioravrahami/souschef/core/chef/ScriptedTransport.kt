package com.lioravrahami.souschef.core.chef

import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

/** Plays OpenRouter: gives the prepared answers one after the other and remembers what it was asked. */
internal class ScriptedTransport(private vararg val script: () -> HttpAnswer) : HttpTransport {
    val calls = mutableListOf<HttpCall>()

    /** Only the questions, without the downloads of the public list. */
    val questions get() = calls.filter { it.body != null }

    override suspend fun send(call: HttpCall): HttpAnswer {
        calls += call
        check(calls.size <= script.size) { "Nobody expected call ${calls.size}: ${call.url}" }
        return script[calls.size - 1]()
    }
}

/** A successful chat answer in which the model wrote [text]. */
internal fun says(text: String, finish: String = "stop", model: String? = null): () -> HttpAnswer =
    { chatAnswer(JsonPrimitive(text), finish, model) }

internal fun chatAnswer(content: JsonElement, finish: String = "stop", model: String? = null) = HttpAnswer(
    200,
    buildJsonObject {
        model?.let { put("model", it) }
        putJsonArray("choices") {
            addJsonObject {
                putJsonObject("message") {
                    put("role", "assistant")
                    put("content", content)
                }
                put("finish_reason", finish)
            }
        }
    }.toString(),
)

/** An error the way OpenRouter reports it; [raw] is what the provider behind it said. */
internal fun fails(status: Int, message: String = "", raw: String? = null, httpStatus: Int = status): () -> HttpAnswer = {
    val error = buildJsonObject {
        putJsonObject("error") {
            put("code", status)
            put("message", message)
            raw?.let { putJsonObject("metadata") { put("raw", it) } }
        }
    }
    HttpAnswer(httpStatus, error.toString())
}

internal fun offline(): () -> HttpAnswer = { throw IOException("unreachable") }

/** The public list with these [models]. */
internal fun lists(vararg models: JsonElement): () -> HttpAnswer = { HttpAnswer(200, modelList(*models)) }

internal fun modelList(vararg models: JsonElement): String =
    buildJsonObject { put("data", buildJsonArray { models.forEach { add(it) } }) }.toString()

/** An entry of the public list; [price] is in dollars per million tokens. */
internal fun listed(
    id: String,
    price: Double = 1.0,
    structured: Boolean = true,
    expires: String? = null,
    context: Int = 200_000,
    name: String = id,
): JsonElement = buildJsonObject {
    put("id", id)
    put("name", name)
    put("context_length", context)
    putJsonObject("pricing") {
        put("prompt", (price / 1_000_000).toString())
        put("completion", (price / 1_000_000).toString())
    }
    putJsonArray("supported_parameters") {
        add("max_tokens")
        if (structured) add("structured_outputs")
    }
    put("expiration_date", expires)
}
