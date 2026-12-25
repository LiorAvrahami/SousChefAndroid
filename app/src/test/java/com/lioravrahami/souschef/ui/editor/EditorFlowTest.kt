package com.lioravrahami.souschef.ui.editor

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.patientlyWaitUntil
import com.lioravrahami.souschef.ui.TestTags
import com.lioravrahami.souschef.ui.theme.SousChefTheme
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The real editor with its real database, used the way a cook would: mostly with the Enter key. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.PHONE)
class EditorFlowTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val app get() = AppContainer.from(rule.activity)
    private var saved: String? = null
    private var hasLeft = false

    /** Without the rule, which can do this only once: turning the phone needs it twice. */
    private fun openEditor(recipeId: String? = null) {
        rule.activityRule.scenario.onActivity { activity ->
            activity.setContent {
                SousChefTheme { EditorScreen(app, recipeId, versionId = null, onSaved = { saved = it }, onBack = { hasLeft = true }) }
            }
        }
    }

    private fun waitFor(matcher: SemanticsMatcher) = rule.patientlyWaitUntil { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    /** The recipe is written in the background. Only waiting for idle lets the main thread hear of it. */
    private fun waitForTheEnd(): String {
        rule.patientlyWaitUntil {
            rule.waitForIdle()
            saved != null
        }
        return saved!!
    }

    /** The field with the cursor in it. */
    private fun field(tag: String) = (hasTestTag(tag) and isFocused()).let { waitFor(it); rule.onNode(it) }

    private fun texts(recipeId: String) = runBlocking { app.repository.details(recipeId)!! }.current!!.steps.map {
        if (it is Step.Text) it.text else (it as Step.Wait).run { "$label $seconds" }
    }

    @Test
    fun aRecipeIsWrittenLikeANote() {
        openEditor()
        field(TestTags.EDITOR_NAME).performTextInput("Grandma's bread")
        field(TestTags.EDITOR_NAME).performImeAction()
        field(TestTags.EDITOR_STEP).performTextInput("Mix 2 cups flour with 1 tsp salt")
        // Below the sentence stands what was understood, with spaces that do not break.
        waitFor(hasText("·\u00A02\u00A0cups", substring = true) and hasText("salt", substring = true) and !hasSetTextAction())
        field(TestTags.EDITOR_STEP).performImeAction()
        waitFor(hasTestTag(TestTags.EDITOR_STEP) and isFocused() and hasText("What comes next?"))

        // The phone is turned in the middle of a sentence.
        field(TestTags.EDITOR_STEP).performTextInput("Add 1 cup water")
        rule.activityRule.scenario.recreate()
        openEditor()
        field(TestTags.EDITOR_STEP).assert(hasText("Add 1 cup water")).performTextInput(" and knead")

        // A waiting time, straight from the card.
        rule.onNodeWithContentDescription("Add a waiting time after step 2").performClick()
        waitFor(hasTestTag(TestTags.DIAL))
        rule.onNodeWithTag(TestTags.DIAL).performTouchInput { click(Offset(width * 0.93f, height * 0.5f)) }
        rule.onNodeWithTag(TestTags.DIAL_DONE).performClick()
        field(TestTags.EDITOR_STEP).performTextInput("Let the dough rise")
        waitFor(hasText("15 min"))
        Shots.save(rule, "editor-flow-1-written")
        rule.onNodeWithTag(TestTags.EDITOR_SAVE).performClick()
        assertEquals(listOf("Mix 2[cups] flour with 1[tsp] salt", "Add 1[cup] water and knead", "Let the dough rise 900"), texts(waitForTheEnd()))
    }

    @Test
    fun aStepIsPutInBetweenMovedAndDeleted() {
        val tea = runBlocking {
            app.repository.create("Jasmine tea", listOf(Step.Text("Boil 300[ml] water"), Step.Text("Enjoy it"), Step.Text("Wash the cup")))
        }
        openEditor(tea.id)
        waitFor(hasText("Boil 300 ml water"))
        rule.onNodeWithText("Boil 300 ml water").performClick()
        field(TestTags.EDITOR_STEP).performImeAction()
        waitFor(hasText("What comes next?"))
        field(TestTags.EDITOR_STEP).performTextInput("Smell the leaves")
        waitFor(hasText("Smell the leaves"))
        rule.onNodeWithContentDescription("Move step 2 down").performClick()
        waitFor(hasText("Smell the leaves") and isFocused())
        rule.onNodeWithText("Enjoy it").performClick()
        waitFor(SemanticsMatcher("the tools of step 2") { node -> node.config.any { it.value.toString().contains("Delete step 2") } })
        rule.onNodeWithContentDescription("Delete step 2").performClick()
        waitFor(hasText("Undo"))
        Shots.save(rule, "editor-flow-2-deleted")

        // Back asks before anything is lost.
        Espresso.pressBack()
        waitFor(hasText("Throw away your changes?"))
        rule.onNodeWithText("Keep writing").performClick()
        assertTrue(!hasLeft)
        rule.onNodeWithTag(TestTags.EDITOR_SAVE).performClick()
        waitForTheEnd()
        assertEquals("only words have changed, so nothing was asked", listOf("Boil 300[ml] water", "Smell the leaves", "Wash the cup"), texts(tea.id))
    }

    /** The first app left it to the cook to put brackets, so its recipes have plain numbers. A corrected letter is saved without a question. */
    @Test
    fun aTypoInARecipeOfTheFirstApp() {
        val cake = runBlocking { app.repository.create("Cake", listOf(Step.Text("Beat 2 eggs with 200[g] flour in a bolw"), Step.Text("Bake 20 minutes at 180[°C]"))) }
        openEditor(cake.id)
        waitFor(hasText("Beat 2 eggs with 200 g flour in a bolw"))
        rule.onNodeWithText("Beat 2 eggs with 200 g flour in a bolw").performTextReplacement("Beat 2 eggs with 200 g flour in a bowl")
        rule.onNodeWithTag(TestTags.EDITOR_SAVE).performClick()
        waitForTheEnd()
        assertEquals(listOf("Beat 2 eggs with 200[g] flour in a bowl", "Bake 20 minutes at 180[°C]"), texts(cake.id))
        assertEquals("still the same version", 1, runBlocking { app.repository.details(cake.id)!! }.versions.size)
    }

    @Test
    fun anotherIngredientAnotherVersion() {
        val rice = runBlocking { app.repository.create("Rice", listOf(Step.Text("Add 200[g] rice"), Step.Text("Add 400[g] water"))) }
        openEditor(rice.id)
        waitFor(hasText("Add 200 g rice"))
        rule.onNodeWithText("Add 200 g rice").performTextReplacement("Add 200 g rice and 1 tsp cumin")
        rule.onNodeWithTag(TestTags.EDITOR_SAVE).performClick()
        waitFor(hasText("Replace my recipe"))
        rule.onNodeWithText("Replace my recipe").performClick()
        waitForTheEnd()
        val details = runBlocking { app.repository.details(rice.id)!! }
        assertEquals("With cumin", details.current!!.name)
        assertEquals(listOf(true, false), details.versions.sortedBy { it.createdAt }.map { it.archived })
    }
}
