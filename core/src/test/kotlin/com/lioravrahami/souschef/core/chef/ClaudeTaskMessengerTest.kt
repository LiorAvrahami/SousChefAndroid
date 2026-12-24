package com.lioravrahami.souschef.core.chef

import com.lioravrahami.souschef.core.chef.Kitchen.cooked
import com.lioravrahami.souschef.core.chef.LlmException.Kind
import com.lioravrahami.souschef.core.chef.LlmJson.text
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class ClaudeTaskMessengerTest {
    private val url = "https://api.anthropic.com/v1/claude_code/routines/trig_01ABCDEFGHJKLMNOPQRSTUVW/fire"
    private val link = ClaudeTaskLink(url, "sk-ant-oat01-abcdefghijklmnop_QRST-uv")

    // Key and answer were made by the real brain/send.mjs (node), so this proves that both sides fit together.
    private val errand = Errand(
        id = "1798129462077-ping02",
        secret = "BwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwcHBwc",
        purpose = ErrandPurpose.TEST,
        sentAt = 1798129462077,
    )
    private val sealed = "AwMDAwMDAwMDAwMDXtzOZilbPyUfYnl-PM4omTqWN0eUQgqntgkakSFSYHoMhx5X69nY_wn_vb9XzDs1yo1RIsCEwg\n"
    private val commit = "a".repeat(40)

    private fun answers(status: Int, body: String = ""): () -> HttpAnswer = { HttpAnswer(status, body) }
    private fun refs(vararg lines: String) = answers(200, "001e# service=git-upload-pack\n00000155" + lines.joinToString("\n", postfix = "\n0000"))
    private val lab = refs("0182306650000000000000000000000000000000 HEAD", "003d0182306650000000000000000000000000000000 refs/heads/claude/lab-old", "003d$commit refs/heads/claude/lab")

    private fun messenger(transport: HttpTransport, link: ClaudeTaskLink? = this.link) = ClaudeTaskMessenger({ link }, transport = transport)

    @Test
    fun startsTheTaskWithTheWholeQuestion() = runTest {
        val transport = ScriptedTransport(
            answers(200, """{"type":"routine_fire","claude_code_session_id":"session_1","claude_code_session_url":"https://claude.ai/code/session_1"}"""),
        )
        val question = SousChef.testQuestion()
        val asked = messenger(transport).ask(errand, question)
        assertNull("the answer comes later", asked.answer)
        assertEquals("https://claude.ai/code/session_1", asked.watchUrl)

        val call = transport.calls.single()
        assertEquals(url, call.url)
        assertEquals("Bearer ${link.token}", call.headers["Authorization"])
        val payload = LlmJson.parse(LlmJson.parse(call.body!!)!!.text("text")!!)!!
        assertEquals(errand.id, payload.text("id"))
        assertEquals(errand.secret, payload.text("key"))
        assertEquals(question.system, payload.text("system"))
        assertEquals(question.user, payload.text("user"))
        assertEquals(question.schema, payload["schema"])
    }

    @Test
    fun tooMuchMaterialIsShortenedButTheRulesStay() = runTest {
        val transport = ScriptedTransport(answers(200, "{}"))
        val question = SousChef.testQuestion().copy(user = "\"quoted\"\n".repeat(12_000))
        messenger(transport).ask(errand, question)
        val text = LlmJson.parse(transport.calls.single().body!!)!!.text("text")!!
        assertTrue("${text.length}", text.length <= 65_536)
        assertEquals(question.system, LlmJson.parse(text)!!.text("system"))
        assertEquals(question.schema, LlmJson.parse(text)!!["schema"])
    }

    @Test
    fun aQuestionAboutARecipeArrivesWhole() = runTest {
        val wordy = Kitchen.bread().cooked("run1", 7.0, "\"dry\"".repeat(3_000)).let { it.copy(recipe = it.recipe.copy(notes = "\"\\\n".repeat(50_000), wishes = "\"".repeat(50_000))) }
        val long = (1..300).fold(wordy) { d, i -> d.cooked("run$i-", 7.0, "\"$i\" ".repeat(200)) }
        val question = SousChef.question(long, Occasion.AFTER_RUN, null, null)
        val transport = ScriptedTransport(answers(200, "{}"))
        messenger(transport).ask(errand, question)
        val text = LlmJson.parse(transport.calls.single().body!!)!!.text("text")!!
        assertTrue("${text.length}", text.length <= 65_536)
        assertEquals("nothing had to be cut off on the way", question.user, LlmJson.parse(text)!!.text("user"))
    }

    @Test
    fun aQuestionWithoutAReceiptIsOnItsWay() = runTest {
        listOf<() -> HttpAnswer>({ throw AnswerLostException(IOException("reset")) }, answers(504), answers(524, "<html>")).forEach { lost ->
            val messenger = messenger(ScriptedTransport(lost, lab, answers(200, sealed)))
            assertEquals("Claude has probably started", Asked(), messenger.ask(errand, SousChef.testQuestion()))
            assertEquals("and then the answer is found", "יותר מים · ½ cup", messenger.collect(errand)!!.text("message"))
        }
    }

    @Test
    fun picksUpAndDecryptsTheAnswer() = runTest {
        val transport = ScriptedTransport(lab, answers(200, sealed))
        val answer = messenger(transport).collect(errand)
        assertEquals("יותר מים · ½ cup", answer!!.text("message"))
        assertEquals("https://raw.githubusercontent.com/LiorAvrahami/SousChefAndroid/$commit/answers/${errand.id}.txt", transport.calls[1].url)
        assertTrue("nothing secret is sent to GitHub", transport.calls.all { it.headers.isEmpty() && it.body == null })
    }

    @Test
    fun waitsPatientlyWithoutRepeatingItself() = runTest {
        val newer = "b".repeat(40)
        val transport = ScriptedTransport(
            refs("$commit refs/heads/main"), // no answer branch at all yet
            lab, answers(404), // somebody else's answer
            lab, // nothing new: no need to look into it again
            refs("$newer refs/heads/claude/lab"), answers(200, sealed),
        )
        val messenger = messenger(transport)
        assertNull(messenger.collect(errand))
        assertNull(messenger.collect(errand))
        assertNull(messenger.collect(errand))
        assertEquals("יותר מים · ½ cup", messenger.collect(errand)!!.text("message"))
    }

    @Test
    fun aCommitThatCannotBeReadYetIsLookedIntoOnceMore() = runTest {
        var time = 0L
        val transport = ScriptedTransport(lab, answers(404), lab, lab, answers(200, sealed))
        val messenger = ClaudeTaskMessenger({ link }, transport = transport, now = { time })
        assertNull(messenger.collect(errand))
        time += 8_000
        assertNull(messenger.collect(errand))
        time += 60_000
        assertEquals("GitHub shows the commit before the file", "יותר מים · ½ cup", messenger.collect(errand)!!.text("message"))
    }

    @Test
    fun aForgedOrDamagedAnswerIsRefused() = runTest {
        suspend fun kind(errand: Errand, body: String) = try {
            messenger(ScriptedTransport(lab, answers(200, body))).collect(errand); null
        } catch (e: LlmException) { e.kind }
        assertEquals(Kind.BAD_REPLY, kind(errand.copy(id = "1798129462077-other1"), sealed))
        assertEquals(Kind.BAD_REPLY, kind(errand, sealed.replaceFirst("XtzO", "XtzP")))
        assertEquals(Kind.BAD_REPLY, kind(errand, "<html>"))
        assertEquals(Kind.BAD_REPLY, kind(errand, ""))
    }

    @Test
    fun problemsAreExplained() = runTest {
        suspend fun problem(answer: () -> HttpAnswer) = try {
            messenger(ScriptedTransport(answer)).ask(errand, SousChef.testQuestion()); null
        } catch (e: LlmException) { e }
        assertEquals(Kind.BAD_KEY, problem(answers(401))!!.kind)
        assertEquals(Kind.BAD_KEY, problem(answers(404))!!.kind)
        assertEquals(Kind.BAD_KEY, problem(answers(400, """{"type":"error","error":{"type":"invalid_request_error","message":"Routine is paused"}}"""))!!.kind)
        assertEquals(Kind.BUSY, problem(answers(429))!!.kind)
        assertEquals(Kind.BUSY, problem(answers(503))!!.kind)
        assertEquals(Kind.OFFLINE, problem(offline())!!.kind)
        listOf(401, 403, 404, 429, 500).forEach { assertFalse("the token must never be shown", link.token in problem(answers(it, link.token))!!.message!!) }
        val none = try { messenger(ScriptedTransport(), link = null).ask(errand, SousChef.testQuestion()); null } catch (e: LlmException) { e.kind }
        assertEquals(Kind.NOT_CONNECTED, none)
    }

    @Test
    fun findsAddressAndTokenInWhateverWasPasted() {
        val example = """
            curl -X POST $url \
              -H "Authorization: Bearer ${link.token}" \
              -H "anthropic-version: 2023-06-01"
        """.trimIndent()
        assertEquals(ClaudeTaskLink.Found(url, link.token), ClaudeTaskLink.find(example))
        assertEquals(ClaudeTaskLink.Found(url, null), ClaudeTaskLink.find("  $url\n"))
        assertEquals(ClaudeTaskLink.Found(url, null), ClaudeTaskLink.find("https://claude.ai/code/routines/trig_01ABCDEFGHJKLMNOPQRSTUVW"))
        assertEquals(ClaudeTaskLink.Found(null, link.token), ClaudeTaskLink.find(link.token))
        assertEquals(ClaudeTaskLink.Found(null, null), ClaudeTaskLink.find("hello"))
        assertFalse("printing a link must not show the token", link.token in link.toString())
    }

    @Test
    fun errandsAreUniqueAndKeepTheirSecret() {
        val a = Errand.create(ErrandPurpose.ORGANIZE, 1798129462077, "r")
        val b = Errand.create(ErrandPurpose.ORGANIZE, 1798129462077, "r")
        assertNotEquals(a.id, b.id)
        assertNotEquals(a.secret, b.secret)
        assertTrue("accepted by brain/send.mjs", Regex("""\d{10,16}-[a-z0-9]{4,24}""").matches(a.id))
        assertEquals(32, java.util.Base64.getUrlDecoder().decode(a.secret).size)
        assertFalse(a.secret in a.toString())
    }

    private fun JsonObject.text(key: String) = with(LlmJson) { this@text.text(key) }
}
