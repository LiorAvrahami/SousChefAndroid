package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.model.ExperimentPlan
import com.lioravrahami.souschef.core.model.Matter
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import java.security.SecureRandom
import java.util.Base64

@Serializable
enum class ErrandPurpose {
    /** Read a recipe and its runs, answer with [Decisions]. */
    ORGANIZE,

    /** Turn pasted text into clean steps. */
    IMPORT,

    /** "Are you there?" */
    TEST,
}

/** How far a question has come. */
@Serializable
enum class ErrandState {
    /** The answer is on its way. */
    OPEN,

    /** No answer for so long that nobody waits for it any more; should it come all the same, it is welcome. Or it could not even leave. */
    OVERDUE,

    /** There was an answer, but it was of no use: damaged, cut off, refused. */
    USELESS,
}

/**
 * A question handed to the AI. The answer may take minutes (Claude runs as a task on the cook's own subscription),
 * so the errand is stored and the answer can be collected later, even after the app was killed.
 */
@Serializable
data class Errand(
    /** `<millis>-<random>`; also the name under which the answer is left. */
    val id: String,
    /** One-time key (32 bytes, base64url) the answer is encrypted with. Never leaves the phone except inside the question. */
    val secret: String,
    val purpose: ErrandPurpose,
    val recipeId: String? = null,
    val occasion: Occasion? = null,
    /** The runs whose comments are part of the question. */
    val trialIds: List<String> = emptyList(),
    val sentAt: Long,
    /** Page where the AI can be watched while it works, if there is one. */
    val watchUrl: String? = null,
    /** What it is about; null when it is not about a recipe. */
    val matter: Matter? = null,
    /** Fingerprints of the steps of the other versions, which are shown along with the recipe. */
    val seen: List<String> = emptyList(),
    /** The next experiment as it was planned then; Sous Chef gives an opinion about it. */
    val draft: ExperimentPlan? = null,
    /** How often this [matter] has been asked about, this time included; 0 when the question could not even leave. */
    val tries: Int = 1,
    val state: ErrandState = ErrandState.OPEN,
    /** What went wrong, in a sentence for the cook. Empty when there is just no answer. */
    val trouble: String = "",
) {
    val isOpen: Boolean get() = state == ErrandState.OPEN

    companion object {
        private val random = SecureRandom()

        fun create(
            purpose: ErrandPurpose,
            now: Long,
            recipeId: String? = null,
            occasion: Occasion? = null,
            trialIds: List<String> = emptyList(),
        ): Errand {
            val letters = "abcdefghijklmnopqrstuvwxyz0123456789"
            val suffix = String(CharArray(10) { letters[random.nextInt(letters.length)] })
            val secret = ByteArray(32).also(random::nextBytes)
            return Errand(
                id = "$now-$suffix",
                secret = Base64.getUrlEncoder().withoutPadding().encodeToString(secret),
                purpose = purpose,
                recipeId = recipeId,
                occasion = occasion,
                trialIds = trialIds,
                sentAt = now,
            )
        }

        /** Without the secret: safe for logs. */
        fun describe(errand: Errand): String = "${errand.purpose} ${errand.id}"
    }

    override fun toString(): String = describe(this)
}

/** What happened when a question was asked. */
data class Asked(
    /** The answer, when the AI replied on the spot; null = [ChefMessenger.collect] it later. */
    val answer: JsonObject? = null,
    val watchUrl: String? = null,
)

/** A way to reach the AI. */
interface ChefMessenger {
    /**
     * Asks the question. Throws [LlmException]; the kinds BAD_REPLY and NO_ANSWER mean that the AI did take it, so it has cost something,
     * and all others that nothing has happened.
     */
    suspend fun ask(errand: Errand, request: LlmRequest): Asked

    /**
     * The answer to an earlier question, or null after a look that found none. Throws [LlmException]: BAD_REPLY when there is one that can
     * never be read, any other kind when it was not possible to look.
     */
    suspend fun collect(errand: Errand): JsonObject?
}

/** An AI behind an ordinary API: answers at once. */
class ApiMessenger(private val llm: LlmClient) : ChefMessenger {
    override suspend fun ask(errand: Errand, request: LlmRequest): Asked = Asked(answer = llm.complete(request))

    override suspend fun collect(errand: Errand): JsonObject? = null
}
