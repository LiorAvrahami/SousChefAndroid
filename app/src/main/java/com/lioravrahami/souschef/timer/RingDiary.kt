package com.lioravrahami.souschef.timer

import android.os.PowerManager
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.RingRecord
import com.lioravrahami.souschef.core.timer.TimerClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Writes down how punctual every alarm was and what woke the app up for it: the proof, on this very phone, that timers work. */
internal class RingDiary(private val vault: TimerVault, private val clock: TimerClock, private val power: PowerManager) {
    private val _records = MutableStateFlow(vault.diary)

    /** Newest first. */
    val records: StateFlow<List<RingRecord>> = _records.asStateFlow()

    /** No wake-up has told yet why the app was started. */
    private var justStarted = true

    /** [path] has just looked at the timers, and [started] are ringing because of it. */
    fun note(started: List<KitchenTimer>, path: String) {
        var records = _records.value
        if (path != APP && justStarted) {
            // An alarm that had to start the app first was overtaken by the app's own check at the start. The credit is the alarm's.
            records = records.map { if (it.path == APP && clock.wall() - (it.dueWall + it.lateMs) < APP_STARTS_WITHIN_MS) it.copy(path = path) else it }
            justStarted = false
        }
        records = started.map {
            RingRecord(
                label = it.label,
                dueWall = it.endWall,
                lateMs = ((it.rangWall ?: it.endWall) - it.endWall).coerceAtLeast(0),
                path = path,
                batterySaver = power.isPowerSaveMode,
                dozing = power.isDeviceIdleMode,
            )
        } + records
        if (records == _records.value) return
        vault.diary = records
        _records.value = vault.diary
    }

    private companion object {
        const val APP = "app"
        const val APP_STARTS_WITHIN_MS = 3_000L
    }
}
