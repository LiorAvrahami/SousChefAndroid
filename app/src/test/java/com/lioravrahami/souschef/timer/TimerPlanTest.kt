package com.lioravrahami.souschef.timer

import com.lioravrahami.souschef.core.timer.KitchenTimer
import com.lioravrahami.souschef.core.timer.TimerLogic
import com.lioravrahami.souschef.core.timer.TimerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimerPlanTest {
    private val clock = FakeClock()
    private val plan = TimerPlan(clock) { 10 * MINUTE }

    private fun timer(seconds: Int) = TimerLogic.start("t", "trial", "wait-1-0", "Rice", "Microwave", "", seconds, clock)

    /** A timer of [seconds] that started ringing [lateMs] after its end. */
    private fun ringing(seconds: Int = 60, lateMs: Long = 0): KitchenTimer {
        val timer = timer(seconds)
        clock.pass(seconds * 1000L + lateMs)
        return timer.copy(state = TimerState.RINGING, rangWall = timer.endWall + lateMs)
    }

    @Test
    fun aRunningTimerNeedsAttentionWhenItEnds() {
        val timer = timer(900)
        assertEquals(15 * MINUTE, plan.nextChangeIn(timer))
        clock.pass(14 * MINUTE)
        assertEquals(MINUTE, plan.nextChangeIn(timer))
        clock.pass(2 * MINUTE)
        assertEquals("overdue: right now", 0L, plan.nextChangeIn(timer))
        assertFalse("it is not ringing before somebody has looked", plan.isLoud(timer))
    }

    @Test
    fun anAlarmRingsAsLongAsTheCookHasChosen() {
        val timer = ringing(lateMs = 30_000)
        assertTrue(plan.isLoud(timer))
        assertEquals("counted from the first ring, not from the end of the timer", 0L, plan.ringingFor(timer))
        clock.pass(9 * MINUTE)
        assertFalse(plan.givesUp(timer))
        assertEquals(MINUTE, plan.nextChangeIn(timer))
        clock.pass(MINUTE)
        assertTrue(plan.givesUp(timer))
    }

    @Test
    fun theSettingsAreNotNeededDuringTheFirstMinute() {
        val careful = TimerPlan(clock) { error("settings are slow to open") }
        val timer = ringing()
        assertTrue(careful.isLoud(timer))
        assertFalse(careful.givesUp(timer))
        assertEquals(MINUTE, careful.nextChangeIn(timer))
    }

    @Test
    fun changingTheClockNeitherSilencesAnAlarmNorProlongsIt() {
        val timer = ringing()
        clock.pass(2 * MINUTE)
        clock.changeWallClock(60 * MINUTE)
        assertEquals(2 * MINUTE, plan.ringingFor(timer))
        clock.changeWallClock(-180 * MINUTE)
        assertEquals(2 * MINUTE, plan.ringingFor(timer))
    }

    @Test
    fun aMissedTimerRemindsSixTimesAndThenRests() {
        val timer = ringing().copy(state = TimerState.MISSED)
        clock.pass(10 * MINUTE)
        assertFalse("silent at first", plan.isLoud(timer))
        var quiet = 5 * MINUTE
        repeat(6) { i ->
            assertEquals(quiet, plan.nextChangeIn(timer))
            clock.pass(quiet)
            assertTrue("reminder ${i + 1}", plan.isLoud(timer))
            assertEquals("a short one", 10_000L, plan.nextChangeIn(timer))
            clock.pass(10_000)
            assertFalse(plan.isLoud(timer))
            quiet = 5 * MINUTE - 10_000 // five minutes from the start of one to the start of the next
        }
        assertNull("enough is enough", plan.nextChangeIn(timer))
        assertFalse(plan.needsService(timer))
        clock.pass(5 * MINUTE)
        assertFalse(plan.isLoud(timer))
    }

    @Test
    fun aTimerFoundHoursLaterDoesNotRemind() {
        val timer = timer(60).copy(state = TimerState.MISSED) // never rang: the phone was off
        clock.pass(300 * MINUTE)
        assertNull(plan.nextChangeIn(timer))
        assertFalse(plan.isLoud(timer))
        assertFalse(plan.keepsAwake(timer))
    }

    @Test
    fun theProcessorStaysAwakeExceptDuringTheLongHoursOfASourdough() {
        assertTrue("two hours: all the time", plan.keepsAwake(timer(2 * 3600)))
        val dough = timer(8 * 3600)
        assertFalse(plan.keepsAwake(dough))
        clock.pass(8 * 60 * MINUTE - TimerPlan.LAST_STRETCH_MS - 1)
        assertFalse(plan.keepsAwake(dough))
        clock.pass(1)
        assertTrue("but the last minutes", plan.keepsAwake(dough))
        assertTrue(plan.keepsAwake(ringing()))
    }

    private companion object {
        const val MINUTE = 60_000L
    }
}
