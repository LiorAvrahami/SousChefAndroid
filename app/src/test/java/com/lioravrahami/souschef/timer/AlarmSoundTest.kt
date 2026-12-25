package com.lioravrahami.souschef.timer

import android.app.Application
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowMediaPlayer
import org.robolectric.shadows.ShadowToneGenerator
import org.robolectric.shadows.util.DataSource
import java.io.IOException

@RunWith(AndroidJUnit4::class)
@Config(sdk = [26, 35], application = Application::class)
class AlarmSoundTest {
    private val audio get() = app.getSystemService(AudioManager::class.java)
    private val sound = AlarmSound(app, TimerVault(app))
    private lateinit var players: List<MediaPlayer>

    private val alarmSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
    private val notificationSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
    private val ringtone = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)

    @Before
    fun aPhoneWithSounds() {
        players = soundsCanBePlayed()
        for (name in listOf(Settings.System.ALARM_ALERT, Settings.System.NOTIFICATION_SOUND, Settings.System.RINGTONE)) choose(name, "content://media/$name")
    }

    @After
    fun quiet() = sound.release()

    private fun choose(setting: String, uri: String?) = Settings.System.putString(app.contentResolver, setting, uri)
    private fun cannotPlay(vararg uris: Uri) = uris.forEach { ShadowMediaPlayer.addException(DataSource.toDataSource(app, it), IOException("gone")) }
    private fun alarmVolume() = audio.getStreamVolume(AudioManager.STREAM_ALARM)
    private fun setAlarmVolume(volume: Int) = audio.setStreamVolume(AudioManager.STREAM_ALARM, volume, 0)
    private fun vibrator(): Vibrator =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) app.getSystemService(VibratorManager::class.java).defaultVibrator
        else @Suppress("DEPRECATION") app.getSystemService(Vibrator::class.java)

    private fun ring() {
        sound.start()
        letTheAlarmPlay()
    }

    private fun played(): Uri = shadowOf(players.last()).sourceUri

    @Test
    fun itPlaysTheAlarmSoundOfThePhoneOverAndOver() {
        ring()
        assertEquals(alarmSound, played())
        assertTrue(players.single().isLooping)
        assertTrue(players.single().isSounding)
        assertEquals(AudioAttributes.USAGE_ALARM, shadowOf(audio).lastAudioFocusRequest.audioFocusRequest.audioAttributes.usage)
        assertEquals("others pause only for now", AudioManager.AUDIOFOCUS_GAIN_TRANSIENT, shadowOf(audio).lastAudioFocusRequest.audioFocusRequest.focusGain)
        sound.stop()
        letTheAlarmPlay()
        assertEquals(ShadowMediaPlayer.State.END, shadowOf(players.single()).state)
        assertNotNull("and may go on now", shadowOf(audio).lastAbandonedAudioFocusRequest)
    }

    @Test
    fun ifOneSoundIsBrokenTheNextOneRings() {
        cannotPlay(alarmSound)
        ring()
        assertEquals(notificationSound, played())
        assertTrue(players.last().isSounding)
    }

    @Test
    fun theSoundThatCameWithTheAppIsAlwaysThere() {
        cannotPlay(alarmSound, notificationSound, ringtone)
        ring()
        assertEquals("android.resource://com.lioravrahami.souschef/raw/alarm", played().toString())
        assertTrue(players.last().isSounding)
        app.contentResolver.openAssetFileDescriptor(played(), "r")!!.use { assertTrue("${it.length} bytes", it.length in 1_000..100_000) }
    }

    @Test
    fun withoutAnySoundItBeeps() {
        cannotPlay(alarmSound, notificationSound, ringtone, AlarmSound.bundled(app))
        ring()
        letTheAlarmPlay(3_100)
        assertEquals("a beep every second", 4, ShadowToneGenerator.getPlayedTones().size)
        sound.stop()
        letTheAlarmPlay(3_000)
        assertEquals(4, ShadowToneGenerator.getPlayedTones().size)
    }

    @Test
    fun aSoundThatBreaksWhilePlayingIsReplaced() {
        ring()
        shadowOf(players.single()).invokeErrorListener(MediaPlayer.MEDIA_ERROR_SERVER_DIED, 0)
        letTheAlarmPlay()
        assertEquals(notificationSound, played())
        assertTrue(players.last().isSounding)
    }

    @Test
    fun whoeverHasSwitchedTheAlarmSoundOffStillHearsTheTimer() {
        choose(Settings.System.ALARM_ALERT, null)
        ring()
        assertEquals(notificationSound, played())
    }

    @Test
    fun beforeTheFirstUnlockOnlyTheOwnSoundIsUsed() {
        phoneIsUnlocked(false)
        ring()
        assertEquals(AlarmSound.bundled(app), played())
    }

    @Test
    fun itIsAudibleAtOnceAndFullAfterAFewSeconds() {
        ring()
        val player = shadowOf(players.single())
        assertEquals(0.4f, player.leftVolume, 0.001f)
        letTheAlarmPlay(2_000)
        assertTrue("${player.leftVolume}", player.leftVolume in 0.5f..0.9f)
        letTheAlarmPlay(3_000)
        assertEquals(1f, player.leftVolume, 0f)
        assertEquals(1f, player.rightVolume, 0f)
    }

    @Test
    fun itVibratesUntilItIsStopped() {
        ring()
        assertTrue(shadowOf(vibrator()).isVibrating)
        assertArrayEquals(AlarmSound.VIBRATION, shadowOf(vibrator()).pattern)
        assertEquals("from the start again", 0, shadowOf(vibrator()).repeat)
        sound.stop()
        letTheAlarmPlay()
        assertTrue(shadowOf(vibrator()).isCancelled)
    }

    @Test
    fun aVeryLowAlarmVolumeIsRaisedAndRestored() {
        assertEquals(7, audio.getStreamMaxVolume(AudioManager.STREAM_ALARM))
        setAlarmVolume(1)
        ring()
        assertEquals(5, alarmVolume())
        sound.stop()
        letTheAlarmPlay()
        assertEquals(1, alarmVolume())
    }

    /** Android plays alarms to where a call is: into the ear. */
    @Test
    fun duringACallItIsLowAtFirst() {
        for (call in listOf(AudioManager.MODE_IN_CALL, AudioManager.MODE_IN_COMMUNICATION)) {
            audio.mode = call
            setAlarmVolume(1)
            ring()
            letTheAlarmPlay(10_000)
            val player = shadowOf(players.last())
            assertEquals(0.125f, player.leftVolume, 0f)
            assertEquals("not raised either", 1, alarmVolume())
            assertTrue("but it buzzes", shadowOf(vibrator()).isVibrating)

            letTheAlarmPlay(20_000)
            assertEquals("the phone lies on the table and nobody has noticed", 1f, player.leftVolume, 0f)
            assertEquals(5, alarmVolume())
            sound.stop()
            letTheAlarmPlay()
            assertEquals(1, alarmVolume())
        }
    }

    @Test
    fun aCallOnTheSpeakerIsNoReasonToWhisper() {
        audio.mode = AudioManager.MODE_IN_CALL
        @Suppress("DEPRECATION")
        audio.isSpeakerphoneOn = true
        ring()
        letTheAlarmPlay(6_000)
        assertEquals(1f, shadowOf(players.last()).leftVolume, 0f)
    }

    @Test
    fun afterTheCallItIsLoudAtOnce() {
        audio.mode = AudioManager.MODE_IN_CALL
        ring()
        letTheAlarmPlay(3_000)
        audio.mode = AudioManager.MODE_NORMAL
        letTheAlarmPlay(6_000)
        assertEquals(1f, shadowOf(players.last()).leftVolume, 0f)

        audio.mode = AudioManager.MODE_IN_CALL // the next call comes in while it rings
        letTheAlarmPlay(3_000)
        assertEquals(0.125f, shadowOf(players.last()).leftVolume, 0f)
    }

    @Test
    fun onlyItsOwnSoundCounts() {
        systemHears(1)
        assertFalse("another alarm rings", sound.isHeard())
        ring()
        assertTrue(sound.isHeard())
        assertFalse("that one was a notification", sound.isHeard(others = 1))
        systemHears(2)
        assertTrue(sound.isHeard(others = 1))
        systemHears(0)
        assertFalse("muted by the phone", sound.isHeard())
        sound.stop()
        letTheAlarmPlay()
        systemHears(1)
        assertFalse(sound.isHeard())
    }

    @Test
    fun aNormalAlarmVolumeIsNotTouched() {
        setAlarmVolume(3)
        ring()
        assertEquals(3, alarmVolume())
        sound.stop()
        letTheAlarmPlay()
        assertEquals(3, alarmVolume())
    }

    @Test
    fun theVolumeKeysHaveTheLastWord() {
        setAlarmVolume(1)
        ring()
        setAlarmVolume(2)
        sound.stop()
        letTheAlarmPlay()
        assertEquals(2, alarmVolume())
    }

    @Test
    fun theOldVolumeComesBackEvenIfTheAppDiesMeanwhile() {
        // What an app that was killed while ringing leaves behind.
        TimerVault(app).borrowedVolume = 1
        setAlarmVolume(5)

        ring()
        assertEquals(5, alarmVolume())
        sound.stop()
        letTheAlarmPlay()
        assertEquals(1, alarmVolume())
        assertNull(TimerVault(app).borrowedVolume)
    }

    @Test
    fun oneAlarmEndsWhileTheNextBegins() {
        ring()
        sound.stop()
        sound.start()
        letTheAlarmPlay()
        assertFalse(players.first().isSounding)
        assertTrue(players.last().isSounding)
        letTheAlarmPlay(5_000)
        assertEquals("it swells as well", 1f, shadowOf(players.last()).leftVolume, 0f)
    }
}
