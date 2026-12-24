package com.lioravrahami.souschef.core.optimizer

import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Random numbers that are the same on every phone and in every version of Kotlin, so that the same runs always lead to the
 * same experiment (SplitMix64).
 */
internal class Dice(private var state: Long) {
    private var spare = Double.NaN

    private fun next(): Long {
        state += -0x61c8864680b583ebL
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    /** Between 0 (included) and 1 (excluded). */
    fun uniform(): Double = (next() ushr 11) * DOUBLE_UNIT

    fun below(bound: Int): Int = (uniform() * bound).toInt()

    /** From the standard normal distribution. */
    fun normal(): Double {
        if (!spare.isNaN()) return spare.also { spare = Double.NaN }
        while (true) {
            val a = 2 * uniform() - 1
            val b = 2 * uniform() - 1
            val s = a * a + b * b
            if (s >= 1 || s == 0.0) continue
            val scale = sqrt(-2 * ln(s) / s)
            spare = b * scale
            return a * scale
        }
    }

    private companion object {
        const val DOUBLE_UNIT = 1.0 / (1L shl 53)
    }
}
