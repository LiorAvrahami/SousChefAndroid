package com.lioravrahami.souschef.timer

import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState

/**
 * What a timer needs from the phone at this moment, worked out from nothing but its record and the clock. Because nothing
 * is remembered on the side, every way to wake up comes to the same answer, even in an app that was started just for it.
 *
 * A finished timer rings until the cook stops it. After [alarmMs] it gives up (it is then *missed*) and only reminds:
 * a short ring every few minutes, for half an hour.
 */
internal class TimerPlan(private val clock: TimerClock, private val alarmMs: () -> Long) {

    /** Whether [TimerService] has something to do for this timer: count, ring or remind. */
    fun needsService(timer: KitchenTimer): Boolean = nextChangeIn(timer) != null

    /** Whether the alarm must be sounding right now. */
    fun isLoud(timer: KitchenTimer): Boolean = when (timer.state) {
        TimerState.RUNNING -> false
        TimerState.RINGING -> true
        TimerState.MISSED -> timer.rangWall != null && missedFor(timer).let { inReminder(it) }
    }

    /** Whether a ringing timer has rung long enough. */
    fun givesUp(timer: KitchenTimer): Boolean = ringingFor(timer).let { it >= SURELY_RINGS_MS && it >= alarmMs() }

    /** Milliseconds until the timer needs something else than now; null when nothing is left to do for it. */
    fun nextChangeIn(timer: KitchenTimer): Long? = when (timer.state) {
        TimerState.RUNNING -> TimerLogic.remainingMs(timer, clock).coerceAtLeast(0)
        // The first minute rings in any case. That spares opening the settings, which can be slow, at the worst moment.
        TimerState.RINGING -> ringingFor(timer).let { (if (it < SURELY_RINGS_MS) SURELY_RINGS_MS else alarmMs()) - it }.coerceAtLeast(0)
        TimerState.MISSED -> {
            val missed = missedFor(timer)
            when {
                timer.rangWall == null -> null // found hours later: that is told quietly
                inReminder(missed) -> REMINDER_MS - missed % REMIND_EVERY_MS
                missed / REMIND_EVERY_MS < REMINDERS -> REMIND_EVERY_MS - missed % REMIND_EVERY_MS
                else -> null
            }
        }
    }

    /** How long the alarm has been ringing. Independent of changes to the phone's clock. */
    fun ringingFor(timer: KitchenTimer): Long =
        -TimerLogic.remainingMs(timer, clock) - ((timer.rangWall ?: timer.endWall) - timer.endWall)

    /**
     * Whether to keep the processor awake, which makes [TimerService] punctual to the blink. Always, except during the
     * long hours of a sourdough: that would cost too much battery, so there only the last stretch counts.
     */
    fun keepsAwake(timer: KitchenTimer): Boolean = when (timer.state) {
        TimerState.RUNNING -> !isLong(timer) || TimerLogic.remainingMs(timer, clock) <= LAST_STRETCH_MS
        else -> needsService(timer)
    }

    fun isLong(timer: KitchenTimer): Boolean = timer.totalMs > LONG_MS

    private fun missedFor(timer: KitchenTimer): Long = (ringingFor(timer) - alarmMs()).coerceAtLeast(0)

    private fun inReminder(missedFor: Long): Boolean =
        missedFor / REMIND_EVERY_MS in 1..REMINDERS && missedFor % REMIND_EVERY_MS < REMINDER_MS

    companion object {
        /** Timers up to this length keep the processor awake all the time. */
        const val LONG_MS = 2 * 60 * 60_000L

        /** Longer ones do so from this long before the end. */
        const val LAST_STRETCH_MS = 5 * 60_000L

        const val REMIND_EVERY_MS = 5 * 60_000L
        const val REMINDER_MS = 10_000L
        const val REMINDERS = 6L

        /** No setting makes an alarm shorter than this. */
        private const val SURELY_RINGS_MS = 60_000L
    }
}
