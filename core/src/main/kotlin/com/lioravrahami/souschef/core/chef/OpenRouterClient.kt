package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.LlmException.Kind
import com.lioravrahami.souschef.core.chef.LlmJson.text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.add
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import java.io.IOException

/**
 * Asks language models through openrouter.ai, with the cook's own API key.
 *
 * Models are retired every few months, so with an "auto" setting the app does not insist on one: it takes the newest of
 * the tier from OpenRouter's public list, looks again every week, and at once when the model in use turns out to be gone.
 *
 * All functions may be called on the main thread and throw [LlmException] when something is wrong.
 */
class OpenRouterClient(
    private val apiKey: () -> String,
    /** The setting: "auto:cheap", "auto:smart", "auto:best" or the id of a model. */
    private val choice: () -> String,
    private val memory: ModelMemory,
    private val transport: HttpTransport = OkHttpTransport(),
    private val now: () -> Long = System::currentTimeMillis,
) : LlmClient {
    /** The public list as last seen: too big to be downloaded again just for a name. */
    @Volatile
    private var lastList: List<LlmModel> = emptyList()

    override suspend fun complete(request: LlmRequest): JsonObject = withContext(Dispatchers.Default) { ask(request).json }

    /** The models the cook can choose from, cheapest first. Works without an API key. */
    suspend fun models(): List<LlmModel> = withContext(Dispatchers.Default) {
        downloadList().filter { it.structuredOutput }.sortedBy { it.price ?: Double.MAX_VALUE }
    }

    /** Tries out key, credit and model with a tiny question. Returns the name of the model that answered. */
    suspend fun test(): String = withContext(Dispatchers.Default) {
        val answer = ask(TEST_REQUEST)
        val names = lastList.ifEmpty { listIfPossible() }.associate { it.id to it.name }
        names[answer.answeredBy] ?: names[answer.asked] ?: answer.answeredBy
    }

    private suspend fun ask(request: LlmRequest): Answer {
        val key = usableKey()
        val setting = choice()
        val tier = ModelTier.of(setting) ?: return Question(setting.trim(), request, key).ask()
        val model = currentModel(tier)
        return try {
            Question(model, request, key).ask()
        } catch (e: LlmException) {
            if (e.kind != Kind.MODEL_GONE) throw e
            Question(replacement(tier, gone = model), request, key).ask()
        }
    }

    private fun usableKey(): String {
        val key = apiKey().trim()
        if (key.isEmpty()) throw LlmException("Add your OpenRouter API key in Settings first.", Kind.NOT_CONNECTED)
        // HTTP headers carry plain characters only; a key copied from a chat may hide others.
        if (key.any { it !in '!'..'~' }) {
            throw LlmException("The API key contains characters that do not belong there. Paste it again in Settings.", Kind.BAD_KEY)
        }
        return key
    }

    private suspend fun currentModel(tier: ModelTier): String {
        val known = memory.load(tier)
        if (known != null && now() - known.time in 0..<REFRESH_AFTER_MS) return known.id
        return chooseModel(tier) ?: known?.id ?: ModelCatalog.builtIn(tier)
    }

    private suspend fun replacement(tier: ModelTier, gone: String): String =
        chooseModel(tier, except = gone) ?: ModelCatalog.alias(tier)

    /** Takes the best model of the live list and remembers it; null when the list is no help. */
    private suspend fun chooseModel(tier: ModelTier, except: String? = null): String? {
        val model = ModelCatalog.pick(listIfPossible().filter { it.id != except }, tier, now()) ?: return null
        memory.save(tier, Remembered(model.id, now()))
        return model.id
    }

    /** Empty when the list cannot be read: choosing a model must never be the reason why a question fails. */
    private suspend fun listIfPossible(): List<LlmModel> = try {
        downloadList()
    } catch (e: LlmException) {
        emptyList()
    }

    /** The list is public, so the key is not sent along. */
    private suspend fun downloadList(): List<LlmModel> {
        val list = ModelCatalog.parse(send(HttpCall(MODELS_URL, APP_HEADERS)).body)
        if (list.isEmpty()) throw LlmException("OpenRouter's list of models cannot be read right now. Try again later.", Kind.BUSY)
        lastList = list
        return list
    }

    private suspend fun send(call: HttpCall): HttpAnswer = try {
        transport.send(call)
    } catch (e: AnswerLostException) {
        throw LlmException("The AI took too long, or the connection broke before its answer was here.", Kind.NO_ANSWER, e)
    } catch (e: IOException) {
        throw LlmException("OpenRouter cannot be reached or does not answer. Are you online?", Kind.OFFLINE, e)
    }

    private class Answer(val json: JsonObject, val asked: String, val answeredBy: String)

    /** One question to one model. */
    private inner class Question(private val model: String, private val request: LlmRequest, private val key: String) {
        /** Models have bad moments: if the reply makes no sense, they get a second chance. */
        suspend fun ask(): Answer {
            var reply = post(bound = true)
            val bound = !reply.refusesSchema
            if (!bound) reply = post(bound = false)
            return read(reply)
                ?: read(post(bound))
                ?: throw LlmException("The AI's answer made no sense. Try again later.", Kind.BAD_REPLY)
        }

        private suspend fun post(bound: Boolean): ChatReply =
            ChatReply(send(HttpCall(CHAT_URL, APP_HEADERS + ("Authorization" to "Bearer $key"), body(bound))))

        /**
         * A [bound] model is held to the schema by its provider, others are only asked to follow it. Temperature and the
         * like are left out because current models reject them.
         */
        private fun body(bound: Boolean): String = buildJsonObject {
            put("model", model)
            putJsonArray("messages") {
                addJsonObject {
                    put("role", "system")
                    put("content", if (bound) request.system else "${request.system}\n\n$SCHEMA_IN_WORDS\n${request.schema}")
                }
                addJsonObject {
                    put("role", "user")
                    put("content", request.user)
                }
            }
            put("max_tokens", request.maxTokens)
            if (bound) {
                putJsonObject("response_format") {
                    put("type", "json_schema")
                    putJsonObject("json_schema") {
                        put("name", request.schemaName)
                        put("strict", true)
                        put("schema", request.schema)
                    }
                }
                // Otherwise the question may go to a provider that silently ignores the schema.
                putJsonObject("provider") { put("require_parameters", true) }
            }
        }.toString()

        /** Null when the reply holds no JSON object that fits. */
        private fun read(reply: ChatReply): Answer? {
            problem(reply)?.let { (kind, words) -> throw LlmException(words + quote(reply.explanation), kind) }
            return LlmJson.find(reply.text, request.schema)?.let { Answer(it, asked = model, answeredBy = reply.model ?: model) }
        }

        /** What went wrong, in words a cook understands; null when all is well. */
        private fun problem(reply: ChatReply): Pair<Kind, String>? = when {
            reply.declined -> Kind.BAD_REPLY to "The AI did not want to answer this."
            reply.cutOff -> Kind.BAD_REPLY to "The AI's answer got too long and was cut off."
            reply.status in 200..299 -> null
            reply.status == 401 || reply.status == 403 ->
                Kind.BAD_KEY to "OpenRouter did not accept your API key. Check it in Settings."
            reply.status == 402 -> Kind.NO_CREDIT to "There is no credit left on your OpenRouter account. Add some at openrouter.ai."
            reply.modelGone -> Kind.MODEL_GONE to
                "OpenRouter does not offer the model \"$model\" (any more). Choose another one in Settings, or let the app choose."
            reply.status == 408 -> Kind.BUSY to "The AI took too long to answer. Try again."
            reply.status == 429 -> Kind.BUSY to "OpenRouter has too much to do right now. Try again in a minute."
            reply.status >= 500 -> Kind.BUSY to "OpenRouter has a problem right now. Try again later."
            else -> Kind.BAD_REPLY to "OpenRouter could not handle this question (error ${reply.status})."
        }

        /** The server's own [explanation] on one short line. Should it repeat the key, that must not end up on a screen. */
        private fun quote(explanation: String): String {
            val line = explanation.replace(key, "…").replace(SPACES, " ").trim()
            return when {
                line.isEmpty() -> ""
                line.length > MAX_QUOTE -> " (OpenRouter says: ${line.take(MAX_QUOTE)}…)"
                else -> " (OpenRouter says: $line)"
            }
        }
    }

    /** The server's reply to a question, taken apart. */
    private class ChatReply(answer: HttpAnswer) {
        private val root = LlmJson.parse(answer.body)
        private val choice = (root?.get("choices") as? JsonArray)?.firstOrNull() as? JsonObject
        private val message = choice?.get("message") as? JsonObject
        private val error = root?.get("error") as? JsonObject ?: choice?.get("error") as? JsonObject

        /** The model that really answered. */
        val model: String? = root?.text("model")

        /** The HTTP status, or the one of an error that hides inside a "successful" answer. */
        val status: Int = when {
            error == null || answer.status !in 200..299 -> answer.status
            else -> error.text("code")?.toIntOrNull()?.takeIf { it in 400..599 } ?: 500
        }

        val explanation: String = error?.text("message").orEmpty()

        /** The explanation together with the original words of the provider behind OpenRouter. */
        private val complaint: String =
            listOfNotNull(error?.get("message"), (error?.get("metadata") as? JsonObject)?.get("raw"))
                .joinToString(" ").lowercase().replace('_', ' ')

        /** The model may be fine, but it cannot be bound to our schema. */
        val refusesSchema: Boolean = status in 400..499 && SCHEMA_TROUBLE.any { it in complaint }

        val modelGone: Boolean = status == 404 || status == 400 && ("model" in complaint || "no endpoints found" in complaint)

        /** By the model itself or by a moderation filter in front of it, which reports the "flagged_input". */
        val declined: Boolean = status == 403 && "flagged" in error.toString() ||
            choice?.text("finish_reason") in DECLINED || choice?.text("native_finish_reason") in DECLINED ||
            !message?.text("refusal").isNullOrBlank()

        val cutOff: Boolean = choice?.text("finish_reason") == "length"

        /** What the model wrote; some providers send it in pieces. */
        val text: String = when (val content = message?.get("content")) {
            is JsonPrimitive -> content.contentOrNull.orEmpty()
            is JsonArray -> content.joinToString("") { (it as? JsonObject)?.text("text").orEmpty() }
            else -> ""
        }
    }

    private companion object {
        const val CHAT_URL = "https://openrouter.ai/api/v1/chat/completions"
        const val MODELS_URL = "https://openrouter.ai/api/v1/models"
        val APP_HEADERS = mapOf("HTTP-Referer" to "https://github.com/LiorAvrahami/SousChefAndroid", "X-Title" to "Sous Chef")

        const val REFRESH_AFTER_MS = 7L * 24 * 60 * 60 * 1000
        const val MAX_QUOTE = 240
        val SPACES = Regex("""\s+""")

        const val SCHEMA_IN_WORDS = "Reply with only the JSON object. It must match this JSON schema:"

        /** What providers say when they cannot enforce a schema (`_` counts as a space); Google only says "invalid argument". */
        val SCHEMA_TROUBLE = listOf(
            "response format", "structured output", "schema", "grammar", "invalid argument",
            "require parameters", "requested parameters", "no endpoints found that",
        )
        val DECLINED = setOf("content_filter", "refusal")

        val TEST_REQUEST = LlmRequest(
            system = "This is a connection test.",
            user = "Say that you are ready.",
            schemaName = "connection_test",
            schema = buildJsonObject {
                put("type", "object")
                putJsonObject("properties") { putJsonObject("ready") { put("type", "boolean") } }
                putJsonArray("required") { add("ready") }
                put("additionalProperties", false)
            },
            maxTokens = 2_000,
        )
    }
}
