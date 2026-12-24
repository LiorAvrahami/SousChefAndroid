package com.lioravrahami.souschef.core.chef

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * The connection to the cook's own Claude: a saved Claude Code task with an API trigger
 * (https://code.claude.com/docs/en/routines#add-an-api-trigger). The token can start this one task and nothing else.
 */
@Serializable
data class ClaudeTaskLink(
    /** `https://api.anthropic.com/v1/claude_code/routines/trig_…/fire` */
    val fireUrl: String,
    val token: String,
) {
    override fun toString(): String = "ClaudeTaskLink($fireUrl)"

    companion object {
        /**
         * Finds the URL and the token in whatever the cook pasted (the two values, or the whole curl example
         * from the web page, in any order). [known] supplies the half that was pasted earlier. Null while one of them is missing.
         */
        fun parse(pasted: String, known: ClaudeTaskLink? = null): ClaudeTaskLink? = TODO()
    }
}

/** Where the task leaves its answers: a branch of a public GitHub repository, see `brain/send.mjs`. */
data class AnswerBox(
    val repository: String = "LiorAvrahami/SousChefAndroid",
    val branch: String = "claude/lab",
)

/**
 * Asks the cook's own Claude (Pro/Max plan) by starting the saved task.
 *
 * [ask] posts `{"text": "<request as JSON: id, key, system, user, schema>"}` (at most 65 536 characters) and returns at once.
 * [collect] looks up the newest commit of the answer branch through git's anonymous, uncached
 * `https://github.com/<repo>.git/info/refs?service=git-upload-pack`, then reads
 * `https://raw.githubusercontent.com/<repo>/<commit>/answers/<id>.txt` and decrypts it (AES-256-GCM, base64url of iv(12) + data + tag(16),
 * the errand id as additional data).
 */
class ClaudeTaskMessenger(
    private val link: () -> ClaudeTaskLink?,
    private val box: AnswerBox = AnswerBox(),
) : ChefMessenger {
    override suspend fun ask(errand: Errand, request: LlmRequest): Asked = TODO()

    override suspend fun collect(errand: Errand): JsonObject? = TODO()
}
