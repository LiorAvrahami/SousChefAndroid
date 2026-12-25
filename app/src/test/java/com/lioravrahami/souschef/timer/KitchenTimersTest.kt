package com.lioravrahami.souschef.timer

import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.PowerManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.lioravrahami.souschef.MainActivity
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/**
 * "Make sure this timer is 100 % reliable even when energy saving." Do not weaken these tests.
 *
 * The real [KitchenTimers] with the real alarm bookkeeping of the system, on a phone whose clocks the test controls. The timer
 * service is only ever *asked* to start here; [TimerServiceTest] runs it.
 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [26, 34, 35], application = Application::class)
class KitchenTimersTest {
    private val clock = FakeClock()
    private var timers = KitchenTimers(app, clock)

    @After
    fun nothingLeftBehind() = timers.timers.value.forEach { timers.stop(it.id) }

    private fun start(seconds: Int, label: String = "Microwave", page: String = "wait-$label", trial: String = "trial") =
        timers.start(trial, page, title = "Rice", label = label, next = "Fluff it with a fork", seconds = seconds)

    private fun now(timer: KitchenTimer): KitchenTimer = timers.timers.value.single { it.id == timer.id }

    /** The app is killed and started again. */
    private fun restartApp() {
        timers = KitchenTimers(app, clock)
    }

    private fun askedForService(): Boolean {
        val intent = shadowOf(app as Application).nextStartedService
        return intent?.component?.className == TimerService::class.java.name
    }

    // ---------------------------------------------------------------- alarms

    @Test
    fun everyTimerHasTwoIndependentAlarms() {
        val timer = start(900)

        val alarm = alarm(TimerReceiver.ALARM, timer)!!
        assertEquals("the strongest kind: an alarm clock", timer.endWall, alarm.alarmClockInfo!!.triggerTime)
        assertEquals(AlarmManager.RTC_WAKEUP, alarm.type)
        assertEquals(clock.wall() + 900_000, alarm.triggerAtMs)
        val show = alarm.alarmClockInfo!!.showIntent.sent
        assertEquals("tapping it in the clock opens the cooking page", MainActivity::class.java.name, show.component!!.className)
        assertEquals("trial", show.getStringExtra("trialId"))

        val backup = alarm(TimerReceiver.BACKUP, timer)!!
        assertEquals("on the clock that nobody can change", AlarmManager.ELAPSED_REALTIME_WAKEUP, backup.type)
        assertEquals(clock.elapsed() + 902_000, backup.triggerAtMs)
        assertEquals("exact", 0L, backup.windowLengthMs)
        assertTrue("also in deep sleep", backup.isAllowWhileIdle)

        assertNull("only long timers sleep in between", alarm(TimerReceiver.EARLY, timer))
        assertTrue("and the service counts along", askedForService())
    }

    @Test
    fun aLongTimerAlsoWakesTheAppShortlyBeforeTheEnd() {
        val dough = start(8 * 3600, "Let the dough rise")
        val early = alarm(TimerReceiver.EARLY, dough)!!
        assertEquals(AlarmManager.ELAPSED_REALTIME_WAKEUP, early.type)
        assertEquals(dough.endElapsed - TimerPlan.LAST_STRETCH_MS, early.triggerAtMs)

        clock.pass(8 * 3600_000L - TimerPlan.LAST_STRETCH_MS)
        timers.sync("backup")
        assertNull("its job is done", alarm(TimerReceiver.EARLY, dough))
        assertNotNull(alarm(TimerReceiver.ALARM, dough))
        assertNotNull(alarm(TimerReceiver.BACKUP, dough))
    }

    @Test
    fun moreTimeMovesBothAlarmsAndStopRemovesThem() {
        val timer = start(300)
        clock.pass(100_000)
        timers.extend(timer.id, 60)
        assertEquals(clock.wall() + 260_000, alarm(TimerReceiver.ALARM, timer)!!.triggerAtMs)
        assertEquals(clock.elapsed() + 262_000, alarm(TimerReceiver.BACKUP, timer)!!.triggerAtMs)

        assertEquals("the timer as it was", 360_000, timers.stop(timer.id)!!.totalMs)
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
        assertTrue(timers.timers.value.isEmpty())
        assertNull(countdownNotification())
        assertNull("stopping twice is harmless", timers.stop(timer.id))
    }

    @Test
    fun severalTimersDoNotDisturbEachOther() {
        val rice = start(900)
        clock.pass(1_000)
        val eggs = start(420, "Eggs")
        clock.pass(1_000)
        val dough = start(9000, "Dough", trial = "another recipe")
        assertEquals("the one that ends first is first", listOf("Eggs", "Microwave", "Dough"), timers.timers.value.map { it.label })

        timers.extend(eggs.id, 60)
        timers.stop(dough.id)
        assertEquals(rice, now(rice))
        assertEquals(rice.endWall, alarm(TimerReceiver.ALARM, rice)!!.triggerAtMs)
        assertEquals(rice.endElapsed + 2_000, alarm(TimerReceiver.BACKUP, rice)!!.triggerAtMs)
        assertEquals(eggs.endWall + 60_000, alarm(TimerReceiver.ALARM, eggs)!!.triggerAtMs)
        assertEquals(4, shadowOf(alarmManager).scheduledAlarms.size)

        clock.pass(480_000)
        timers.sync("alarm")
        assertEquals(TimerState.RINGING, now(eggs).state)
        assertEquals(TimerState.RUNNING, now(rice).state)
        assertNotNull(alarm(TimerReceiver.ALARM, rice))
    }

    @Test
    fun startingAPageAgainReplacesItsTimer() {
        val first = start(900)
        val second = start(600)
        assertEquals(listOf(second), timers.timers.value)
        assertNull(alarm(TimerReceiver.ALARM, first))
        assertEquals(second, timers.find("trial", "wait-Microwave"))
        start(60, "Eggs", trial = "other")
        timers.stopAllOf("trial")
        assertEquals(listOf("Eggs"), timers.timers.value.map { it.label })
        assertEquals(2, shadowOf(alarmManager).scheduledAlarms.size)
    }

    @Test
    fun aLostAlarmIsSetAgain() {
        val timer = start(900)
        loseAllAlarms()
        clock.pass(10_000)
        timers.sync("app")
        assertEquals(timer.endWall, alarm(TimerReceiver.ALARM, timer)!!.triggerAtMs)
        assertEquals(timer.endElapsed + 2_000, alarm(TimerReceiver.BACKUP, timer)!!.triggerAtMs)
    }

    @Test
    fun aGoodAlarmIsLeftAloneCloseToTheEnd() {
        // Android moves alarms that are set less than five seconds ahead to five seconds from now: setting one again would delay it.
        val timer = start(900)
        clock.pass(897_000)
        val alarm = alarm(TimerReceiver.ALARM, timer)!!
        val backup = alarm(TimerReceiver.BACKUP, timer)!!
        timers.sync("app")
        restartApp()
        timers.sync("app")
        assertSame(alarm, alarm(TimerReceiver.ALARM, timer))
        assertSame(backup, alarm(TimerReceiver.BACKUP, timer))

        loseAllAlarms()
        timers.sync("app")
        assertNotNull("but a lost one is set, better a little late than never", alarm(TimerReceiver.ALARM, timer))
    }

    @Test
    @Config(shadows = [NoExactAlarms::class])
    fun withoutPermissionForExactAlarmsItStillGetsAlarms() {
        val timer = start(900)
        val alarm = alarm(TimerReceiver.ALARM, timer)!!
        assertNull(alarm.alarmClockInfo)
        assertEquals(timer.endWall, alarm.triggerAtMs)
        assertTrue("wakes the phone from deep sleep, only less punctually", alarm.isAllowWhileIdle)
        val backup = alarm(TimerReceiver.BACKUP, timer)!!
        assertEquals(timer.endElapsed + 2_000, backup.triggerAtMs)
        assertTrue(backup.isAllowWhileIdle)
    }

    // ---------------------------------------------------------------- ringing

    @Test
    fun whateverComesFirstRingsAndTheOthersFindItRinging() {
        for (path in listOf("alarm", "backup", "service", "app", "boot")) {
            val timer = start(60)
            timers.sync(path)
            assertEquals("too early", TimerState.RUNNING, now(timer).state)
            clock.pass(60_400)

            timers.sync(path)
            assertEquals(TimerState.RINGING, now(timer).state)
            val rung = now(timer)
            assertEquals(timer.endWall + 400, rung.rangWall)
            val record = timers.diary.value.first()
            assertEquals(path, record.path)
            assertEquals("Microwave", record.label)
            assertEquals(timer.endWall, record.dueWall)
            assertEquals(400, record.lateMs)
            val entries = timers.diary.value.size

            clock.pass(4_000)
            for (later in listOf("alarm", "backup", "service", "app", "boot")) timers.sync(later)
            assertEquals("the others change nothing", rung, now(timer))
            assertEquals("and it is one alarm, not five", entries, timers.diary.value.size)
            assertEquals(path, timers.diary.value.first().path)

            timers.stop(timer.id)
            assertNull(doneNotification(timer))
        }
    }

    @Test
    fun theAlarmTellsWhatIsDoneAndWhatComesNext() {
        val timer = start(60)
        clock.pass(60_000)
        timers.sync("alarm")

        val alarm = doneNotification(timer)!!
        assertEquals("Microwave is done!", alarm.title)
        assertEquals("Then: Fluff it with a fork", alarm.text)
        assertEquals("Rice", alarm.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        assertEquals(Notification.CATEGORY_ALARM, alarm.category)
        assertEquals("on the lock screen too", Notification.VISIBILITY_PUBLIC, alarm.visibility)
        assertEquals("trial", alarm.fullScreenIntent.sent.getStringExtra("trialId"))
        assertEquals("trial", alarm.contentIntent.sent.getStringExtra("trialId"))
        assertEquals(MainActivity::class.java.name, alarm.fullScreenIntent.sent.component!!.className)
        assertEquals(TimerReceiver.STOP, alarm.button("STOP").action)
        assertEquals(TimerReceiver.uri(timer.id), alarm.button("STOP").data)
        assertEquals(TimerReceiver.MORE, alarm.button("+1 min").action)
        assertEquals("swiped away = seen", TimerReceiver.STOP, alarm.deleteIntent.sent.action)
        assertNull("nothing left to count down", countdownNotification())
        assertTrue(askedForService())
    }

    @Test
    fun oneMoreMinuteForAFinishedTimer() {
        val timer = start(60)
        clock.pass(75_000)
        timers.sync("alarm")
        timers.extend(timer.id, 60)
        assertEquals(TimerState.RUNNING, now(timer).state)
        assertEquals(60, TimerLogic.remainingSeconds(now(timer), clock))
        assertNull("the alarm is gone", doneNotification(timer))
        assertEquals(clock.wall() + 60_000, alarm(TimerReceiver.ALARM, timer)!!.triggerAtMs)
        clock.pass(60_000)
        timers.sync("alarm")
        assertEquals("and rings again", TimerState.RINGING, now(timer).state)
        assertEquals(2, timers.diary.value.size)
    }

    @Test
    fun twoAlarmsAtOnceAreStoppedOneByOne() {
        val rice = start(60)
        val eggs = start(61, "Eggs")
        clock.pass(62_000)
        timers.sync("service")
        assertEquals(listOf("Eggs", "Microwave"), timers.diary.value.map { it.label }.sorted())
        assertEquals("Eggs is done!", doneNotification(eggs)!!.title)

        timers.stop(rice.id)
        assertNull(doneNotification(rice))
        assertNotNull(doneNotification(eggs))
        assertEquals(TimerState.RINGING, now(eggs).state)
    }

    @Test
    fun aListenerMayChangeTheTimersOnTheSpot() {
        // A screen that stops a timer as soon as it hears that it rings: this happens in the middle of the change itself.
        val listener = CoroutineScope(Dispatchers.Unconfined)
        listener.launch { timers.timers.collect { all -> all.filter { it.state == TimerState.RINGING }.forEach { timers.stop(it.id) } } }
        val rice = start(60)
        val eggs = start(900, "Eggs")
        clock.pass(60_000)
        timers.sync("alarm")
        listener.cancel()

        assertEquals(listOf(eggs), timers.timers.value)
        assertNull(doneNotification(rice))
        assertEquals("only those of the eggs", 2, shadowOf(alarmManager).scheduledAlarms.size)
        assertEquals("it did ring", listOf("Microwave"), timers.diary.value.map { it.label })
        restartApp()
        assertEquals("on disk as well", listOf(eggs), timers.timers.value)
    }

    @Test
    fun aRingingTimerIsLookedAfter() {
        val timer = start(60)
        clock.pass(60_000)
        timers.sync("service")
        assertNull(alarm(TimerReceiver.ALARM, timer))
        assertEquals("very soon: does it really ring?", clock.elapsed() + 5_000, alarm(TimerReceiver.BACKUP, timer)!!.triggerAtMs)
        clock.pass(5_000)
        timers.sync("backup")
        assertEquals("then every minute", clock.elapsed() + 60_000, alarm(TimerReceiver.BACKUP, timer)!!.triggerAtMs)
    }

    @Test
    fun nobodyStopsIt() {
        val timer = start(60)
        clock.pass(60_000)
        timers.sync("alarm")
        clock.pass(9 * 60_000)
        timers.sync("service")
        assertEquals(TimerState.RINGING, now(timer).state)
        clock.pass(60_000)
        timers.sync("service")
        assertEquals("after ten minutes it gives up", TimerState.MISSED, now(timer).state)

        val note = doneNotification(timer)!!
        assertEquals("Microwave is done!", note.title)
        assertTrue(note.text, note.text.startsWith("Ready since ") && note.text.endsWith(". Then: Fluff it with a fork"))
        assertEquals("quietly", TimerNotifications.COUNTDOWN, note.channelId)
        assertNull(note.fullScreenIntent)
        assertTrue("counting up", note.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertEquals(timer.endWall, note.`when`)

        assertEquals("the first reminder", clock.elapsed() + 5 * 60_000, alarm(TimerReceiver.BACKUP, timer)!!.triggerAtMs)
        clock.pass(31 * 60_000)
        timers.sync("backup")
        assertNull("after the last reminder nothing is left to wake up for", alarm(TimerReceiver.BACKUP, timer))
        assertNotNull("but it is still written there", doneNotification(timer))
        assertEquals(1, timers.diary.value.size)
    }

    // ---------------------------------------------------------------- everything that can go wrong

    @Test
    fun theAppIsKilledWhileTheTimerRuns() {
        val timer = start(900)
        loseAllAlarms()
        clock.pass(300_000)
        restartApp()
        assertEquals(listOf(timer), timers.timers.value)
        assertEquals(600, TimerLogic.remainingSeconds(now(timer), clock))
        timers.sync("app")
        assertNotNull(alarm(TimerReceiver.ALARM, timer))
        assertNotNull(alarm(TimerReceiver.BACKUP, timer))
        assertEquals("Microwave", countdownNotification()!!.title)
    }

    @Test
    fun theAppIsKilledWhileItRings() {
        val timer = start(60)
        clock.pass(60_000)
        timers.sync("alarm")
        while (askedForService()) Unit
        clock.pass(3_000)
        restartApp()
        timers.sync("backup")
        assertEquals("it goes on ringing", TimerState.RINGING, now(timer).state)
        assertTrue(askedForService())
        assertEquals("but that is no second alarm", 1, timers.diary.value.size)
    }

    @Test
    fun anAlarmThatHasToStartTheAppGetsTheCredit() {
        val timer = start(60)
        clock.pass(60_300)
        restartApp()
        timers.sync("app") // every start of the app begins with this
        assertEquals(TimerState.RINGING, now(timer).state)
        assertEquals("app", timers.diary.value.single().path)
        clock.pass(200)
        timers.sync("alarm")
        assertEquals("alarm", timers.diary.value.single().path)
        assertEquals(300, timers.diary.value.single().lateMs)
        clock.pass(5_000)
        timers.sync("backup")
        assertEquals("alarm", timers.diary.value.single().path)
    }

    @Test
    fun thePhoneIsRestartedAndNotYetUnlocked() {
        val timer = start(1800)
        clock.pass(600_000)
        loseAllAlarms() // a phone forgets all alarms when it is switched off
        clock.reboot(offForMs = 40_000)
        phoneIsUnlocked(false)
        restartApp()
        timers.sync("boot")

        val again = now(timer)
        assertTrue(again.survivedReboot)
        assertEquals("switched off or not, the rice needs its time", 1800 - 600 - 40, TimerLogic.remainingSeconds(again, clock))
        assertEquals(timer.endWall, alarm(TimerReceiver.ALARM, timer)!!.triggerAtMs)
        assertEquals(clock.elapsed() + 1_160_000 + 2_000, alarm(TimerReceiver.BACKUP, timer)!!.triggerAtMs)

        clock.pass(1_160_000)
        timers.sync("alarm")
        assertEquals(TimerState.RINGING, now(timer).state)
        assertTrue("Android 17 may mute the service after a reboot, so the notification rings as well", doneNotification(timer)!!.ringsByItself)
    }

    @Test
    fun theTimerEndsWhileThePhoneIsOff() {
        val timer = start(60)
        clock.reboot(offForMs = 20 * 60_000)
        restartApp()
        timers.sync("boot")
        assertEquals("twenty minutes late, but it rings", TimerState.RINGING, now(timer).state)
        assertEquals("boot", timers.diary.value.single().path)
        assertEquals(19 * 60_000L, timers.diary.value.single().lateMs)
    }

    @Test
    fun theTimerEndedHoursAgo() {
        val timer = start(60)
        clock.reboot(offForMs = 9 * 3600_000L)
        restartApp()
        timers.sync("boot")
        assertEquals("in the middle of the night it is only written there", TimerState.MISSED, now(timer).state)
        assertEquals(TimerNotifications.COUNTDOWN, doneNotification(timer)!!.channelId)
        assertTrue("it never rang", timers.diary.value.isEmpty())
        assertTrue(shadowOf(alarmManager).scheduledAlarms.none { it.operation!!.sent.action == TimerReceiver.ALARM })
    }

    @Test
    fun aPhoneThatIsSlowToCountItsRebootsDoesNotFoolIt() {
        val timer = start(1800)
        clock.pass(600_000)
        clock.reboot(offForMs = 40_000, countLags = true)
        restartApp()
        timers.sync("boot")
        assertEquals("without a look at the other clock this would be fourteen hours", 1160, TimerLogic.remainingSeconds(now(timer), clock))
        assertEquals(clock.elapsed() + 1_160_000 + 2_000, alarm(TimerReceiver.BACKUP, timer)!!.triggerAtMs)
        assertTrue(now(timer).survivedReboot)
    }

    @Test
    fun theClockOfThePhoneIsChanged() {
        val timer = start(600)
        clock.pass(60_000)

        clock.changeWallClock(3_600_000)
        timers.sync("app")
        assertEquals("nine minutes are left, whatever time it is", 540, TimerLogic.remainingSeconds(now(timer), clock))
        assertEquals(clock.wall() + 540_000, alarm(TimerReceiver.ALARM, timer)!!.triggerAtMs)
        assertEquals(timer.endElapsed + 2_000, alarm(TimerReceiver.BACKUP, timer)!!.triggerAtMs)

        clock.changeWallClock(-7_200_000)
        timers.sync("app")
        assertEquals(clock.wall() + 540_000, alarm(TimerReceiver.ALARM, timer)!!.triggerAtMs)
        assertEquals("the countdown on the lock screen follows", clock.wall() + 540_000, countdownNotification()!!.`when`)

        clock.pass(540_000)
        timers.sync("service")
        assertEquals(TimerState.RINGING, now(timer).state)
        assertEquals("on time", 0, timers.diary.value.single().lateMs)

        clock.changeWallClock(5 * 3600_000L)
        timers.sync("app")
        assertEquals("a changed clock does not silence an alarm", TimerState.RINGING, now(timer).state)
    }

    @Test
    fun anAlarmThatComesTooEarlyIsSetAgain() {
        val timer = start(600)
        clock.pass(100_000)
        clock.changeWallClock(3_600_000) // the system now thinks the alarm is overdue and sends it at once
        val alarm = alarm(TimerReceiver.ALARM, timer)!!
        alarmManager.cancel(alarm.operation!!)
        timers.sync("alarm")
        assertEquals(TimerState.RUNNING, now(timer).state)
        assertEquals(clock.wall() + 500_000, alarm(TimerReceiver.ALARM, timer)!!.triggerAtMs)
    }

    @Test
    @Config(shadows = [NoAlarmsAtAll::class])
    fun whateverThePhoneRefusesTheRestStillWorks() {
        val timer = start(60)
        assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
        assertTrue("the service counts along", askedForService())
        assertEquals("Microwave", countdownNotification()!!.title)
        restartApp()
        assertEquals("and it is on disk", listOf(timer), timers.timers.value)
        clock.pass(60_000)
        timers.sync("service")
        assertNotNull(doneNotification(timer))
        assertEquals(1, timers.diary.value.size)
    }

    @Test
    fun theServiceMayNotStart() = ringsWithoutService(ServicesForbidden(app))

    @Test
    fun theServiceIsRefusedWithoutAWord() = ringsWithoutService(ServicesIgnored(app))

    private fun ringsWithoutService(phone: Context) {
        timers = KitchenTimers(phone, clock)
        val timer = start(60)
        assertEquals("the countdown is there without the service", "Microwave", countdownNotification()!!.title)
        assertFalse(countdownNotification()!!.ringsByItself)

        clock.pass(60_000)
        timers.sync("alarm")
        assertTrue("so the notification rings, over and over", doneNotification(timer)!!.ringsByItself)
        assertNotNull(doneNotification(timer)!!.fullScreenIntent)

        clock.pass(10 * 60_000)
        timers.sync("backup")
        assertFalse("it gives up as well", doneNotification(timer)!!.ringsByItself)
    }

    @Test
    fun theServiceDoesNotComeAlthoughItWasAllowedTo() {
        val timer = start(60)
        clock.pass(60_000)
        timers.sync("alarm")
        assertFalse("give it a moment", doneNotification(timer)!!.ringsByItself)
        clock.pass(5_000)
        timers.sync("backup")
        assertTrue(doneNotification(timer)!!.ringsByItself)
        timers.heard(true)
        assertFalse("here it is after all", doneNotification(timer)!!.ringsByItself)
    }

    @Test
    fun theDiaryKnowsHowThePhoneWasSleeping() {
        val phone = shadowOf(app.getSystemService(PowerManager::class.java))
        phone.setIsPowerSaveMode(true)
        phone.setIsDeviceIdleMode(true)
        start(60)
        clock.pass(60_050)
        timers.sync("alarm")
        val record = timers.diary.value.single()
        assertTrue(record.batterySaver)
        assertTrue(record.dozing)
        restartApp()
        assertEquals("written to disk", listOf(record), timers.diary.value)
    }

    @Test
    fun theDiaryDoesNotGrowForever() {
        repeat(60) {
            val timer = start(1, label = "$it")
            clock.pass(1_000)
            timers.sync("service")
            timers.stop(timer.id)
        }
        assertEquals("newest first", "59", timers.diary.value.first().label)
        assertEquals(50, timers.diary.value.size)
    }

    // ---------------------------------------------------------------- what the cook sees

    @Test
    fun theCountdownShowsTheNextTimerAndMentionsTheOthers() {
        start(900)
        val one = countdownNotification()!!
        assertEquals("Microwave", one.title)
        assertTrue(one.text, one.text.startsWith("Rice, ready at "))
        assertTrue("not today, so with the day: ${one.text}", one.text.contains("Fri"))
        assertTrue("counts down by itself", one.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(clock.wall() + 900_000, one.`when`)

        start(420, "Eggs")
        val two = countdownNotification()!!
        assertEquals("Eggs", two.title)
        assertEquals("2 timers", two.extras.getCharSequence(Notification.EXTRA_SUB_TEXT))
        val lines = two.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.map { it.toString() }
        assertEquals(2, lines.size)
        assertTrue(lines[1], lines[1].startsWith("Microwave (Rice): ready at "))
    }

    /** Wet fingers tap twice, and the timer in the title is another one by then. */
    @Test
    fun noButtonOfTheCountdownCanHitTheWrongTimer() {
        val rice = start(900)
        assertEquals("a running timer is only stopped where the app can ask", listOf("+1 min"), countdownNotification()!!.buttons)
        assertEquals(TimerReceiver.uri(rice.id), countdownNotification()!!.button("+1 min").data)
        val eggs = start(420, "Eggs")
        assertEquals(emptyList<String>(), countdownNotification()!!.buttons)
        timers.stop(eggs.id)
        assertEquals(TimerReceiver.uri(rice.id), countdownNotification()!!.button("+1 min").data)
    }

    @Test
    fun aRecipeWithoutANameReadsWellToo() {
        val timer = timers.start("trial", "wait", title = "", label = "Rice", next = "", seconds = 60)
        timers.start("trial", "wait2", title = "", label = "Eggs", next = "", seconds = 90)
        assertTrue(countdownNotification()!!.text.startsWith("ready at "))
        assertTrue(countdownNotification()!!.extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)!!.first().startsWith("Rice: ready at "))
        clock.pass(60_000)
        timers.sync("alarm")
        assertEquals("Rice is done!", doneNotification(timer)!!.title)
        assertEquals("", doneNotification(timer)!!.text)
    }

    @Test
    fun theTimerCheckOpensNoCookingPage() {
        val timer = timers.startSelfTest(15)
        assertEquals("", timer.trialId)
        clock.pass(15_000)
        timers.sync("service")
        val alarm = doneNotification(timer)!!
        assertEquals("Test alarm is done!", alarm.title)
        assertEquals("Timer check", alarm.text)
        assertEquals("", alarm.fullScreenIntent.sent.getStringExtra("trialId"))
        assertEquals("Test alarm", timers.diary.value.single().label)
    }

    /** Android refuses to start a service from the background, unless an alarm or the cook is the reason. */
    private class ServicesForbidden(base: Context) : ContextWrapper(base) {
        override fun startForegroundService(service: Intent?): ComponentName? = throw IllegalStateException("startForegroundService() not allowed")
    }

    /** What happens to an app that is "restricted" in the battery settings. */
    private class ServicesIgnored(base: Context) : ContextWrapper(base) {
        override fun startForegroundService(service: Intent?): ComponentName? = null
    }
}
