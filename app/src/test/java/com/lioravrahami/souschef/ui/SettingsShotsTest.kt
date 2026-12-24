package com.lioravrahami.souschef.ui

import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.captureRoboImage
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.brain.Hello
import com.lioravrahami.souschef.brain.LineProblem
import com.lioravrahami.souschef.brain.LineState
import com.lioravrahami.souschef.core.chef.ClaudeTaskLink
import com.lioravrahami.souschef.core.chef.LlmException.Kind
import com.lioravrahami.souschef.core.model.Boldness
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.RingRecord
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.data.backup.Added
import com.lioravrahami.souschef.data.backup.BackupState
import com.lioravrahami.souschef.data.backup.BackupTask
import com.lioravrahami.souschef.data.settings.BrainKind
import com.lioravrahami.souschef.data.settings.Choices
import com.lioravrahami.souschef.show
import com.lioravrahami.souschef.timer.TimerCheckItem
import com.lioravrahami.souschef.timer.TimerRisk
import com.lioravrahami.souschef.ui.settings.BrainPage
import com.lioravrahami.souschef.ui.settings.BrainPageView
import com.lioravrahami.souschef.ui.settings.GuidePage
import com.lioravrahami.souschef.ui.settings.PasteHint
import com.lioravrahami.souschef.ui.settings.SettingsActions
import com.lioravrahami.souschef.ui.settings.SettingsPage
import com.lioravrahami.souschef.ui.settings.SettingsState
import com.lioravrahami.souschef.ui.settings.TimerCheckPage
import com.lioravrahami.souschef.ui.settings.TimerCheckState
import com.lioravrahami.souschef.ui.settings.TrashPage
import com.lioravrahami.souschef.ui.settings.TrashState
import com.lioravrahami.souschef.ui.settings.TrashedRecipe
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.lang.reflect.Proxy
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** The settings, looked at and pressed on phones of different size, by day and by night. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class SettingsShotsTest(private val phone: String, private val qualifiers: String) {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    /** Christmas Eve, 19:42; time stands still. */
    private val clock = object : TimerClock {
        val now = LocalDateTime.of(2026, 12, 24, 19, 42).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        override fun wall() = now
        override fun elapsed() = 500_000_000L
        override fun bootCount() = 1
    }
    private val now = clock.now
    private val today = LocalDate.of(2026, 12, 24)
    private val day = 24 * 3_600_000L

    private val done = mutableListOf<String>()

    /** Writes down what was pressed: "answer true". */
    private inline fun <reified T> notes(): T = Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { me, method, args ->
        when (method.name) {
            // Compose compares callbacks.
            "equals" -> me === args[0]
            "hashCode" -> System.identityHashCode(me)
            else -> {
                done += (listOf(method.name) + args.orEmpty()).joinToString(" ")
                null
            }
        }
    } as T

    private var shown by mutableStateOf<(@Composable () -> Unit)?>(null)

    /** The rule takes only one content per test; more than one page can be looked at all the same. */
    private fun show(screen: String = qualifiers, content: @Composable () -> Unit) {
        val first = shown == null
        shown = content
        if (first) {
            RuntimeEnvironment.setQualifiers(screen)
            rule.activityRule.scenario.recreate()
            rule.show { shown?.let { key(it) { it() } } }
        }
        rule.waitForIdle()
    }

    private fun save(name: String) = Shots.save(rule, "settings-$name-$phone")

    private fun saveDialog(name: String) {
        rule.waitForIdle()
        rule.onNode(isDialog()).captureRoboImage("build/shots/settings-$name-$phone.png")
    }

    /** The whole page at once, for the eye only. */
    private fun shootWhole(name: String, height: Int, content: @Composable () -> Unit) {
        assumeTrue(phone != "small")
        show(qualifiers.replace(Regex("h\\d+dp"), "h${height}dp"), content)
        save(name)
    }

    private fun press(text: String) = rule.onNodeWithText(text).performScrollTo().performClick()

    // ---------------------------------------------------------------- the main page

    private val link = ClaudeTaskLink("https://api.anthropic.com/v1/claude_code/routines/trig_1/fire", "sk-ant-oat01-secret")
    private val connected = SettingsState(
        choices = Choices(claude = link, boldness = Boldness.BALANCED),
        line = LineState(lastAnswer = now - day),
        timerRisks = 0,
        trashed = 2,
        lastSaved = now - 9 * day,
    )

    /** Shows the main page; what is chosen there really changes. */
    private fun showMain(state: SettingsState): () -> Choices {
        var choices by mutableStateOf(state.choices)
        val notes = notes<SettingsActions>()
        val actions = object : SettingsActions by notes {
            override fun change(choice: (Choices) -> Choices) { choices = choice(choices) }
        }
        show { SettingsPage(state.copy(choices = choices), {}, actions, today) }
        return { choices }
    }

    @Test
    fun mainPage() {
        val choices = showMain(SettingsState(timerRisks = 2, trashed = 0))
        save("01-main-new")
        press("Connect")
        press("Timer check")
        press("Bold")
        rule.onNodeWithText("250").performScrollTo()
        save("02-main-middle")
        press("250")
        press("Screen stays on")
        press("Read steps aloud")
        press("30")
        press("Save to a file")
        press("Share")
        press("Restore")
        press("Trash")
        save("03-main-end")
        assertEquals(
            Choices(boldness = Boldness.BOLD, cupMl = 250.0, keepScreenOn = false, readAloud = true, alarmMinutes = 30), choices(),
        )
        assertEquals(listOf("openBrain", "openTimerCheck", "saveBackup", "shareBackup", "restoreBackup", "openTrash"), done)
    }

    @Test
    fun mainPageWhole() {
        // As it comes back from the phone's storage.
        val cup = 236.6f.toDouble()
        shootWhole("04-main-whole", 2500) { SettingsPage(connected.copy(choices = connected.choices.copy(cupMl = cup)), {}, notes(), today) }
    }

    @Test
    fun mainPageWantsSomething() {
        val problem = LineProblem(Kind.BAD_KEY, "The \"Sous Chef brain\" task is paused. Switch it on again at claude.ai/code/routines.")
        show { SettingsPage(connected.copy(line = LineState(problem = problem), timerRisks = 1), {}, notes(), today) }
        save("05-main-trouble")
        press("Put it right")
        assertEquals(listOf("openBrain"), done)
    }

    @Test
    fun mainPageHalfWay() {
        show { SettingsPage(SettingsState(guideStep = 3), {}, notes(), today) }
        save("06-main-half-way")
        press("Go on")
        assertEquals(listOf("openBrain"), done)
    }

    @Test
    fun backupAtWork() {
        show { SettingsPage(connected.copy(backup = BackupState.Busy(BackupTask.RESTORE)), {}, notes(), today) }
        rule.onNodeWithText("Reading the file …").performScrollTo()
        rule.onNodeWithText("Save to a file").assertIsNotEnabled()
        save("07-backup-busy")
    }

    @Test
    fun backupResults() {
        val added = Added(recipes = 3, runs = 12, notes = 5, known = 2, trashInUse = true)
        show { SettingsPage(connected.copy(backup = BackupState.Restored(added)), {}, notes(), today) }
        saveDialog("08-restored")
        rule.onNodeWithText("OK").performClick()
        assertEquals(listOf("dismissBackup"), done)
        show {
            SettingsPage(connected.copy(backup = BackupState.Failed(BackupTask.RESTORE, "This file is not a Sous Chef backup.")), {}, notes(), today)
        }
        saveDialog("09-not-restored")
    }

    // ---------------------------------------------------------------- the way to Claude

    private fun showBrain(page: BrainPage) {
        done.clear()
        show { BrainPageView(page, notes(), today) }
    }

    @Test
    fun introduction() {
        showBrain(BrainPage.Intro(null))
        save("10-intro")
        rule.onNodeWithText("Connect").performClick()
        press("Use an OpenRouter key")
        press("No AI, thanks")
        assertEquals(listOf("connect", "useOpenRouter", "switchOff"), done)
        showBrain(BrainPage.Intro(guideStep = 3))
        rule.onNodeWithText("step 3 of 5").assertIsDisplayed()
        save("11-intro-again")
    }

    @Test
    fun guideToTheTask() {
        showBrain(BrainPage.Guide(GuidePage.OPEN))
        save("12-open")
        rule.onNodeWithText("Open the page").performClick()
        rule.onNodeWithContentDescription("Do this later").performClick()
        assertEquals(listOf("openTasks", "later"), done)

        showBrain(BrainPage.Guide(GuidePage.LOOK))
        save("13-look")
        rule.onNodeWithText("Yes, it is").performClick()
        rule.onNodeWithText("No, not yet").performClick()
        assertEquals(listOf("answer true", "answer false"), done)

        showBrain(BrainPage.Guide(GuidePage.WRITE))
        save("14-write")
        rule.onNodeWithText("Copy my text").performClick()
        assertEquals(listOf("copyInstructions"), done)

        showBrain(BrainPage.Guide(GuidePage.WRITE, copied = true))
        save("15-write-copied")
        press("Copy it again")
        rule.onNodeWithText("claude.ai").performClick()
        rule.onNodeWithText("Next").performClick()
        assertEquals(listOf("copyInstructions", "returnToTasks", "next"), done)

        showBrain(BrainPage.Guide(GuidePage.CHOOSE))
        save("16-choose")
        press("Copy this name")
        rule.onNodeWithText("Copied").assertExists()
        assertEquals(listOf("copyRepository"), done)
    }

    @Test
    fun guideToTokenAndAddress() {
        showBrain(BrainPage.Guide(GuidePage.TOKEN_OF_NEW))
        save("17-token-of-new")
        press("The window is gone")
        rule.onNodeWithText("Paste").performClick()
        assertEquals(listOf("tokenIsGone", "paste"), done)

        showBrain(BrainPage.Guide(GuidePage.TOKEN, hint = PasteHint.SOMETHING_ELSE))
        save("18-token-wrong")
        showBrain(BrainPage.Guide(GuidePage.TOKEN, hasAddress = true, hint = PasteHint.OTHER_HALF))
        save("19-token-other-half")

        showBrain(BrainPage.Guide(GuidePage.ADDRESS_OF_NEW, hasToken = true))
        save("20-address-of-new")
        rule.onNodeWithContentDescription("Back").performClick()
        assertEquals(listOf("back"), done)

        showBrain(BrainPage.Guide(GuidePage.TOKEN, hasToken = true))
        press("Paste another one")
        rule.onNodeWithText("Next").performClick()
        assertEquals(listOf("paste", "next"), done)

        // For a task that was made with an older app.
        showBrain(BrainPage.Guide(GuidePage.TOKEN))
        press("Copy my text")
        assertEquals(listOf("copyInstructions"), done)
        showBrain(BrainPage.Guide(GuidePage.ADDRESS, hasToken = true))
        rule.onNodeWithText("Press Save changes.").performScrollTo()
        save("37-address-of-old")

        showBrain(BrainPage.Guide(GuidePage.HELLO, hasToken = true, hasAddress = true))
        save("21-hello")
        rule.onNodeWithText("Say hello").performClick()
        assertEquals(listOf("sayHello"), done)
    }

    @Test
    fun testCall() {
        fun calling(hello: Hello, unread: Int = 0) = BrainPage.Calling(hello, BrainKind.CLAUDE, unread)
        val url = "https://claude.ai/code/session_1"
        showBrain(calling(Hello.Waiting(System.currentTimeMillis() - 2_000)))
        rule.onNodeWithText("Calling Claude").assertIsDisplayed()
        save("22-calling")
        showBrain(calling(Hello.Waiting(System.currentTimeMillis() - 42_000, arrived = true, watchUrl = url)))
        save("23-waiting")
        press("Watch Claude work")
        press("Stop waiting")
        assertEquals(listOf("watch $url", "hangUp"), done)
        showBrain(calling(Hello.Answered("Hello! I'm here, my apron is on, and I'm looking forward to your first comment."), unread = 3))
        save("24-answered")
        rule.onNodeWithText("Great").performClick()
        assertEquals(listOf("great"), done)
    }

    @Test
    fun testCallFails() {
        fun failed(kind: Kind?, message: String, brain: BrainKind = BrainKind.CLAUDE, url: String? = null, hint: PasteHint? = null) =
            BrainPage.Calling(Hello.Failed(LineProblem(kind, message), url), brain, hint = hint)
        showBrain(failed(Kind.BAD_KEY, "The token does not fit this task. Generate a new one at claude.ai/code/routines and paste it in Settings.", hint = PasteHint.EMPTY))
        save("25-bad-token")
        listOf("Open claude.ai", "Paste a new token", "Try again", "Start over").forEach(::press)
        assertEquals(listOf("openTasks", "paste", "sayHello", "startOver"), done)

        val url = "https://claude.ai/code/session_1"
        showBrain(failed(Kind.BUSY, "No answer yet. Look at the run on claude.ai to see what is going on.", url = url))
        save("26-no-answer")
        press("See what Claude did")
        assertEquals(listOf("watch $url"), done)

        showBrain(failed(Kind.NO_ANSWER, "No answer yet. Look at the run on claude.ai to see what is going on.", url = url))
        rule.onNodeWithText("press Save changes", substring = true).assertExists()
        listOf("See what Claude did", "Open claude.ai", "Try again", "Start over").forEach(::press)
        assertEquals(listOf("watch $url", "openTasks", "sayHello", "startOver"), done)

        showBrain(failed(Kind.OFFLINE, "Claude cannot be reached. Are you online?"))
        save("27-offline")
        showBrain(failed(Kind.NO_CREDIT, "There is no credit left on your OpenRouter account. Add some at openrouter.ai.", BrainKind.OPENROUTER))
        press("Add credit")
        assertEquals(listOf("openPage https://openrouter.ai/credits"), done)

        // Whatever happens, there is a title and a way out.
        (Kind.entries + null).forEach { kind ->
            listOf(BrainKind.CLAUDE, BrainKind.OPENROUTER).forEach { brain ->
                showBrain(failed(kind, "What happened, in one sentence.", brain))
                rule.onNodeWithText("What happened, in one sentence.").assertIsDisplayed()
                val way = when {
                    kind == Kind.NOT_CONNECTED && brain == BrainKind.CLAUDE -> "Start over"
                    else -> "Try again"
                }
                press(way)
                assertEquals("$kind, $brain", 1, done.size)
            }
        }
    }

    @Test
    fun claudeIsConnected() {
        showBrain(BrainPage.Connected(lastAnswer = now - day))
        save("28-connected")
        press("Test again")
        press("My Claude tasks")
        press("Disconnect")
        saveDialog("29-disconnect")
        rule.onNodeWithText("Keep it").performClick()
        press("Disconnect")
        rule.onAllNodesWithText("Disconnect").onLast().performClick()
        assertEquals(listOf("sayHello", "openTasks", "disconnect"), done)
        showBrain(BrainPage.Connected(now - 3 * day, LineProblem(Kind.BAD_KEY, "The \"Sous Chef brain\" task no longer exists. Create it again at claude.ai/code/routines.")))
        save("30-connected-trouble")
    }

    @Test
    fun claudeTakesQuestionsButDoesNotAnswer() {
        showBrain(BrainPage.Connected(lastAnswer = null, wasAsked = true))
        rule.onNodeWithText("It has not been asked anything yet", substring = true).assertDoesNotExist()
        save("35-connected-first-question")
        val url = "https://claude.ai/code/session_1"
        showBrain(BrainPage.Connected(lastAnswer = null, LineProblem(Kind.NO_ANSWER, "Claude takes my questions, but its answers do not reach me.", url), wasAsked = true))
        save("36-connected-no-answer")
        press("See what Claude did")
        press("Disconnect")
        assertEquals(listOf("watch $url"), done)
    }

    @Test
    fun otherBrains() {
        showBrain(BrainPage.OpenRouter(keyEnd = null, typedKey = "sk-or-v1-0123", hint = PasteHint.SOMETHING_ELSE))
        save("31-openrouter-no-key")
        press("Smart")
        press("Save")
        press("Paste")
        assertEquals(listOf("choose SMART", "saveKey", "pasteKey"), done)
        showBrain(BrainPage.OpenRouter(keyEnd = "a1b2", model = "auto:best", lastAnswer = now - 2 * 3_600_000))
        save("32-openrouter")
        press("Try it")
        press("Remove the key")
        press("Connect Claude")
        assertEquals(listOf("sayHello", "removeKey", "connect"), done)
        showBrain(BrainPage.Off(guideStep = null))
        save("33-off")
    }

    @Test
    fun openRouterWhole() = shootWhole("34-openrouter-whole", 2100) {
        BrainPageView(BrainPage.OpenRouter(keyEnd = "a1b2", model = "openai/gpt-5.5", lastAnswer = now - day), notes(), today)
    }

    // ---------------------------------------------------------------- the timer check

    private fun items(vararg problems: TimerRisk, noFix: Set<TimerRisk> = emptySet()) =
        TimerRisk.entries.map { TimerCheckItem(it, it !in problems, Intent("fix ${it.name}").takeIf { _ -> it !in noFix }) }

    private val diary = listOf(
        RingRecord("Microwave", now - 20 * 60_000, 180, "alarm"),
        RingRecord("Let the dough rise", now - day - 3_600_000, 420, "alarm", dozing = true),
        RingRecord("Bake", now - day, 3_400, "backup", batterySaver = true, dozing = true),
        RingRecord("להתפיח את הבצק", now - 5 * day, 90, "alarm"),
        RingRecord("Simmer on the lowest flame without a lid", now - 12 * day, 260, "service"),
    )

    private fun showTimers(state: TimerCheckState, screen: String = qualifiers) {
        done.clear()
        show(screen) {
            TimerCheckPage(
                state, clock, onBack = {},
                onFix = { done += "fix ${it.risk}" }, onTest = { done += "test" }, onStop = { done += "stop ${it.label}" }, today = today,
            )
        }
    }

    private fun testAlarm(secondsLeft: Int): KitchenTimer =
        TimerLogic.start("self", "", "self-test", "Timer check", "Test alarm", "", 15, clock).let {
            it.copy(
                endWall = now + secondsLeft * 1000L, endElapsed = clock.elapsed() + secondsLeft * 1000L,
                state = if (secondsLeft <= 0) TimerState.RINGING else TimerState.RUNNING,
            )
        }

    @Test
    fun timersAreFine() {
        showTimers(TimerCheckState(items = items(), diary = diary))
        save("40-timers-fine")
        press("Start the test")
        assertEquals(listOf("test"), done)
        rule.onNodeWithText("The last alarms").performScrollTo()
        rule.onNodeWithText("Bake").performScrollTo()
        save("41-timers-diary")
    }

    @Test
    fun timersAreAtRisk() {
        showTimers(TimerCheckState(items = items(TimerRisk.BATTERY, TimerRisk.VOLUME)))
        save("42-timers-risk")
        rule.onAllNodesWithText("Fix it").onFirst().performScrollTo().performClick()
        assertEquals(listOf("fix BATTERY"), done)
    }

    /** Every risk has words of its own, with and without a page where it can be fixed. */
    @Test
    fun allRisksAtOnce() {
        val all = TimerRisk.entries.toTypedArray()
        shootWhole("43-timers-all-risks", 2600) {
            TimerCheckPage(TimerCheckState(items = items(*all, noFix = setOf(TimerRisk.FULL_SCREEN)), lockedAway = setOf(TimerRisk.BATTERY)), clock, {}, {}, {}, {})
        }
    }

    @Test
    fun selfTest() {
        showTimers(TimerCheckState(items = items(), test = testAlarm(12)))
        rule.onNodeWithText("0:12").assertIsDisplayed()
        save("44-test-running")
        press("Stop the test")
        showTimers(TimerCheckState(items = items(), test = testAlarm(-1)))
        save("45-test-rings")
        press("STOP")
        assertEquals(listOf("stop Test alarm"), done)
        showTimers(TimerCheckState(items = items(), test = testAlarm(-900).copy(state = TimerState.MISSED)))
        rule.onNodeWithText("It rang until it gave up").assertIsDisplayed()
        press("OK")
        assertEquals(listOf("stop Test alarm"), done)
        showTimers(TimerCheckState(items = items(), result = RingRecord("Test alarm", now, 150, "alarm"), diary = diary))
        save("46-test-on-time")
        showTimers(TimerCheckState(items = items(TimerRisk.EXACT_ALARMS), result = RingRecord("Test alarm", now, 21_000, "app")))
        rule.onNodeWithText("Test again").performScrollTo()
        save("47-test-late")
        showTimers(TimerCheckState())
        save("48-timers-looking")
    }

    // ---------------------------------------------------------------- the trash

    private val trash = listOf(
        TrashedRecipe("1", "Shakshuka with too much cumin", now - 3_600_000, 7),
        TrashedRecipe("2", "חלה מתוקה של סבתא", now - 3 * day, 1),
        TrashedRecipe("3", "The slow cooked beef with red wine, mushrooms and small onions that nobody liked", now - 40 * day, 0),
    )

    private fun showTrash(state: TrashState?) {
        done.clear()
        show {
            TrashPage(state, {}, { done += "restore ${it.id}" }, { all -> done += "delete ${all.map { it.id }}" }, today)
        }
    }

    @Test
    fun trash() {
        showTrash(TrashState(trash))
        save("50-trash")
        rule.onAllNodesWithText("Bring it back").onFirst().performClick()
        rule.onAllNodesWithText("Delete for good").onFirst().performScrollTo().performClick()
        rule.onNodeWithText("Keep").performClick()
        assertEquals("asked first", listOf("restore 1"), done)
        rule.onAllNodesWithText("Delete for good").onFirst().performClick()
        saveDialog("51-trash-delete")
        rule.onNodeWithText("Delete").performClick()
        assertEquals(listOf("restore 1", "delete [1]"), done)
        showTrash(TrashState(trash.drop(1), restored = "Shakshuka with too much cumin"))
        save("52-trash-restored")
        showTrash(TrashState(emptyList(), restored = "חלה מתוקה של סבתא"))
        save("53-trash-last-one-back")
        showTrash(TrashState(emptyList()))
        save("54-trash-empty")
    }

    @Test
    fun emptyingTheTrash() {
        shootWhole("55-trash-whole", 1500) {
            TrashPage(TrashState(trash), {}, {}, { all -> done += "delete ${all.map { it.id }}" }, today)
        }
        rule.onNodeWithText("Empty the trash").performClick()
        saveDialog("56-trash-empty-dialog")
        rule.onNodeWithText("Delete").performClick()
        assertEquals(listOf("delete [1, 2, 3]"), done)
    }

    /** Somebody has left the glasses in the living room. */
    @Test
    fun largeText() {
        assumeTrue(phone == "small")
        RuntimeEnvironment.setFontScale(1.3f)
        show { SettingsPage(SettingsState(timerRisks = 2, trashed = 0), {}, notes(), today) }
        save("60-large-main")
        press("Bold")
        press("30")
        save("61-large-alarm")
        showBrain(BrainPage.Intro(null))
        save("62-large-intro")
        showBrain(BrainPage.Guide(GuidePage.TOKEN, hint = PasteHint.SOMETHING_ELSE))
        rule.onNodeWithText("Paste").assertIsDisplayed()
        save("63-large-token")
        showBrain(BrainPage.Guide(GuidePage.WRITE))
        save("64-large-write")
        showBrain(BrainPage.Calling(Hello.Waiting(System.currentTimeMillis() - 42_000, arrived = true), BrainKind.CLAUDE))
        save("65-large-waiting")
        showTimers(TimerCheckState(items = items(TimerRisk.VOLUME), diary = diary))
        save("66-large-timers")
        showTrash(TrashState(trash))
        save("67-large-trash")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun phones() = listOf(
            arrayOf("phone", Shots.PHONE),
            arrayOf("small", Shots.SMALL_PHONE),
            arrayOf("dark", Shots.PHONE_DARK),
        )
    }
}
