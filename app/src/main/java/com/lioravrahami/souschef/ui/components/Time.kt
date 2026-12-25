package com.lioravrahami.souschef.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerClock
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** What a countdown shows right now. */
data class TimerFace(
    /** Seconds left, 0 when over. */
    val left: Int,
    /** 1 just started … 0 over. */
    val fraction: Float,
    /** Time is up (whether or not the alarm has started yet). */
    val done: Boolean,
    /** Seconds since time was up. */
    val ago: Int,
)

/** Reads a timer several times a second. Always computed from the stored end, never counted along. */
@Composable
fun rememberTimerFace(timer: KitchenTimer, clock: TimerClock): TimerFace {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(timer) {
        while (true) {
            delay(200)
            tick++
        }
    }
    return remember(timer, tick) {
        val left = TimerLogic.remainingMs(timer, clock)
        TimerFace(
            left = TimerLogic.remainingSeconds(timer, clock),
            fraction = TimerLogic.fractionLeft(timer, clock),
            done = timer.state != TimerState.RUNNING || left <= 0,
            ago = if (left < 0) (-left / 1000).toInt() else 0,
        )
    }
}

/** "today", "yesterday", "5 days ago", "3 weeks ago", "8 months ago": how one remembers a meal. */
fun ago(millis: Long, today: LocalDate = LocalDate.now()): String {
    val days = ChronoUnit.DAYS.between(Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate(), today)
    return when {
        days <= 0 -> "today"
        days == 1L -> "yesterday"
        days < 14 -> "$days days ago"
        days < 60 -> "${days / 7} weeks ago"
        days < 730 -> "${days / 30} months ago"
        else -> "${days / 365} years ago"
    }
}
