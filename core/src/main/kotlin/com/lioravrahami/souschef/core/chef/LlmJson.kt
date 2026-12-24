package com.lioravrahami.souschef.core.chef

import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull

/** Reads the JSON of language models, which are sloppy writers. */
internal object LlmJson {
    @OptIn(ExperimentalSerializationApi::class)
    private val forgiving = Json {
        isLenient = true
        allowTrailingComma = true
        allowComments = true
    }

    /** [text] as a JSON object; null when it is anything else. */
    fun parse(text: String): JsonObject? = try {
        forgiving.parseToJsonElement(text) as? JsonObject
    } catch (e: SerializationException) {
        null
    }

    /**
     * The first JSON object in [text] that has everything [schema] requires at the top level, whatever is written
     * around it: a code fence, a friendly sentence, a list. Null when there is none.
     */
    fun find(text: String, schema: JsonObject): JsonObject? {
        val required = schema.texts("required")
        return text.indices.asSequence()
            .filter { text[it] == '{' }
            .mapNotNull { open -> closingBrace(text, open)?.let { parse(text.substring(open, it + 1)) } }
            .firstOrNull { it.keys.containsAll(required) }
    }

    /** Where the object that starts at [open] ends, not fooled by braces inside strings; null when it was cut off. */
    private fun closingBrace(text: String, open: Int): Int? {
        var depth = 0
        var inString = false
        var i = open
        while (i < text.length) {
            when (text[i]) {
                '\\' -> i++ // an escaped quote does not end the string
                '"' -> inString = !inString
                '{' -> if (!inString) depth++
                '}' -> if (!inString && --depth == 0) return i
            }
            i++
        }
        return null
    }

    /** The string or number at [key] as text; null when there is none. */
    fun JsonObject.text(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

    /** The list of strings at [key]; empty when there is none. */
    fun JsonObject.texts(key: String): List<String> =
        (this[key] as? JsonArray).orEmpty().mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
}
