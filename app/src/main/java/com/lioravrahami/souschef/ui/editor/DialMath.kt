package com.lioravrahami.souschef.ui.editor

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt

/** How much time one full turn of the [EggTimerDial] stands for. */
internal enum class DialScale(
    val label: String,
    val totalSeconds: Int,
    /** The finger moves the hand in these steps: about 15 dp apart, wide enough to hit the minute that is meant. */
    val stepSeconds: Int,
    /** The buttons below the dial move it in these steps. */
    val fineSeconds: Int,
    /** Every n-th of the [DialMath.TICKS] is a long one. */
    val longTickEvery: Int,
    /** Evenly spread around the face, starting at the top. */
    val numbers: List<String>,
) {
    FIVE_MINUTES("5 min", 300, 5, 5, 12, listOf("0", "1", "2", "3", "4")),
    ONE_HOUR("1 h", 3600, 60, 15, 5, listOf("0", "15", "30", "45")),
    TWELVE_HOURS("12 h", 43_200, 300, 60, 5, listOf("0", "3 h", "6 h", "9 h")),
    TWO_DAYS("48 h", 172_800, 1800, 300, 5, listOf("0", "12 h", "24 h", "36 h"));

    /** The next longer one, or null for the longest. */
    val longer: DialScale? get() = entries.getOrNull(ordinal + 1)
}

/** The geometry of the [EggTimerDial]. Angles are in radians, clockwise from the top; y grows downwards as on a screen. */
internal object DialMath {
    const val FULL_TURN: Double = 2 * PI

    /** Marks around the face. */
    const val TICKS: Int = 60

    /** How close to the hand (about 30°) a drag has to begin to count as grabbing it. */
    private const val GRAB: Double = PI / 6

    /** Angle in `[0, 2π)` of a point relative to the centre of the dial. */
    fun angleOf(dx: Float, dy: Float): Double {
        val angle = atan2(dx.toDouble(), -dy.toDouble())
        return if (angle < 0) angle + FULL_TURN else angle
    }

    /** The time at [angle], on a step of the scale. Angles outside of one turn are clamped. */
    fun secondsAt(angle: Double, scale: DialScale): Int = snap((angle / FULL_TURN).coerceIn(0.0, 1.0) * scale.totalSeconds, scale)

    fun snap(seconds: Double, scale: DialScale): Int =
        ((seconds / scale.stepSeconds).roundToInt() * scale.stepSeconds).coerceIn(0, scale.totalSeconds)

    /** How much of the turn [seconds] covers, 0..1. */
    fun fractionOf(seconds: Int, scale: DialScale): Float = (seconds.toFloat() / scale.totalSeconds).coerceIn(0f, 1f)

    /** The shortest scale on which the hand can still move both ways, or the longest one. */
    fun scaleFor(seconds: Int): DialScale = DialScale.entries.firstOrNull { seconds < it.totalSeconds } ?: DialScale.entries.last()

    /** One fine step up or down. A time between two steps goes to the next one first: 7 s, up -> 10 s. */
    fun nudge(seconds: Int, scale: DialScale, up: Boolean): Int {
        val step = scale.fineSeconds
        val next = if (up) seconds / step + 1 else (seconds + step - 1) / step - 1
        return (next * step).coerceAtLeast(0)
    }

    /**
     * Where a drag begins on the endless scale. A finger that grabs the hand at the top, a little to the wrong side of it, must
     * not throw the time to the other end: then the drag begins on the side of the hand.
     */
    fun dragStart(finger: Double, hand: Double): Double {
        val distance = shortestTurn(hand, finger)
        return if (abs(distance) <= GRAB) hand + distance else finger
    }

    /** The short way round [from] one angle [to] the other, in `(-π, π]`. */
    fun shortestTurn(from: Double, to: Double): Double {
        val turn = (to - from).mod(FULL_TURN)
        return if (turn > PI) turn - FULL_TURN else turn
    }

    /** Follows a finger around the dial. At the top the hand stops, like that of a real egg timer, until the finger comes back. */
    class Drag(start: Double) {
        private var finger = start
        private var unwound = start

        /** Takes the finger's angle in `[0, 2π)`, returns the hand's angle in `[0, 2π]`. */
        fun moveTo(angle: Double): Double {
            // Bounded, so that spinning around several times does not have to be unwound.
            unwound = (unwound + shortestTurn(finger, angle)).coerceIn(-PI, FULL_TURN + PI)
            finger = angle
            return unwound.coerceIn(0.0, FULL_TURN)
        }
    }
}
