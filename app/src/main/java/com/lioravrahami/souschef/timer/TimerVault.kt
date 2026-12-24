package com.lioravrahami.souschef.timer

import android.content.Context
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.RingRecord
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Where timers survive. Uses device-protected storage, which is readable right after a reboot, before the phone is
 * unlocked, and writes synchronously: when a call returns, the data is on disk.
 */
internal class TimerVault(context: Context) {
    private val prefs = context.createDeviceProtectedStorageContext()
        .getSharedPreferences("souschef_timers", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    var timers: List<KitchenTimer>
        get() = read(TIMERS)
        set(value) = write(TIMERS, json.encodeToString(value))

    var diary: List<RingRecord>
        get() = read(DIARY)
        set(value) = write(DIARY, json.encodeToString(value.take(DIARY_LENGTH)))

    private inline fun <reified T> read(key: String): List<T> = try {
        prefs.getString(key, null)?.let { json.decodeFromString<List<T>>(it) }.orEmpty()
    } catch (e: IllegalArgumentException) {
        emptyList() // written by a newer version; nothing sensible to do with it
    }

    private fun write(key: String, text: String) {
        prefs.edit().putString(key, text).commit()
    }

    private companion object {
        const val TIMERS = "timers"
        const val DIARY = "diary"
        const val DIARY_LENGTH = 50
    }
}
