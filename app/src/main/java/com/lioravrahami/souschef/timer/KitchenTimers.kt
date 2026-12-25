package com.lioravrahami.souschef.timer

import android.app.Notification
import android.content.Context
import android.os.PowerManager
import androidx.core.os.UserManagerCompat
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.RingRecord
import com.lioravrahami.souschef.core.timer.TimerAction
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import kotlin.math.abs

/**
 * All running kitchen timers. The one promise of this class: a started timer rings, on time, whatever the phone does
 * (screen off, deep sleep, battery saver, app swiped away, reboot, changed clock).
 *
 * Any number of timers can run at once; starting one never touches another. All calls are quick, safe on any
 * thread, and have taken effect (are written to disk and registered with the system) when they return.
 *
 * This class keeps the state. Several ways lead from there to the alarm, none of them depends on another, and it does not matter
 * which one is first, because all of them end in [sync]: the alarms of [WakeUps], the watch of [TimerService], and the app
 * itself whenever it is started or opened.
 */
class KitchenTimers(private val context: Context, val clock: TimerClock = PhoneClock(context)) {
    private val vault = TimerVault(context)
    private val power = context.getSystemService(PowerManager::class.java)
    private val ringDiary = RingDiary(vault, clock, power)
    private val handover = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SousChef:handover").apply { setReferenceCounted(false) }
    internal val plan = TimerPlan(clock, ::alarmMs)
    private val wakeUps = WakeUps(context, clock, plan)
    private val notifications = TimerNotifications(context)

    private val lock = Any()

    /** The timers as they are. [timers] hears of a change last, when everything has followed it (see [change]). */
    @Volatile internal var current: List<KitchenTimer> = vault.timers
        private set
    private val _timers = MutableStateFlow(current)

    /** [TimerService] cannot be heard, so the notifications have to make the noise. */
    private var loudNotifications = false

    /** Running, ringing and missed timers, the one that ends first at the top. */
    val timers: StateFlow<List<KitchenTimer>> = _timers.asStateFlow()

    /** How punctual the last alarms were, newest first. */
    val diary: StateFlow<List<RingRecord>> get() = ringDiary.records

    /** Starts a timer for a page of a cooking session; replaces an earlier timer of the same page. [isMore]: see [KitchenTimer.isMore]. */
    fun start(
        trialId: String, pageKey: String, title: String, label: String, next: String, seconds: Int, isMore: Boolean = false,
    ): KitchenTimer {
        val timer = TimerLogic.start(UUID.randomUUID().toString(), trialId, pageKey, title, label, next, seconds, clock, isMore)
        change(byTheCook = true) { all -> all.filterNot { it.trialId == trialId && it.pageKey == pageKey } + timer }
        return timer
    }

    /** Adds (or with a negative number removes) time. A finished timer starts again with [seconds]. */
    fun extend(timerId: String, seconds: Int) {
        change { all -> all.map { if (it.id == timerId) TimerLogic.extend(it, seconds, clock) else it } }
    }

    /** Silences and removes a timer, finished or not. Returns it as it was, null if it no longer exists. */
    fun stop(timerId: String): KitchenTimer? {
        val timer = current.firstOrNull { it.id == timerId }
        if (timer == null) {
            notifications.clear(timerId) // somebody pressed its button, so its notification is a leftover
        } else {
            change { all -> all.filterNot { it.id == timerId } }
        }
        return timer
    }

    /** Removes all timers of a cooking session, also those that still run: only for a cook who has just been told so. */
    fun stopAllOf(trialId: String) {
        change { all -> all.filterNot { it.trialId == trialId } }
    }

    /** Silences what has ended in a cooking session. What still runs goes on: something may be in the oven. */
    fun stopFinishedOf(trialId: String) {
        change { all -> all.filterNot { it.trialId == trialId && it.state != TimerState.RUNNING } }
    }

    fun find(trialId: String, pageKey: String): KitchenTimer? =
        current.firstOrNull { it.trialId == trialId && it.pageKey == pageKey }

    /**
     * Looks at every timer: rings what is due, registers what is missing. Idempotent; called by every wake-up path
     * ([path] says which) and whenever the app comes to the front.
     */
    fun sync(path: String) {
        // Whoever woke the phone keeps it awake only until this returns. The service needs a moment longer to take over.
        if (current.isNotEmpty()) handover.acquire(HANDOVER_MS)
        synchronized(lock) {
            val rang = ringing(current).map { it.id }
            val now = change { all -> all.map { look(anchored(it)) } }
            attempt("write the diary") { ringDiary.note(ringing(now).filter { it.id !in rang }, path) }
            // Told to ring a while ago and still not up: something is wrong with the service, so do not count on it.
            if (!TimerService.isRunning && ringing(current).any { plan.ringingFor(it) > SERVICE_STARTS_WITHIN_MS }) heard(false)
        }
    }

    /** A short timer that belongs to no recipe, for "lock your phone and see whether it rings". */
    fun startSelfTest(seconds: Int = 15): KitchenTimer =
        start(trialId = "", pageKey = "self-test", title = "Timer check", label = "Test alarm", next = "", seconds = seconds)

    /** What has to be on display outside of the app right now, by notification id. */
    internal fun display(): Map<Int, Notification> = synchronized(lock) { notifications.all(current, loudNotifications) }

    /** How many alarm sounds the notifications make on their own right now. The system plays only one of them at a time. */
    internal val soundsOfNotifications: Int
        get() = synchronized(lock) { if (ringing(current).any { loudNotifications || it.survivedReboot }) 1 else 0 }

    /** Told by [TimerService]: whether its alarm can be heard. If not, the notifications ring by themselves. */
    internal fun heard(yes: Boolean) {
        synchronized(lock) {
            val loud = !yes && ringing(current).isNotEmpty()
            if (loud == loudNotifications) return
            loudNotifications = loud
            notifications.show(current, before = current, loud)
        }
    }

    private fun ringing(all: List<KitchenTimer>): List<KitchenTimer> = all.filter { it.state == TimerState.RINGING }

    /**
     * Changes the list and makes everything else follow: first what the cook hears and sees, then the alarms and the disk.
     * Whoever watches [timers] is told at the very end, because a listener may make the next change right there and then.
     */
    private fun change(byTheCook: Boolean = false, block: (List<KitchenTimer>) -> List<KitchenTimer>): List<KitchenTimer> = synchronized(lock) {
        val old = current
        val new = block(old).sortedBy { it.endWall }
        current = new
        if (ringing(new).isEmpty()) loudNotifications = false
        TimerService.refresh(context, this, byTheCook)
        attempt("show the timers") { notifications.show(new, before = old, loudNotifications) }
        wakeUps.update(new, before = old)
        if (new != old) attempt("save the timers") { vault.timers = new }
        _timers.value = new
        new
    }

    /** What a timer turns into when somebody looks at it. */
    private fun look(timer: KitchenTimer): KitchenTimer = when (TimerLogic.check(timer, clock)) {
        TimerAction.KEEP -> timer
        TimerAction.RING -> timer.copy(state = TimerState.RINGING, rangWall = timer.endWall - TimerLogic.remainingMs(timer, clock))
        TimerAction.REPORT -> timer.copy(state = TimerState.MISSED)
        TimerAction.NOTHING -> if (timer.state == TimerState.RINGING && plan.givesUp(timer)) timer.copy(state = TimerState.MISSED) else timer
    }

    /** [timer] with end times that are right on both clocks, also after a reboot or when the phone's clock was changed. */
    private fun anchored(timer: KitchenTimer): KitchenTimer {
        // The phone's count of its reboots may lag behind right after one. But a clock that never jumps can only show a time
        // before the start of the timer if it has started from zero again.
        val rebooted = timer.bootCount != clock.bootCount() || clock.elapsed() < timer.endElapsed - timer.totalMs
        val moved = TimerLogic.reanchor(if (rebooted) timer.copy(bootCount = clock.bootCount() - 1) else timer, clock)
        val jump = moved.endWall - timer.endWall
        // The two clocks always drift apart a little, which is no reason to set all alarms again.
        return if (rebooted || abs(jump) > DRIFT_MS) moved.copy(rangWall = timer.rangWall?.plus(jump)) else timer
    }

    /** How long an alarm rings before it gives up. The settings are encrypted until the phone is unlocked. */
    private fun alarmMs(): Long {
        val minutes = runCatching {
            if (UserManagerCompat.isUserUnlocked(context)) AppContainer.from(context).settings.now.alarmMinutes else null
        }.getOrNull()
        return (minutes ?: ALARM_MINUTES) * 60_000L
    }

    private companion object {
        /** Used while the settings cannot be read. */
        const val ALARM_MINUTES = 10
        const val HANDOVER_MS = 10_000L
        const val SERVICE_STARTS_WITHIN_MS = 1_500L

        /** Less than [TimerLogic.EARLY_TOLERANCE_MS]: an alarm that comes too early must always be set again. */
        const val DRIFT_MS = 200L
    }
}
