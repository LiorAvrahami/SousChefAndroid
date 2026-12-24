package com.lioravrahami.souschef.ui.settings

import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.brain.BrainLine
import com.lioravrahami.souschef.brain.Hello
import com.lioravrahami.souschef.brain.LineProblem
import com.lioravrahami.souschef.core.chef.ClaudeTaskLink
import com.lioravrahami.souschef.core.chef.LlmException
import com.lioravrahami.souschef.core.chef.LlmException.Kind
import com.lioravrahami.souschef.core.chef.ModelTier
import com.lioravrahami.souschef.data.settings.AppSettings
import com.lioravrahami.souschef.data.settings.BrainKind
import com.lioravrahami.souschef.data.settings.FakeKeystore
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The way to the cook's own Claude, with everything that can go wrong on it. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class BrainViewModelTest {
    @get:Rule
    val keystore = FakeKeystore()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val address = "https://api.anthropic.com/v1/claude_code/routines/trig_01ABCDEFGHJKLMNOPQRSTUVW/fire"
    private val token = "sk-ant-oat01-abcdefghijklmnop_QRST-uv"
    private val key = "sk-or-v1-0123456789abcdef0123456789abcdef"
    private val ownText = "You are the brain of Sous Chef."

    private lateinit var settings: AppSettings
    private lateinit var line: BrainLine
    private var answer = CompletableDeferred<String>()
    private val scope = CoroutineScope(Dispatchers.Unconfined)

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        startApp()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    /** How often the questions to the AI of before were forgotten. */
    private var newLines = 0

    /** What Android does when it needs the memory while the cook is on claude.ai. */
    private fun startApp() {
        settings = AppSettings(context)
        line = BrainLine(settings, scope, onNewLine = { newLines++ }) { onAsked ->
            onAsked("https://claude.ai/code/session_1")
            answer.await()
        }
    }

    private var time = 0L

    /** A cook who takes a second for every press. */
    private fun open(unread: Int = 0) =
        BrainViewModel(settings, line, now = { time += 1_000; time }) { unread }.also { vm -> scope.launch { vm.page.collect {} } }

    private val BrainViewModel.guide get() = page.value as BrainPage.Guide

    @Test
    fun fromNothingToAnAnswer() {
        val vm = open(unread = 3)
        assertEquals(BrainPage.Intro(guideStep = null), vm.page.value)
        vm.connect()
        assertEquals(GuidePage.OPEN, vm.guide.page)
        vm.next()
        assertEquals(GuidePage.LOOK, vm.guide.page)
        vm.answer(taskIsThere = false)
        assertEquals(BrainPage.Guide(GuidePage.WRITE), vm.page.value)
        vm.instructionsCopied()
        assertTrue(vm.guide.copied)
        vm.next()
        vm.next()
        assertEquals(GuidePage.TOKEN_OF_NEW, vm.guide.page)

        vm.paste("  $token\n", ownText)
        assertEquals(BrainPage.Guide(GuidePage.ADDRESS_OF_NEW, copied = true, hasToken = true), vm.page.value)
        assertNull("not connected yet", settings.now.claude)
        vm.paste(address, ownText)
        assertEquals(GuidePage.HELLO, vm.guide.page)
        assertEquals(ClaudeTaskLink(address, token), settings.now.claude)

        vm.sayHello()
        assertTrue((vm.page.value as BrainPage.Calling).hello is Hello.Waiting)
        answer.complete("Hello, cook!")
        assertEquals(BrainPage.Calling(Hello.Answered("Hello, cook!"), BrainKind.CLAUDE, unread = 3), vm.page.value)
        vm.great()
        assertEquals(BrainPage.Connected(lastAnswer = line.state.value.lastAnswer), vm.page.value)
        assertNull("the guide is done", settings.guidePage)
    }

    @Test
    fun theAppMayBeClosedAnyTime() {
        open().run {
            connect()
            next()
            answer(taskIsThere = true)
            paste(token, ownText)
        }
        startApp()
        val vm = open()
        assertEquals("the token is still there", BrainPage.Guide(GuidePage.ADDRESS, hasToken = true), vm.page.value)
        vm.paste(address, ownText)
        startApp()
        assertEquals(GuidePage.HELLO, open().guide.page)
    }

    @Test
    fun aDoubleTapSkipsNothing() {
        val vm = BrainViewModel(settings, line, now = { time }) { 0 }.also { vm -> scope.launch { vm.page.collect {} } }
        fun GuidePage.isShownAfterPressingTwice(press: () -> Unit) {
            time += 5_000
            press()
            time += 150
            press()
            assertEquals(this, vm.guide.page)
        }
        vm.connect()
        GuidePage.LOOK.isShownAfterPressingTwice { if (vm.guide.page == GuidePage.OPEN) vm.next() else vm.answer(taskIsThere = false) }
        GuidePage.WRITE.isShownAfterPressingTwice { vm.answer(taskIsThere = false) }
        GuidePage.WRITE.isShownAfterPressingTwice { if (vm.guide.copied) vm.next() else vm.instructionsCopied() }
        GuidePage.CHOOSE.isShownAfterPressingTwice { vm.next() }
        time += 5_000
        vm.sayHello()
        vm.hangUp()
        assertTrue("not hung up by the finger that has just called", (vm.page.value as BrainPage.Calling).hello is Hello.Waiting)
        time += 5_000
        vm.hangUp()
        assertEquals(GuidePage.CHOOSE, vm.guide.page)
    }

    @Test
    fun theWholeExampleFromTheWebPageIsEnough() {
        val vm = open()
        vm.connect()
        vm.next()
        vm.answer(taskIsThere = true)
        vm.paste("curl -X POST $address \\\n  -H \"Authorization: Bearer $token\"", ownText)
        assertEquals(GuidePage.HELLO, vm.guide.page)
    }

    @Test
    fun aWrongPasteIsExplained() {
        val vm = open()
        vm.connect()
        vm.next()
        vm.answer(taskIsThere = true)
        vm.paste("", ownText)
        assertEquals(PasteHint.EMPTY, vm.guide.hint)
        vm.paste(ownText, ownText)
        assertEquals(PasteHint.OWN_TEXT, vm.guide.hint)
        vm.paste("https://example.org/pancakes", ownText)
        assertEquals(PasteHint.SOMETHING_ELSE, vm.guide.hint)
        vm.paste(address, ownText)
        assertEquals("the other half is welcome too", BrainPage.Guide(GuidePage.TOKEN, hasAddress = true, hint = PasteHint.OTHER_HALF), vm.page.value)
        FakeKeystore.broken = true
        vm.paste(token, ownText)
        assertEquals(PasteHint.NOT_KEPT, vm.guide.hint)
        assertNull(settings.now.claude)
        FakeKeystore.broken = false
        vm.paste(token, ownText)
        assertEquals(GuidePage.HELLO, vm.guide.page)
    }

    @Test
    fun theGuideCanBeLaidAsideAndLeftBackwards() {
        val vm = open()
        vm.connect()
        vm.next()
        vm.answer(taskIsThere = true)
        vm.later()
        assertEquals(BrainPage.Intro(guideStep = 3), vm.page.value)
        assertFalse("nothing to go back to: leave", vm.back())
        vm.connect()
        assertEquals(GuidePage.TOKEN, vm.guide.page)
        assertTrue(vm.back())
        assertEquals(GuidePage.LOOK, vm.guide.page)
        assertTrue(vm.back())
        assertTrue(vm.back())
        assertEquals("as if never begun", BrainPage.Intro(guideStep = null), vm.page.value)
        assertNull(settings.guidePage)
    }

    @Test
    fun aWithdrawnTokenIsReplacedInOneGo() {
        settings.keepOfClaude(ClaudeTaskLink.Found(address, token))
        val vm = open()
        vm.sayHello()
        answer.completeExceptionally(LlmException("The token does not fit this task.", Kind.BAD_KEY))
        assertTrue((vm.page.value as BrainPage.Calling).hello is Hello.Failed)
        vm.paste("what is this", ownText)
        assertEquals("the failure page says it too", PasteHint.SOMETHING_ELSE, (vm.page.value as BrainPage.Calling).hint)

        answer = CompletableDeferred()
        val fresh = "sk-ant-oat01-brandnew_brandnew_brandnew"
        vm.paste(fresh, ownText)
        assertEquals(ClaudeTaskLink(address, fresh), settings.now.claude)
        assertTrue("tried at once", (vm.page.value as BrainPage.Calling).hello is Hello.Waiting)
        answer.complete("Here I am")
        vm.great()
        assertTrue(vm.page.value is BrainPage.Connected)
    }

    @Test
    fun aProblemOfYesterdayIsShownToday() {
        settings.keepOfClaude(ClaudeTaskLink.Found(address, token))
        val problem = LineProblem(Kind.BAD_KEY, "The task is paused.")
        line.sayHello()
        answer.completeExceptionally(LlmException(problem.message, problem.kind!!))
        startApp()
        assertEquals(BrainPage.Connected(lastAnswer = null, problem = problem), open().page.value)
    }

    @Test
    fun aCallGoesOnWithoutThePage() {
        settings.keepOfClaude(ClaudeTaskLink.Found(address, token))
        val store = ViewModelStore()
        store.put("first visit", open())
        line.sayHello()
        store.clear()
        assertTrue("still waiting", line.state.value.hello is Hello.Waiting)
        answer.complete("Hello, cook!")
        val vm = open()
        assertEquals("the answer has waited for the cook", Hello.Answered("Hello, cook!"), (vm.page.value as BrainPage.Calling).hello)
        store.put("second visit", vm)
        store.clear()
        assertTrue("but it greets only once", open().page.value is BrainPage.Connected)
    }

    @Test
    fun disconnectingForgetsEverything() {
        settings.keepOfClaude(ClaudeTaskLink.Found(address, token))
        val vm = open()
        vm.disconnect()
        assertEquals(BrainPage.Intro(guideStep = null), vm.page.value)
        assertEquals(NOTHING_KNOWN, AppSettings(context).knownOfClaude())
    }

    @Test
    fun openRouterKeepsWorkingUntilClaudeIsReady() {
        val vm = open()
        vm.useOpenRouter()
        vm.pasteKey("my shopping list")
        assertEquals(PasteHint.SOMETHING_ELSE, (vm.page.value as BrainPage.OpenRouter).hint)
        vm.pasteKey("Key: $key ")
        assertEquals(key, settings.now.openRouterKey)
        assertEquals("never the whole key", "cdef", (vm.page.value as BrainPage.OpenRouter).keyEnd)
        vm.choose(ModelTier.SMART)
        assertEquals("auto:smart", settings.now.openRouterModel)

        vm.connect()
        vm.next()
        vm.answer(taskIsThere = true)
        vm.paste(token, ownText)
        assertEquals("half a link must not switch off what works", BrainKind.OPENROUTER, settings.now.brain)
        vm.paste(address, ownText)
        assertEquals(BrainKind.CLAUDE, settings.now.brain)

        vm.useOpenRouter()
        vm.connect()
        assertEquals("both stay stored: going back takes one press", BrainPage.Connected(lastAnswer = null), vm.page.value)
        vm.switchOff()
        assertEquals(BrainKind.OFF, settings.now.brain)
        assertTrue(vm.page.value is BrainPage.Off)
    }

    @Test
    fun nobodyWaitsForTheAiOfBefore() {
        settings.keepOfClaude(ClaudeTaskLink.Found(address, token))
        val vm = open()
        fun changes(change: () -> Unit): Boolean = newLines.let { before -> change(); newLines > before }
        assertTrue("another token", changes { vm.paste("sk-ant-oat01-brandnew_brandnew_brandnew", ownText) })
        assertTrue("another AI", changes { vm.useOpenRouter() })
        assertTrue("another key", changes { vm.pasteKey(key) })
        assertTrue("none at all", changes { vm.switchOff() })
        vm.connect()
        assertTrue(changes { vm.disconnect() })
    }

    @Test
    fun aTypedKeyIsKeptUntilItIsStored() {
        val vm = open()
        vm.useOpenRouter()
        vm.type(" $key")
        FakeKeystore.broken = true
        vm.saveKey()
        val page = vm.page.value as BrainPage.OpenRouter
        assertEquals(PasteHint.NOT_KEPT, page.hint)
        assertEquals("not lost", " $key", page.typedKey)
        FakeKeystore.broken = false
        vm.saveKey()
        assertEquals("", (vm.page.value as BrainPage.OpenRouter).typedKey)
        assertEquals(key, settings.now.openRouterKey)
    }
}
