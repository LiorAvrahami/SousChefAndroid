package com.lioravrahami.souschef.ui.editor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class DialMathTest {
    private val eps = 1e-9

    @Test
    fun anglesStartAtTheTopAndRunClockwise() {
        assertEquals(0.0, DialMath.angleOf(0f, -10f), eps)
        assertEquals(PI / 4, DialMath.angleOf(10f, -10f), eps)
        assertEquals(PI / 2, DialMath.angleOf(10f, 0f), eps)
        assertEquals(PI, DialMath.angleOf(0f, 10f), eps)
        assertEquals(3 * PI / 2, DialMath.angleOf(-10f, 0f), eps)
    }

    @Test
    fun aQuarterTurnIsAQuarterOfTheTime() {
        assertEquals(75, DialMath.secondsAt(PI / 2, DialScale.FIVE_MINUTES))
        assertEquals(900, DialMath.secondsAt(PI / 2, DialScale.ONE_HOUR))
        assertEquals(10_800, DialMath.secondsAt(PI / 2, DialScale.TWELVE_HOURS))
        assertEquals(43_200, DialMath.secondsAt(PI / 2, DialScale.TWO_DAYS))
        assertEquals(0, DialMath.secondsAt(0.0, DialScale.ONE_HOUR))
        assertEquals(3600, DialMath.secondsAt(2 * PI, DialScale.ONE_HOUR))
        assertEquals("never outside of the turn", 0, DialMath.secondsAt(-1.0, DialScale.ONE_HOUR))
        assertEquals(3600, DialMath.secondsAt(7.0, DialScale.ONE_HOUR))
    }

    @Test
    fun aThumbHitsWholeMinutes() {
        assertEquals("1/7 of an hour is 514 s", 540, DialMath.secondsAt(2 * PI / 7, DialScale.ONE_HOUR))
        DialScale.entries.forEach { scale ->
            assertEquals(scale.name, 0, scale.totalSeconds % scale.stepSeconds)
            assertEquals("the buttons are finer than the finger", 0, scale.stepSeconds % scale.fineSeconds)
            // On a dial as wide as a small phone, 300 dp.
            assertTrue(scale.name, 300 * PI * scale.stepSeconds / scale.totalSeconds > 6)
        }
    }

    @Test
    fun theScaleLeavesRoomOnBothSidesOfTheHand() {
        assertEquals(DialScale.FIVE_MINUTES, DialMath.scaleFor(0))
        assertEquals(DialScale.FIVE_MINUTES, DialMath.scaleFor(240))
        assertEquals(DialScale.ONE_HOUR, DialMath.scaleFor(300))
        assertEquals(DialScale.ONE_HOUR, DialMath.scaleFor(3599))
        assertEquals(DialScale.TWELVE_HOURS, DialMath.scaleFor(3600))
        assertEquals("dough in the fridge over night and a day", DialScale.TWO_DAYS, DialMath.scaleFor(86_400))
        assertEquals(DialScale.TWO_DAYS, DialMath.scaleFor(1_000_000))
        assertEquals(DialScale.ONE_HOUR, DialScale.FIVE_MINUTES.longer)
        assertNull(DialScale.TWO_DAYS.longer)
    }

    @Test
    fun theHandCoversAsMuchAsTheTime() {
        assertEquals(0.25f, DialMath.fractionOf(900, DialScale.ONE_HOUR), 1e-6f)
        assertEquals(1f, DialMath.fractionOf(5000, DialScale.ONE_HOUR), 1e-6f)
    }

    @Test
    fun theButtonsGetItRightToTheMinute() {
        assertEquals(315, DialMath.nudge(300, DialScale.ONE_HOUR, up = true))
        assertEquals(285, DialMath.nudge(300, DialScale.ONE_HOUR, up = false))
        assertEquals(4560, DialMath.nudge(4500, DialScale.TWELVE_HOURS, up = true))
        assertEquals("odd times first go to the next step", 15, DialMath.nudge(7, DialScale.ONE_HOUR, up = true))
        assertEquals(5, DialMath.nudge(7, DialScale.FIVE_MINUTES, up = false))
        assertEquals(0, DialMath.nudge(0, DialScale.ONE_HOUR, up = false))
    }

    @Test
    fun theShortWayRound() {
        assertEquals(0.2, DialMath.shortestTurn(2 * PI - 0.1, 0.1), eps)
        assertEquals(-0.2, DialMath.shortestTurn(0.1, 2 * PI - 0.1), eps)
        assertEquals(1.0, DialMath.shortestTurn(1.0, 2.0), eps)
    }

    @Test
    fun theHandFollowsTheFinger() {
        val drag = DialMath.Drag(1.0)
        assertEquals(2.0, drag.moveTo(2.0), eps)
        assertEquals(4.0, drag.moveTo(4.0), eps)
        assertEquals(3.0, drag.moveTo(3.0), eps)
    }

    @Test
    fun atTheTopTheHandStops() {
        val clockwise = DialMath.Drag(2 * PI - 0.3)
        assertEquals(2 * PI - 0.2, clockwise.moveTo(2 * PI - 0.2), eps)
        assertEquals(2 * PI, clockwise.moveTo(0.2), eps)
        assertEquals(2 * PI, clockwise.moveTo(1.0), eps)
        assertEquals("until the finger comes back over the top", 2 * PI, clockwise.moveTo(0.1), eps)
        assertEquals(2 * PI - 0.5, clockwise.moveTo(2 * PI - 0.5), eps)

        val backwards = DialMath.Drag(0.3)
        assertEquals(0.0, backwards.moveTo(2 * PI - 0.2), eps)
        assertEquals(0.0, backwards.moveTo(PI + 0.5), eps)
        assertEquals(0.4, backwards.moveTo(0.4), eps)
    }

    @Test
    fun grabbingTheHandAtTheTopDoesNotThrowItToTheOtherEnd() {
        val full = DialMath.dragStart(finger = 0.05, hand = 2 * PI)
        assertEquals(2 * PI + 0.05, full, eps)
        assertEquals(2 * PI, DialMath.Drag(full).moveTo(0.05), eps)
        assertEquals(-0.1, DialMath.dragStart(finger = 2 * PI - 0.1, hand = 0.0), eps)
        assertEquals("far from the hand it jumps to the finger", PI, DialMath.dragStart(finger = PI, hand = 0.5), eps)
    }
}
