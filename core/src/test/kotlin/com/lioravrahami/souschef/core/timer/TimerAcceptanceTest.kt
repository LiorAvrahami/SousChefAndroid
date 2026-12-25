package com.lioravrahami.souschef.core.timer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** "Make sure this timer is 100 % reliable". Do not weaken these tests. */
class TimerAcceptanceTest {
    private class FakeClock(var wall: Long = 1_800_000_000_000, var elapsed: Long = 50_000_000, var boot: Int = 7) : TimerClock {
        override fun wall() = wall
        override fun elapsed() = elapsed
        override fun bootCount() = boot
        fun pass(ms: Long) { wall += ms; elapsed += ms }
    }

    private val clock = FakeClock()
    private fun timer(seconds: Int) = TimerLogic.start("t", "trial", "wait-1-0", "Rice", "Microwave", "Fluff it", seconds, clock)

    @Test
    fun countsDownAndRings() {
        val t = timer(900)
        assertEquals(900, TimerLogic.remainingSeconds(t, clock))
        assertEquals(TimerAction.KEEP, TimerLogic.check(t, clock))
        clock.pass(450_000)
        assertEquals(0.5f, TimerLogic.fractionLeft(t, clock), 0.001f)
        clock.pass(449_900)
        assertEquals("a wake-up a blink too early still rings", TimerAction.RING, TimerLogic.check(t, clock))
        clock.pass(5_000)
        assertEquals(TimerAction.RING, TimerLogic.check(t, clock))
        assertEquals(0, TimerLogic.remainingSeconds(t, clock))
        assertEquals(-4_900, TimerLogic.remainingMs(t, clock))
        assertEquals(TimerAction.NOTHING, TimerLogic.check(t.copy(state = TimerState.RINGING), clock))
    }

    @Test
    fun changingTheClockDoesNotChangeTheRice() {
        val t = timer(600)
        clock.pass(60_000)
        clock.wall += 3_600_000 // the phone's clock jumps one hour ahead
        assertEquals("nine minutes are left, whatever the wall clock says", 540, TimerLogic.remainingSeconds(t, clock))
        assertEquals(TimerAction.KEEP, TimerLogic.check(t, clock))
        val moved = TimerLogic.reanchor(t, clock)
        assertEquals(clock.wall + 540_000, moved.endWall)
        assertEquals(t.endElapsed, moved.endElapsed)
    }

    @Test
    fun survivesAReboot() {
        val t = timer(1800)
        clock.pass(600_000)
        clock.boot++; clock.wall += 40_000; clock.elapsed = 25_000 // 40 s without power
        assertEquals(1800 - 600 - 40, TimerLogic.remainingSeconds(t, clock))
        val again = TimerLogic.reanchor(t, clock)
        assertTrue(again.survivedReboot)
        assertEquals(clock.boot, again.bootCount)
        assertEquals(clock.elapsed + 1_160_000, again.endElapsed)
        clock.pass(1_160_000)
        assertEquals(TimerAction.RING, TimerLogic.check(again, clock))
    }

    @Test
    fun aTimerThatEndedDuringALongBlackoutIsReportedNotRung() {
        val t = timer(600)
        clock.boot++; clock.elapsed = 1_000
        clock.wall += 600_000 + 20 * 60_000
        assertEquals("20 minutes late: still ring", TimerAction.RING, TimerLogic.check(t, clock))
        clock.wall += 5 * 3_600_000L
        assertEquals("hours late: say so quietly", TimerAction.REPORT, TimerLogic.check(t, clock))
    }

    @Test
    fun oneMoreMinute() {
        val t = timer(300)
        clock.pass(100_000)
        val more = TimerLogic.extend(t, 60, clock)
        assertEquals(260, TimerLogic.remainingSeconds(more, clock))
        assertEquals(360_000, more.totalMs)
        assertEquals(1, TimerLogic.remainingSeconds(TimerLogic.extend(t, -900, clock), clock))
        clock.pass(400_000)
        val rung = more.copy(state = TimerState.RINGING, rangWall = clock.wall)
        val again = TimerLogic.extend(rung, 60, clock)
        assertEquals(TimerState.RUNNING, again.state)
        assertEquals(60, TimerLogic.remainingSeconds(again, clock))
        assertEquals("a restarted timer has not rung yet", null, again.rangWall)
        assertEquals("100 + 400 s on the stove so far, and a minute to come", 560_000, again.totalMs)
        val late = TimerLogic.extend(rung.copy(state = TimerState.MISSED), 60, clock)
        assertEquals("nobody was there: who knows how long it really stood", 420_000, late.totalMs)
    }

    @Test
    fun notDoneAlthoughTheWaitIsOver() {
        assertEquals("a quarter of an hour", 180, TimerLogic.someMore(900, waited = 900))
        assertEquals("not timed by the app", 180, TimerLogic.someMore(900, waited = null))
        assertEquals("a pancake", 30, TimerLogic.someMore(60, waited = 60))
        assertEquals("a roast", 900, TimerLogic.someMore(5400, waited = 5460))
        assertEquals("a dough", 3600, TimerLogic.someMore(12 * 3600, waited = 12 * 3600))
        assertEquals("stopped by accident: the rest", 420, TimerLogic.someMore(900, waited = 480))
    }

    @Test
    fun punctualityInOneLine() {
        assertEquals(null, TimerLogic.punctuality(emptyList()))
        val line = TimerLogic.punctuality(listOf(RingRecord("a", 0, 120, "alarm"), RingRecord("b", 0, 400, "service")))!!
        assertTrue(line, "2" in line && "on time" in line && "0.4 s" in line)
        val late = TimerLogic.punctuality(listOf(RingRecord("a", 0, 120, "alarm"), RingRecord("b", 0, 45_000, "backup")))!!
        assertTrue(late, "45 s" in late && "all on time" !in late)
    }
}
