package com.lioravrahami.souschef

import android.os.Bundle
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.espresso.Espresso
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.ui.TestTags
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The whole app on a real system, the way a cook goes through it: writing the first recipe, cooking it with its timers, rating it,
 * the next experiment, the workshop, the settings. Leaves a picture of every page, with everything the system adds to it.
 */
@RunWith(AndroidJUnit4::class)
class WalkThroughTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    private val app get() = TestSupport.app
    private var pictures = 0

    private fun picture(name: String) {
        settle()
        TestSupport.screenshot("walk_%02d_%s".format(++pictures, name))
    }

    /** Also for what Compose does not know about: the database, the keyboard, the bars of the system. */
    private fun settle() {
        rule.waitForIdle()
        Thread.sleep(800)
        rule.waitForIdle()
    }

    private fun isThere(what: SemanticsMatcher) = rule.onAllNodes(what).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(what: SemanticsMatcher) = rule.waitUntil(30_000) { isThere(what) }
    private fun waitFor(text: String) = waitFor(hasText(text, substring = true))

    /** The place among all matches of the one that can be seen. The page behind the current one is prepared already, out of sight. */
    private fun visible(what: SemanticsMatcher): Int? {
        val all = rule.onAllNodes(what)
        return all.fetchSemanticsNodes().indices.firstOrNull { runCatching { all[it].isDisplayed() }.getOrDefault(false) }
    }

    private fun press(what: SemanticsMatcher) {
        waitFor(what)
        rule.waitUntil(30_000) {
            // Not everything can be scrolled, or needs to be.
            if (visible(what) == null) runCatching { rule.onAllNodes(what).onFirst().performScrollTo() }
            visible(what) != null
        }
        rule.onAllNodes(what)[visible(what)!!].performClick()
        rule.waitForIdle()
    }

    private fun press(text: String) = press(hasText(text))
    private fun pressTag(tag: String) = press(hasTestTag(tag))

    /** Where the cursor is. */
    private fun type(tag: String, text: String) {
        val field = hasTestTag(tag) and isFocused()
        waitFor(field)
        rule.onNode(field).performTextInput(text)
        rule.waitForIdle()
    }

    private fun enter(tag: String) = rule.onNode(hasTestTag(tag) and isFocused()).performImeAction()

    /** Shows up in the output of the test run. */
    private fun report(line: String) =
        InstrumentationRegistry.getInstrumentation().sendStatus(0, Bundle().apply { putString("stream", "\n$line\n") })

    @Before
    fun anEmptyKitchen() {
        TestSupport.stopAllTimers()
        runBlocking { app.repository.summaries.first().forEach { app.repository.deleteForever(it.recipe.id) } }
    }

    @After
    fun quietAgain() = TestSupport.stopAllTimers()

    @Test
    fun fromAnEmptyCookbookToTheNextExperiment() {
        waitFor("Nothing on the menu yet")
        picture("empty")

        // Typed the way people type, fractions and all.
        press("Write your first recipe")
        type(TestTags.EDITOR_NAME, "Shakshuka")
        enter(TestTags.EDITOR_NAME)
        type(TestTags.EDITOR_STEP, "Fry 1 onion in 2 tbsp olive oil for 5 min")
        enter(TestTags.EDITOR_STEP)
        type(TestTags.EDITOR_STEP, "Add 400 g tomatoes🍅and 1/2 tsp salt, then let it simmer for 8 seconds")
        enter(TestTags.EDITOR_STEP)
        type(TestTags.EDITOR_STEP, "Break in 4 eggs 🥚 and cook for 6 min")
        picture("writing")
        val saved = System.currentTimeMillis()
        pressTag(TestTags.EDITOR_SAVE)
        waitFor("I know how it tastes")
        report("The page of the new recipe was there after ${System.currentTimeMillis() - saved} ms")
        picture("recipe_is_saved")
        Espresso.pressBack()

        pressTag(TestTags.COOK_RECIPE)
        waitFor("Get this ready")
        picture("get_ready")
        pressTag(TestTags.START)
        cookToTheEnd()

        press("Rate it now")
        waitFor(hasTestTag(TestTags.RATE_SCORE))
        rule.onNode(hasTestTag(TestTags.RATE_SCORE)).performTouchInput { click(Offset(width * 0.72f, centerY)) }
        picture("rating")
        press(hasTestTag(TestTags.RATE_COMMENT))
        type(TestTags.RATE_COMMENT, "Nice 🙂 but a bit bland")
        picture("comment")
        val started = System.currentTimeMillis()
        pressTag(TestTags.RATE_SAVE)
        waitFor("Next experiment")
        report("The next experiment was there ${System.currentTimeMillis() - started} ms after the rating")
        picture("saved")
        press("Done")

        val usual = runBlocking { app.repository.trial(app.repository.summaries.first().single().let { s -> app.repository.details(s.recipe.id)!!.trials.single().id })!! }
        pressTag(TestTags.COOK_EXPERIMENT)
        waitFor("Today's experiment")
        picture("experiment")
        val recipeId = usual.recipeId
        assertNotEquals("something is different", usual.values, runBlocking { app.repository.details(recipeId)!! }.brain.next!!.values)
        Espresso.pressBack()
        tour()
    }

    /** Presses the big button of every page until the meal is ready. */
    private fun cookToTheEnd() {
        waitFor(hasTestTag(TestTags.COOK_NEXT))
        picture("first_page")
        var hasRung = false
        // The onion and the eggs are still on the stove then.
        val isOver = { visible(hasText("Almost there!")) != null }
        repeat(40) {
            if (isOver()) return@repeat
            val short = hasText("0:08", substring = true) and hasTestTag(TestTags.COOK_NEXT)
            if (!hasRung && visible(short) != null) {
                press(short)
                waitFor(hasTestTag(TestTags.COUNTDOWN))
                picture("countdown")
                TestSupport.waitFor(20_000, "the end of the short timer") { app.timers.timers.value.any { it.state == TimerState.RINGING } }
                TestSupport.waitFor(5_000, "its sound") { TestSupport.anAlarmIsSounding() }
                picture("ringing")
                pressTag(TestTags.COOK_NEXT)
                TestSupport.waitFor(5_000, "silence") { !TestSupport.anAlarmIsSounding() }
                hasRung = true
            } else {
                pressTag(TestTags.COOK_NEXT)
            }
            settle() // the page has turned
        }
        assertEquals("the short timer rang", true, hasRung)
        assertEquals("the last page", true, isOver())
        picture("almost_there")
    }

    private fun tour() {
        pressTag(TestTags.TAB_WORKSHOP)
        waitFor(hasTestTag(TestTags.WORKSHOP_RECIPE))
        picture("workshop")
        pressTag(TestTags.WORKSHOP_RECIPE)
        waitFor("Next experiment")
        picture("experiments")
        press("Tweaks")
        waitFor("What experiments may change")
        picture("tweaks")
        press("Recipe")
        picture("recipe")
        Espresso.pressBack()
        press(hasContentDescription("Settings"))
        waitFor("Timer check")
        picture("settings")
        press("Timer check")
        waitFor("Hear it yourself")
        picture("timer_check")
        Espresso.pressBack()
        press("Connect")
        waitFor("Sous Chef's brain")
        picture("brain")
        press(hasText("Connect"))
        waitFor(hasText("Open the page"))
        picture("connect_claude")
    }
}
