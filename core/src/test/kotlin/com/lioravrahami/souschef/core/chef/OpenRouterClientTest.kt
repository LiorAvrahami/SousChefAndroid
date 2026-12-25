package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.LlmException.Kind
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.net.SocketTimeoutException

class OpenRouterClientTest {
    private class MapMemory(vararg known: Pair<ModelTier, Remembered>) : ModelMemory {
        val chosen = mutableMapOf(*known)
        override fun load(tier: ModelTier) = chosen[tier]
        override fun save(tier: ModelTier, remembered: Remembered) { chosen[tier] = remembered }
    }

    private val day = 24L * 60 * 60 * 1000
    private var today = 1_800_000_000_000
    private var key = "sk-or-v1-secret"

    private val request = LlmRequest(
        system = "You are a sous chef.",
        user = "קצת יותר מלח?",
        schemaName = "advice",
        schema = json("""{"type":"object","properties":{"ok":{"type":"boolean"}},"required":["ok"],"additionalProperties":false}"""),
        maxTokens = 1234,
    )
    private val good = """{"ok":true}"""

    private fun json(text: String): JsonObject = Json.parseToJsonElement(text).jsonObject

    private fun client(transport: HttpTransport, choice: String = "some/model", memory: ModelMemory = MapMemory()) =
        OpenRouterClient({ key }, { choice }, memory, transport) { today }

    private fun ask(transport: HttpTransport, choice: String = "some/model", memory: ModelMemory = MapMemory()): JsonObject =
        runBlocking { client(transport, choice, memory).complete(request) }

    private fun failure(question: () -> Unit): LlmException {
        try {
            question()
        } catch (e: LlmException) {
            return e
        }
        fail("Expected an LlmException")
        throw AssertionError()
    }

    private val HttpCall.model get() = json(body!!)["model"]!!.jsonPrimitive.content
    private fun HttpCall.message(role: String) =
        json(body!!)["messages"]!!.jsonArray.map { it.jsonObject }.single { it["role"] == JsonPrimitive(role) }["content"]!!.jsonPrimitive.content

    // What is sent

    @Test
    fun asksForStructuredOutputFromProvidersThatCanDoIt() {
        val transport = ScriptedTransport(says(good))
        assertEquals(json(good), ask(transport))

        val call = transport.calls.single()
        assertEquals("https://openrouter.ai/api/v1/chat/completions", call.url)
        assertEquals("Bearer sk-or-v1-secret", call.headers["Authorization"])
        assertEquals("https://github.com/LiorAvrahami/SousChefAndroid", call.headers["HTTP-Referer"])
        assertEquals("Sous Chef", call.headers["X-Title"])

        val body = json(call.body!!)
        assertEquals("nothing else, above all no temperature", setOf("model", "messages", "max_tokens", "response_format", "provider"), body.keys)
        assertEquals("some/model", call.model)
        assertEquals(request.system, call.message("system"))
        assertEquals(request.user, call.message("user"))
        assertEquals(JsonPrimitive(1234), body["max_tokens"])
        assertEquals(json("""{"require_parameters":true}"""), body["provider"])
        assertEquals(
            json("""{"type":"json_schema","json_schema":{"name":"advice","strict":true,"schema":${request.schema}}}"""),
            body["response_format"],
        )
    }

    @Test
    fun theKeyIsNeverShown() {
        val transport = ScriptedTransport(fails(401, "Incorrect API key provided: sk-or-v1-secret."))
        val e = failure { ask(transport) }
        assertFalse(e.message!!, "secret" in e.message!!)
        assertFalse("secret" in transport.calls.single().toString())
    }

    // Which model

    @Test
    fun takesTheNewestModelAndRemembersItForAWeek() {
        val memory = MapMemory()
        val old = lists(listed("anthropic/claude-haiku-5.5"), listed("anthropic/claude-haiku-4.5"))
        val new = lists(listed("anthropic/claude-haiku-5.5"), listed("anthropic/claude-haiku-6"))
        val transport = ScriptedTransport(old, says(good), says(good), new, says(good))

        ask(transport, "auto:cheap", memory)
        assertEquals("https://openrouter.ai/api/v1/models", transport.calls[0].url)
        assertNull("the list is public", transport.calls[0].headers["Authorization"])
        assertEquals("anthropic/claude-haiku-5.5", transport.calls[1].model)
        assertEquals(Remembered("anthropic/claude-haiku-5.5", today), memory.chosen[ModelTier.CHEAP])

        today += 7 * day - 1
        ask(transport, "auto:cheap", memory)
        assertEquals("anthropic/claude-haiku-5.5", transport.calls[2].model)

        today += 1
        ask(transport, "auto:cheap", memory)
        assertEquals("anthropic/claude-haiku-6", transport.calls[4].model)
        assertEquals(Remembered("anthropic/claude-haiku-6", today), memory.chosen[ModelTier.CHEAP])
    }

    @Test
    fun aMemoryFromTheFutureIsNotTrusted() {
        val memory = MapMemory(ModelTier.BEST to Remembered("anthropic/claude-opus-1", today + 400 * day))
        val transport = ScriptedTransport(lists(listed("anthropic/claude-opus-5.6")), says(good))
        ask(transport, "auto:best", memory)
        assertEquals("anthropic/claude-opus-5.6", transport.questions.single().model)
    }

    @Test
    fun withoutTheListItUsesTheOldModelOrTheBuiltInOne() {
        val stale = MapMemory(ModelTier.SMART to Remembered("anthropic/claude-sonnet-5", today - 30 * day))
        listOf(offline(), fails(503), says("not a list"), lists(), lists(listed("some/model", structured = false))).forEach { noList ->
            val transport = ScriptedTransport(noList, says(good))
            ask(transport, "auto:smart", stale)
            assertEquals("anthropic/claude-sonnet-5", transport.questions.single().model)

            val fresh = ScriptedTransport(noList, says(good))
            ask(fresh, "auto:smart", MapMemory())
            assertEquals("anthropic/claude-sonnet-5.6", fresh.questions.single().model)
        }
        assertEquals("not refreshed, so that the next question tries again", today - 30 * day, stale.chosen.getValue(ModelTier.SMART).time)
    }

    @Test
    fun aRetiredModelIsReplacedAtOnce() {
        val goodbyes = listOf(
            fails(404),
            fails(404, "No endpoints found for anthropic/claude-haiku-4.5."),
            fails(400, "anthropic/claude-haiku-4.5 is not a valid model ID"),
            fails(400, "Provider returned error", raw = """{"message":"This model version has reached the end of its life."}"""),
            fails(404, "No endpoints found for anthropic/claude-haiku-4.5.", httpStatus = 200),
        )
        goodbyes.forEach { gone ->
            val memory = MapMemory(ModelTier.CHEAP to Remembered("anthropic/claude-haiku-4.5", today))
            // The list may lag behind and still have the old model.
            val list = lists(listed("anthropic/claude-haiku-4.5"), listed("google/gemini-3.5-flash-lite"))
            val transport = ScriptedTransport(gone, list, says(good))
            assertEquals(json(good), ask(transport, "auto:cheap", memory))
            assertEquals(listOf("anthropic/claude-haiku-4.5", "google/gemini-3.5-flash-lite"), transport.questions.map { it.model })
            assertEquals("google/gemini-3.5-flash-lite", memory.chosen.getValue(ModelTier.CHEAP).id)
        }
    }

    /** Even if OpenRouter changes its list one day and all models we know are long gone. */
    @Test
    fun withoutTheListARetiredModelIsReplacedByOpenRoutersAlias() {
        val known = MapMemory(ModelTier.CHEAP to Remembered("anthropic/claude-haiku-4.5", today))
        val transport = ScriptedTransport(fails(404), offline(), says(good))
        assertEquals(json(good), ask(transport, "auto:cheap", known))
        assertEquals("~anthropic/claude-haiku-latest", transport.questions.last().model)

        val nothingKnown = ScriptedTransport(offline(), fails(404), offline(), says(good))
        assertEquals(json(good), ask(nothingKnown, "auto:best"))
        assertEquals(listOf("anthropic/claude-opus-5.6", "~anthropic/claude-opus-latest"), nothingKnown.questions.map { it.model })
    }

    @Test
    fun givesUpWhenTheReplacementIsGoneToo() {
        val memory = MapMemory(ModelTier.CHEAP to Remembered("anthropic/claude-haiku-4.5", today))
        val transport = ScriptedTransport(fails(404), lists(listed("anthropic/claude-haiku-5.5")), fails(404))
        assertEquals(Kind.MODEL_GONE, failure { ask(transport, "auto:cheap", memory) }.kind)
    }

    @Test
    fun aModelChosenByTheCookIsNotReplacedBehindTheirBack() {
        val transport = ScriptedTransport(fails(400, "google/gemini-2.5-flash-lite is not a valid model ID"))
        val e = failure { ask(transport, " google/gemini-2.5-flash-lite ") }
        assertEquals(Kind.MODEL_GONE, e.kind)
        assertEquals(
            "OpenRouter does not offer the model \"google/gemini-2.5-flash-lite\" (any more). Choose another one in Settings, " +
                "or let the app choose. (OpenRouter says: google/gemini-2.5-flash-lite is not a valid model ID)",
            e.message,
        )
    }

    // What comes back

    @Test
    fun asksInWordsWhenTheProviderRefusesTheSchema() {
        val refusals = listOf(
            fails(404, "No endpoints found that support structured outputs."),
            fails(404, "No endpoints found that can handle the requested parameters. To learn more, visit: https://openrouter.ai/docs"),
            fails(400, "'response_format' of type 'json_schema' is not supported with this model."),
            fails(400, "Provider returned error", raw = """{"error":{"message":"output_config.format.schema: too complex"}}"""),
            fails(400, "Provider returned error", raw = """{"error":{"code":400,"status":"INVALID_ARGUMENT"}}"""),
            fails(400, "Invalid schema for response_format 'advice'", httpStatus = 200),
        )
        refusals.forEach { refusal ->
            val transport = ScriptedTransport(refusal, says("Here you are:\n```json\n$good\n```"))
            assertEquals(json(good), ask(transport))
            val second = transport.calls[1]
            assertEquals(setOf("model", "messages", "max_tokens"), json(second.body!!).keys)
            assertEquals("some/model", second.model)
            val system = second.message("system")
            assertTrue(system, system.startsWith(request.system))
            assertTrue(system, "Reply with only the JSON object" in system)
            assertTrue(system, request.schema.toString() in system)
        }
    }

    @Test
    fun theSchemaIsOnlyRefusedOnce() {
        val transport = ScriptedTransport(fails(404, "No endpoints found that support this"), fails(404, "No endpoints found that support this"))
        assertEquals(Kind.MODEL_GONE, failure { ask(transport) }.kind)
    }

    @Test
    fun asksOnceMoreWhenTheReplyMakesNoSense() {
        val nonsense = listOf(
            says("I would rather talk about soup."), says(""), says("""{"okay":true}"""), says("[true]"),
            { HttpAnswer(200, "") }, { HttpAnswer(200, "<html>") }, { HttpAnswer(200, """{"choices":[]}""") }, { chatAnswer(JsonNull) },
        )
        nonsense.forEach {
            val transport = ScriptedTransport(it, says(good))
            assertEquals(json(good), ask(transport))
            assertEquals("the same question again", transport.calls[0].body, transport.calls[1].body)
        }
        val e = failure { ask(ScriptedTransport(says("Soup!"), says("More soup!"))) }
        assertEquals(Kind.BAD_REPLY, e.kind)
        assertEquals("The AI's answer made no sense. Try again later.", e.message)
    }

    @Test
    fun readsRepliesInPieces() {
        val pieces = Json.parseToJsonElement("""[{"type":"thinking","thinking":"hm"},{"type":"text","text":"{\"ok\":"},{"type":"text","text":"true}"}]""")
        assertEquals(json(good), ask(ScriptedTransport({ chatAnswer(pieces) })))
    }

    @Test
    fun cutOffAndRefusedAnswersAreNotRepeated() {
        val cutOff = failure { ask(ScriptedTransport(says(good, finish = "length"))) }
        assertEquals(Kind.BAD_REPLY, cutOff.kind)
        assertEquals("The AI's answer got too long and was cut off.", cutOff.message)

        val refusals = listOf(
            says("", finish = "content_filter"),
            { HttpAnswer(200, """{"choices":[{"finish_reason":"stop","native_finish_reason":"refusal","message":{"content":""}}]}""") },
            { HttpAnswer(200, """{"choices":[{"finish_reason":"stop","message":{"content":null,"refusal":"I can't help with that."}}]}""") },
            fails(403, "This model requires moderation. Your input was flagged for \"violence\"."),
            { HttpAnswer(403, """{"error":{"code":403,"message":"Forbidden","metadata":{"reasons":["violence"],"flagged_input":"beat the eggs"}}}""") },
        )
        refusals.forEach {
            val e = failure { ask(ScriptedTransport(it)) }
            assertEquals(Kind.BAD_REPLY, e.kind)
            assertTrue(e.message, e.message!!.startsWith("The AI did not want to answer this."))
        }
    }

    // What goes wrong

    @Test
    fun errorsAreSortedByWhatTheCookCanDo() {
        val kinds = mapOf(
            401 to Kind.BAD_KEY, 403 to Kind.BAD_KEY, 402 to Kind.NO_CREDIT, 404 to Kind.MODEL_GONE,
            408 to Kind.BUSY, 429 to Kind.BUSY, 500 to Kind.BUSY, 502 to Kind.BUSY, 503 to Kind.BUSY, 529 to Kind.BUSY,
            400 to Kind.BAD_REPLY, 413 to Kind.BAD_REPLY, 301 to Kind.BAD_REPLY,
        )
        kinds.forEach { (status, kind) ->
            assertEquals("$status", kind, failure { ask(ScriptedTransport(fails(status))) }.kind)
            assertEquals("$status as a web page", kind, failure { ask(ScriptedTransport({ HttpAnswer(status, "<html>") })) }.kind)
        }
    }

    @Test
    fun errorsInsideASuccessfulAnswerCount() {
        assertEquals(Kind.BUSY, failure { ask(ScriptedTransport(fails(429, "Slow down", httpStatus = 200))) }.kind)
        assertEquals(Kind.BUSY, failure { ask(ScriptedTransport(fails(0, "Upstream trouble", httpStatus = 200))) }.kind)
        val inTheMiddle = """{"choices":[{"finish_reason":"error","error":{"code":502,"message":"Provider gave up"},"message":{"content":"{\"ok\""}}]}"""
        val e = failure { ask(ScriptedTransport({ HttpAnswer(200, inTheMiddle) })) }
        assertEquals(Kind.BUSY, e.kind)
        assertEquals("OpenRouter has a problem right now. Try again later. (OpenRouter says: Provider gave up)", e.message)
    }

    @Test
    fun longExplanationsAreShortened() {
        val e = failure { ask(ScriptedTransport(fails(402, "You need\n\n more   credit. " + "Really. ".repeat(100)))) }
        assertTrue(e.message, "(OpenRouter says: You need more credit. Really." in e.message!!)
        assertTrue(e.message, e.message!!.endsWith("…)"))
        assertTrue(e.message, e.message!!.length < 350)
    }

    @Test
    fun noConnectionMeansOffline() {
        listOf(offline(), { throw SocketTimeoutException("timeout") }).forEach {
            val e = failure { ask(ScriptedTransport(it)) }
            assertEquals(Kind.OFFLINE, e.kind)
            assertTrue(e.retryLater)
        }
        assertEquals("the list does not matter then", Kind.OFFLINE, failure { ask(ScriptedTransport(offline(), offline()), "auto:cheap") }.kind)
    }

    @Test
    fun anAnswerThatGotLostWasPaidFor() {
        val e = failure { ask(ScriptedTransport({ throw AnswerLostException(SocketTimeoutException("timeout")) })) }
        assertEquals(Kind.NO_ANSWER, e.kind)
        assertTrue("so it is not asked for again at once", e.wasPaidFor && !e.retryLater)
    }

    @Test
    fun anUnusableKeyIsNoticedWithoutAskingAnyone() {
        val kinds = mapOf(
            "" to Kind.NOT_CONNECTED, " \n" to Kind.NOT_CONNECTED, "sk-or\u200B-abc" to Kind.BAD_KEY, "sk-or\u00A0abc" to Kind.BAD_KEY,
            "sk or" to Kind.BAD_KEY, "sk\nor" to Kind.BAD_KEY, "שלום" to Kind.BAD_KEY,
        )
        kinds.forEach { (text, kind) ->
            key = text
            val e = failure { ask(ScriptedTransport()) }
            assertEquals(kind, e.kind)
            assertFalse(text.isNotBlank() && text in e.message!!)
        }
        key = "  sk-pasted-with-spaces \n"
        val transport = ScriptedTransport(says(good))
        ask(transport)
        assertEquals("Bearer sk-pasted-with-spaces", transport.calls.single().headers["Authorization"])
    }

    // Settings

    @Test
    fun offersUsableModelsCheapestFirst() {
        key = ""
        val list = lists(
            listed("a/dear", price = 9.0), listed("b/varying", price = -1.0), listed("c/no-schemas", structured = false),
            listed("d/free:free", price = 0.0), listed("e/cheap", price = 0.1),
        )
        val models = runBlocking { client(ScriptedTransport(list)).models() }
        assertEquals(listOf("d/free:free", "e/cheap", "a/dear", "b/varying"), models.map { it.id })
        assertEquals(Kind.OFFLINE, failure { runBlocking { client(ScriptedTransport(offline())).models() } }.kind)
        assertEquals(Kind.BUSY, failure { runBlocking { client(ScriptedTransport(fails(500))).models() } }.kind)
    }

    @Test
    fun theTestNamesTheModelThatAnswered() {
        val ready = says("""{"ready":true}""", model = "anthropic/claude-haiku-5.5-20260921")
        val list = lists(listed("anthropic/claude-haiku-5.5", name = "Anthropic: Claude Haiku 5.5"), listed("a/b", name = "Another"))

        val automatic = ScriptedTransport(list, ready)
        assertEquals("Anthropic: Claude Haiku 5.5", runBlocking { client(automatic, "auto:cheap").test() })

        val rerouted = ScriptedTransport(says("""{"ready":true}""", model = "a/b"), list)
        assertEquals("Another", runBlocking { client(rerouted, "openrouter/auto").test() })

        val nameless = ScriptedTransport(says("""{"ready":true}"""), offline())
        assertEquals("some/model", runBlocking { client(nameless).test() })

        assertEquals(Kind.NO_CREDIT, failure { runBlocking { client(ScriptedTransport(fails(402))).test() } }.kind)
    }
}
