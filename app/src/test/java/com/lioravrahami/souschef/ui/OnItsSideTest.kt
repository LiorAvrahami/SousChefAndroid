package com.lioravrahami.souschef.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.MainActivity
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.patientlyWaitUntil
import com.lioravrahami.souschef.ui.home.SampleRecipes
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** The phone leans sideways against the kitchen wall. There is little height, but the one obvious button is always in sight. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.LYING_PHONE)
class OnItsSideTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private fun waitFor(text: String) = rule.patientlyWaitUntil { rule.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }
    private fun picture(name: String) = Shots.save(rule, "side-$name")

    @Test
    fun fromTheListToTheRating() {
        val app = AppContainer.from(rule.activity)
        waitFor("Nothing on the menu yet")
        picture("1-empty")
        runBlocking { SampleRecipes.add(app.repository) }
        waitFor("Nerve-calming jasmine tea")
        picture("2-home")
        rule.onNodeWithText("Nerve-calming jasmine tea").performClick()
        waitFor("Get this ready")
        picture("3-get-ready")
        rule.onNodeWithTag(TestTags.START).assertIsDisplayed().performClick()
        waitFor("Next")
        rule.onNodeWithTag(TestTags.COOK_NEXT).assertIsDisplayed()
        picture("4-cooking")
        rule.onNodeWithTag(TestTags.COOK_OVERVIEW).performClick()
        waitFor("Finish and rate")
        rule.onNodeWithText("Finish and rate").assertIsDisplayed()
        picture("5-overview")
        rule.onNodeWithText("Finish and rate").performClick()
        waitFor("How was it?")
        rule.onNodeWithTag(TestTags.RATE_SAVE).assertIsDisplayed()
        picture("6-rating")
    }
}
