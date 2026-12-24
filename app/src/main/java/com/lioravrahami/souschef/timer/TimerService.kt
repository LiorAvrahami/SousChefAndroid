package com.lioravrahami.souschef.timer

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat
import com.lioravrahami.souschef.AppContainer
import com.lioravrahami.souschef.core.timer.KitchenTimer

/**
 * Runs while any timer runs or rings. It keeps the app alive and the processor awake, looks at the timers in the very moment
 * one of them ends, and makes the noise. It decides nothing: [KitchenTimers] knows which timers there are, [TimerPlan] what
 * they need, and this class does it, over again whenever something changes ([refresh]).
 *
 * Everything here happens on the main thread, so that starting, stopping and changing can never overtake each other.
 */
class TimerService : Service() {
    private val timers by lazy { AppContainer.from(this).timers }
    private val sound by lazy { AlarmSound(this, TimerVault(this)) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val processor by lazy {
        power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "SousChef:timer").apply { setReferenceCounted(false) }
    }
    private val handler = Handler(Looper.getMainLooper())
    private val look = Runnable { timers.sync("service") }
    private val listen = Runnable(::checkThatItIsNoticed)

    /** The notification this service holds on to; without one the system would not let it live. */
    private var anchor: Int? = null

    /** Every start has to be answered by going to the foreground, also when it is there already. */
    private var isAnswered = false
    private var lastStart = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        current = this
        isAnswered = false
        refresh()
        // Sticky: if the system kills the app for its memory, it starts this service again, with a null intent.
        return if (current == this) START_STICKY else START_NOT_STICKY
    }

    /** The app was swiped away. Some phones clear its alarms then, so set them again while there is time. */
    override fun onTaskRemoved(rootIntent: Intent?) = timers.sync("service")

    override fun onDestroy() {
        val stoppedFromOutside = current == this
        if (stoppedFromOutside) current = null
        handler.removeCallbacksAndMessages(null)
        sound.release()
        if (processor.isHeld) processor.release()
        if (stoppedFromOutside) timers.sync("service")
        super.onDestroy()
    }

    /** Brings notification, noise, processor and the next look at the clock in line with the timers. */
    private fun refresh() {
        val all = timers.current
        val plan = timers.plan
        val next = all.mapNotNull(plan::nextChangeIn).minOrNull()
        // First of all: a service started for the foreground that does not get there is a crash, whatever it wants to do next.
        if (!stayInForeground(all) || next == null) return leave(all)

        if (all.any(plan::isLoud)) {
            sound.start()
            handler.removeCallbacks(listen)
            handler.postDelayed(listen, LISTEN_AFTER_MS)
        } else {
            beQuiet()
        }

        handler.removeCallbacks(look)
        handler.postDelayed(look, next.coerceAtLeast(BLINK_MS))
        if (all.any(plan::keepsAwake)) processor.acquire(next + SPARE_MS) else if (processor.isHeld) processor.release()
    }

    /**
     * Holds on to one of the notifications, and to the same one for as long as it is wanted: the system takes the one away that
     * is let go. [KitchenTimers] keeps their text up to date; doing that here as well would be too many updates for Android,
     * which then drops some.
     */
    private fun stayInForeground(all: List<KitchenTimer>): Boolean {
        if (isAnswered && anchor in TimerNotifications.idsFor(all)) return true
        val shown = timers.display().entries
        val (id, notification) = (shown.firstOrNull { it.key == anchor } ?: shown.firstOrNull())?.toPair()
            ?: (TimerNotifications.COUNTDOWN_ID to TimerNotifications.placeholder(this))
        val there = try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(id, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
                // A phone can also refuse without a word, for example if the app is "restricted" in the battery settings.
                foregroundServiceType != ServiceInfo.FOREGROUND_SERVICE_TYPE_NONE
            } else {
                startForeground(id, notification)
                true
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "The timer service may not go to the foreground", e)
            false
        }
        isAnswered = there
        if (there) anchor = id else timers.heard(false)
        return there
    }

    private fun leave(all: List<KitchenTimer>) {
        current = null
        beQuiet()
        handler.removeCallbacks(look)
        if (processor.isHeld) processor.release()
        // The notification of a missed timer stays there without the service.
        val stays = anchor in TimerNotifications.idsFor(all)
        ServiceCompat.stopForeground(this, if (stays) ServiceCompat.STOP_FOREGROUND_DETACH else ServiceCompat.STOP_FOREGROUND_REMOVE)
        // With the id of the last start, this does nothing if another start is already on its way.
        stopSelf(lastStart)
    }

    private fun beQuiet() {
        handler.removeCallbacks(listen)
        sound.stop()
    }

    /** Shortly after the noise started: is it really there, and is the screen on? If not, there are other ways. */
    private fun checkThatItIsNoticed() {
        timers.heard(sound.isHeard(others = timers.soundsOfNotifications))
        // Normally the notification has opened the alarm page by now. A phone that does not allow that still gets its screen lit.
        if (!power.isInteractive) {
            @Suppress("DEPRECATION")
            power.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "SousChef:screen")
                .acquire(SCREEN_ON_MS)
        }
    }

    companion object {
        private const val LISTEN_AFTER_MS = 2_000L
        private const val SCREEN_ON_MS = 20_000L
        private const val SPARE_MS = 60_000L
        private const val BLINK_MS = 20L

        /** The service that is up, if any. Changed on the main thread only. */
        @Volatile private var current: TimerService? = null

        val isRunning: Boolean get() = current != null

        /**
         * Tells the service to look at the timers again; starts it if there is something to do.
         *
         * [byTheCook]: the cook has just started a timer in the app. Then it is started again even if it is there already,
         * because Android grants more to a service that was started by a person: one that has been running since a reboot
         * may be muted by Android 17.
         */
        internal fun refresh(context: Context, timers: KitchenTimers, byTheCook: Boolean) = onMainThread {
            val service = current
            when {
                service != null && !byTheCook -> service.refresh()
                timers.current.none(timers.plan::needsService) -> Unit
                startIn(context) -> Unit // it looks at the timers as soon as it is up
                service != null -> service.refresh()
                else -> timers.heard(false)
            }
        }

        /** False if the phone refuses. That is normal in the background; when the time has come, an alarm may start the service. */
        private fun startIn(context: Context): Boolean = try {
            context.startForegroundService(Intent(context, TimerService::class.java)) != null
        } catch (e: RuntimeException) {
            Log.w(TAG, "The timer service may not start now", e)
            false
        }

        private fun onMainThread(block: () -> Unit) {
            val task = Runnable { attempt("update the timer service", block) }
            if (Looper.myLooper() == Looper.getMainLooper()) task.run() else Handler(Looper.getMainLooper()).post(task)
        }
    }
}
