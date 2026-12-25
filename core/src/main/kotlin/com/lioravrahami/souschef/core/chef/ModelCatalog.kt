package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.LlmJson.text
import com.lioravrahami.souschef.core.chef.LlmJson.texts
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

/** How clever (and how expensive) the AI should be. The cook chooses this rather than a model, because models come and go. */
enum class ModelTier {
    CHEAP, SMART, BEST;

    /** How this choice is stored in the settings: "auto:cheap". */
    val setting: String get() = "auto:" + name.lowercase()

    companion object {
        /** The tier meant by a stored [setting], [CHEAP] if in doubt; null when it is the id of a model instead. */
        fun of(setting: String): ModelTier? {
            val text = setting.trim().lowercase()
            if (text.substringBefore(':') !in setOf("", "auto")) return null
            return entries.find { it.setting == text } ?: CHEAP
        }
    }
}

/** A model on OpenRouter's public list. */
data class LlmModel(
    /** "anthropic/claude-haiku-5.5" */
    val id: String,
    /** "Anthropic: Claude Haiku 5.5" */
    val name: String,
    /** Room for question and answer together, in tokens. */
    val contextLength: Int,
    /** US dollars per million tokens read and written; null when unknown or varying. */
    val inputPrice: Double?,
    val outputPrice: Double?,
    /** Whether it can be bound to a JSON schema. */
    val structuredOutput: Boolean,
    /** The day it will be switched off, if that is already known. */
    val expires: LocalDate? = null,
) {
    /** One number to compare costs by: our questions are roughly three parts reading, one part writing. */
    val price: Double? get() = if (inputPrice == null || outputPrice == null) null else (3 * inputPrice + outputPrice) / 4
}

/** The id of the model chosen for a tier, and when (epoch ms) it was chosen. */
data class Remembered(val id: String, val time: Long)

/** Keeps the chosen models between starts of the app. */
interface ModelMemory {
    fun load(tier: ModelTier): Remembered?
    fun save(tier: ModelTier, remembered: Remembered)
}

/** Finds the right model on OpenRouter's public list. Pure, so that the choice can be tested. */
object ModelCatalog {
    /** Models that vanish sooner than this are not worth starting with. */
    private const val NOTICE_DAYS = 14L

    /** A recipe with all its runs has to fit. */
    private const val ENOUGH_CONTEXT = 32_000

    /** Marks of trial, rate-limited and otherwise special editions. */
    private const val EDITIONS = "free|preview|beta|exp|thinking"
    private val SPECIAL_EDITION = Regex("[-:/](?:$EDITIONS)\\b")

    /** Half the price, but it answers within a day instead of a minute, and only through another interface. */
    private const val BATCH = ":batch"

    /** In order of preference; `#` is the version. */
    private val FAMILIES: Map<ModelTier, List<Family>> = mapOf(
        ModelTier.CHEAP to listOf(
            Family("anthropic/claude-haiku-#"),
            Family("google/gemini-#-flash-lite"),
            Family("openai/gpt-#-(?:mini|nano|luna)"),
            Family("deepseek/deepseek-v#(?:-flash)?"),
        ),
        ModelTier.SMART to listOf(
            Family("anthropic/claude-sonnet-#"),
            Family("google/gemini-#-flash"),
            Family("openai/gpt-#(?:-terra)?"),
        ),
        ModelTier.BEST to listOf(
            Family("anthropic/claude-opus-#"),
            Family("google/gemini-#-pro"),
            Family("openai/gpt-#(?:-sol)?"),
        ),
    )

    /** What to try when the list cannot be read and nothing is remembered: the newest when this was written (December 2026). */
    fun builtIn(tier: ModelTier): String = when (tier) {
        ModelTier.CHEAP -> "anthropic/claude-haiku-5.5"
        ModelTier.SMART -> "anthropic/claude-sonnet-5.6"
        ModelTier.BEST -> "anthropic/claude-opus-5.6"
    }

    /** OpenRouter's own name for whatever is newest: the last resort when a model is gone and the list is no help. */
    fun alias(tier: ModelTier): String = when (tier) {
        ModelTier.CHEAP -> "~anthropic/claude-haiku-latest"
        ModelTier.SMART -> "~anthropic/claude-sonnet-latest"
        ModelTier.BEST -> "~anthropic/claude-opus-latest"
    }

    /** Reads the answer of `GET /api/v1/models`, leaving out what cannot be used in a conversation. Empty when it is not a list. */
    fun parse(body: String): List<LlmModel> =
        (LlmJson.parse(body)?.get("data") as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.let(::model) }

    private fun model(entry: JsonObject): LlmModel? {
        val id = entry.text("id")?.takeUnless { it.isBlank() || it.endsWith(BATCH) } ?: return null
        val pricing = entry["pricing"] as? JsonObject
        return LlmModel(
            id = id,
            name = entry.text("name")?.takeUnless { it.isBlank() } ?: id,
            contextLength = entry.text("context_length")?.toDoubleOrNull()?.toInt() ?: 0,
            inputPrice = pricing?.text("prompt")?.let(::perMillion),
            outputPrice = pricing?.text("completion")?.let(::perMillion),
            structuredOutput = "structured_outputs" in entry.texts("supported_parameters"),
            expires = entry.text("expiration_date")?.let(::date),
        )
    }

    /** Routers that forward to changing models have the price -1. */
    private fun perMillion(perToken: String): Double? =
        perToken.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }?.times(1_000_000)

    private fun date(text: String): LocalDate? = try {
        LocalDate.parse(text.take("YYYY-MM-DD".length))
    } catch (e: DateTimeException) {
        null
    }

    /**
     * The model to use for [tier] from [now] on: the newest of the first family that is on the list, or else the cheapest
     * that can do the job at all. Null when there is none.
     */
    fun pick(models: List<LlmModel>, tier: ModelTier, now: Long = System.currentTimeMillis()): LlmModel? {
        val soon = Instant.ofEpochMilli(now).atZone(ZoneOffset.UTC).toLocalDate().plusDays(NOTICE_DAYS)
        val usable = models.filter { it.structuredOutput && (it.expires == null || it.expires > soon) }
        return FAMILIES.getValue(tier).firstNotNullOfOrNull { it.newest(usable) } ?: cheapest(usable)
    }

    private fun cheapest(models: List<LlmModel>): LlmModel? = models
        .filter { it.contextLength >= ENOUGH_CONTEXT }
        .minWithOrNull(compareBy({ SPECIAL_EDITION.containsMatchIn(it.id) }, { it.price ?: Double.MAX_VALUE }))

    /** Models that differ only in their version, like all Claude Haikus. */
    private class Family(pattern: String) {
        private val regex = Regex(pattern.replace("#", VERSION) + EDITION)

        /** Of the same version the dearer one: mini rather than nano, paid rather than free. */
        fun newest(models: List<LlmModel>): LlmModel? =
            models.filter { rank(it.id) != null }.maxWithOrNull(compareBy({ rank(it.id) }, { it.price }))

        /** Higher is better: ordinary editions before special and dated ones, then 5.10 before 5.9. Null = not one of the family. */
        private fun rank(id: String): Long? {
            val (version, edition) = regex.matchEntire(id)?.destructured ?: return null
            val parts = version.split('.').map { it.toLong() } + listOf(0, 0)
            val number = parts[0] * 1_000_000 + parts[1] * 1_000 + parts[2]
            return if (edition.isEmpty()) number + 1_000_000_000 else number
        }

        private companion object {
            const val VERSION = """(\d{1,3}(?:\.\d{1,3}){0,2})"""
            const val EDITION = """((?:[-:](?:$EDITIONS|\d+))*)"""
        }
    }
}
