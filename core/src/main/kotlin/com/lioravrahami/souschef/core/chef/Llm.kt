package com.lioravrahami.souschef.core.chef

import kotlinx.serialization.json.JsonObject

/** One question to the AI whose answer must be a JSON object matching [schema]. */
data class LlmRequest(
    val system: String,
    val user: String,
    /** Short identifier of the schema, letters and underscores. */
    val schemaName: String,
    /** Strict JSON schema: every property required, no additional properties, no nulls (optional things are empty lists). */
    val schema: JsonObject,
    /** Includes the model's thinking, so keep it generous. */
    val maxTokens: Int = 16_000,
)

/** Something that answers [LlmRequest]s. Swappable, so tests never touch the network. */
fun interface LlmClient {
    /** Throws [LlmException] with a message a cook understands. */
    suspend fun complete(request: LlmRequest): JsonObject
}

class LlmException(message: String, val kind: Kind, cause: Throwable? = null) : Exception(message, cause) {
    enum class Kind {
        /** Nothing connected: the AI is simply switched off. */
        NOT_CONNECTED,
        BAD_KEY,
        NO_CREDIT,

        /** The chosen model does not exist (any more) and no replacement was found. */
        MODEL_GONE,
        OFFLINE,

        /** Rate limit or provider trouble: try again later. */
        BUSY,

        /** There was an answer, but it was of no use. */
        BAD_REPLY,

        /** The question was taken, but no answer has come back. */
        NO_ANSWER,
    }

    /** Whether trying the same thing again later can help. */
    val retryLater: Boolean get() = kind == Kind.OFFLINE || kind == Kind.BUSY || kind == Kind.BAD_REPLY

    /** Whether the AI has worked on the question all the same. Then it has cost something, and asking again costs as much again. */
    val wasPaidFor: Boolean get() = kind == Kind.BAD_REPLY || kind == Kind.NO_ANSWER
}
