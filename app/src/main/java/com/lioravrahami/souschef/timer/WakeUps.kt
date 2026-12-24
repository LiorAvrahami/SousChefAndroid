package com.lioravrahami.souschef.timer

import android.app.AlarmManager
import android.content.Context
import android.util.Log
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.timer.TimerReceiver.Companion.existing
import com.lioravrahami.souschef.timer.TimerReceiver.Companion.press

/**
 * Asks the system to wake the app at the right moments. Every timer gets several alarms that do not depend on each other:
 *
 * - `ALARM`, at the end, on the wall clock. An alarm-clock alarm is the strongest kind there is: it ends deep sleep and
 *   neither battery saver nor "restricted" apps are an obstacle.
 * - `BACKUP`, two seconds later, on the clock that nobody can change. It also looks after a finished timer: if the app dies
 *   while ringing, this brings it back.
 * - `EARLY`, for long timers only, shortly before the end, so that [TimerService] stays awake from then on.
 */
internal class WakeUps(private val context: Context, private val clock: TimerClock, private val plan: TimerPlan) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /** Registers everything for [timers] and removes what belonged to timers that no longer exist. */
    fun update(timers: List<KitchenTimer>, before: List<KitchenTimer>) {
        val ids = timers.map { it.id }
        before.filter { it.id !in ids }.forEach { gone -> attempt("remove the alarms of ${gone.label}") { KINDS.forEach { cancel(it, gone) } } }
        timers.forEach { attempt("set the alarms of ${it.label}") { register(it, unchanged = it in before) } }
    }

    private fun register(timer: KitchenTimer, unchanged: Boolean) {
        val left = TimerLogic.remainingMs(timer, clock)
        when (timer.state) {
            TimerState.RUNNING -> {
                // Registering again repairs an alarm that got lost. But the system moves any alarm that is less than five
                // seconds away to five seconds from now, so close to the end this would make a good alarm late.
                val leaveAlone = unchanged && left < TOO_CLOSE_MS
                if (!(leaveAlone && isSet(TimerReceiver.ALARM, timer))) ringAt(timer)
                if (!(leaveAlone && isSet(TimerReceiver.BACKUP, timer))) {
                    wake(TimerReceiver.BACKUP, timer, timer.endElapsed + BACKUP_AFTER_MS)
                }
                if (plan.isLong(timer) && left > TimerPlan.LAST_STRETCH_MS) {
                    wake(TimerReceiver.EARLY, timer, timer.endElapsed - TimerPlan.LAST_STRETCH_MS)
                } else {
                    cancel(TimerReceiver.EARLY, timer)
                }
            }
            TimerState.RINGING, TimerState.MISSED -> {
                cancel(TimerReceiver.ALARM, timer)
                cancel(TimerReceiver.EARLY, timer)
                val nextLook = when {
                    timer.state == TimerState.MISSED -> plan.nextChangeIn(timer)
                    plan.ringingFor(timer) < FIRST_LOOK_MS -> FIRST_LOOK_MS
                    else -> LOOK_EVERY_MS
                }
                if (nextLook != null) wake(TimerReceiver.BACKUP, timer, clock.elapsed() + nextLook) else cancel(TimerReceiver.BACKUP, timer)
            }
        }
    }

    /** The alarm at the end of [timer], in the strongest way the phone allows. */
    private fun ringAt(timer: KitchenTimer) {
        val operation = press(context, TimerReceiver.ALARM, timer.id)
        val show = TimerNotifications.open(context, timer)
        firstThatWorks(
            { alarms.setAlarmClock(AlarmManager.AlarmClockInfo(timer.endWall, show), operation) },
            { alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.endWall, operation) },
            { alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, timer.endWall, operation) },
        )
    }

    private fun wake(kind: String, timer: KitchenTimer, atElapsed: Long) {
        val operation = press(context, kind, timer.id)
        firstThatWorks(
            { alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, atElapsed, operation) },
            { alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, atElapsed, operation) },
        )
    }

    /** Exact alarms can be forbidden, in general or by the maker of the phone. A slightly late alarm beats a crash. */
    private fun firstThatWorks(vararg ways: () -> Unit) {
        for (way in ways) {
            try {
                return way()
            } catch (e: RuntimeException) {
                Log.w(TAG, "The phone refused an alarm, trying a weaker one", e)
            }
        }
    }

    /** The system forgets the pending intents of an app together with its alarms, for example when the app is force-stopped. */
    private fun isSet(kind: String, timer: KitchenTimer): Boolean = existing(context, kind, timer.id) != null

    private fun cancel(kind: String, timer: KitchenTimer) {
        val operation = existing(context, kind, timer.id) ?: return
        alarms.cancel(operation)
        operation.cancel()
    }

    companion object {
        const val BACKUP_AFTER_MS = 2_000L
        const val FIRST_LOOK_MS = 5_000L
        const val LOOK_EVERY_MS = 60_000L
        private const val TOO_CLOSE_MS = 6_000L
        private val KINDS = listOf(TimerReceiver.ALARM, TimerReceiver.BACKUP, TimerReceiver.EARLY)
    }
}
