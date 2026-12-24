package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.LlmException.Kind
import com.lioravrahami.souschef.core.chef.LlmJson.text
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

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

    /** What was found in a pasted text; either half may be missing. */
    data class Found(val fireUrl: String?, val token: String?) {
        override fun toString(): String = "Found($fireUrl, ${if (token == null) "no token" else "a token"})"
    }

    companion object {
        private val URL = Regex("""https://api\.anthropic\.com/v1/claude_code/routines/(trig_[A-Za-z0-9]+)/fire""")
        private val TASK = Regex("""trig_[A-Za-z0-9]{10,}""")
        private val TOKEN = Regex("""sk-ant-[A-Za-z0-9_-]{16,}""")

        /** Finds the address and the token in whatever was pasted: one of them, both, or the whole example from the web page. */
        fun find(pasted: String): Found {
            val url = URL.find(pasted)?.value
                ?: TASK.find(pasted)?.let { "https://api.anthropic.com/v1/claude_code/routines/${it.value}/fire" }
            return Found(url, TOKEN.find(pasted)?.value)
        }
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
 * The task cannot call the phone back, so it leaves its answer, encrypted with the errand's one-time key, on a branch of a
 * public repository. The newest commit of the branch is looked up the way `git ls-remote` does it: anonymous, never cached,
 * no request limit. The answer is then read from that exact commit.
 */
class ClaudeTaskMessenger(
    private val link: () -> ClaudeTaskLink?,
    private val box: AnswerBox = AnswerBox(),
    private val transport: HttpTransport = OkHttpTransport(),
    private val now: () -> Long = System::currentTimeMillis,
) : ChefMessenger {
    private class Search(val commit: String, val at: Long)

    /** Where an errand's answer was looked for the last time, and in vain. */
    private val searched = HashMap<String, Search>()

    override suspend fun ask(errand: Errand, request: LlmRequest): Asked {
        val link = link() ?: throw LlmException("Connect Claude in the settings first.", Kind.NOT_CONNECTED)
        val headers = mapOf(
            "Authorization" to "Bearer ${link.token}",
            "anthropic-version" to "2023-06-01",
            // Keeps today's behaviour when the interface changes: older versions stay available for a while.
            "anthropic-beta" to "experimental-cc-routine-2026-04-01",
        )
        val body = JsonObject(mapOf("text" to JsonPrimitive(payload(errand, request)))).toString()
        val answer = try {
            send(HttpCall(link.fireUrl, headers, body), "Claude")
        } catch (e: LlmException) {
            // Claude has probably started all the same. Then the answer will come; and if not, it is missed like any other.
            if (e.cause is AnswerLostException) return Asked() else throw e
        }
        if (answer.status in RECEIPT_LOST) return Asked()
        if (answer.status != 200) throw refusal(answer)
        return Asked(watchUrl = LlmJson.parse(answer.body)?.text("claude_code_session_url"))
    }

    /** One JSON object the task can read, kept below the size limit by shortening the material, never the rules. */
    private fun payload(errand: Errand, request: LlmRequest): String {
        fun text(user: String) = JsonObject(
            mapOf(
                "id" to JsonPrimitive(errand.id),
                "key" to JsonPrimitive(errand.secret),
                "system" to JsonPrimitive(request.system),
                "user" to JsonPrimitive(user),
                "schema" to request.schema,
            ),
        ).toString()

        var user = request.user
        var text = text(user)
        while (text.length > MAX_PAYLOAD && user.length > 1000) {
            user = user.take(user.length * 9 / 10)
            text = text(user)
        }
        return text
    }

    private fun refusal(answer: HttpAnswer): LlmException {
        val said = (LlmJson.parse(answer.body)?.get("error") as? JsonObject)?.text("message").orEmpty()
        return when (answer.status) {
            400 -> if (said.contains("paused", ignoreCase = true)) {
                LlmException("The \"Sous Chef brain\" task is paused. Switch it on again at claude.ai/code/routines.", Kind.BAD_KEY)
            } else {
                LlmException("Claude did not accept the question${if (said.isEmpty()) "." else ": $said"}", Kind.BAD_REPLY)
            }
            401 -> LlmException("The token does not fit this task. Generate a new one at claude.ai/code/routines and paste it in Settings.", Kind.BAD_KEY)
            403 -> LlmException("Your Claude account may not start this task. It needs a Pro or Max plan with Claude Code on the web.", Kind.BAD_KEY)
            404 -> LlmException("The \"Sous Chef brain\" task no longer exists. Create it again at claude.ai/code/routines.", Kind.BAD_KEY)
            429 -> LlmException("Claude has been asked a lot in the last hour. Sous Chef will try again later.", Kind.BUSY)
            else -> LlmException("Claude is having trouble right now (${answer.status}). Sous Chef will try again later.", Kind.BUSY)
        }
    }

    override suspend fun collect(errand: Errand): JsonObject? {
        val refs = send(HttpCall("https://github.com/${box.repository}.git/info/refs?service=git-upload-pack", emptyMap()), "GitHub")
        if (refs.status != 200) throw LlmException("GitHub does not answer right now (${refs.status}).", Kind.BUSY)
        val commit = Regex("""([0-9a-f]{40}) refs/heads/${Regex.escape(box.branch)}(?=\s|$)""").find(refs.body)?.groupValues?.get(1) ?: return null
        val last = synchronized(searched) { searched[errand.id] }
        // GitHub may show a commit a moment before its files can be read, so one look is not the last word.
        if (last?.commit == commit && now() - last.at < LOOK_AGAIN_MS) return null
        val file = send(HttpCall("https://raw.githubusercontent.com/${box.repository}/$commit/answers/${errand.id}.txt", emptyMap()), "GitHub")
        return when (file.status) {
            200 -> open(errand, file.body)
            404 -> null.also { synchronized(searched) { searched[errand.id] = Search(commit, now()) } }
            else -> throw LlmException("GitHub does not answer right now (${file.status}).", Kind.BUSY)
        }
    }

    /** Decrypts what `brain/send.mjs` has sealed: base64url of iv (12) + data + tag (16), AES-256-GCM, bound to the errand's id. */
    private fun open(errand: Errand, sealed: String): JsonObject {
        val text = try {
            val decoder = Base64.getUrlDecoder()
            val bytes = decoder.decode(sealed.trim())
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(decoder.decode(errand.secret), "AES"), GCMParameterSpec(128, bytes, 0, 12))
            cipher.updateAAD(errand.id.toByteArray())
            String(cipher.doFinal(bytes, 12, bytes.size - 12))
        } catch (e: GeneralSecurityException) {
            throw LlmException("An answer arrived that does not belong to this question.", Kind.BAD_REPLY, e)
        } catch (e: IllegalArgumentException) {
            throw LlmException("An answer arrived damaged.", Kind.BAD_REPLY, e)
        }
        return LlmJson.parse(text) ?: throw LlmException("Sous Chef's answer could not be read.", Kind.BAD_REPLY)
    }

    private suspend fun send(call: HttpCall, whom: String): HttpAnswer = try {
        transport.send(call)
    } catch (e: IOException) {
        throw LlmException("$whom cannot be reached. Are you online?", Kind.OFFLINE, e)
    }

    private companion object {
        /** Something in between has got tired of waiting for Claude. The question had been passed on by then, so it counts as asked. */
        val RECEIPT_LOST = setOf(504, 524)

        /** The limit is 65 536 characters. */
        const val MAX_PAYLOAD = 65_000
        const val LOOK_AGAIN_MS = 60_000L
    }
}
