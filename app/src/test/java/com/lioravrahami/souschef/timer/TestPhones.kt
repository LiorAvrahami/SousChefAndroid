package com.lioravrahami.souschef.timer

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.os.Build
import android.os.UserManager
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadows.ShadowAlarmManager
import org.robolectric.shadows.ShadowNotificationManager
import org.robolectric.shadows.ShadowService
import org.robolectric.shadows.ShadowUserManager

/*
 * Phones that behave in ways Robolectric does not offer. Use as `@Config(shadows = [...])`.
 */

/**
 * The app is started before the phone is unlocked for the first time, as after a reboot. Then it does nothing but look after
 * its timers, so whatever a test sees has been done without recipes, settings or database.
 */
@Implements(UserManager::class)
class StartsLocked : ShadowUserManager() {
    @Implementation
    override fun isUserUnlocked(): Boolean = unlocked

    companion object {
        /** Back to false after every test. */
        var unlocked = false
    }
}

/** Exact alarms were forbidden to the app. What Android really does then is throw. */
@Implements(AlarmManager::class)
class NoExactAlarms : ShadowAlarmManager() {
    @Implementation
    override fun setAlarmClock(info: AlarmManager.AlarmClockInfo, operation: PendingIntent): Unit = refuse()

    @Implementation
    override fun setExactAndAllowWhileIdle(type: Int, triggerAtMs: Long, operation: PendingIntent): Unit = refuse()

    private fun refuse(): Nothing = throw SecurityException("needs to hold android.permission.SCHEDULE_EXACT_ALARM")
}

/** Something is badly wrong with this phone: it takes no alarm of any kind. */
@Implements(AlarmManager::class)
class NoAlarmsAtAll : ShadowAlarmManager() {
    @Implementation
    override fun setAlarmClock(info: AlarmManager.AlarmClockInfo, operation: PendingIntent): Unit = refuse()

    @Implementation
    override fun setExactAndAllowWhileIdle(type: Int, triggerAtMs: Long, operation: PendingIntent): Unit = refuse()

    @Implementation
    override fun setAndAllowWhileIdle(type: Int, triggerAtMs: Long, operation: PendingIntent): Unit = refuse()

    private fun refuse(): Nothing = throw IllegalStateException("Maximum limit of concurrent alarms 500 reached")
}

/** The service may be started but not go to the foreground: Android can refuse at the last moment. */
@Implements(Service::class)
class NoForeground : ShadowService() {
    @Implementation
    override fun startForeground(id: Int, notification: Notification): Unit = refuse()

    @Implementation(minSdk = Build.VERSION_CODES.Q)
    override fun startForeground(id: Int, notification: Notification, foregroundServiceType: Int): Unit = refuse()

    private fun refuse(): Nothing = throw IllegalStateException("Service.startForeground() not allowed due to mAllowStartForeground false")
}

/** The same without a word: the service believes that it is in the foreground. */
@Implements(Service::class)
class ForegroundIgnored : ShadowService() {
    @Implementation
    override fun startForeground(id: Int, notification: Notification) = Unit

    @Implementation(minSdk = Build.VERSION_CODES.Q)
    override fun startForeground(id: Int, notification: Notification, foregroundServiceType: Int) = Unit
}

/** Has the switch "full screen notifications" of Android 14. */
@Implements(NotificationManager::class)
class FullScreenSwitch : ShadowNotificationManager() {
    @Implementation(minSdk = Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    fun canUseFullScreenIntent(): Boolean = on

    companion object {
        var on = true
    }
}
