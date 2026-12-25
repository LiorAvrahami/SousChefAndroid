package com.lioravrahami.souschef.core.timer

import kotlinx.serialization.Serializable

@Serializable
enum class TimerState {
    RUNNING,

    /** Time is up and the alarm sounds. */
    RINGING,

    /** Time is up, the alarm gave up after a while, and the cook has not reacted yet. */
    MISSED,
}

/**
 * A running (or finished, unacknowledged) wait. Self-contained: ringing needs nothing but this
 * record, so it works before the database can be opened (for example right after a reboot).
 */
@Serializable
data class KitchenTimer(
    val id: String,
    /** The cooking session it belongs to; "" for the self-test. */
    val trialId: String,
    /** The page of the cook plan it belongs to. */
    val pageKey: String,
    /** Recipe name. */
    val title: String,
    /** What is waiting: "Microwave". */
    val label: String,
    /** What comes next, shown (and spoken) when it rings: "Fluff with a fork". May be blank. */
    val next: String = "",
    /** Full length in ms, extensions included. */
    val totalMs: Long,
    val startedWall: Long,
    /** When it ends, on the wall clock ... */
    val endWall: Long,
    /** ... and on the monotonic clock of boot [bootCount]. The monotonic one wins while it is valid. */
    val endElapsed: Long,
    val bootCount: Int,
    val state: TimerState = TimerState.RUNNING,
    /** When it really started ringing (wall clock). */
    val rangWall: Long? = null,
    /** The phone was restarted while it ran. */
    val survivedReboot: Boolean = false,
    /** Started for some more of a wait that was over already ("not done yet"), so it adds to what this batch has had. */
    val isMore: Boolean = false,
)

/** The two clocks of a phone. */
interface TimerClock {
    /** `System.currentTimeMillis()`: can be changed by the user or the network. */
    fun wall(): Long

    /** `SystemClock.elapsedRealtime()`: never jumps, restarts at 0 on boot. */
    fun elapsed(): Long

    /** `Settings.Global.BOOT_COUNT`: tells whether an elapsed time is still comparable. */
    fun bootCount(): Int
}

/** One entry of the reliability diary: how punctual an alarm really was. */
@Serializable
data class RingRecord(
    val label: String,
    val dueWall: Long,
    val lateMs: Long,
    /** Which of the independent wake-up paths came first: "alarm", "backup", "service", "app", "boot". */
    val path: String,
    val batterySaver: Boolean = false,
    val dozing: Boolean = false,
)
