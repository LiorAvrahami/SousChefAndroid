package com.lioravrahami.souschef.timer

import android.app.AlarmManager
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Looper
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState
import kotlinx.coroutines.Job
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import java.time.Duration

/** Alarms, buttons and events of the phone, delivered to the app as the system does it. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [26, 34, 35], shadows = [StartsLocked::class])
class TimerReceiverTest {
    private val timers get() = AppContainer.from(app).timers

    @After
    fun nothingLeftBehind() {
        timers.timers.value.forEach { timers.stop(it.id) }
        StartsLocked.unlocked = false
    }

    private fun start(seconds: Int) = timers.start("trial", "wait", "Rice", "Microwave", "", seconds)
    private fun now(timer: KitchenTimer) = timers.timers.value.single { it.id == timer.id }
    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))
    private fun deliver(intent: Intent) = TimerReceiver().onReceive(app, intent)
    private fun deliver(action: String) = deliver(Intent(action))

    @Test
    fun theAlarmRings() {
        val timer = start(60)
        val alarm = alarm(TimerReceiver.ALARM, timer)!!.operation!!.sent
        pass(60)
        deliver(alarm)
        assertEquals(TimerState.RINGING, now(timer).state)
        assertEquals("alarm", timers.diary.value.first().path)
    }

    @Test
    fun theBackupRingsIfTheAlarmDidNot() {
        val timer = start(60)
        val backup = alarm(TimerReceiver.BACKUP, timer)!!.operation!!.sent
        pass(62)
        deliver(backup)
        assertEquals(TimerState.RINGING, now(timer).state)
        assertEquals("backup", timers.diary.value.first().path)
        assertEquals("two seconds late", 2_000.0, timers.diary.value.first().lateMs.toDouble(), 100.0)
    }

    @Test
    fun theStopButtonIsSilenceAtOnce() {
        StartsLocked.unlocked = true
        val timer = start(60)
        pass(60)
        deliver(TimerReceiver.ALARM)
        deliver(doneNotification(timer)!!.button("STOP"))
        assertTrue("before anything else gets a chance to run", timers.timers.value.isEmpty())
        assertNull(doneNotification(timer))

        // The session goes on looking for its page. Let it finish before the test phone is thrown away.
        val app = AppContainer.from(app)
        while (app.scope.coroutineContext[Job]!!.children.any { it.isActive }) {
            shadowOf(Looper.getMainLooper()).idle()
            Thread.sleep(10)
        }
        app.database.close()
    }

    @Test
    fun theStopButtonWorksBeforeTheFirstUnlock() {
        val timer = start(60)
        pass(60)
        deliver(TimerReceiver.ALARM)
        deliver(doneNotification(timer)!!.button("STOP"))
        assertTrue(timers.timers.value.isEmpty())
    }

    @Test
    fun aLeftoverNotificationCanBeCleared() {
        val timer = start(60)
        pass(60)
        deliver(TimerReceiver.ALARM)
        val leftover = doneNotification(timer)!!
        timers.stop(timer.id)
        notificationManager.notify(TimerNotifications.idOf(timer.id), leftover)
        deliver(leftover.button("STOP"))
        assertNull(doneNotification(timer))
    }

    @Test
    fun oneMoreMinute() {
        val timer = start(60)
        pass(20)
        deliver(countdownNotification()!!.button("+1 min"))
        assertEquals(100, TimerLogic.remainingSeconds(now(timer), timers.clock))
        pass(100)
        deliver(TimerReceiver.ALARM)
        deliver(doneNotification(timer)!!.button("+1 min"))
        assertEquals(TimerState.RUNNING, now(timer).state)
        assertEquals(60, TimerLogic.remainingSeconds(now(timer), timers.clock))
    }

    @Test
    fun everythingThatCanUpsetAnAlarmSetsItAgain() {
        val timer = start(900)
        for (event in EVENTS) {
            loseAllAlarms()
            deliver(event)
            assertNotNull(event, alarm(TimerReceiver.ALARM, timer))
            assertNotNull(event, alarm(TimerReceiver.BACKUP, timer))
        }
    }

    @Test
    fun aTimerFoundDueWhileBootingIsNotedAsSuch() {
        val timer = start(60)
        pass(60)
        deliver(Intent.ACTION_LOCKED_BOOT_COMPLETED)
        assertEquals(TimerState.RINGING, now(timer).state)
        assertEquals("boot", timers.diary.value.first().path)
    }

    @Test
    fun theSystemKnowsWhomToTell() {
        val direct = PackageManager.MATCH_DIRECT_BOOT_AWARE or PackageManager.MATCH_DIRECT_BOOT_UNAWARE
        for (event in EVENTS) {
            val receivers = app.packageManager.queryBroadcastReceivers(Intent(event).setPackage(app.packageName), direct)
                .filter { it.activityInfo.name == TimerReceiver::class.java.name }
            assertEquals(event, 1, receivers.size)
            assertTrue("before the first unlock too", receivers.single().activityInfo.directBootAware)
            assertFalse("only the system may send this", receivers.single().activityInfo.exported)
        }
        val service = app.packageManager.getServiceInfo(ComponentName(app, TimerService::class.java), direct)
        assertTrue(service.directBootAware)
        assertFalse(service.exported)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED, service.foregroundServiceType)
        }
    }

    private companion object {
        val EVENTS = listOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_LOCKED_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_TIMEZONE_CHANGED,
            AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
        )
    }
}
