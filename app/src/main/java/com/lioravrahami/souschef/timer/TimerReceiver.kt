package com.lioravrahami.souschef.timer

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.core.os.UserManagerCompat
import com.lioravrahami.souschef.AppContainer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * The ears of the timers: their alarms ([WakeUps]), the buttons on their notifications, and everything that can upset an
 * alarm: a reboot, an update of the app, a changed clock or time zone, a changed permission. All of it ends in the same check.
 * Works before the phone is unlocked for the first time after a reboot.
 */
class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val timers = AppContainer.from(context).timers
        val timerId = intent.data?.lastPathSegment.orEmpty()
        when (intent.action) {
            ALARM -> timers.sync("alarm")
            BACKUP, EARLY -> timers.sync("backup")
            STOP -> stop(context, timerId)
            MORE -> timers.extend(timerId, 60)
            Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED -> timers.sync("boot")
            else -> timers.sync("app")
        }
    }

    /**
     * The session wants to know how long the wait really took, so it does the stopping where it can. But silence must never
     * depend on the database: whatever happens there, the timer is stopped in the end. Not moved to another thread, because
     * those may all be busy working out an experiment.
     */
    private fun stop(context: Context, timerId: String) {
        val app = AppContainer.from(context)
        if (!UserManagerCompat.isUserUnlocked(context)) {
            app.timers.stop(timerId)
            return
        }
        val result = goAsync()
        app.scope.launch(Dispatchers.Main.immediate) {
            try {
                app.sessions.stopTimer(timerId)
            } catch (e: Exception) {
                Log.e(TAG, "Could not note down the end of a wait", e)
            } finally {
                app.timers.stop(timerId)
                result?.finish()
            }
        }
    }

    companion object {
        const val ALARM = "com.lioravrahami.souschef.timer.ALARM"
        const val BACKUP = "com.lioravrahami.souschef.timer.BACKUP"
        const val EARLY = "com.lioravrahami.souschef.timer.EARLY"
        const val STOP = "com.lioravrahami.souschef.timer.STOP"
        const val MORE = "com.lioravrahami.souschef.timer.MORE"

        /** Makes the pending intents of different timers different: the system compares action and data, not extras. */
        fun uri(timerId: String): Uri = Uri.Builder().scheme("souschef").authority("timer").appendPath(timerId).build()

        /** What an alarm or a button of a timer sends. */
        internal fun press(context: Context, action: String, timerId: String): PendingIntent =
            checkNotNull(pressing(context, action, timerId, PendingIntent.FLAG_UPDATE_CURRENT))

        /** The same, but null if nobody has asked for it yet (or it was cancelled). */
        internal fun existing(context: Context, action: String, timerId: String): PendingIntent? =
            pressing(context, action, timerId, PendingIntent.FLAG_NO_CREATE)

        private fun pressing(context: Context, action: String, timerId: String, flag: Int): PendingIntent? = PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, TimerReceiver::class.java).setAction(action).setData(uri(timerId)),
            flag or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
