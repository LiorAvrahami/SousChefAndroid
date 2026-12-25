package com.lioravrahami.souschef.timer

import android.annotation.SuppressLint
import android.app.ActivityManager
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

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
    private val notifications = context.getSystemService(NotificationManager::class.java)
    private val alarms = context.getSystemService(AlarmManager::class.java)
    private val power = context.getSystemService(PowerManager::class.java)
    private val audio = context.getSystemService(AudioManager::class.java)
    private val activities = context.getSystemService(ActivityManager::class.java)
    private val thisApp: Uri = Uri.fromParts("package", context.packageName, null)

    /** All checks, most serious first: what makes an alarm silent, then what makes it late, then what makes it easy to overlook. */
    fun check(): List<TimerCheckItem> = listOf(doNotDisturb(), volume(), exactAlarms(), battery(), notifications(), fullScreen())

    /** The risks that need attention right now, most serious first. */
    fun problems(): List<TimerCheckItem> = check().filter { !it.ok }

    private fun doNotDisturb(): TimerCheckItem {
        val silent = when (notifications.currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_NONE -> true
            NotificationManager.INTERRUPTION_FILTER_PRIORITY -> Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                notifications.consolidatedNotificationPolicy.priorityCategories and NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS == 0
            else -> false
        }
        return item(TimerRisk.DO_NOT_DISTURB, !silent, Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS), Intent(Settings.ACTION_SOUND_SETTINGS))
    }

    /** The alarm raises a low volume by itself ([AlarmSound]), but a phone can refuse that. */
    private fun volume(): TimerCheckItem {
        val volume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        val ok = volume > audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) * ALMOST_ZERO
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            item(TimerRisk.VOLUME, ok, Intent(Settings.Panel.ACTION_VOLUME), Intent(Settings.ACTION_SOUND_SETTINGS))
        } else {
            item(TimerRisk.VOLUME, ok, Intent(Settings.ACTION_SOUND_SETTINGS))
        }
    }

    private fun exactAlarms(): TimerCheckItem =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            item(TimerRisk.EXACT_ALARMS, alarms.canScheduleExactAlarms(), Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, thisApp), appSettings())
        } else {
            TimerCheckItem(TimerRisk.EXACT_ALARMS, ok = true, fix = null)
        }

    @SuppressLint("BatteryLife") // a rule of the store, and this app is not in the store
    private fun battery(): TimerCheckItem {
        // "Restricted" in the battery settings is worse than the normal saving, and only that screen can undo it.
        val restricted = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && activities.isBackgroundRestricted
        val ok = !restricted && power.isIgnoringBatteryOptimizations(context.packageName)
        return if (restricted) {
            item(TimerRisk.BATTERY, ok, appSettings())
        } else {
            item(
                TimerRisk.BATTERY, ok,
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, thisApp), Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
            )
        }
    }

    private fun notifications(): TimerCheckItem {
        val appPage = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        // From Android 13 on this includes the permission to show any.
        if (!notifications.areNotificationsEnabled()) return item(TimerRisk.NOTIFICATIONS, false, appPage, appSettings())
        val silenced = listOf(TimerNotifications.ALARM, TimerNotifications.ALARM_LOUD)
            .mapNotNull(notifications::getNotificationChannel)
            .firstOrNull(::isSilenced)
            ?: return item(TimerRisk.NOTIFICATIONS, true, appPage)
        val channelPage = Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, silenced.id)
        return item(TimerRisk.NOTIFICATIONS, false, channelPage, appPage)
    }

    /** Only "high" pops up and opens the alarm page. The backup channel must also still have its sound. */
    private fun isSilenced(channel: NotificationChannel): Boolean =
        channel.importance < NotificationManager.IMPORTANCE_HIGH || channel.id == TimerNotifications.ALARM_LOUD && channel.sound == null

    private fun fullScreen(): TimerCheckItem =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            item(TimerRisk.FULL_SCREEN, notifications.canUseFullScreenIntent(), Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, thisApp), appSettings())
        } else {
            TimerCheckItem(TimerRisk.FULL_SCREEN, ok = true, fix = null)
        }

    private fun appSettings() = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, thisApp)

    /** The first of [screens] this phone really has; not every maker has all of them. */
    private fun item(risk: TimerRisk, ok: Boolean, vararg screens: Intent) =
        TimerCheckItem(risk, ok, screens.firstOrNull { it.resolveActivity(context.packageManager) != null })

    private companion object {
        /** One step on most phones. */
        const val ALMOST_ZERO = 0.15
    }
}
