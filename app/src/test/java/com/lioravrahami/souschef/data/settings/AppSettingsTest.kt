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
