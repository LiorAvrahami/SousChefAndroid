package com.lioravrahami.souschef.timer

import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import com.lioravrahami.souschef.core.timer.TimerClock

/** The real clocks of the phone. */
class PhoneClock(private val context: Context) : TimerClock {
    override fun wall(): Long = System.currentTimeMillis()

    override fun elapsed(): Long = SystemClock.elapsedRealtime()

    override fun bootCount(): Int = Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, 0)
}
