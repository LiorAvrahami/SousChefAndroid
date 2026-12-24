package com.lioravrahami.souschef.core.optimizer

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow

/**
 * How a taste turns into an answer on a scale from -2 to 2, and back. A taste of 0 is just right; from about half a step on
 * the cook says "a bit", from one and a half "far too". But small faults are often not mentioned, and now and then
 * somebody taps the wrong side.
 *
 * Asked for hundreds of thousands of times, therefore tables.
 */
internal object Answers {
    private const val LIMIT = 12.0
    private const val STEP = 0.02
    private const val SIZE = 1201
    private const val SOFTNESS = 0.21
    private const val UNMENTIONED = 0.25
    private const val UNMENTIONED_UP_TO = 1.5
    private const val WRONG_TAP = 0.02

    /** ln P(answer | taste) and its slope, by answer + 2. */
    private val logs = Array(5) { DoubleArray(SIZE) }
    private val slopes = Array(5) { DoubleArray(SIZE) }

    /** P(answer or anything below it | taste). */
    private val upTo = Array(5) { DoubleArray(SIZE) }

    init {
        for (i in 0 until SIZE) {
            val taste = i * STEP - LIMIT
            val silent = UNMENTIONED * exp(-(taste / UNMENTIONED_UP_TO).pow(4))
            val chances = DoubleArray(5) { a ->
                val below = if (a == 0) 0.0 else logistic((a - 2.5 - taste) / SOFTNESS)
                val above = if (a == 4) 1.0 else logistic((a - 1.5 - taste) / SOFTNESS)
                val said = (above - below) * (1 - silent) + if (a == 2) silent else 0.0
                said * (1 - WRONG_TAP) + WRONG_TAP / 5
            }
            val total = chances.sum()
            var sum = 0.0
            for (a in 0 until 5) {
                logs[a][i] = ln(chances[a] / total)
                sum += chances[a] / total
                upTo[a][i] = sum
            }
        }
        for (a in 0 until 5) for (i in 0 until SIZE) {
            val from = maxOf(i - 1, 0)
            val to = minOf(i + 1, SIZE - 1)
            slopes[a][i] = (logs[a][to] - logs[a][from]) / ((to - from) * STEP)
        }
    }

    private fun logistic(x: Double) = 1 / (1 + exp(-x.coerceIn(-40.0, 40.0)))

    private fun place(taste: Double): Int = ((taste + LIMIT) / STEP + 0.5).toInt().coerceIn(0, SIZE - 1)

    /** ln P([answer] | [taste]). Sous Chef may read something between two answers out of a comment. */
    fun log(answer: Double, taste: Double): Double = between(logs, answer, place(taste))

    /** How [log] changes with the taste. */
    fun slope(answer: Double, taste: Double): Double = between(slopes, answer, place(taste))

    private fun between(table: Array<DoubleArray>, answer: Double, place: Int): Double {
        val low = floor(answer).toInt().coerceIn(-2, 2)
        val part = answer - low
        return if (part < 1e-9 || low == 2) table[low + 2][place] else (1 - part) * table[low + 2][place] + part * table[low + 3][place]
    }

    /** The answer (as an index from 0 to 4) somebody gives; [chance] between 0 and 1 stands for the luck of the moment. */
    fun simulate(taste: Double, chance: Double): Int {
        val place = place(taste)
        for (a in 0 until 4) if (chance <= upTo[a][place]) return a
        return 4
    }

    /** Fast version of [log] for the answers of [simulate]. */
    fun logOf(answerIndex: Int, place: Int): Double = logs[answerIndex][place]

    fun placeOf(taste: Double): Int = place(taste)
}
