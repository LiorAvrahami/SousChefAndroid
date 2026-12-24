package com.lioravrahami.souschef.timer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.text.format.DateUtils
import androidx.core.app.NotificationCompat
import com.lioravrahami.souschef.MainActivity
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerState
import com.lioravrahami.souschef.timer.TimerReceiver.Companion.press

/**
 * What the cook sees of the timers outside of the app: one notification that counts the running timers down, and one for
 * every finished timer. They are the same whether or not [TimerService] is running; the service only holds on to one of them.
 *
 * A finished timer never reuses the countdown's notification: the system opens the big alarm page only for a new one.
 */
internal class TimerNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        attempt("create the notification channels", ::createChannels)
    }

    /**
     * Everything that has to be on display for [timers], by notification id. With [loud], ringing notifications make the
     * noise themselves. After a reboot they always do, in addition to the service: Android 17 may mute a service that was
     * started while booting.
     */
    fun all(timers: List<KitchenTimer>, loud: Boolean): Map<Int, Notification> = buildMap {
        val running = timers.filter { it.state == TimerState.RUNNING }
        if (running.isNotEmpty()) put(COUNTDOWN_ID, countdown(running))
        timers.forEach {
            when (it.state) {
                TimerState.RUNNING -> Unit
                TimerState.RINGING -> put(idOf(it.id), ringing(it, loud || it.survivedReboot))
                TimerState.MISSED -> put(idOf(it.id), missed(it))
            }
        }
    }

    /** Puts [timers] on display and takes away what only belonged to [before]. */
    fun show(timers: List<KitchenTimer>, before: List<KitchenTimer>, loud: Boolean) {
        (idsFor(before) - idsFor(timers)).forEach(manager::cancel)
        for ((id, notification) in all(timers, loud)) attempt("show a notification") { manager.notify(id, notification) }
    }

    /** Takes the "is done" notification of a timer away. */
    fun clear(timerId: String) = manager.cancel(idOf(timerId))

    /**
     * There is no button to stop a timer that still runs: a stray touch would end it without a word, and nothing would ring.
     * A tap opens the app, which asks. With several timers there are no buttons at all, because the first timer changes, and a
     * button must not change its meaning under the finger.
     */
    private fun countdown(running: List<KitchenTimer>): Notification {
        val next = running.first()
        val builder = builder(COUNTDOWN, next)
            .setContentTitle(next.label)
            .setContentText(listOf(next.title, "ready at ${time(next.endWall)}").filled().joinToString(", "))
            .setChronometerCountDown(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setOnlyAlertOnce(true)
        if (running.size == 1) {
            builder.addAction(0, "+1 min", press(context, TimerReceiver.MORE, next.id))
        } else {
            builder.setSubText("${running.size} timers")
            builder.setStyle(
                NotificationCompat.InboxStyle().also { style ->
                    running.forEach { style.addLine("${nameOf(it)}: ready at ${time(it.endWall)}") }
                },
            )
        }
        return builder.build()
    }

    private fun ringing(timer: KitchenTimer, loud: Boolean): Notification =
        finished(if (loud) ALARM_LOUD else ALARM, timer)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setFullScreenIntent(open(context, timer), true)
            // A silent one must not pop up again whenever it is refreshed; a loud one must, or it would stay silent.
            .setOnlyAlertOnce(!loud)
            .addAction(0, "STOP", press(context, TimerReceiver.STOP, timer.id))
            .addAction(0, "+1 min", press(context, TimerReceiver.MORE, timer.id))
            .build()
            .also { if (loud) it.flags = it.flags or Notification.FLAG_INSISTENT }

    private fun missed(timer: KitchenTimer): Notification =
        finished(COUNTDOWN, timer)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setOnlyAlertOnce(true)
            .addAction(0, "OK", press(context, TimerReceiver.STOP, timer.id))
            .build()

    /** "Microwave is done!", with a clock that counts how long ago. */
    private fun finished(channel: String, timer: KitchenTimer): NotificationCompat.Builder {
        val then = if (timer.next.isBlank()) "" else "Then: ${timer.next}"
        val since = if (timer.state == TimerState.MISSED) "Ready since ${time(timer.endWall)}" else ""
        val text = listOf(since, then.ifEmpty { timer.title }).filled().joinToString(". ")
        return builder(channel, timer)
            .setContentTitle("${timer.label} is done!")
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setSubText(timer.title.takeIf { then.isNotEmpty() })
            // Recent Android lets people swipe away even this one. That means "I have seen it", and an alarm without a
            // stop button would be a nuisance.
            .setDeleteIntent(press(context, TimerReceiver.STOP, timer.id))
    }

    private fun builder(channel: String, timer: KitchenTimer) = NotificationCompat.Builder(context, channel)
        .setSmallIcon(ICON)
        .setColor(AMBER)
        .setWhen(timer.endWall)
        .setShowWhen(true)
        .setUsesChronometer(true)
        .setOngoing(true)
        .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
        .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        .setContentIntent(open(context, timer))

    /** "Eggs (Shakshuka)": several recipes can cook at once. */
    private fun nameOf(timer: KitchenTimer): String = if (timer.title.isBlank()) timer.label else "${timer.label} (${timer.title})"

    private fun List<String>.filled() = filter { it.isNotBlank() }

    /** "19:42", or "Fri 07:30" when it is not today. */
    private fun time(wall: Long): String {
        val day = if (DateUtils.isToday(wall)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
        return DateUtils.formatDateTime(context, wall, DateUtils.FORMAT_SHOW_TIME or day)
    }

    private fun createChannels() {
        val countdown = NotificationChannel(COUNTDOWN, "Running timers", NotificationManager.IMPORTANCE_LOW).apply {
            description = "Counts down while something is cooking."
            setShowBadge(false)
        }
        val alarm = NotificationChannel(ALARM, "Alarm", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Lights up the screen when a timer is done. The app plays the sound itself."
            setSound(null, null)
            enableVibration(false)
        }
        // The last resort must not depend on anything: neither on the phone's own sounds nor on the app running.
        val loud = NotificationChannel(ALARM_LOUD, "Alarm (backup sound)", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Rings by itself if the phone does not let the app play the alarm."
            setSound(AlarmSound.bundled(context), AlarmSound.ATTRIBUTES)
            enableVibration(true)
            vibrationPattern = AlarmSound.VIBRATION
        }
        val channels = listOf(countdown, alarm, loud)
        channels.forEach { it.lockscreenVisibility = Notification.VISIBILITY_PUBLIC }
        manager.createNotificationChannels(channels)
        CHANNELS_OF_VERSION_1.forEach(manager::deleteNotificationChannel)
    }

    companion object {
        const val COUNTDOWN = "timers_running"
        const val ALARM = "timers_alarm"
        const val ALARM_LOUD = "timers_alarm_loud"
        private val CHANNELS_OF_VERSION_1 = listOf("timer_alarm", "timer_alarm_ringing", "cooking_session")

        const val COUNTDOWN_ID = 4101
        private const val ICON = android.R.drawable.ic_lock_idle_alarm
        private const val AMBER = 0xFFA84300.toInt()

        /** The notification of a finished timer. Far away from all small, hand-picked ids. */
        fun idOf(timerId: String): Int = 0x40000000 or (timerId.hashCode() and 0x3fffffff)

        /** The ids of everything that has to be on display for [timers]. */
        fun idsFor(timers: List<KitchenTimer>): Set<Int> =
            timers.mapTo(mutableSetOf()) { if (it.state == TimerState.RUNNING) COUNTDOWN_ID else idOf(it.id) }

        /** A started service must show something, even if the last timer was stopped while it was starting. */
        fun placeholder(context: Context): Notification = NotificationCompat.Builder(context, COUNTDOWN)
            .setSmallIcon(ICON)
            .setContentTitle("No timer is running")
            .build()

        /** Opens the page the timer belongs to; for the timer check, which belongs to no recipe, just the app. */
        fun open(context: Context, timer: KitchenTimer): PendingIntent = PendingIntent.getActivity(
            context,
            0,
            MainActivity.intent(context, timer.trialId).setData(TimerReceiver.uri(timer.id)),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}
