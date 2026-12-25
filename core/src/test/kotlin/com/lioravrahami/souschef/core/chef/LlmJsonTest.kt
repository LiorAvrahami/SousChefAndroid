package com.lioravrahami.souschef.core.chef

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class LlmJsonTest {
    private val schema = json("""{"type":"object","required":["why","ok"]}""")
    private val expected = json("""{"why":"more salt","ok":true}""")

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    @Test
    fun findsTheObjectWhateverIsAroundIt() {
        listOf(
            """{"why":"more salt","ok":true}""",
            "\n  {\"why\": \"more salt\",\n \"ok\": true}\n",
            "```json\n{\"why\":\"more salt\",\"ok\":true}\n```",
            """Sure {smile}! Here it is: {"why":"more salt","ok":true} Enjoy the {soup}.""",
            """[{"why":"more salt","ok":true}]""",
            """{"why":"more salt","ok":true,}""",
            """{"why":"more salt", /* I think */ "ok":true}""",
            """First I thought {"ok":false}, but: {"why":"more salt","ok":true} and not {"why":"less","ok":false}""",
        ).forEach { assertEquals(it, expected, LlmJson.find(it, schema)) }
    }

    @Test
    fun bracesAndQuotesInsideTextsAreJustText() {
        listOf(
            """{"why":"a } and a { and a \" and a \\","ok":true}""",
            """{"why":"קצת יותר מלח {בבקשה}","ok":true}""",
            """{"why":"```","ok":true,"more":{"deep":{"er":[{}]}}}""",
        ).forEach { assertEquals(it, json(it), LlmJson.find("Look: $it }", schema)) }
    }

    @Test
    fun nullWhenThereIsNoSuchObject() {
        listOf(
            "", "   ", "OK", "null", "[1,2]", "{", "}", "}{", "{}", "\"", "\\",
            """{"why":"more salt"}""",
            """{"why":"more salt","ok":tr""",
            """{"runs":[{"why":"cut off, the inner object is not the answer"}, {"wh""",
            "{".repeat(500),
        ).forEach { assertNull(it, LlmJson.find(it, schema)) }
    }

    /** Whatever a confused model writes, the app must survive it. */
    @Test
    fun garbageDoesNotCrash() {
        val random = Random(1)
        val scraps = listOf("{", "}", "[", "]", "\"", ":", ",", "\\", "\\u", "why", "ok", "true", "null", "1e999", "-", " ", "\n", "/*", "//", "מלח", "\uD83C")
        repeat(50_000) {
            LlmJson.find(List(random.nextInt(25)) { scraps.random(random) }.joinToString("", prefix = "{"), schema)
        }
    }

    @Test
    fun aSchemaWithoutRequirementsTakesAnyObject() {
        assertEquals(json("{}"), LlmJson.find("{}", json("{}")))
    }
}
