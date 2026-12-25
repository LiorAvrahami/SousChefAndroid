package com.lioravrahami.souschef.ui.workshop

import android.content.Intent
import android.net.Uri
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.MainActivity
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.backup.BackupCodec
import com.lioravrahami.souschef.core.backup.ExistingData
import com.lioravrahami.souschef.core.model.DecidedBy
import com.lioravrahami.souschef.core.model.RecipeDetails
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.core.model.Trial
import com.lioravrahami.souschef.core.model.TrialMode
import com.lioravrahami.souschef.core.model.TrialStatus
import com.lioravrahami.souschef.core.recipe.RecipeText
import com.lioravrahami.souschef.startFileProvider
import com.lioravrahami.souschef.ui.TestTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The workshop in the real app with its real database: decisions are kept, can be taken back, and recipes can be handed on. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.PHONE)
class WorkshopFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val app get() = AppContainer.from(rule.activity)
    private lateinit var id: String

    private fun stored(): RecipeDetails = runBlocking { app.repository.details(id)!! }

    private fun waitUntil(what: () -> Boolean) = rule.waitUntil(30_000, what)

    private fun waitFor(text: String) = waitUntil { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun press(text: String) = rule.onAllNodesWithText(text).onFirst().performClick()

    /** Scrolls until [text] can be seen, then presses it. */
    private fun find(text: String) {
        scrollTo(hasText(text))
        rule.onAllNodesWithText(text).onFirst().performScrollTo().performClick()
    }

    private fun scrollTo(matcher: SemanticsMatcher) = rule.onNode(hasScrollToNodeAction()).performScrollToNode(matcher)

    @Before
    fun aRecipeWithThreeRuns() {
        runBlocking {
            id = app.repository.create(
                "Microwaved Rice",
                listOf(
                    Step.Text("Put 185[g] rice into a bowl"), Step.Text("Add 414[g] water"), Step.Text("Add 3[shakes] of salt"),
                    Step.Text("Put it in the microwave for 15[min]"), Step.Text("Fluff it with a fork"),
                ),
            ).id
            val version = stored().current!!
            val usual = RecipeText.values(version.steps)
            listOf(6.0, 7.0, 7.0).forEachIndexed { i, score ->
                val at = System.currentTimeMillis() - (10 - i) * 24L * 3600 * 1000
                app.repository.saveTrial(
                    Trial(
                        "run$i", id, version.id, usual.toMutableList().also { it[1] = 414.0 + i }, TrialStatus.DONE,
                        if (i == 0) TrialMode.BEST else TrialMode.EXPLORE, at, at, score, notes = "Comment $i",
                    ),
                )
            }
        }
        waitFor("Workshop")
        press("Workshop")
        waitFor("Microwaved Rice")
        rule.onNodeWithTag(TestTags.WORKSHOP_RECIPE).performClick()
        waitFor("Best so far")
    }

    @Test
    fun aDecisionIsKeptAndCanBeTakenBack() {
        waitFor("Next experiment")
        Shots.save(rule, "workshop-flow-1-experiments")
        press("Tweaks")
        waitFor("What experiments may change")
        scrollTo(hasText("Water"))
        Shots.save(rule, "workshop-flow-2-tweaks")
        rule.onNode(hasTestTag(TestTags.TWEAK_SWITCH) and hasContentDescription("Tweak: Water")).performClick()
        waitUntil { stored().knob("water")?.tuning == false }
        assertEquals(DecidedBy.COOK, stored().knob("water")!!.decidedBy)
        waitUntil { stored().brain.next?.let { it.values[1] == 414.0 } == true }

        press("Experiments")
        scrollTo(hasText("Water: stays as it is."))
        find("Undo")
        waitUntil { stored().knob("water")?.tuning == true }
        waitFor("Taken back")
        assertTrue(stored().labNotes.single().undone)
    }

    @Test
    fun howFarExperimentsMayGo() {
        press("Tweaks")
        scrollTo(hasText("Water"))
        rule.onAllNodes(hasContentDescription("Change how far experiments may go")).onFirst().performClick()
        waitFor("At least")
        repeat(3) { rule.onNodeWithContentDescription("At least: more").performClick() }
        press("Save")
        waitUntil { stored().labNotes.isNotEmpty() }
        val limited = stored().brain.knobs.single { it.min != null }
        assertTrue(limited.min!! < limited.max!!)
        assertEquals(DecidedBy.COOK, limited.decidedBy)
    }

    @Test
    fun wishesAndNotesNeedNoSaveButton() {
        press("Tweaks")
        rule.onNodeWithTag(TestTags.WISHES).performTextInput("Never change the salt")
        press("Recipe")
        waitUntil { stored().recipe.wishes == "Never change the salt" }
        press("Tweaks")
        waitFor("Never change the salt")
    }

    @Test
    fun aRecipeIsHandedOnAsTextAndAsAFile() {
        startFileProvider(rule.activity)
        press("Recipe")
        find("As text")
        val text = started().getStringExtra(Intent.EXTRA_TEXT)!!
        assertTrue(text, text.startsWith("Microwaved Rice") && "185 g" in text)

        find("As a file")
        val file = started()
        @Suppress("DEPRECATION")
        val uri = file.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertTrue(file.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals("Microwaved Rice.json", uri.lastPathSegment)
        val content = rule.activity.contentResolver.openInputStream(uri)!!.use { it.readBytes().decodeToString() }
        val plan = BackupCodec.planImport(content, ExistingData())
        assertEquals("Microwaved Rice", plan.recipes.single().name)
        assertEquals(3, plan.trials.size)
    }

    /** What was to be shared, once the chooser has been opened. */
    private fun started(): Intent {
        var chooser: Intent? = null
        waitUntil { shadowOf(rule.activity.application).nextStartedActivity?.also { chooser = it } != null }
        @Suppress("DEPRECATION")
        return chooser!!.getParcelableExtra(Intent.EXTRA_INTENT)!!
    }

    @Test
    fun theTrashAsksOnce() {
        press("Recipe")
        find("Move to trash")
        waitFor("Keep it")
        rule.onAllNodesWithText("Move to trash").onLast().performClick()
        waitFor("New recipe")
        waitUntil { runBlocking { app.repository.summaries.first() }.isEmpty() }
        assertNotNull("only in the trash", stored().recipe.deletedAt)
        assertFalse(rule.onAllNodesWithText("This recipe is no longer here.").fetchSemanticsNodes().isNotEmpty())
    }
}
