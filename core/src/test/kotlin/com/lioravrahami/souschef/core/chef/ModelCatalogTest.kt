package com.lioravrahami.souschef.core.chef

import kotlinx.serialization.json.JsonElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class ModelCatalogTest {
    private val today = Instant.parse("2026-12-24T12:00:00Z").toEpochMilli()

    private fun pick(tier: ModelTier, vararg entries: JsonElement): String? =
        ModelCatalog.pick(ModelCatalog.parse(modelList(*entries)), tier, today)?.id

    private fun pickId(tier: ModelTier, vararg ids: String): String? = pick(tier, *ids.map { listed(it) }.toTypedArray())

    @Test
    fun readsOpenRoutersList() {
        val haiku = ModelCatalog.parse(
            """{"data":[{"id":"anthropic/claude-haiku-5.5","canonical_slug":"anthropic/claude-haiku-5.5-20260921",
                "name":"Anthropic: Claude Haiku 5.5","created":1790000000,"context_length":200000,
                "architecture":{"modality":"text+image->text","instruct_type":null},
                "pricing":{"prompt":"0.0000008","completion":"0.000004","request":"0"},"per_request_limits":null,
                "supported_parameters":["max_tokens","response_format","structured_outputs"],"expiration_date":"2027-03-01"}]}""",
        ).single()
        assertEquals("anthropic/claude-haiku-5.5", haiku.id)
        assertEquals("Anthropic: Claude Haiku 5.5", haiku.name)
        assertEquals(200_000, haiku.contextLength)
        assertEquals(0.8, haiku.inputPrice!!, 1e-9)
        assertEquals(4.0, haiku.outputPrice!!, 1e-9)
        assertEquals(1.6, haiku.price!!, 1e-9)
        assertTrue(haiku.structuredOutput)
        assertEquals(LocalDate.of(2027, 3, 1), haiku.expires)
    }

    @Test
    fun oddEntriesDoNoHarm() {
        val models = ModelCatalog.parse(
            """{"data":[7, null, [], {}, {"id":null}, {"id":" "}, {"id":"a/bare"},
                {"id":"openrouter/auto","name":"","pricing":{"prompt":"-1","completion":"-1"},"expiration_date":null},
                {"id":"b/wild","name":"דגם מוזר","context_length":1e300,"pricing":{"prompt":"NaN","completion":"1e999"},
                 "supported_parameters":"all of them","expiration_date":"soon"},
                {"id":"anthropic/claude-haiku-5.5:batch","supported_parameters":["structured_outputs"]}]}""",
        ).associateBy { it.id }
        assertEquals("batch models cannot chat", setOf("a/bare", "openrouter/auto", "b/wild"), models.keys)
        assertEquals("a/bare", models.getValue("a/bare").name)
        assertEquals("openrouter/auto", models.getValue("openrouter/auto").name)
        assertEquals("דגם מוזר", models.getValue("b/wild").name)
        models.values.forEach {
            assertNull(it.id, it.price)
            assertNull(it.id, it.expires)
            assertEquals(it.id, false, it.structuredOutput)
        }
    }

    @Test
    fun anUnreadableListIsEmpty() {
        listOf("", " ", "null", "[]", "{}", "42", "<html>Bad gateway</html>", """{"data":null}""", """{"data":{"id":"a/b"}}""", """{"data":[""")
            .forEach { assertEquals(it, emptyList<LlmModel>(), ModelCatalog.parse(it)) }
    }

    @Test
    fun theHighestVersionWinsByNumber() {
        val haiku = "anthropic/claude-haiku-"
        assertEquals(haiku + "5.10", pickId(ModelTier.CHEAP, haiku + "5.9", haiku + "5.10", haiku + "5", haiku + "4.5"))
        assertEquals(haiku + "6", pickId(ModelTier.CHEAP, haiku + "5.10", haiku + "6", haiku + "5.10.2"))
        assertEquals(haiku + "5.10.2", pickId(ModelTier.CHEAP, haiku + "5.10", haiku + "5.10.2", haiku + "5.9.30"))
    }

    @Test
    fun modelsThatCannotDoTheJobOrAreAboutToVanishAreSkipped() {
        val picked = pick(
            ModelTier.SMART,
            listed("anthropic/claude-sonnet-7", structured = false),
            listed("anthropic/claude-sonnet-6.5", expires = "2026-12-01"),
            listed("anthropic/claude-sonnet-6", expires = "2027-01-07"),
            listed("anthropic/claude-sonnet-5.6", expires = "2027-01-08"),
            listed("anthropic/claude-sonnet-5"),
        )
        assertEquals("two weeks are too short, a day more is enough", "anthropic/claude-sonnet-5.6", picked)
    }

    @Test
    fun specialEditionsAreOnlyForWantOfAnOrdinaryOne() {
        val pro = "google/gemini-2.5-pro"
        val special = arrayOf(
            "google/gemini-3.1-pro-preview", "google/gemini-3-pro:free", "google/gemini-3-pro-20261101",
            "google/gemini-3-pro:thinking", "google/gemini-3-pro-preview-09-2026", "google/gemini-3-pro-beta",
        )
        assertEquals(pro, pickId(ModelTier.BEST, pro, *special))
        assertEquals("google/gemini-3.1-pro-preview", pickId(ModelTier.BEST, *special))
        assertEquals(
            "paid rather than free, because free models are rationed",
            "google/gemini-3-pro-beta",
            pick(ModelTier.BEST, listed("google/gemini-3-pro:free", price = 0.0), listed("google/gemini-3-pro-beta", price = 2.0)),
        )
    }

    /** One vendor after the other disappears from a list like the real one. */
    @Test
    fun everyTierHasItsFamiliesInOrder() {
        val everything = listOf(
            "anthropic/claude-3.5-haiku", "anthropic/claude-haiku-4.5", "anthropic/claude-haiku-5.5", "anthropic/claude-sonnet-5.6",
            "anthropic/claude-opus-5.6", "anthropic/claude-opus-5.7-fast", "~anthropic/claude-opus-latest",
            "google/gemini-3.5-flash-lite", "google/gemini-3.8-flash", "google/gemini-3.9-flash-image", "google/gemini-2.5-pro",
            "google/gemini-3.1-pro-preview", "google/gemini-3.1-pro-preview-customtools",
            "openai/gpt-5.4-mini", "openai/gpt-5.4-nano", "openai/gpt-5.5", "openai/gpt-5.5-pro", "openai/gpt-5.6-luna", "openai/gpt-5.6-luna-pro",
            "openai/gpt-5.6-terra", "openai/gpt-5.6-sol", "openai/gpt-4o", "openai/gpt-4-32k", "openai/gpt-oss-120b", "openai/gpt-5.7-codex",
            "deepseek/deepseek-v3.2", "deepseek/deepseek-v4-flash", "deepseek/deepseek-v4-pro", "deepseek/deepseek-chat-v5",
        )
        val expected = mapOf(
            ModelTier.CHEAP to listOf(
                "anthropic/claude-haiku-5.5", "google/gemini-3.5-flash-lite", "openai/gpt-5.6-luna", "deepseek/deepseek-v4-flash",
            ),
            ModelTier.SMART to listOf("anthropic/claude-sonnet-5.6", "google/gemini-3.8-flash", "openai/gpt-5.6-terra"),
            ModelTier.BEST to listOf("anthropic/claude-opus-5.6", "google/gemini-2.5-pro", "openai/gpt-5.6-sol"),
        )
        expected.forEach { (tier, order) ->
            var left = everything
            order.forEach { id ->
                assertEquals("$tier", id, pickId(tier, *left.toTypedArray()))
                left = left.filterNot { it.startsWith(id.substringBefore('/')) }
            }
        }
    }

    @Test
    fun miniBeatsNanoOfTheSameVersion() {
        val mini = listed("openai/gpt-5.4-mini", price = 0.4)
        val nano = listed("openai/gpt-5.4-nano", price = 0.1)
        assertEquals("openai/gpt-5.4-mini", pick(ModelTier.CHEAP, mini, nano))
        assertEquals("openai/gpt-5.4-mini", pick(ModelTier.CHEAP, nano, mini))
    }

    @Test
    fun withoutAnyKnownFamilyTheCheapestCapableModelHasToDo() {
        val capable = listed("mistralai/mistral-small", price = 0.2)
        val others = arrayOf(
            listed("qwen/qwen-9", price = 0.5),
            listed("tiny/forgetful", price = 0.01, context = 8_000),
            listed("old/no-schemas", price = 0.02, structured = false),
            listed("qwen/qwen-9:free", price = 0.0),
            listed("openrouter/free", price = 0.0),
            listed("openrouter/auto", price = -1.0),
        )
        ModelTier.entries.forEach { assertEquals("mistralai/mistral-small", pick(it, *others, capable)) }
        assertEquals("better than nothing", "qwen/qwen-9:free", pick(ModelTier.CHEAP, listed("qwen/qwen-9:free", price = 0.0)))
        assertNull(pick(ModelTier.CHEAP, listed("tiny/forgetful", context = 8_000), listed("old/no-schemas", structured = false)))
        assertNull(pick(ModelTier.CHEAP))
    }

    @Test
    fun builtInModelsBelongToTheirTier() {
        val builtIn = ModelTier.entries.map { ModelCatalog.builtIn(it) }.toTypedArray()
        ModelTier.entries.forEach { assertEquals(ModelCatalog.builtIn(it), pickId(it, *builtIn)) }
    }

    @Test
    fun aSettingIsATierOrAModel() {
        ModelTier.entries.forEach { assertEquals(it, ModelTier.of(it.setting)) }
        assertEquals("auto:cheap", ModelTier.CHEAP.setting)
        assertEquals(ModelTier.SMART, ModelTier.of(" Auto:SMART "))
        listOf("", "  ", "auto", "auto:", "auto:genius").forEach { assertEquals(it, ModelTier.CHEAP, ModelTier.of(it)) }
        listOf("google/gemini-3.8-flash", "openrouter/auto", "automatic/model", "דגם").forEach { assertNull(it, ModelTier.of(it)) }
    }
}
