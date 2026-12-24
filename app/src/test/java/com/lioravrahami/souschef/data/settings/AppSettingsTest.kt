package com.lioravrahami.souschef.data.settings

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.core.chef.ClaudeTaskLink
import com.lioravrahami.souschef.core.model.Boldness
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import java.io.File

@RunWith(AndroidJUnit4::class)
@Config(sdk = [35])
class AppSettingsTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val address = "https://api.anthropic.com/v1/claude_code/routines/trig_01ABCDEFGHJKLMNOPQRSTUVW/fire"
    private val token = "sk-ant-oat01-abcdefghijklmnop_QRST-uv"

    @get:Rule
    val keystore = FakeKeystore()

    @Test
    fun theHalvesOfTheLinkSurviveARestartOneByOne() {
        AppSettings(context).keepOfClaude(ClaudeTaskLink.Found(null, token))
        val restarted = AppSettings(context)
        assertEquals(ClaudeTaskLink.Found(null, token), restarted.knownOfClaude())
        assertNull("half a link is no link", restarted.now.claude)
        assertFalse(restarted.now.brainConnected)

        restarted.keepOfClaude(ClaudeTaskLink.Found(address, token))
        assertEquals(ClaudeTaskLink(address, token), restarted.now.claude)
        assertEquals(ClaudeTaskLink(address, token), AppSettings(context).now.claude)

        restarted.keepOfClaude(ClaudeTaskLink.Found(null, null))
        assertNull(restarted.now.claude)
        assertEquals(ClaudeTaskLink.Found(null, null), AppSettings(context).knownOfClaude())
    }

    /** The first app had other words for the same things. The cook has chosen them once and does not want to do it again. */
    @Test
    fun whatWasChosenInTheFirstAppCounts() {
        fun first(boldness: Float, seconds: Int): Choices {
            context.getSharedPreferences(AppSettings.PREFS_NAME, Context.MODE_PRIVATE).edit().clear()
                .putFloat("boldness", boldness).putInt("alarm_max_seconds", seconds).putBoolean("keep_screen_on", false).putString("openrouter_model", "anthropic/claude-sonnet-4.5").commit()
            return AppSettings(context).now
        }
        val careful = first(boldness = 0.02f, seconds = 60)
        assertEquals(listOf(Boldness.CAREFUL, 1, false, "anthropic/claude-sonnet-4.5"), careful.run { listOf(boldness, alarmMinutes, keepScreenOn, openRouterModel) })
        assertEquals("the slider was never touched", Boldness.BALANCED, first(0.15f, 300).boldness)
        assertEquals(Boldness.BOLD to 2, first(0.5f, 90).run { boldness to alarmMinutes })
        assertEquals("never silent, never endless", listOf(1, 60), listOf(first(0.15f, 10), first(0.15f, 36_000)).map { it.alarmMinutes })
    }

    @Test
    fun aNewChoiceReplacesTheOldOne() {
        context.getSharedPreferences(AppSettings.PREFS_NAME, Context.MODE_PRIVATE).edit().putFloat("boldness", 0.02f).putInt("alarm_max_seconds", 60).commit()
        AppSettings(context).change { it.copy(boldness = Boldness.BOLD) }
        val restarted = AppSettings(context).now
        assertEquals(Boldness.BOLD, restarted.boldness)
        assertEquals("the others stay as they were", 1, restarted.alarmMinutes)
        assertEquals("nothing chosen, nothing taken over", "auto:cheap", restarted.openRouterModel)
    }

    @Test
    fun secretsAreNeverWrittenDownInPlainText() {
        val key = "sk-or-v1-0123456789abcdef0123456789abcdef"
        val settings = AppSettings(context)
        settings.keepOfClaude(ClaudeTaskLink.Found(address, token))
        settings.change { it.copy(openRouterKey = key, boldness = Boldness.BOLD) }
        assertEquals(key, AppSettings(context).now.openRouterKey)

        val written = File(context.applicationInfo.dataDir, "shared_prefs").walk().filter { it.isFile }.toList()
        assertTrue("the plain settings are among them", written.any { it.name.startsWith(AppSettings.PREFS_NAME) })
        written.forEach { file ->
            assertFalse(file.name, token in file.readText())
            assertFalse(file.name, key in file.readText())
        }
        assertFalse(token in settings.knownOfClaude().toString())
        assertFalse(token in settings.now.toString() || key in settings.now.toString())
    }
}
