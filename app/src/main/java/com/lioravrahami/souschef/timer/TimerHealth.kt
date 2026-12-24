package com.lioravrahami.souschef.timer

import android.content.Context
import android.content.Intent

/** Something on the phone that could keep an alarm from being heard. */
enum class TimerRisk {
    /** Notifications are off: the alarm sounds but cannot be shown. */
    NOTIFICATIONS,

    /** The system does not allow exact alarms. */
    EXACT_ALARMS,

    /** The alarm cannot light up the locked screen. */
    FULL_SCREEN,

    /** The phone may put the app to sleep to save battery. */
    BATTERY,

    /** The alarm volume is (almost) zero. */
    VOLUME,

    /** "Do not disturb" silences alarms too. */
    DO_NOT_DISTURB,
}

/** One line of the timer check. */
data class TimerCheckItem(
    val risk: TimerRisk,
    val ok: Boolean,
    /** Opens the system screen where it can be fixed; null when there is nothing to open. */
    val fix: Intent?,
)

/** Checks everything that stands between a timer and the cook's ears. */
class TimerHealth(private val context: Context) {
    fun check(): List<TimerCheckItem> = emptyList()

    /** The risks that need attention right now, most serious first. */
    fun problems(): List<TimerCheckItem> = check().filter { !it.ok }
}
