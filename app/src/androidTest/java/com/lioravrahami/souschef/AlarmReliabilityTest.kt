package com.lioravrahami.souschef

import android.os.Build
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.uiautomator.By
import androidx.test.uiautomator.Until
import com.lioravrahami.souschef.TestSupport.anAlarmIsSounding
import com.lioravrahami.souschef.TestSupport.device
import com.lioravrahami.souschef.TestSupport.screenshot
import com.lioravrahami.souschef.TestSupport.timers
import com.lioravrahami.souschef.TestSupport.waitFor
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.timer.TimerRisk
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * "Make sure this timer is 100 % reliable even when energy saving."
 *
 * Real timers on a real system. A test passes only if the alarm came on time and the system itself reports that an alarm is
 * sounding. What no test inside the app could survive or cause (deep sleep, being killed, a reboot ...) is done to the phone by
 * `.github/scripts/run-ui-tests.sh`.
 */
@RunWith(AndroidJUnit4::class)
class AlarmReliabilityTest {
    @Before
    fun awakeAndQuiet() {
        device.wakeUp()
        device.executeShellCommand("wm dismiss-keyguard")
        TestSupport.stopAllTimers()
        waitFor(5_000, "silence before the test") { !anAlarmIsSounding() }
        TestSupport.openApp()
    }

    @After
    fun quietAgain() {
        TestSupport.stopAllTimers()
        device.wakeUp()
        device.pressHome()
    }

    private fun start(seconds: Int, label: String): KitchenTimer =
        timers.start(trialId = "", pageKey = label, title = "Test kitchen", label = label, next = "", seconds = seconds)

    private fun stateOf(timer: KitchenTimer) = timers.timers.value.firstOrNull { it.id == timer.id }?.state

    /** Waits for the end of [timer] and checks everything a cook would complain about. */
    private fun assertRingsOnTime(timer: KitchenTimer) {
        waitFor(timer.totalMs + 20_000, "${timer.label} to ring") { stateOf(timer) == TimerState.RINGING }
        assertTrue("not too early", SystemClock.elapsedRealtime() >= timer.endElapsed - 300)
        waitFor(5_000, "the sound of ${timer.label}") { anAlarmIsSounding() }
        val heardAfter = SystemClock.elapsedRealtime() - timer.endElapsed
        // Ringing comes first, writing about it second.
        waitFor(2_000, "a note about ${timer.label} in the diary") { timers.diary.value.any { it.label == timer.label } }
        val record = timers.diary.value.first { it.label == timer.label }
        assertTrue("on time, but was $record", record.lateMs <= ON_TIME_MS)
        assertTrue("heard after $heardAfter ms", heardAfter <= ON_TIME_MS + 2_000)
    }

    private fun assertSilentAfterStopping(timer: KitchenTimer) {
        timers.stop(timer.id)
        waitFor(3_000, "silence after stopping ${timer.label}") { !anAlarmIsSounding() }
    }

    @Test
    fun aFreshlyInstalledAppMayDoWhatItNeeds() {
        val problems = TestSupport.app.timerHealth.problems().map { it.risk }
        // The battery question is the only one the cook has to answer; every other test here proves that it works without.
        assertEquals(emptyList<TimerRisk>(), problems - TimerRisk.BATTERY)
        assertNotNull("the way to answer it", TestSupport.app.timerHealth.check().single { it.risk == TimerRisk.BATTERY }.fix)
    }

    @Test
    fun ringsWhileTheAppIsOnTheScreen() {
        val timer = start(8, "On the screen")
        assertRingsOnTime(timer)
        screenshot("ringing_app_open")
        Thread.sleep(6_000)
        assertTrue("rings until somebody stops it", anAlarmIsSounding())
        assertEquals(TimerState.RINGING, stateOf(timer))
        assertSilentAfterStopping(timer)
    }

    @Test
    fun ringsInTheBackgroundWithTheScreenOff() {
        val timer = start(12, "Screen off")
        device.pressHome()
        device.sleep()
        waitFor(5_000, "a dark screen") { !device.isScreenOn }
        assertRingsOnTime(timer)
        waitFor(10_000, "the screen to light up") { device.isScreenOn }
        Thread.sleep(1_500)
        screenshot("ringing_screen_was_off")
        assertSilentAfterStopping(timer)
    }

    @Test
    fun twoTimersAtOnceStopOneByOne() {
        val rice = start(8, "Rice")
        val eggs = start(9, "Eggs")
        assertRingsOnTime(rice)
        assertRingsOnTime(eggs)
        screenshot("ringing_two_timers")
        timers.stop(rice.id)
        Thread.sleep(2_000)
        assertTrue("the eggs still ring", anAlarmIsSounding())
        assertSilentAfterStopping(eggs)
    }

    @Test
    fun theStopButtonOfTheNotificationWorks() {
        val timer = start(8, "Notification")
        device.pressHome()
        assertRingsOnTime(timer)
        device.openNotification()
        val isThere = device.wait(Until.hasObject(By.textContains("Notification is done!")), 8_000) == true
        screenshot("ringing_notification")
        // It is there, as the picture shows, but this tool is blind to it.
        assumeTrue("the notifications of Android 8 cannot be read by a test", isThere || Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
        assertTrue("the alarm is not among the notifications", isThere)
        val stop = device.wait(Until.findObject(By.text("STOP")), 5_000)
        assertNotNull("it has no STOP button", stop)
        stop.click()
        waitFor(5_000, "the timer to be gone") { stateOf(timer) == null }
        waitFor(3_000, "silence") { !anAlarmIsSounding() }
        device.pressBack()
    }

    @Test
    fun aStoppedTimerStaysSilent() {
        val timer = start(5, "Stopped")
        timers.stop(timer.id)
        Thread.sleep(9_000)
        assertFalse(anAlarmIsSounding())
        assertTrue(timers.diary.value.none { it.label == "Stopped" })
    }

    @Test
    fun oneMoreMinuteWhileItRings() {
        val timer = start(4, "Again")
        assertRingsOnTime(timer)
        timers.extend(timer.id, 6)
        waitFor(3_000, "silence while it runs again") { !anAlarmIsSounding() }
        waitFor(20_000, "the second alarm") { stateOf(timer) == TimerState.RINGING }
        waitFor(5_000, "its sound") { anAlarmIsSounding() }
        assertSilentAfterStopping(timer)
    }

    private companion object {
        /** Generous, because an emulator shares its computer with others. A phone manages a tenth of a second. */
        const val ON_TIME_MS = 3_000L
    }
}
