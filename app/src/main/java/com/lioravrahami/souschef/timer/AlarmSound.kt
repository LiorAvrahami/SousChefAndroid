package com.lioravrahami.souschef.timer

import android.content.ContentResolver
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.os.UserManagerCompat
import com.lioravrahami.souschef.R
import kotlin.math.ceil

/**
 * The noise: a sound that swells to full volume, vibration, and an alarm volume that can be heard across a kitchen.
 *
 * If one sound cannot be played the next one is tried, down to plain beeps. All of it happens on a thread of its own, because
 * opening a sound file may take its time and [TimerService] has to stay able to act. Must be started from a running
 * foreground service: since Android 17 all of this silently does nothing in the background.
 */
internal class AlarmSound(private val context: Context, private val vault: TimerVault) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val vibrator: Vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService(VibratorManager::class.java).defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
    }
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT).setAudioAttributes(ATTRIBUTES).build()
    private val thread = HandlerThread("SousChef alarm").apply { start() }
    private val handler = Handler(thread.looper)

    @Volatile private var wanted = false

    /** A sound has been set going. Whether the phone lets it out is another question. */
    @Volatile private var isPlaying = false
    private var hasRaisedVolume = false
    private var lowFor = 0L
    private var player: MediaPlayer? = null
    private var beeper: ToneGenerator? = null
    private var volume = 0f

    fun start() {
        if (wanted) return
        wanted = true
        handler.post {
            if (!wanted) return@post
            attempt("vibrate", ::vibrate)
            hasRaisedVolume = false
            lowFor = 0
            if (!isAtTheEar) raiseVolumeOnce()
            attempt("quiet other apps") { audio.requestAudioFocus(focus) }
            play(sounds())
        }
    }

    fun stop() {
        if (!wanted) return
        wanted = false
        handler.post {
            silence()
            attempt("stop vibrating") { vibrator.cancel() }
            attempt("let other apps play again") { audio.abandonAudioFocusRequest(focus) }
            attempt("restore the volume", ::restoreVolume)
        }
    }

    /** Silence for good. */
    fun release() {
        stop()
        thread.quitSafely()
    }

    /**
     * Whether this sound is really there right now, according to the system and not only to this class. [others]: how many
     * alarms the app makes in another way; they must not be mistaken for this one.
     */
    fun isHeard(others: Int = 0): Boolean =
        isPlaying && audio.activePlaybackConfigurations.count { it.audioAttributes.usage == AudioAttributes.USAGE_ALARM } > others

    /** During a call Android plays alarms to where the call is: into the ear, unless the phone is on speaker. */
    @Suppress("DEPRECATION") // Its successor needs a permission to say the same.
    private val isAtTheEar: Boolean
        get() = (audio.mode == AudioManager.MODE_IN_CALL || audio.mode == AudioManager.MODE_IN_COMMUNICATION) && !audio.isSpeakerphoneOn

    // ---------------------------------------------------------------- sound

    /** The alarm sound the cook has chosen for the phone, then other sounds of the phone, then the one that came with the app. */
    private fun sounds(): List<Uri> {
        val own = bundled(context)
        // Before the first unlock after a reboot, sounds the cook has added are still encrypted.
        if (!UserManagerCompat.isUserUnlocked(context)) return listOf(own)
        val chosen = listOf(RingtoneManager.TYPE_ALARM, RingtoneManager.TYPE_NOTIFICATION, RingtoneManager.TYPE_RINGTONE).filter {
            // Null when "None" is chosen: fine for waking up, not for a pan on the stove.
            runCatching { RingtoneManager.getActualDefaultRingtoneUri(context, it) }.getOrNull() != null
        }
        return chosen.map(RingtoneManager::getDefaultUri) + own
    }

    private fun play(sounds: List<Uri>) {
        if (!wanted) return
        val sound = sounds.firstOrNull() ?: return beep.run()
        val others = sounds.drop(1)
        try {
            val next = MediaPlayer()
            player = next
            next.setAudioAttributes(ATTRIBUTES)
            next.setDataSource(context, sound)
            next.isLooping = true
            next.setOnErrorListener { _, _, _ ->
                silence()
                play(others)
                true
            }
            next.prepare()
            if (!wanted) return silence() // stopped while the file was being opened
            volume = FIRST_VOLUME - VOLUME_STEP
            swell.run()
            next.start()
            isPlaying = true
        } catch (e: Exception) {
            Log.w(TAG, "Could not play $sound", e)
            silence()
            play(others)
        }
    }

    /**
     * Clearly audible from the first moment, full after a few seconds, so that nobody drops the pan. During a call it is low first,
     * long enough to take the phone from the ear, but not for ever: the phone may lie on the table with its speaker on.
     */
    private val swell = object : Runnable {
        override fun run() {
            lowFor = if (isAtTheEar) lowFor + LOOK_FOR_CALLS_MS else 0
            val isLow = lowFor in 1..LOW_IN_CALL_MS
            if (!isLow) {
                raiseVolumeOnce()
                volume = (volume + VOLUME_STEP).coerceAtMost(1f)
            }
            val now = if (isLow) VOLUME_IN_CALL else volume
            attempt("set the volume") { player?.setVolume(now, now) }
            handler.postDelayed(this, if (now < 1f && !isLow) SWELL_MS else LOOK_FOR_CALLS_MS)
        }
    }

    private val beep = object : Runnable {
        override fun run() {
            attempt("beep") {
                val loudness = if (isAtTheEar) (ToneGenerator.MAX_VOLUME * VOLUME_IN_CALL).toInt() else ToneGenerator.MAX_VOLUME
                val tones = beeper ?: ToneGenerator(AudioManager.STREAM_ALARM, loudness).also { beeper = it }
                isPlaying = tones.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, BEEP_MS)
            }
            handler.postDelayed(this, 2L * BEEP_MS)
        }
    }

    private fun silence() {
        isPlaying = false
        handler.removeCallbacks(swell)
        handler.removeCallbacks(beep)
        attempt("stop the sound") { player?.release() }
        player = null
        attempt("stop the beeps") { beeper?.release() }
        beeper = null
    }

    // ---------------------------------------------------------------- vibration and volume

    private fun vibrate() {
        val effect = VibrationEffect.createWaveform(VIBRATION, 0)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            vibrator.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM))
        } else {
            @Suppress("DEPRECATION")
            vibrator.vibrate(effect, ATTRIBUTES)
        }
    }

    private val loudEnough: Int get() = ceil(audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) * LOUD_ENOUGH).toInt()

    /** Once per alarm: whoever turns it down again while it rings has a reason. */
    private fun raiseVolumeOnce() {
        if (hasRaisedVolume) return
        hasRaisedVolume = true
        attempt("raise the volume", ::raiseVolume)
    }

    /** Borrows a louder alarm volume. The old one goes to disk, so that it finds its way back even if the app dies meanwhile. */
    private fun raiseVolume() {
        val volume = audio.getStreamVolume(AudioManager.STREAM_ALARM)
        if (volume >= audio.getStreamMaxVolume(AudioManager.STREAM_ALARM) * TOO_QUIET) return
        if (vault.borrowedVolume == null) vault.borrowedVolume = volume
        audio.setStreamVolume(AudioManager.STREAM_ALARM, loudEnough, 0)
    }

    private fun restoreVolume() {
        val volume = vault.borrowedVolume ?: return
        vault.borrowedVolume = null
        // Changed with the volume keys in the meantime? Then that is what the cook wants from now on.
        if (audio.getStreamVolume(AudioManager.STREAM_ALARM) == loudEnough) audio.setStreamVolume(AudioManager.STREAM_ALARM, volume, 0)
    }

    companion object {
        val ATTRIBUTES: AudioAttributes = AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build()

        /** Pause, buzz, pause (ms); repeated from the start. */
        val VIBRATION = longArrayOf(0, 600, 400)

        /** Below this part of the maximum an alarm is easily missed next to a kitchen fan ... */
        private const val TOO_QUIET = 0.4
        /** ... and then this is used instead. */
        private const val LOUD_ENOUGH = 0.7

        private const val FIRST_VOLUME = 0.4f
        private const val VOLUME_STEP = 0.05f
        private const val SWELL_MS = 350L

        /** What Android's own clock uses during a call. */
        private const val VOLUME_IN_CALL = 0.125f
        private const val LOOK_FOR_CALLS_MS = 1_000L
        private const val LOW_IN_CALL_MS = 15_000L
        private const val BEEP_MS = 500

        /** The sound that came with the app (made for it, see res/raw/alarm.ogg). Always there, even before the first unlock. */
        fun bundled(context: Context): Uri = Uri.Builder()
            .scheme(ContentResolver.SCHEME_ANDROID_RESOURCE)
            .authority(context.packageName)
            .appendPath(context.resources.getResourceTypeName(R.raw.alarm))
            .appendPath(context.resources.getResourceEntryName(R.raw.alarm))
            .build()
    }
}
