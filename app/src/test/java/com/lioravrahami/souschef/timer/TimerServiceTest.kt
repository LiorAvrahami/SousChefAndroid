package com.lioravrahami.souschef.timer

import android.app.Application
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaPlayer
import android.os.Build
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerState
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowPowerManager
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** The app as it really runs, with its own service, on a phone whose time the test can turn forward. No alarm is delivered here. */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [26, 34, 35], shadows = [StartsLocked::class])
class TimerServiceTest {
    private val timers get() = AppContainer.from(app).timers
    private val power get() = app.getSystemService(PowerManager::class.java)
    private var controller: ServiceController<TimerService>? = null
    private lateinit var players: List<MediaPlayer>

    @Before
    fun aWorkingPhone() {
        players = soundsCanBePlayed()
        systemHears(1)
    }

    @After
    fun nothingLeftBehind() {
        timers.timers.value.forEach { timers.stop(it.id) }
        controller?.destroy()
        StartsLocked.unlocked = false
    }

    /** What the system does after `startForegroundService`. */
    private fun systemStartsService(intent: Intent? = Intent(app, TimerService::class.java)): TimerService {
        controller = Robolectric.buildService(TimerService::class.java, intent).create().startCommand(0, 1)
        return controller!!.get()
    }

    private fun start(seconds: Int, label: String = "Microwave") = timers.start("trial", "wait-$label", "Rice", label, "Fluff it", seconds)
    private fun now(timer: KitchenTimer) = timers.timers.value.single { it.id == timer.id }
    private fun pass(seconds: Long) = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(seconds))

    /** Like [pass], which would make the test phone forget that it has slept. */
    private fun passAfterSleep(seconds: Long) {
        SystemClock.sleep(seconds * 1000)
        shadowOf(Looper.getMainLooper()).idle()
    }

    private fun awake(): Boolean = ShadowPowerManager.getLatestWakeLock().let { shadowOf(it).tag == "SousChef:timer" && it.isHeld }
    private fun askedToStart(): Int {
        var n = 0
        while (shadowOf(app as Application).nextStartedService != null) n++
        return n
    }

    @Test
    fun itCountsAlongAndRingsInTheVeryMoment() {
        val timer = start(900)
        val service = systemStartsService()
        assertEquals("shows the countdown", TimerNotifications.COUNTDOWN_ID, shadowOf(service).lastForegroundNotificationId)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            assertEquals(ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED, service.foregroundServiceType)
        }
        assertTrue("keeps the processor awake", awake())

        pass(899)
        assertEquals(TimerState.RUNNING, now(timer).state)
        pass(1)
        assertEquals(TimerState.RINGING, now(timer).state)
        val record = timers.diary.value.first()
        assertEquals("service", record.path)
        assertTrue("${record.lateMs} ms late", record.lateMs <= 50)

        letTheAlarmPlay()
        assertTrue(players.single().isSounding)
        assertTrue(awake())
        assertEquals("holds on to the alarm now", TimerNotifications.idOf(timer.id), shadowOf(service).lastForegroundNotificationId)
        assertNull(countdownNotification())
        assertNotNull(doneNotification(timer))
        pass(2)
        assertFalse("it was heard, so one sound is enough", doneNotification(timer)!!.ringsByItself)
    }

    @Test
    fun stopIsSilenceAtOnce() {
        val timer = start(10)
        val service = systemStartsService()
        pass(10)
        letTheAlarmPlay()
        val player = players.single()
        assertTrue(player.isSounding)

        timers.stop(timer.id)
        letTheAlarmPlay()
        assertFalse(player.isSounding)
        assertNull(doneNotification(timer))
        assertTrue("nothing left to do", shadowOf(service).isStoppedBySelf)
        assertTrue(shadowOf(service).isForegroundStopped)
        assertFalse(awake())
        assertFalse(TimerService.isRunning)
    }

    @Test
    fun twoTimersOneNoise() {
        val rice = start(10)
        val eggs = start(12, "Eggs")
        val service = systemStartsService()
        pass(10)
        assertNotNull("the eggs are still counted down", countdownNotification())
        assertEquals(TimerNotifications.COUNTDOWN_ID, shadowOf(service).lastForegroundNotificationId)
        pass(2)
        letTheAlarmPlay()
        assertEquals("one sound for both", 1, players.size)
        assertNotNull(doneNotification(rice))
        assertNotNull(doneNotification(eggs))

        timers.stop(rice.id)
        letTheAlarmPlay()
        assertTrue("the eggs still ring", players.single().isSounding)
        assertTrue(TimerService.isRunning)
        assertNotNull(doneNotification(eggs))
        timers.stop(eggs.id)
        letTheAlarmPlay()
        assertFalse(players.single().isSounding)
    }

    @Test
    fun anAlarmNobodyHearsIsRungByTheNotification() {
        systemHears(0) // for example because Android 17 has muted the app
        val timer = start(10)
        systemStartsService()
        pass(10)
        assertFalse("first it gets a chance", doneNotification(timer)!!.ringsByItself)
        pass(2)
        letTheAlarmPlay()

        // Now there is one alarm on this phone, and that is the notification. It must not take itself for the service.
        systemHears(1)
        fun aMinuteLater() {
            pass(60)
            timers.sync("backup") // the alarm that has a look every minute
            pass(2)
        }
        repeat(5) {
            aMinuteLater()
            assertTrue("it rings until somebody comes", doneNotification(timer)!!.ringsByItself)
        }
        systemHears(2)
        aMinuteLater()
        assertFalse("the service can be heard after all", doneNotification(timer)!!.ringsByItself)
    }

    @Test
    fun aTimerIsStartedWhileAnotherOneRings() {
        val rice = start(10)
        val service = systemStartsService()
        pass(10)
        assertEquals(TimerState.RINGING, now(rice).state)
        start(480, "Eggs")
        controller!!.startCommand(0, 2)
        assertEquals("the system takes a notification away that the service lets go", TimerNotifications.idOf(rice.id), shadowOf(service).lastForegroundNotificationId)
        assertNotNull(doneNotification(rice))
        assertNotNull(countdownNotification())
    }

    @Test
    fun theScreenLightsUpEvenWithoutTheAlarmPage() {
        shadowOf(power).setIsInteractive(false)
        start(10)
        systemStartsService()
        pass(12)
        val screen = ShadowPowerManager.getLatestWakeLock()
        assertEquals("SousChef:screen", shadowOf(screen).tag)
        assertTrue(screen.isHeld)
    }

    @Test
    fun aMissedTimerRemindsShortlyAndStaysOnDisplay() {
        val timer = start(10)
        val service = systemStartsService()
        pass(10)
        letTheAlarmPlay()
        pass(10 * 60)
        letTheAlarmPlay()
        assertEquals(TimerState.MISSED, now(timer).state)
        assertFalse(players.single().isSounding)
        assertTrue("it still has to remind", TimerService.isRunning)

        repeat(6) { i ->
            pass(if (i == 0) 300 else 290)
            letTheAlarmPlay()
            assertTrue("reminder ${i + 1}", players.last().isSounding)
            pass(10)
            letTheAlarmPlay()
            assertFalse(players.last().isSounding)
        }
        assertFalse("then the service leaves", TimerService.isRunning)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertFalse("but not with the notification", shadowOf(service).notificationShouldRemoved)
        assertNotNull(doneNotification(timer))
        assertFalse(awake())
    }

    @Test
    fun theCookDecidesHowLongItRings() {
        StartsLocked.unlocked = true
        AppContainer.from(app).settings.change { it.copy(alarmMinutes = 5) }
        val timer = start(10)
        systemStartsService()
        pass(10 + 5 * 60 - 1)
        assertEquals(TimerState.RINGING, now(timer).state)
        pass(1)
        assertEquals(TimerState.MISSED, now(timer).state)
    }

    @Test
    fun aLongTimerLetsTheProcessorSleepInBetween() {
        start(8 * 3600, "Let the dough rise")
        systemStartsService()
        assertFalse(awake())
        pass(8 * 3600L - 300)
        timers.sync("backup") // the early alarm
        assertTrue(awake())
    }

    @Test
    fun aDozingProcessorIsNoExcuse() {
        val dough = start(8 * 3600, "Let the dough rise")
        systemStartsService()
        // Asleep: time goes by, but the clock of the processor, by which the service sets its watch, stands still.
        ShadowSystemClock.simulateDeepSleep(Duration.ofSeconds(8 * 3600L - 100))
        timers.sync("backup")
        passAfterSleep(99)
        assertEquals(TimerState.RUNNING, now(dough).state)
        passAfterSleep(1)
        assertEquals("the service has set its watch again", TimerState.RINGING, now(dough).state)
        assertEquals("service", timers.diary.value.first().path)
    }

    @Test
    fun swipingTheAppAwaySetsTheAlarmsAgain() {
        val timer = start(900)
        val service = systemStartsService()
        loseAllAlarms()
        service.onTaskRemoved(null)
        assertNotNull(alarm(TimerReceiver.ALARM, timer))
        assertNotNull(alarm(TimerReceiver.BACKUP, timer))
        assertTrue(TimerService.isRunning)
    }

    @Test
    fun startedAgainByTheSystemItGoesOn() {
        val timer = start(60)
        assertEquals("asks to be started again after being killed", Service.START_STICKY, systemStartsService().onStartCommand(null, 0, 2))
        pass(60)
        assertEquals(TimerState.RINGING, now(timer).state)
    }

    @Test
    fun startedForNothingItStillAnswersAsAndroidDemands() {
        val service = systemStartsService()
        assertEquals("a service that was started for the foreground must get there", TimerNotifications.COUNTDOWN_ID, shadowOf(service).lastForegroundNotificationId)
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertNull("and leaves nothing behind", countdownNotification())
        assertFalse(TimerService.isRunning)
    }

    @Test
    fun stoppedFromOutsideItAsksToComeBack() {
        start(900)
        systemStartsService()
        askedToStart()
        controller!!.destroy()
        controller = null
        assertEquals(1, askedToStart())
    }

    @Test
    fun aRunningServiceIsStartedAgainOnlyByTheCook() {
        val rice = start(900)
        systemStartsService()
        askedToStart()
        timers.sync("app")
        timers.extend(rice.id, 60)
        assertEquals("it follows by itself", 0, askedToStart())
        start(600, "Eggs")
        assertEquals("a service that was started by a person may do more than one that has been there since a reboot", 1, askedToStart())
        controller!!.startCommand(0, 2)
        assertEquals("Eggs", countdownNotification()!!.title)
        assertFalse(shadowOf(controller!!.get()).isStoppedBySelf)
    }

    @Test
    @Config(shadows = [NoForeground::class])
    fun keptOutOfTheForegroundItLeavesTheRingingToTheNotification() = leavesTheRingingToTheNotification()

    @Test
    @Config(sdk = [34, 35], shadows = [ForegroundIgnored::class])
    fun keptOutOfTheForegroundWithoutAWordItNoticesThat() = leavesTheRingingToTheNotification()

    private fun leavesTheRingingToTheNotification() {
        val timer = start(10)
        val service = systemStartsService()
        assertTrue(shadowOf(service).isStoppedBySelf)
        assertFalse(TimerService.isRunning)
        assertFalse("nothing to ring yet", countdownNotification()!!.ringsByItself)
        controller = null

        pass(10)
        timers.sync("alarm")
        systemStartsService()
        assertTrue(doneNotification(timer)!!.ringsByItself)
        controller = null
    }
}
