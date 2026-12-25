package com.lioravrahami.souschef.ui.settings

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.brain.BrainLine
import com.lioravrahami.souschef.brain.Hello
import com.lioravrahami.souschef.brain.LineProblem
import com.lioravrahami.souschef.brain.LineState
import com.lioravrahami.souschef.core.chef.ClaudeTaskLink
import com.lioravrahami.souschef.core.chef.ModelTier
import com.lioravrahami.souschef.data.settings.AppSettings
import com.lioravrahami.souschef.data.settings.BrainKind
import com.lioravrahami.souschef.data.settings.Choices
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the page about Sous Chef's brain shows. */
internal sealed interface BrainPage {
    /** Nothing connected: what Claude would be good for. [guideStep] is where the guide was left, if it was begun. */
    data class Intro(val guideStep: Int?) : BrainPage

    /** Step by step to the cook's own Claude. */
    data class Guide(
        val page: GuidePage,
        /** The instructions for the task are on the clipboard. */
        val copied: Boolean = false,
        val hasToken: Boolean = false,
        val hasAddress: Boolean = false,
        val hint: PasteHint? = null,
    ) : BrainPage

    /** A test call, going on or just over. */
    data class Calling(
        val hello: Hello,
        val brain: BrainKind,
        /** Recipes that wait to be read, now that somebody can read them. */
        val unread: Int = 0,
        val hint: PasteHint? = null,
    ) : BrainPage

    /** Claude is connected; with a [problem] it needs the cook's help. */
    data class Connected(
        val lastAnswer: Long?,
        val problem: LineProblem? = null,
        val hint: PasteHint? = null,
        /** It has taken a question before, whether or not it has answered. */
        val wasAsked: Boolean = false,
    ) : BrainPage

    data class OpenRouter(
        /** The last characters of the stored key, never more; null when there is none. */
        val keyEnd: String?,
        val typedKey: String = "",
        val hint: PasteHint? = null,
        val model: String = Choices().openRouterModel,
        val lastAnswer: Long? = null,
        val problem: LineProblem? = null,
        val guideStep: Int? = null,
    ) : BrainPage

    /** No AI, by choice. */
    data class Off(val guideStep: Int?) : BrainPage
}

internal class BrainViewModel(
    private val settings: AppSettings,
    private val line: BrainLine,
    /** Runs on, whatever happens to the time of day. */
    private val now: () -> Long = SystemClock::elapsedRealtime,
    private val countUnread: suspend () -> Int,
) : ViewModel() {
    /** What only this page knows. */
    private data class Here(
        val known: ClaudeTaskLink.Found,
        val guide: GuidePage?,
        /** The guide is laid aside for now. */
        val aside: Boolean = false,
        val copied: Boolean = false,
        val hint: PasteHint? = null,
        val typedKey: String = "",
        val unread: Int = 0,
    )

    private val here = MutableStateFlow(whereWeWere())

    val page: StateFlow<BrainPage> = combine(settings.choices, line.state, here, ::describe)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), describe(settings.now, line.state.value, here.value))

    init {
        viewModelScope.launch {
            line.state.filter { it.hello is Hello.Answered }.collect {
                val unread = countUnread()
                here.update { it.copy(unread = unread) }
            }
        }
    }

    private fun whereWeWere(): Here {
        val known = settings.knownOfClaude()
        // An answer has come in since: the guide is finished, whether or not anybody pressed "Great".
        if (known.isComplete && line.state.value.lastAnswer != null) settings.guidePage = null
        return Here(known, settings.guidePage)
    }

    private fun describe(choices: Choices, line: LineState, here: Here): BrainPage {
        // With both halves at hand there is nothing left to guide to.
        val step = here.guide?.step?.takeIf { !here.known.isComplete }
        return when {
            line.hello != Hello.None -> BrainPage.Calling(line.hello, choices.brain, here.unread, here.hint)
            here.guide != null && !here.aside ->
                BrainPage.Guide(here.guide, here.copied, here.known.token != null, here.known.fireUrl != null, here.hint)
            choices.brain == BrainKind.OPENROUTER -> BrainPage.OpenRouter(
                keyEnd = choices.openRouterKey.takeIf { it.isNotBlank() }?.let { if (it.length < 16) "" else it.takeLast(4) },
                typedKey = here.typedKey,
                hint = here.hint,
                model = choices.openRouterModel,
                lastAnswer = line.lastAnswer,
                problem = line.problem,
                guideStep = step,
            )
            choices.brain == BrainKind.OFF -> BrainPage.Off(step)
            choices.claude != null -> BrainPage.Connected(line.lastAnswer, line.problem, here.hint, wasAsked = line.lastQuestion != null)
            else -> BrainPage.Intro(step)
        }
    }

    // ---------------------------------------------------------------- the guide

    /** When the buttons last changed under the cook's finger. */
    private var changedAt = -DOUBLE_TAP_MS

    /** The second half of a double tap was meant for a button that is no longer there: it must not skip a page. */
    private val isDoubleTap: Boolean get() = now() - changedAt < DOUBLE_TAP_MS

    private fun turnTo(page: GuidePage?, hint: PasteHint? = null) {
        settings.guidePage = page
        changedAt = now()
        here.update { it.copy(guide = page, aside = false, hint = hint) }
    }

    /** Begins the guide or goes on with it. A task that was connected before is simply used again. */
    fun connect() {
        if (here.value.known.isComplete) use(BrainKind.CLAUDE)
        else turnTo(here.value.guide ?: GuidePage.OPEN)
    }

    fun later() = here.update { it.copy(aside = true, hint = null) }

    /** One page back. False when there is nothing to go back to on this screen. */
    fun back(): Boolean {
        val now = page.value
        when {
            now is BrainPage.Calling && now.hello !is Hello.Waiting -> line.hangUp()
            now is BrainPage.Guide -> turnTo(now.page.previous)
            else -> return false
        }
        return true
    }

    fun next() {
        if (!isDoubleTap) turnTo(here.value.guide?.next)
    }

    fun answer(taskIsThere: Boolean) {
        if (isDoubleTap) return
        if (!taskIsThere) {
            // Whatever was known about an earlier task is worthless.
            keep(NOTHING_KNOWN)
            here.update { it.copy(copied = false) }
        }
        turnTo(if (taskIsThere) GuidePage.TOKEN else GuidePage.WRITE)
    }

    fun instructionsCopied() {
        changedAt = now()
        here.update { it.copy(copied = true) }
    }

    fun tokenIsGone() = turnTo(GuidePage.TOKEN)

    /** Takes the token, the address or both out of whatever the cook has copied. */
    fun paste(text: String, ownText: String) {
        val found = ClaudeTaskLink.find(text)
        if (found == NOTHING_KNOWN) {
            val hint = when {
                text.isBlank() -> PasteHint.EMPTY
                text.trim() == ownText.trim() -> PasteHint.OWN_TEXT
                else -> PasteHint.SOMETHING_ELSE
            }
            here.update { it.copy(hint = hint) }
            return
        }
        val known = here.value.known.with(found)
        if (!keep(known)) {
            here.update { it.copy(hint = PasteHint.NOT_KEPT) }
            return
        }
        val from = here.value.guide ?: GuidePage.TOKEN
        val wasBroken = line.state.value.run { problem != null || hello is Hello.Failed }
        if (known.isComplete) {
            use(BrainKind.CLAUDE)
            turnTo(GuidePage.HELLO)
            if (wasBroken) sayHello()
        } else {
            line.hangUp()
            val to = from.goOn(known)
            turnTo(to, PasteHint.OTHER_HALF.takeIf { to.step <= from.step })
        }
    }

    /** Stores it encrypted. False when the phone's safe did not take it; then nothing that was known before is lost. */
    private fun keep(known: ClaudeTaskLink.Found): Boolean {
        settings.keepOfClaude(known)
        if (settings.knownOfClaude() != known) return false
        here.update { it.copy(known = known) }
        return true
    }

    fun startOver() {
        disconnect()
        turnTo(GuidePage.OPEN)
    }

    // ---------------------------------------------------------------- the test call

    fun sayHello() {
        changedAt = now()
        here.update { it.copy(hint = null) }
        line.sayHello()
    }

    fun hangUp() {
        if (!isDoubleTap) line.hangUp()
    }

    /** It works. */
    fun great() {
        turnTo(null)
        line.hangUp()
    }

    override fun onCleared() {
        // A call goes on without this page, but an old result must not greet the cook next time.
        if (line.state.value.hello !is Hello.Waiting) line.hangUp()
    }

    // ---------------------------------------------------------------- which AI

    private fun use(brain: BrainKind) {
        settings.change { it.copy(brain = brain) }
        line.startAfresh()
        later()
    }

    fun disconnect() {
        keep(NOTHING_KNOWN)
        line.startAfresh()
        turnTo(null)
    }

    fun useOpenRouter() = use(BrainKind.OPENROUTER)

    fun switchOff() = use(BrainKind.OFF)

    fun type(key: String) = here.update { it.copy(typedKey = key, hint = null) }

    fun pasteKey(text: String) {
        val key = OPENROUTER_KEY.find(text)?.value
        if (key != null) saveKey(key)
        else here.update { it.copy(hint = if (text.isBlank()) PasteHint.EMPTY else PasteHint.SOMETHING_ELSE) }
    }

    fun saveKey(key: String = here.value.typedKey.trim()) {
        settings.change { it.copy(openRouterKey = key) }
        line.startAfresh()
        val kept = settings.now.openRouterKey == key
        here.update { if (kept) it.copy(typedKey = "", hint = null) else it.copy(hint = PasteHint.NOT_KEPT) }
    }

    fun choose(tier: ModelTier) = settings.change { it.copy(openRouterModel = tier.setting) }

    private companion object {
        const val DOUBLE_TAP_MS = 500L
        val OPENROUTER_KEY = Regex("""sk-or-[A-Za-z0-9_-]{16,}""")
    }
}

private val ClaudeTaskLink.Found.isComplete: Boolean get() = fireUrl != null && token != null

/** Connects the cook's own Claude. */
@Composable
fun ClaudeScreen(app: AppContainer, onBack: () -> Unit) {
    val context = LocalContext.current
    val vm: BrainViewModel = viewModel(
        factory = viewModelFactory {
            initializer { BrainViewModel(app.settings, app.brainLine) { withContext(Dispatchers.Default) { app.repository.unread().size } } }
        },
    )
    val page by vm.page.collectAsStateWithLifecycle()
    fun instructions() = context.assets.open("TASK.md").bufferedReader().use { it.readText() }
    val goBack = { if (!vm.back()) onBack() }

    BackHandler(onBack = goBack)
    BrainPageView(
        page = page,
        actions = object : BrainActions {
            override fun back() = goBack()
            override fun connect() = vm.connect()
            override fun later() = vm.later()
            override fun openTasks() {
                val opened = context.openInBrowser(CLAUDE_TASKS_URL)
                if (opened && (page as? BrainPage.Guide)?.page == GuidePage.OPEN) vm.next()
            }

            override fun returnToTasks() {
                if (!context.returnToBrowser()) context.openInBrowser(CLAUDE_TASKS_URL)
            }

            override fun answer(taskIsThere: Boolean) = vm.answer(taskIsThere)
            override fun copyInstructions() {
                context.copyToClipboard("Instructions for Claude", instructions())
                vm.instructionsCopied()
            }

            override fun copyRepository() = context.copyToClipboard("Repository", REPOSITORY)
            override fun next() = vm.next()
            override fun paste() = vm.paste(context.clipboardText(), instructions())
            override fun tokenIsGone() = vm.tokenIsGone()
            override fun startOver() = vm.startOver()
            override fun sayHello() = vm.sayHello()
            override fun watch(url: String) {
                context.open(url)
            }

            override fun hangUp() = vm.hangUp()
            override fun great() = vm.great()
            override fun disconnect() = vm.disconnect()
            override fun useOpenRouter() = vm.useOpenRouter()
            override fun switchOff() = vm.switchOff()
            override fun openPage(url: String) {
                context.openInBrowser(url)
            }

            override fun type(key: String) = vm.type(key)
            override fun pasteKey() = vm.pasteKey(context.clipboardText())
            override fun saveKey() = vm.saveKey()
            override fun removeKey() = vm.saveKey("")
            override fun choose(tier: ModelTier) = vm.choose(tier)
        },
    )
}
