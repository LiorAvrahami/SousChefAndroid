package com.lioravrahami.souschef.timer

import android.content.Context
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

/**
 * All running kitchen timers. The one promise of this class: a started timer rings, on time, whatever the phone does
 * (screen off, deep sleep, battery saver, app swiped away, reboot, changed clock).
 *
 * Any number of timers can run at once; starting one never touches another. All calls are quick, safe on any
 * thread, and have taken effect (are written to disk and registered with the system) when they return.
 */
class KitchenTimers(context: Context, val clock: TimerClock = PhoneClock(context)) {
    private val vault = TimerVault(context)
    private val lock = Any()
    private val _timers = MutableStateFlow(vault.timers)
    private val _diary = MutableStateFlow(vault.diary)

    /** Running, ringing and missed timers, the one that ends first at the top. */
    val timers: StateFlow<List<KitchenTimer>> = _timers.asStateFlow()

    /** How punctual the last alarms were, newest first. */
    val diary: StateFlow<List<RingRecord>> = _diary.asStateFlow()

    /** Starts a timer for a page of a cooking session; replaces an earlier timer of the same page. */
    fun start(trialId: String, pageKey: String, title: String, label: String, next: String, seconds: Int): KitchenTimer {
        val timer = TimerLogic.start(UUID.randomUUID().toString(), trialId, pageKey, title, label, next, seconds, clock)
        change { all -> all.filterNot { it.trialId == trialId && it.pageKey == pageKey } + timer }
        return timer
    }

    /** Adds (or with a negative number removes) time. A finished timer starts again with [seconds]. */
    fun extend(timerId: String, seconds: Int) = change { all ->
        all.map { if (it.id == timerId) TimerLogic.extend(it, seconds, clock) else it }
    }

    /** Silences and removes a timer, finished or not. Returns it as it was, null if it no longer exists. */
    fun stop(timerId: String): KitchenTimer? {
        val timer = timers.value.firstOrNull { it.id == timerId } ?: return null
        change { all -> all.filterNot { it.id == timerId } }
        return timer
    }

    /** Removes all timers of a cooking session. */
    fun stopAllOf(trialId: String) = change { all -> all.filterNot { it.trialId == trialId } }

    fun find(trialId: String, pageKey: String): KitchenTimer? =
        timers.value.firstOrNull { it.trialId == trialId && it.pageKey == pageKey }

    /**
     * Looks at every timer: rings what is due, registers what is missing. Idempotent; called by every wake-up path
     * ([path] says which) and whenever the app comes to the front.
     */
    fun sync(path: String) = change { all ->
        all.map {
            when (TimerLogic.check(it, clock)) {
                TimerAction.RING -> it.copy(state = TimerState.RINGING, rangWall = clock.wall())
                TimerAction.REPORT -> it.copy(state = TimerState.MISSED)
                TimerAction.KEEP -> it
                TimerAction.NOTHING -> it
            }
        }
    }

    /** A short timer that belongs to no recipe, for "lock your phone and see whether it rings". */
    fun startSelfTest(seconds: Int = 15): KitchenTimer =
        start(trialId = "", pageKey = "self-test", title = "Timer check", label = "Test alarm", next = "", seconds = seconds)

    private fun change(block: (List<KitchenTimer>) -> List<KitchenTimer>) {
        synchronized(lock) {
            val old = _timers.value
            val new = block(old).sortedBy { it.endWall }
            if (new == old) return
            vault.timers = new
            _timers.value = new
        }
    }
}
