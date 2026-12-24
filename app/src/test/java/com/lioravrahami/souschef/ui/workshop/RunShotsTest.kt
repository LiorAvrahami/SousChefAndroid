package com.lioravrahami.souschef.ui.workshop

import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureScreenRoboImage
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.show
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.rate.RunDraft
import com.lioravrahami.souschef.ui.rate.RunFormActions
import com.lioravrahami.souschef.ui.rate.Samples
import com.lioravrahami.souschef.ui.rate.ScoreMark
import com.lioravrahami.souschef.ui.rate.ScoreMarks
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The page of a single run, looked at and pressed on phones of different size, by day and by night. */
@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class RunShotsTest(private val phone: String, private val qualifiers: String, private val fontScale: Float) {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val done = mutableListOf<String>()
    private val threeWeeksAgo = LocalDate.now().minusDays(22).atTime(19, 30).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
    private val stored = RunDraft(
        score = 8.5,
        axes = mapOf("doneness" to 0.0),
        comment = "Perfectly fluffy, only the top was a bit dry.",
        values = List(5) { 1.0 },
        cookedAt = threeWeeksAgo,
    )
    private val run = RunState.Ready(
        form = Samples.rice.copy(
            marks = ScoreMarks(ScoreMark("best so far", 9.0), ScoreMark("the time before", 7.0)),
            readAxes = mapOf("moisture" to -1.0),
            amounts = Samples.riceRows.map { it.copy(insteadOf = null, timed = false) },
        ),
        stored = stored,
        isNew = false,
        why = "The rice was a bit dry last time, so let's see what more water and more time do.",
        doubt = "",
        place = RunPlace.CouldBeRecipe(null),
        amounts = null,
    )

    private var draft by mutableStateOf(stored)
    private val answers = object : RunFormActions {
        override fun score(score: Double) { draft = draft.copy(score = score) }
        override fun taste(axisId: String, side: Int) { draft = draft.tasted(axisId, side) }
        override fun comment(text: String) { draft = draft.copy(comment = text) }
        override fun amount(index: Int, up: Boolean) { done += "amount $index" }
    }
    private val actions = object : RunActions {
        override fun cookedOn(day: Long) { done += "day" }
        override fun counts(on: Boolean) { draft = draft.copy(counts = on) }
        override fun makeRecipe() { done += "recipe" }
        override fun undo(noteId: String) { done += "undo $noteId" }
        override fun save() { done += "save" }
        override fun delete() { done += "delete" }
        override fun leave() { done += "leave" }
    }

    private fun show(content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers(qualifiers)
        RuntimeEnvironment.setFontScale(fontScale)
        rule.activityRule.scenario.recreate()
        rule.show(content)
    }

    private fun page(run: RunState.Ready = this.run) = show { RunPage(run, draft, canSave = draft.score != null, answers, actions) }

    private fun shoot(name: String) = Shots.save(rule, "run-$name-$phone")

    @Test
    fun aPastExperiment() {
        page()
        shoot("1-top")
        rule.onAllNodesWithTag(TestTags.RATE_SAVE).assertCountEquals(0)
        rule.onNodeWithText("Tell Sous Chef more").performScrollTo()
        shoot("2-taste")
        rule.onNodeWithText("Delete this run").performScrollTo()
        shoot("3-bottom")
        rule.onNodeWithText("Make this my recipe").performScrollTo().performClick()
        rule.onNodeWithText("This run counts").performScrollTo().performClick()
        assertEquals(false, draft.counts)
        rule.onNodeWithTag(TestTags.RATE_SAVE).assertIsDisplayed()
        shoot("4-changed")
        rule.onNodeWithTag(TestTags.RATE_SAVE).performClick()
        assertEquals(listOf("recipe", "save"), done)
    }

    @Test
    fun theRunThatIsTheRecipe() {
        draft = stored.copy(counts = false)
        val form = run.form.copy(changes = emptyList())
        page(run.copy(form = form, stored = draft, place = RunPlace.IsRecipe("note"), doubt = "You forgot it in the microwave."))
        shoot("5-is-recipe-top")
        rule.onNodeWithText("Delete this run").performScrollTo()
        shoot("6-is-recipe")
        rule.onNodeWithText("Undo").performScrollTo().performClick()
        assertEquals(listOf("undo note"), done)
    }

    @Test
    fun anEarlierCooking() {
        draft = RunDraft(values = List(5) { 1.0 }, cookedAt = System.currentTimeMillis())
        val form = run.form.copy(
            isExperiment = false, changes = emptyList(), readAxes = emptyMap(),
            marks = ScoreMarks(ScoreMark("best so far", 8.5), ScoreMark("last time", 6.5)),
        )
        page(run.copy(stored = draft, isNew = true, form = form, place = RunPlace.IsRecipe(null)))
        shoot("7-memory")
        rule.onNodeWithTag(TestTags.RATE_SAVE).assertIsNotEnabled()
        rule.onAllNodesWithText("Delete this run").assertCountEquals(0)
        rule.onNodeWithText("Cooked today").performClick()
        rule.waitForIdle()
        shootDialog("8-date")
        rule.onNodeWithText("That day").performClick()
        assertEquals(listOf("day"), done)
    }

    /** Dialogs live in a window of their own. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun shootDialog(name: String) = captureScreenRoboImage("build/shots/run-$name-$phone.png")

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
