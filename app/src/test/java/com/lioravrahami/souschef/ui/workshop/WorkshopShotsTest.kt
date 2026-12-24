package com.lioravrahami.souschef.ui.workshop

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.units.AmountFormatter
import com.lioravrahami.souschef.show
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.home.Workshop
import com.lioravrahami.souschef.ui.workshop.WorkshopSamples.experiments
import com.lioravrahami.souschef.ui.workshop.WorkshopSamples.riceRecipe
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The workshop, looked at and pressed on phones of different size, by day and by night. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class WorkshopShotsTest(private val phone: String, private val qualifiers: String, private val textSize: Float) {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val done = mutableListOf<String>()
    private val actions = object : RecipeActions {
        override fun openRun(trialId: String) { done += "open $trialId" }
        override fun addRun() { done += "add run" }
        override fun cook(experiment: Boolean) { done += if (experiment) "cook experiment" else "cook" }
        override fun undo(noteId: String) { done += "undo $noteId" }
        override fun thinkAgain() { done += "think" }
        override fun watch(url: String) { done += "watch $url" }
        override fun connectClaude() { done += "connect" }
        override fun hideClaudeOffer() { done += "hide" }
        override fun keepWishes(text: String) { done += "wish $text" }
        override fun allowTweaks(tweak: Tweak, on: Boolean) { done += "${tweak.name} $on" }
        override fun limitTweaks(tweak: Tweak, low: Double, high: Double) { done += "${tweak.name} $low..$high" }
        override fun usualLimits(tweak: Tweak) { done += "${tweak.name} as usual" }
        override fun leaveToChef(tweak: Tweak) { done += "${tweak.name} to chef" }
        override fun ask(low: String, high: String) { done += "ask $low / $high" }
        override fun stopAsking(question: TasteQuestion) { done += "stop asking ${question.id}" }
        override fun edit(versionId: String?) { done += "edit" }
        override fun useVersion(versionId: String) { done += "use $versionId" }
        override fun putAway(versionId: String, away: Boolean) { done += "$versionId away $away" }
        override fun keepNotes(text: String) { done += "note $text" }
        override fun shareText() { done += "share text" }
        override fun shareFile() { done += "share file" }
        override fun moveToTrash() { done += "trash" }
    }

    private fun show(content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(textSize)
        rule.activityRule.scenario.recreate()
        rule.show(content)
    }

    private fun open(state: RecipeState.Ready, tab: String? = null) {
        show { RecipePages(state, AmountFormatter(), actions, onBack = { done += "back" }) }
        if (tab != null) press(tab)
    }

    private fun save(name: String) = Shots.save(rule, "workshop-$name-$phone")

    private fun press(text: String) = rule.onAllNodesWithText(text).onFirst().performClick()

    private fun scrollTo(matcher: SemanticsMatcher) = rule.onNode(hasScrollToNodeAction()).performScrollToNode(matcher)

    /** Scrolls until [text] can be seen, then presses it. */
    private fun find(text: String) {
        scrollTo(hasText(text))
        rule.onAllNodesWithText(text).onFirst().performScrollTo().performClick()
    }

    @Test
    fun list() {
        show {
            Workshop(WorkshopSamples.recipes, setOf("Shakshuka"), onOpen = { done += "open $it" }, onNewRecipe = { done += "new" }, onSettings = { done += "settings" })
        }
        save("1-list")
        find("Microwaved Rice")
        find("New recipe")
        rule.onNodeWithContentDescription("Settings").performClick()
        assertEquals(listOf("open Microwaved Rice", "new", "settings"), done)
    }

    @Test
    fun nothingYet() {
        show { Workshop(emptyList(), emptySet(), onOpen = {}, onNewRecipe = { done += "new" }, onSettings = {}) }
        save("2-empty")
        rule.onNodeWithTag(TestTags.NEW_RECIPE).performClick()
        assertEquals(listOf("new"), done)
    }

    @Test
    fun experiments() {
        open(riceRecipe)
        save("3-experiments")
        // The last column of the chart, well below the mark itself.
        rule.onNodeWithTag(TestTags.SCORE_CHART).performTouchInput { click(Offset(width - 12.dp.toPx(), height * 0.8f)) }
        scrollTo(hasText("Ask Sous Chef to think again"))
        save("4-next")
        find("Cook it")
        find("Ask Sous Chef to think again")
        assertEquals(listOf("open run12", "cook experiment", "think"), done)
        done.clear()

        scrollTo(hasText("You said twice", substring = true))
        save("5-notebook")
        find("Undo")
        find("Just like your recipe today")
        assertEquals(listOf("undo n4", "open run12"), done)
        scrollTo(hasText("Doesn't count: you forgot it in the microwave"))
        save("6-notebook-more")
        scrollTo(hasText("Cooked as “Soaked first”"))
        save("7-notebook-end")
        scrollTo(hasText("but it changes the rice", substring = true))
        save("27-refused-idea")
    }

    @Test
    fun aYearOfRuns() {
        open(riceRecipe.copy(experiments = experiments.copy(runs = WorkshopSamples.manyRuns(60))))
        save("8-year")
        rule.onNodeWithTag(TestTags.SCORE_CHART).performTouchInput { click(Offset(width - (34 * 3 + 17).dp.toPx(), 30f)) }
        assertEquals(listOf("open run57"), done)
    }

    @Test
    fun beforeTheFirstRun() {
        open(riceRecipe.copy(experiments = ExperimentsState(emptyList(), WorkshopSamples.baseline, ChefState(offerClaude = true), emptyList())))
        save("9-no-runs")
        find("Cook it")
        find("I know how it tastes")
        find("Connect Claude")
        find("Not now")
        assertEquals(listOf("cook", "add run", "connect", "hide"), done)
    }

    @Test
    fun afterTheFirstRun() {
        val thinking = Thinking("Sous Chef is reading your comment …", "https://claude.ai/code/session_1")
        open(riceRecipe.copy(experiments = experiments.copy(runs = WorkshopSamples.runs.take(1), next = null, chef = ChefState(true, thinking = thinking))))
        save("10-one-run")
        find("The first run")
        find("Watch")
        assertEquals(listOf("open run1", "watch https://claude.ai/code/session_1"), done)
    }

    /** Claude has started, but its answers do not come back. */
    @Test
    fun anAnswerThatNeverCame() {
        val url = "https://claude.ai/code/session_1"
        val why = "I have asked 3 times, but no answer came back. So I have stopped asking. Ask again with the button above, or look into the settings."
        open(riceRecipe.copy(experiments = experiments.copy(chef = ChefState(true, problem = why, watchUrl = url, needsSettings = true))))
        scrollTo(hasText("Ask Sous Chef to think again"))
        rule.onNodeWithText("Open the settings").performScrollTo()
        save("26-no-answer")
        find("See what Claude did")
        find("Open the settings")
        assertEquals(listOf("watch $url", "connect"), done)
    }

    @Test
    fun twoRunsAndNothingToTry() {
        open(riceRecipe.copy(experiments = experiments.copy(runs = WorkshopSamples.runs.drop(1).take(2), next = WorkshopSamples.nothingToTry)))
        save("11-two-runs")
        find("Choose what may change")
        rule.onNodeWithText("What experiments may change").assertExists()
    }

    @Test
    fun tweaks() {
        open(riceRecipe, "Tweaks")
        save("12-tweaks")
        scrollTo(hasText("300 g"))
        save("13-tweaks-water")
        rule.onNodeWithContentDescription("Tweak: Water").performClick()
        assertEquals(listOf("Water false"), done)
        rule.onNodeWithContentDescription("Tweak: Water").performClick()
        done.clear()
        scrollTo(hasText("18 g"))
        save("14-tweaks-more")
        scrollTo(hasText("You said twice that the salt is perfect."))
        save("15-tweaks-fixed")
        rule.onAllNodesWithText("Let Sous Chef decide").onLast().performClick()
        assertEquals(listOf("Rice to chef"), done)
        done.clear()
        scrollTo(hasText("Ask one more thing"))
        save("24-questions")
        rule.onNodeWithContentDescription("Stop asking: Grains too loose").performClick()
        assertEquals(listOf("stop asking too_sticky"), done)
    }

    @Test
    fun oneMoreQuestion() {
        show { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { QuestionEditor({ low, high -> done += "ask $low / $high" }) } }
        rule.onNodeWithText("Ask me that").assertIsNotEnabled()
        rule.onNodeWithText("e.g. Not sweet enough").performTextInput("Not sour enough")
        rule.onNodeWithText("e.g. Too sweet").performTextInput("Too sour")
        save("25-one-more-question")
        press("Ask me that")
        assertEquals(listOf("ask Not sour enough / Too sour"), done)
    }

    @Test
    fun wishesAreKeptWithoutASaveButton() {
        open(riceRecipe, "Tweaks")
        rule.onNodeWithTag(TestTags.WISHES).performTextInput("Crispy! ")
        press("Recipe") // leaves the page in the middle of a sentence
        rule.waitForIdle()
        assertEquals(listOf("wish Crispy! Less salty if possible. Never change the amount of rice."), done)
    }

    @Test
    fun recipe() {
        open(riceRecipe, "Recipe")
        save("16-recipe")
        press("Cook it")
        press("Edit")
        assertEquals(listOf("cook", "edit"), done)
        done.clear()
        press("As first written")
        save("17-first-written")
        scrollTo(hasText("for 15\u00A0min", substring = true))
        find("Show the steps")
        save("18-versions")
        find("Use this")
        find("Show what was put away")
        find("Bring back")
        find("As text")
        find("As a file")
        save("19-share")
        assertEquals(listOf("use v2", "v3 away false", "share text", "share file"), done)
        done.clear()
        find("Move to trash")
        rule.onNodeWithText("Move to the trash?").assertIsDisplayed()
        assertEquals("it asks first", emptyList<String>(), done)
        rule.onAllNodesWithText("Move to trash").onLast().performClick()
        assertEquals(listOf("trash"), done)
    }

    @Test
    fun hebrew() {
        open(WorkshopSamples.challah, "Recipe")
        save("20-hebrew")
    }

    /** Android would mirror everything: "g 440", and a chart that begins at the oldest run. */
    @Test
    fun aPhoneInHebrew() {
        RuntimeEnvironment.setQualifiers("iw-ldrtl-$qualifiers")
        rule.activityRule.scenario.recreate()
        rule.show { RecipePages(riceRecipe, AmountFormatter(), actions, onBack = {}) }
        save("22-hebrew-phone")
        rule.onNodeWithTag(TestTags.SCORE_CHART).performTouchInput { click(Offset(width - 12.dp.toPx(), height * 0.8f)) }
        assertEquals(listOf("open run12"), done)
        press("Tweaks")
        scrollTo(hasText("300 g"))
        save("23-hebrew-phone-tweaks")
    }

    @Test
    fun range() {
        show {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                RangeEditor(WorkshopSamples.waterTweak, AmountFormatter(), { low, high -> done += "$low..$high" }, { done += "usual" })
            }
        }
        save("21-range")
        rule.onNodeWithContentDescription("At least: more").performClick()
        rule.onNodeWithContentDescription("At most: less").performClick().performClick()
        press("Save")
        press("Back to the usual range")
        assertEquals(listOf("320.0..580.0", "usual"), done)
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun phones() = listOf(
            arrayOf("phone", Shots.PHONE, 1f),
            arrayOf("small", Shots.SMALL_PHONE, 1f),
            arrayOf("dark", Shots.PHONE_DARK, 1f),
            arrayOf("large-text", Shots.SMALL_PHONE, 1.3f),
        )
    }
}
