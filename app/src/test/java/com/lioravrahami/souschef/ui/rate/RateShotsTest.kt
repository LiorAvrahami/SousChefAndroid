package com.lioravrahami.souschef.ui.rate

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.show
import com.lioravrahami.souschef.ui.TestTags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The rating page and what comes after it, looked at and pressed on phones of different size, by day and by night. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RateShotsTest(private val phone: String, private val qualifiers: String, private val fontScale: Float) {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val done = mutableListOf<String>()
    private val answers = object : RunFormActions {
        var draft by mutableStateOf(RunDraft(values = List(5) { 1.0 }))
        override fun score(score: Double) { draft = draft.copy(score = score) }
        override fun taste(axisId: String, side: Int) { draft = draft.tasted(axisId, side) }
        override fun comment(text: String) { draft = draft.copy(comment = text) }
        override fun amount(index: Int, up: Boolean) { done += "${if (up) "more" else "less"} $index" }
    }

    private fun show(content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(fontScale)
        rule.activityRule.scenario.recreate()
        rule.show(content)
    }

    private fun rate(form: RunForm = Samples.rice, draft: RunDraft = answers.draft) {
        answers.draft = draft
        show {
            RatingPage(
                form, answers.draft, canSave = answers.draft.score != null, answers,
                onSave = { done += "save" }, onNotNow = { done += "not now" }, onThrowAway = { done += "throw away" },
            )
        }
    }

    private fun result(result: RateResult) = show {
        RateResultPage(result, onUndo = { done += "undo $it" }, onOpenRecipe = { done += "recipe" }, onDone = { done += "done" })
    }

    private fun shoot(name: String) = Shots.save(rule, "rate-$name-$phone")

    private fun scale() = rule.onNodeWithTag(TestTags.RATE_SCORE)

    /** Touches the scale where [score] stands on it. */
    private fun touch(score: Float) = scale().performTouchInput { click(Offset(Ruler(width.toFloat(), height.toFloat()).x(score), centerY)) }

    @Test
    fun aRatingInTenSeconds() {
        rate()
        shoot("1-nothing-chosen")
        rule.onNodeWithText("–").assertIsDisplayed()
        rule.onNodeWithTag(TestTags.RATE_SAVE).assertIsNotEnabled().performClick()
        assertEquals(emptyList<String>(), done)

        scale().assertIsDisplayed()
        touch(5f)
        assertEquals("the middle can be chosen, too", 5.0, answers.draft.score!!, 0.0)
        scale().performTouchInput {
            val ruler = Ruler(width.toFloat(), height.toFloat())
            down(Offset(ruler.x(5f), centerY))
            (1..12).forEach { moveTo(Offset(ruler.x(5f + it * 0.25f), centerY)) }
            up()
        }
        assertEquals("sliding", 8.0, answers.draft.score!!, 0.0)
        rule.onNodeWithText("Very good").assertIsDisplayed()
        shoot("2-scored")
        rule.onNodeWithTag(TestTags.RATE_SAVE).assertIsEnabled().performClick()
        assertEquals(listOf("save"), done)
    }

    @Test
    fun scrollingOverTheScaleDoesNotRate() {
        rate()
        scale().performTouchInput { swipeUp() }
        rule.waitForIdle()
        assertNull(answers.draft.score)
    }

    @Test
    fun theScaleCanBeUsedWithoutSeeingIt() {
        rate()
        scale().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "not rated yet"))
        scale().performSemanticsAction(SemanticsActions.SetProgress) { it(7.4f) }
        assertEquals(7.5, answers.draft.score!!, 0.0)
        scale().assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "7.5, Good"))
    }

    @Test
    fun anythingOff() {
        rate(draft = answers.draft.copy(score = 7.0))
        rule.onNodeWithText("Too dry").performScrollTo().performClick()
        rule.onNodeWithText("A bit too dry").assertIsDisplayed()
        rule.onNodeWithText("Bland").performScrollTo().performClick()
        rule.onNodeWithText("A bit bland").performClick()
        rule.onAllNodesWithText("Just right")[1].performClick()
        assertEquals(mapOf("moisture" to -1.0, "salt" to -2.0, "doneness" to 0.0), answers.draft.axes)
        rule.onNodeWithText("Tell Sous Chef more").performScrollTo()
        shoot("3-taste")
        rule.onNodeWithText("Very bland").performClick()
        assertEquals("tapped away again", mapOf("moisture" to -1.0, "doneness" to 0.0), answers.draft.axes)
    }

    @Test
    fun theRest() {
        rate(draft = answers.draft.copy(score = 7.0))
        rule.onNodeWithTag(TestTags.RATE_COMMENT).performScrollTo()
            .performTextInput("Perfectly fluffy, only the top was a bit dry. Next time I would cover the bowl and use a little less salt.")
        rule.onNodeWithText("I did something differently").performScrollTo()
        shoot("4-comment")
        rule.onNodeWithText("Microwave: 19\u00A0min instead of 17\u00A0min").assertIsDisplayed()
        rule.onNodeWithText("I did something differently").performClick()
        rule.onNodeWithContentDescription("More: Water").performScrollTo()
        shoot("5-amounts")
        rule.onNodeWithContentDescription("More: Water").performClick()
        rule.onNodeWithContentDescription("Less: Microwave").performScrollTo().performClick()
        assertEquals(listOf("more 1", "less 4"), done)
        rule.onNodeWithText("Throw away this cooking").performScrollTo()
        shoot("6-ways-out")
        rule.onNodeWithText("Not now").performClick()
        rule.onNodeWithText("Throw away this cooking").performClick()
        rule.onNodeWithText("Throw away").performClick()
        assertEquals(listOf("not now", "throw away"), done.drop(2))
    }

    @Test
    fun theKeyboardLeavesRoomForTheComment() {
        rate(draft = answers.draft.copy(score = 7.5, comment = "The crust was perfect,\nbut the inside was a bit dense."))
        rule.onNodeWithTag(TestTags.RATE_COMMENT).performScrollTo().performClick()
        openKeyboard(270.dp)
        shoot("k-typing")
        rule.onNodeWithTag(TestTags.RATE_COMMENT).assertIsDisplayed()
        rule.onNodeWithTag(TestTags.RATE_SAVE).assertIsDisplayed().performClick()
        assertEquals(listOf("save"), done)
    }

    /** Robolectric has no keyboard, so its size is reported to the page the way Android does it. */
    private fun openKeyboard(height: Dp) {
        val view = rule.activity.window.decorView
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, with(rule.density) { height.roundToPx() }))
            .setVisible(WindowInsetsCompat.Type.ime(), true)
            .build()
        rule.runOnUiThread {
            WindowCompat.setDecorFitsSystemWindows(rule.activity.window, false)
            ViewCompat.dispatchApplyWindowInsets(view, insets)
        }
        rule.waitForIdle()
    }

    @Test
    fun holdingAButtonGoesOn() {
        rate()
        rule.onNodeWithText("I did something differently").performScrollTo().performClick()
        val more = rule.onNodeWithContentDescription("More: Water").performScrollTo()
        rule.mainClock.autoAdvance = false
        more.performTouchInput { down(center) }
        rule.mainClock.advanceTimeBy(1_000)
        more.performTouchInput { up() }
        rule.mainClock.advanceTimeBy(500)
        rule.mainClock.autoAdvance = true
        rule.waitForIdle()
        val steps = done.size
        assertTrue("$steps steps in a second", steps in 4..8)
        more.performClick()
        assertEquals("the next tap is one step again", steps + 1, done.size)
    }

    @Test
    fun inHebrewWithAScaleOfItsOwn() {
        val comment = "יצא מעולה, הקרום פריך. הפנים קצת דחוס, אולי עוד קצת זמן התפחה"
        rate(Samples.challah, answers.draft.copy(score = 9.0, axes = mapOf("sweetness" to 1.0, "salt" to 0.0), comment = comment))
        shoot("7-hebrew")
        rule.onNodeWithText("קצת מתוק מדי").performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("I did something differently").performScrollTo()
        shoot("8-hebrew-comment")
        rule.onNodeWithText("I did something differently").performClick()
        rule.onNodeWithText("Not now").performScrollTo()
        shoot("9-hebrew-amounts")
    }

    @Test
    fun savedAndTheRecipeGotBetter() {
        result(Samples.saved)
        shoot("a-new-best")
        rule.onNodeWithText("New best!").assertIsDisplayed()
        rule.onNodeWithText("Undo").performClick()
        rule.onNodeWithText("Watch").performScrollTo()
        shoot("b-reading")
        rule.onNodeWithText("See all experiments").performScrollTo().performClick()
        rule.onNodeWithText("Done").performClick()
        assertEquals(listOf("undo note", "recipe", "done"), done)
    }

    @Test
    fun savedAndStillThinking() {
        result(Samples.saved.copy(score = 6.0, improvement = null, next = null, chef = ChefNews.Waiting))
        rule.mainClock.autoAdvance = false
        shoot("c-thinking")
        rule.onNodeWithText("Thinking about the next experiment …").assertIsDisplayed()
        rule.onAllNodesWithText("Your recipe stays as it is.").assertCountEquals(0)
    }

    @Test
    fun sousChefHasAnswered() {
        result(Samples.saved.copy(score = 6.0, improvement = null, chef = Samples.answered))
        rule.onNodeWithText("Your recipe stays as it is.").assertIsDisplayed()
        shoot("d-answered")
        rule.onAllNodesWithText("Undo").onFirst().performScrollTo()
        shoot("e-answered-below")
        rule.onAllNodesWithText("Undo").assertCountEquals(1)
        rule.onNodeWithText("Undo").performClick()
        assertEquals(listOf("undo k"), done)
    }

    @Test
    fun withoutSousChef() {
        result(Samples.saved.copy(improvement = Samples.improvement.copy(undone = true), next = Samples.nothingToTry, chef = ChefNews.NotConnected))
        shoot("f-not-connected")
        rule.onNodeWithText("Taken back. Your recipe is what it was before.").assertIsDisplayed()
    }

    @Test
    fun withoutAnAnswer() {
        val why = "I have asked 3 times, but no answer came back. So I have stopped asking. You can ask again on the page of the recipe."
        result(Samples.saved.copy(improvement = null, chef = ChefNews.Unreachable(why, "https://claude.ai/code/session_1")))
        rule.onNodeWithText("See what Claude did").performScrollTo().assertIsDisplayed()
        shoot("h-no-answer")
    }

    @Test
    fun withoutAConnection() {
        val why = "There is no connection right now. Sous Chef will look at your comment as soon as there is one."
        result(Samples.saved.copy(improvement = null, chef = ChefNews.Unreachable(why)))
        rule.onNodeWithText("See all experiments").performScrollTo()
        shoot("g-offline")
    }

    companion object {
        @JvmStatic
        @ParameterizedRobolectricTestRunner.Parameters(name = "{0}")
        fun phones() = listOf(
            arrayOf("phone", Shots.PHONE, 1f),
            arrayOf("small", Shots.SMALL_PHONE, 1f),
            arrayOf("dark", Shots.PHONE_DARK, 1f),
            arrayOf("bigtext", Shots.SMALL_PHONE, 1.3f),
            // The phone's own language is Hebrew.
            arrayOf("hebrew", "iw-ldrtl-" + Shots.PHONE, 1f),
        )
    }
}
