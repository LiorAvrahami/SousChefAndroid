package com.lioravrahami.souschef

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.lioravrahami.souschef.TestSupport.timers
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The first step of the trials in `.github/scripts/run-ui-tests.sh`: starts the timers it asks for with
 * `-e timers name:seconds,name:seconds`. The script then opens the app like a cook would, does something terrible to the phone,
 * and checks from outside that the alarm sounds on time.
 *
 * Android ends every instrumentation by force-stopping the app, which deletes all its alarms. So each of the trials also proves
 * that the app finds its running timers again when it is opened.
 */
@RunWith(AndroidJUnit4::class)
class StartTimersForScript {
    @Test
    fun start() {
        TestSupport.stopAllTimers()
        for (timer in InstrumentationRegistry.getArguments().getString("timers")!!.split(",")) {
            val (label, seconds) = timer.split(":")
            timers.start(trialId = "", pageKey = label, title = "Test kitchen", label = label, next = "", seconds = seconds.toInt())
        }
    }
}
