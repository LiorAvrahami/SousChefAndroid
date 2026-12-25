package com.lioravrahami.souschef.ui

import android.app.Activity
import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.Shots
import com.lioravrahami.souschef.core.backup.ImportPlan
import com.lioravrahami.souschef.core.chef.ClaudeTaskLink
import com.lioravrahami.souschef.core.model.Recipe
import com.lioravrahami.souschef.core.model.RecipeVersion
import com.lioravrahami.souschef.core.model.Step
import com.lioravrahami.souschef.data.settings.FakeKeystore
import com.lioravrahami.souschef.patientlyWaitUntil
import com.lioravrahami.souschef.show
import com.lioravrahami.souschef.ui.settings.ClaudeScreen
import com.lioravrahami.souschef.ui.settings.SettingsScreen
import com.lioravrahami.souschef.ui.settings.TimerCheckScreen
import com.lioravrahami.souschef.ui.settings.TrashScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.io.File

/** The real screens with the real app behind them. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [35], qualifiers = Shots.PHONE)
class SettingsFlowTest {
    @get:Rule(order = 0)
    val keystore = FakeKeystore()

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<ComponentActivity>()

    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val app = AppContainer.from(context)
    private val clipboard = context.getSystemService(ClipboardManager::class.java)

    /** Not faster than a person. */
    private fun press(text: String) {
        SystemClock.sleep(1_000)
        rule.onNodeWithText(text).performClick()
    }

    private fun waitFor(text: String) =
        rule.patientlyWaitUntil { rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty() }

    private fun started(): Intent = shadowOf(context).nextStartedActivity

    private fun copied(): String = clipboard.primaryClip!!.getItemAt(0).text.toString()

    private fun copyOnTheWeb(text: String) = clipboard.setPrimaryClip(ClipData.newPlainText("", text))

    @Test
    fun claudeIsConnectedStepByStep() {
        val address = "https://api.anthropic.com/v1/claude_code/routines/trig_01ABCDEFGHJKLMNOPQRSTUVW/fire"
        val token = "sk-ant-oat01-abcdefghijklmnop_QRST-uv"
        rule.show { ClaudeScreen(app, onBack = {}) }
        press("Connect")
        press("Open the page")
        val page = started()
        assertEquals(Uri.parse("https://claude.ai/code/routines"), page.data)
        assertEquals("a browser, not the Claude app", Uri.parse("https:"), page.selector!!.data)

        press("No, not yet")
        press("Copy my text")
        assertEquals("the very text of the repository", File("../brain/TASK.md").readText(), copied())
        press("claude.ai")
        assertEquals("back to the half filled form", setOf(Intent.CATEGORY_APP_BROWSER), started().selector!!.categories)
        press("Next")
        rule.onNodeWithText("Copy this name").performScrollTo().performClick()
        assertEquals("LiorAvrahami/SousChefAndroid", copied())
        press("Next")
        press("Paste")
        rule.onNodeWithText("That is not the token: it begins with “sk-ant”.").assertIsDisplayed()
        copyOnTheWeb(token)
        press("Paste")
        rule.onNodeWithText("Now the address").assertIsDisplayed()
        copyOnTheWeb(address)
        press("Paste")
        assertEquals(ClaudeTaskLink(address, token), app.settings.now.claude)
        assertNotNull(app.messenger())
    }

    /** Puts a recipe on the phone. */
    private fun cook(name: String, deletedAt: Long? = null): Recipe {
        val recipe = Recipe(name = name, deletedAt = deletedAt)
        val version = RecipeVersion(recipeId = recipe.id, name = "Original", steps = listOf(Step.Text("Stir")))
        runBlocking { app.repository.add(ImportPlan(listOf(recipe.copy(currentVersionId = version.id)), listOf(version), emptyList())) }
        return recipe
    }

    @Test
    fun aBackupGoesOutAndComesBack() {
        cook("Shakshuka")
        rule.show { SettingsScreen(app, {}, {}, {}, {}) }
        rule.onNodeWithText("Save to a file").performScrollTo().performClick()
        val request = started()
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.action)
        val file = File(context.cacheDir, "chosen.json")
        answer(request, file)
        waitFor("1 recipe is in the file")
        press("OK")
        rule.onNodeWithText("Last saved today.").assertExists()

        rule.onNodeWithText("Restore").performScrollTo().performClick()
        answer(started().also { assertEquals(Intent.ACTION_OPEN_DOCUMENT, it.action) }, file)
        waitFor("Everything in this file was here already.")
    }

    private fun answer(request: Intent, file: File) =
        shadowOf(rule.activity).receiveResult(request, Activity.RESULT_OK, Intent().setData(Uri.fromFile(file)))

    @Test
    fun theTrashGivesBack() {
        val toast = cook("Burnt toast", deletedAt = 2_000)
        cook("Lentil soup", deletedAt = 1_000)
        rule.show { TrashScreen(app, onBack = {}) }
        waitFor("Lentil soup")
        rule.onAllNodesWithText("Delete for good")[0].performScrollTo().performClick()
        waitFor("Delete “Burnt toast” for good?")
        press("Delete")
        rule.patientlyWaitUntil { runBlocking { app.repository.details(toast.id) } == null }
        rule.patientlyWaitUntil { rule.onAllNodesWithText("Bring it back").fetchSemanticsNodes().size == 1 }
        press("Bring it back")
        waitFor("“Lentil soup” is back")
        assertEquals(1, runBlocking { app.repository.summaries.first() }.size)
    }

    @Test
    fun theTestAlarmStartsAndStops() {
        rule.show { TimerCheckScreen(app, onBack = {}) }
        waitFor("Start the test")
        rule.onNodeWithText("Start the test").performScrollTo().performClick()
        waitFor("Lock your phone now")
        assertTrue(app.timers.timers.value.single().trialId.isEmpty())
        rule.onNodeWithText("Stop the test").performScrollTo().performClick()
        waitFor("Start the test")
        assertNull(app.timers.timers.value.firstOrNull())
    }
}
