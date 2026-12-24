package com.lioravrahami.souschef

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import com.lioravrahami.souschef.timer.KitchenTimers
import java.io.File

/** Shared helpers for the tests that run on a phone or an emulator. */
object TestSupport {
    val context: Context get() = ApplicationProvider.getApplicationContext()
    val app: AppContainer get() = AppContainer.from(context)
    val timers: KitchenTimers get() = app.timers
    val device: UiDevice get() = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())

    /** Opens the app. A phone that has only just started may swallow the first attempts. */
    fun openApp() {
        repeat(4) {
            context.startActivity(Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            if (happensWithin(10_000) { device.currentPackageName == context.packageName }) return
            // "Pixel Launcher isn't responding": an emulator that has only just started is slow.
            runCatching { device.findObject(By.text("Close app"))?.click() }
        }
        val there = device.findObjects(By.textContains("")).mapNotNull { runCatching { it.text }.getOrNull() }
        throw AssertionError("The app does not come to the front. There is ${device.currentPackageName}, showing $there")
    }

    fun stopAllTimers() = timers.timers.value.forEach { timers.stop(it.id) }

    /** Whether the phone itself says that an alarm is sounding, whatever this app believes. */
    fun anAlarmIsSounding(): Boolean = context.getSystemService(AudioManager::class.java)
        .activePlaybackConfigurations.any { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM }

    fun waitFor(timeoutMs: Long, what: String, condition: () -> Boolean) {
        if (!happensWithin(timeoutMs, condition)) throw AssertionError("Waited $timeoutMs ms in vain for: $what")
    }

    private fun happensWithin(timeoutMs: Long, condition: () -> Boolean): Boolean {
        val end = SystemClock.elapsedRealtime() + timeoutMs
        while (!condition()) {
            if (SystemClock.elapsedRealtime() > end) return false
            Thread.sleep(50)
        }
        return true
    }

    /** A picture of the whole screen, system included. The script collects them for people (and AIs) to look at. */
    fun screenshot(name: String) {
        val picture = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val folder = File(context.filesDir, "screenshots").apply { mkdirs() }
        File(folder, "$name.png").outputStream().use { picture.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}
