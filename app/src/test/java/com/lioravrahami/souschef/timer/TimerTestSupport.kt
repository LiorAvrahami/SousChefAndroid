package com.lioravrahami.souschef.timer

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.HandlerThread
import android.os.UserManager
import androidx.test.core.app.ApplicationProvider
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerClock
import org.junit.Assert.assertTrue
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowMediaPlayer
import java.time.Duration

/** A phone whose two clocks do what the test wants. */
class FakeClock(
    private var wall: Long = 1_800_000_000_000,
    private var elapsed: Long = 50_000_000,
    private var boots: Int = 7,
) : TimerClock {
    override fun wall() = wall
    override fun elapsed() = elapsed
    override fun bootCount() = boots

    fun pass(ms: Long) {
        wall += ms
        elapsed += ms
    }

    /** Somebody, or the network, sets the clock of the phone. */
    fun changeWallClock(byMs: Long) {
        wall += byMs
    }

    /** With [countLags], the phone has not counted the reboot yet when the app gets to run. */
    fun reboot(offForMs: Long, countLags: Boolean = false) {
        wall += offForMs
        elapsed = 25_000
        if (!countLags) boots++
    }
}

val app: Context get() = ApplicationProvider.getApplicationContext()

val alarmManager: AlarmManager get() = app.getSystemService(AlarmManager::class.java)
val notificationManager: NotificationManager get() = app.getSystemService(NotificationManager::class.java)

/** The alarms registered with the system, by what they are for (e.g. [TimerReceiver.ALARM]) and timer. */
fun alarm(kind: String, timer: KitchenTimer): ShadowAlarmManager.ScheduledAlarm? =
    shadowOf(alarmManager).scheduledAlarms.singleOrNull { it.operation!!.sent.action == kind && it.operation!!.sent.data == TimerReceiver.uri(timer.id) }

/** All alarms of the app are gone, and the app does not know: force-stop, or an overeager "phone cleaner". */
fun loseAllAlarms() {
    shadowOf(alarmManager).scheduledAlarms.forEach {
        alarmManager.cancel(it.operation!!)
        it.operation!!.cancel()
    }
    assertTrue(shadowOf(alarmManager).scheduledAlarms.isEmpty())
}

val PendingIntent.sent: Intent get() = shadowOf(this).savedIntent

/** The notification of a finished timer. */
fun doneNotification(timer: KitchenTimer): Notification? = shadowOf(notificationManager).getNotification(TimerNotifications.idOf(timer.id))
fun countdownNotification(): Notification? = shadowOf(notificationManager).getNotification(TimerNotifications.COUNTDOWN_ID)

val Notification.title: String get() = extras.getCharSequence(Notification.EXTRA_TITLE).toString()
val Notification.text: String get() = extras.getCharSequence(Notification.EXTRA_TEXT).toString()
val Notification.ringsByItself: Boolean get() = channelId == TimerNotifications.ALARM_LOUD && flags and Notification.FLAG_INSISTENT != 0

val Notification.buttons: List<String> get() = actions.orEmpty().map { it.title.toString() }

/** What pressing the button with this label sends. */
fun Notification.button(label: String): Intent = actions.single { it.title == label }.actionIntent.sent

fun phoneIsUnlocked(unlocked: Boolean) = shadowOf(app.getSystemService(UserManager::class.java)).setUserUnlocked(unlocked)

// ---------------------------------------------------------------- noise

/** Every sound file can be played, and the test sees every player that is created. */
fun soundsCanBePlayed(): List<MediaPlayer> {
    val players = mutableListOf<MediaPlayer>()
    ShadowMediaPlayer.setMediaInfoProvider { ShadowMediaPlayer.MediaInfo(2_400, 0) }
    ShadowMediaPlayer.setCreateListener { player, _ -> players += player }
    return players
}

/** What the system tells about the sounds that are playing, those of notifications included. */
fun systemHears(alarms: Int) =
    shadowOf(app.getSystemService(AudioManager::class.java)).setActivePlaybackConfigurationsFor(List(alarms) { AlarmSound.ATTRIBUTES })

/** The alarm sound works on a thread of its own: let it finish, and swell for as long as [ms]. */
fun letTheAlarmPlay(ms: Long = 0) {
    val newest = Thread.getAllStackTraces().keys.filterIsInstance<HandlerThread>().filter { it.name == "SousChef alarm" }.maxBy { it.id }
    shadowOf(newest.looper).idleFor(Duration.ofMillis(ms))
}

val MediaPlayer.isSounding: Boolean get() = shadowOf(this).isReallyPlaying
