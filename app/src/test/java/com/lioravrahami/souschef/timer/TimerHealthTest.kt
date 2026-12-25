package com.lioravrahami.souschef.timer

import android.app.ActivityManager
import android.app.Application
import android.app.NotificationManager
import android.app.NotificationManager.Policy
import android.content.ComponentName
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlarmManager

@RunWith(AndroidJUnit4::class)
@Config(sdk = [26, 34, 35], application = Application::class, shadows = [FullScreenSwitch::class])
class TimerHealthTest {
    private val health get() = TimerHealth(app)
    private val audio get() = app.getSystemService(AudioManager::class.java)

    private fun item(risk: TimerRisk) = health.check().single { it.risk == risk }
    private fun problems() = health.problems().map { it.risk }

    /** The settings app of the test phone has only the screens a test asks for. */
    private fun settingsHas(vararg actions: String) = actions.forEach { action ->
        val screen = ComponentName("com.android.settings", "Screen_" + action.substringAfterLast('.'))
        shadowOf(app.packageManager).addActivityIfNotPresent(screen)
        shadowOf(app.packageManager).addIntentFilterForActivity(
            screen,
            IntentFilter(action).apply {
                addCategory(Intent.CATEGORY_DEFAULT)
                if (action in ABOUT_THIS_APP) addDataScheme("package")
            },
        )
    }

    @Before
    fun aPhoneWithoutProblems() {
        TimerNotifications(app) // creates the channels, as the start of the app does
        shadowOf(app.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, true)
        ShadowAlarmManager.setCanScheduleExactAlarms(true)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 6, 0)
        FullScreenSwitch.on = true
        assertEquals(emptyList<TimerRisk>(), problems())
    }

    @Test
    fun everyRiskIsCheckedOnce() = assertEquals(TimerRisk.entries.sorted(), health.check().map { it.risk }.sorted())

    @Test
    fun notificationsAreOff() {
        settingsHas(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
        shadowOf(notificationManager).setNotificationsEnabled(false)
        assertEquals(listOf(TimerRisk.NOTIFICATIONS), problems())
        val fix = item(TimerRisk.NOTIFICATIONS).fix!!
        assertEquals(Settings.ACTION_APP_NOTIFICATION_SETTINGS, fix.action)
        assertEquals(app.packageName, fix.getStringExtra(Settings.EXTRA_APP_PACKAGE))
    }

    @Test
    fun onlyTheAlarmIsSilenced() {
        settingsHas(Settings.ACTION_APP_NOTIFICATION_SETTINGS, Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
        // The cook has turned "Alarm" down in the settings of the phone.
        notificationManager.getNotificationChannel(TimerNotifications.ALARM).importance = NotificationManager.IMPORTANCE_LOW
        assertEquals(listOf(TimerRisk.NOTIFICATIONS), problems())
        val fix = item(TimerRisk.NOTIFICATIONS).fix!!
        assertEquals("straight to the right switch", Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS, fix.action)
        assertEquals(TimerNotifications.ALARM, fix.getStringExtra(Settings.EXTRA_CHANNEL_ID))
    }

    @Test
    fun theBackupSoundIsGone() {
        notificationManager.getNotificationChannel(TimerNotifications.ALARM_LOUD).setSound(null, null)
        assertEquals(listOf(TimerRisk.NOTIFICATIONS), problems())
    }

    @Test
    @Config(sdk = [34, 35])
    fun exactAlarmsAreForbidden() {
        settingsHas(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
        ShadowAlarmManager.setCanScheduleExactAlarms(false)
        assertEquals(listOf(TimerRisk.EXACT_ALARMS), problems())
        val fix = item(TimerRisk.EXACT_ALARMS).fix!!
        assertEquals(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, fix.action)
        assertEquals("package:" + app.packageName, fix.dataString)
    }

    @Test
    @Config(sdk = [34, 35])
    fun theAlarmMayNotOpenItsPage() {
        settingsHas(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
        FullScreenSwitch.on = false
        assertEquals(listOf(TimerRisk.FULL_SCREEN), problems())
        assertEquals(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, item(TimerRisk.FULL_SCREEN).fix!!.action)
    }

    @Test
    fun thePhoneSavesBattery() {
        settingsHas(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
        shadowOf(app.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, false)
        assertEquals(listOf(TimerRisk.BATTERY), problems())
        val fix = item(TimerRisk.BATTERY).fix!!
        assertEquals("one tap", Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, fix.action)
        assertEquals("package:" + app.packageName, fix.dataString)
    }

    @Test
    @Config(sdk = [34, 35])
    fun theAppIsRestricted() {
        settingsHas(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        shadowOf(app.getSystemService(ActivityManager::class.java)).setBackgroundRestricted(true)
        assertEquals(listOf(TimerRisk.BATTERY), problems())
        assertEquals("the one-tap question cannot undo this", Settings.ACTION_APPLICATION_DETAILS_SETTINGS, item(TimerRisk.BATTERY).fix!!.action)
    }

    @Test
    fun theAlarmVolumeIsAlmostZero() {
        settingsHas(Settings.ACTION_SOUND_SETTINGS)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 1, 0)
        assertEquals(listOf(TimerRisk.VOLUME), problems())
        assertNotNull(item(TimerRisk.VOLUME).fix)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 2, 0)
        assertTrue(problems().isEmpty())
    }

    @Test
    fun doNotDisturbSilencesEverything() {
        settingsHas(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)
        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        assertEquals(listOf(TimerRisk.DO_NOT_DISTURB), problems())
        assertEquals(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS, item(TimerRisk.DO_NOT_DISTURB).fix!!.action)
        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALARMS)
        assertTrue("\"alarms only\" is fine", problems().isEmpty())
    }

    @Test
    @Config(sdk = [34, 35])
    fun doNotDisturbWithoutAlarms() {
        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        shadowOf(notificationManager).setConsolidatedNotificationPolicy(Policy(Policy.PRIORITY_CATEGORY_CALLS, 0, 0))
        assertEquals(listOf(TimerRisk.DO_NOT_DISTURB), problems())
        shadowOf(notificationManager).setConsolidatedNotificationPolicy(Policy(Policy.PRIORITY_CATEGORY_CALLS or Policy.PRIORITY_CATEGORY_ALARMS, 0, 0))
        assertTrue(problems().isEmpty())
    }

    @Test
    fun whatIsSilentComesBeforeWhatIsLate() {
        notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_NONE)
        audio.setStreamVolume(AudioManager.STREAM_ALARM, 1, 0)
        shadowOf(app.getSystemService(PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, false)
        shadowOf(notificationManager).setNotificationsEnabled(false)
        assertEquals(listOf(TimerRisk.DO_NOT_DISTURB, TimerRisk.VOLUME, TimerRisk.BATTERY, TimerRisk.NOTIFICATIONS), problems())
        assertNull("this phone has none of the screens", item(TimerRisk.VOLUME).fix)
    }

    private companion object {
        val ABOUT_THIS_APP = setOf(
            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        ) + if (Build.VERSION.SDK_INT >= 34) setOf(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT) else emptySet()
    }
}
