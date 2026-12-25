package com.lioravrahami.souschef.ui.editor

import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextInput
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.MainActivity
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.patientlyWaitUntil
import com.lioravrahami.souschef.ui.TestTags
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The whole app: from the empty cookbook to the first recipe in it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.PHONE)
class FirstRecipeTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun waitFor(matcher: SemanticsMatcher) = rule.patientlyWaitUntil { rule.onAllNodes(matcher).fetchSemanticsNodes().isNotEmpty() }

    @Test
    fun theFirstRecipeCanBeCookedAtOnce() {
        waitFor(hasText("Write your first recipe"))
        rule.onNodeWithText("Write your first recipe").performClick()
        val name = hasTestTag(TestTags.EDITOR_NAME) and isFocused()
        waitFor(name)
        rule.onNode(name).performTextInput("Porridge")
        rule.onNode(name).performImeAction()
        val step = hasTestTag(TestTags.EDITOR_STEP) and isFocused()
        waitFor(step)
        rule.onNode(step).performTextInput("Boil 50 g oats in 300 ml milk for 5 min")
        rule.onNodeWithTag(TestTags.EDITOR_SAVE).performClick()
        rule.patientlyWaitUntil { rule.onAllNodes(hasTestTag(TestTags.EDITOR_SAVE)).fetchSemanticsNodes().isEmpty() }

        Espresso.pressBack()
        waitFor(hasTestTag(TestTags.COOK_RECIPE) and hasText("Porridge"))
        rule.onNode(hasTestTag(TestTags.COOK_RECIPE)).performClick()
        waitFor(hasText("Oats", substring = true))
        rule.onNodeWithTag(TestTags.START).assertExists()
    }
}
