package com.lioravrahami.souschef.core.timer

import com.lioravrahami.souschef.core.units.AmountFormatter
import java.util.Locale

/** All decisions about timers, free of Android so that every corner case can be unit-tested. */
object TimerLogic {
    /** Wake-ups this much too early still count as on time (clock granularity). */
    const val EARLY_TOLERANCE_MS: Long = 300

    /** After a reboot, a timer that ended longer ago than this is reported quietly instead of ringing. */
    const val STALE_AFTER_MS: Long = 3L * 60 * 60 * 1000

    /** An alarm at most this late counts as on time in [punctuality]. */
    const val ON_TIME_MS: Long = 1_500

    fun start(
        id: String,
        trialId: String,
        pageKey: String,
        title: String,
        label: String,
        next: String,
        seconds: Int,
        clock: TimerClock,
        isMore: Boolean = false,
    ): KitchenTimer {
        val ms = seconds.coerceAtLeast(1) * 1000L
        return KitchenTimer(
            id = id,
            trialId = trialId,
            pageKey = pageKey,
            title = title,
            label = label,
            next = next,
            totalMs = ms,
            startedWall = clock.wall(),
            endWall = clock.wall() + ms,
            endElapsed = clock.elapsed() + ms,
            bootCount = clock.bootCount(),
            isMore = isMore,
        )
    }

    /** Milliseconds left; negative = overdue by that much. Uses the monotonic clock unless the phone was rebooted. */
    fun remainingMs(timer: KitchenTimer, clock: TimerClock): Long =
        if (timer.bootCount == clock.bootCount()) timer.endElapsed - clock.elapsed() else timer.endWall - clock.wall()

    /** Remaining whole seconds for a countdown display, rounded up, 0 when over. */
    fun remainingSeconds(timer: KitchenTimer, clock: TimerClock): Int {
        val ms = remainingMs(timer, clock)
        return if (ms <= 0) 0 else ((ms + 999) / 1000).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
    }

    /** 1.0 just started … 0.0 over. */
    fun fractionLeft(timer: KitchenTimer, clock: TimerClock): Float =
        if (timer.totalMs <= 0) 0f
        else (remainingMs(timer, clock).toDouble() / timer.totalMs).coerceIn(0.0, 1.0).toFloat()

    fun isDue(timer: KitchenTimer, clock: TimerClock): Boolean = remainingMs(timer, clock) <= EARLY_TOLERANCE_MS

    /**
     * Adds [seconds] (may be negative; at least one second stays). A finished timer starts again with [seconds] from now. While
     * it rang, the pot stayed on the stove, so that time belongs to the wait as well.
     */
    fun extend(timer: KitchenTimer, seconds: Int, clock: TimerClock): KitchenTimer {
        val remaining = remainingMs(timer, clock)
        val before = if (timer.state == TimerState.RUNNING) remaining.coerceAtLeast(0) else 0L
        val overdue = if (timer.state == TimerState.RINGING) (-remaining).coerceAtLeast(0) else 0L
        val left = (before + seconds * 1000L).coerceAtLeast(1000L)
        return timer.copy(
            totalMs = (timer.totalMs + overdue + left - before).coerceAtLeast(left),
            endWall = clock.wall() + left,
            endElapsed = clock.elapsed() + left,
            bootCount = clock.bootCount(),
            state = TimerState.RUNNING,
            rangWall = null,
        )
    }

    /**
     * What to offer when the food is not done although the wait is over: the rest if it was cut short after [waited] seconds,
     * otherwise about a fifth of the [planned] time, in a round number.
     */
    fun someMore(planned: Int, waited: Int?): Int {
        val rest = planned - (waited ?: planned)
        if (rest >= SOME_MORE.first()) return rest
        return SOME_MORE.lastOrNull { it <= planned / 4 } ?: SOME_MORE.first()
    }

    private val SOME_MORE = listOf(30, 60, 120, 180, 300, 600, 900, 1800, 3600)

    /** Re-anchors both end times to the current clocks: after a reboot, a changed wall clock or a time-zone jump. */
    fun reanchor(timer: KitchenTimer, clock: TimerClock): KitchenTimer {
        val left = remainingMs(timer, clock)
        val rebooted = timer.bootCount != clock.bootCount()
        return timer.copy(
            endWall = clock.wall() + left,
            endElapsed = clock.elapsed() + left,
            bootCount = clock.bootCount(),
            survivedReboot = timer.survivedReboot || rebooted,
        )
    }

    /** What to do with a stored timer when the app gets a chance to look (wake-up, boot, start, time change). */
    fun check(timer: KitchenTimer, clock: TimerClock): TimerAction = when {
        timer.state != TimerState.RUNNING -> TimerAction.NOTHING
        !isDue(timer, clock) -> TimerAction.KEEP
        remainingMs(timer, clock) < -STALE_AFTER_MS -> TimerAction.REPORT
        else -> TimerAction.RING
    }

    /** One line about punctuality: "Last 12 timers: all on time (latest 0.4 s late)". Null when [records] is empty. */
    fun punctuality(records: List<RingRecord>): String? {
        if (records.isEmpty()) return null
        val worst = records.maxOf { it.lateMs }.coerceAtLeast(0)
        val timers = if (records.size == 1) "Last timer" else "Last ${records.size} timers"
        val late = records.count { it.lateMs > ON_TIME_MS }
        val worstText = when {
            worst < 60_000 -> String.format(Locale.US, if (worst < 10_000) "%.1f s" else "%.0f s", worst / 1000.0)
            else -> AmountFormatter.duration((worst / 1000).toInt())
        }
        return if (late == 0) {
            "$timers: ${if (records.size == 1) "" else "all "}on time (at most $worstText late)"
        } else {
            "$timers: $late late, by up to $worstText"
        }
    }
}

enum class TimerAction {
    /** Not over yet: make sure all wake-ups are registered. */
    KEEP,

    /** Over: ring now. */
    RING,

    /** Over for hours (phone was off): mark as MISSED and tell quietly. */
    REPORT,

    /** Already ringing or missed: leave it. */
    NOTHING,
}
