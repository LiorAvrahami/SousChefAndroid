package com.lioravrahami.souschef.core.optimizer

import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The other way to see a dish: no story about tastes, just a smooth landscape of scores (a Gaussian process with a gentle bowl). Less
 * is learned from a run this way, but nothing has to be believed either. How much this view counts against the stories
 * depends on which of the two foretold the scores better.
 *
 * Three ideas of how hilly the land is are kept side by side.
 */
internal class Terrain(private val runs: List<Notebook.Run>, private val columns: List<Notebook.Column>) {
    /** [reach]: over how many notches scores are alike; [height]: how much they vary. */
    private inner class Hills(private val reach: Double, private val height: Double) {
        private val lower = Algebra.cholesky(
            Array(runs.size) { i ->
                DoubleArray(runs.size) { j -> likeness(runs[i].at, runs[j].at) + if (i == j) NOISE * NOISE / maxOf(runs[i].weight, LEAST_TRUST) else 0.0 }
            },
        )
        private val surprise = Algebra.solveLower(lower, DoubleArray(runs.size) { runs[it].score - bowl(runs[it].at) })

        private val pull = Algebra.solveUpper(lower, surprise)

        fun expected(at: DoubleArray): Double = bowl(at) + runs.indices.sumOf { likeness(at, runs[it].at) * pull[it] }

        /** ln of how well every score was foretold by the runs before it, all together. */
        val evidence: Double = runs.indices.sumOf { -0.5 * surprise[it] * surprise[it] - ln(lower[it][it]) - HALF_LOG_TWO_PI }

        private fun likeness(a: DoubleArray, b: DoubleArray): Double {
            var straight = 0.0
            var square = 0.0
            var distance = 0.0
            for (j in a.indices) {
                straight += a[j] * b[j]
                square += a[j] * a[j] * b[j] * b[j]
                distance += (a[j] - b[j]) * (a[j] - b[j])
            }
            return LEVEL_SPREAD * LEVEL_SPREAD + SLOPE * SLOPE * straight + CURVE * CURVE * square +
                height * height * exp(-0.5 * distance / (reach * reach))
        }

        /**
         * [count] landscapes that agree with the runs: random ones from before the first run (as a sum of waves), each then bent so
         * that it passes near the scores.
         */
        fun landscapes(count: Int, dice: Dice): List<Landscape> {
            if (count == 0) return emptyList()
            val directions = Array(WAVES) { DoubleArray(columns.size) { dice.normal() / reach } }
            fun waves(at: DoubleArray) = DoubleArray(2 * WAVES).also { out ->
                for (w in 0 until WAVES) {
                    val phase = Algebra.dot(directions[w], at)
                    out[w] = cos(phase)
                    out[WAVES + w] = sin(phase)
                }
            }
            val wavesAtRuns = runs.map { waves(it.at) }
            val drawn = List(count) {
                Drawn(
                    level = LEVEL_SPREAD * dice.normal(),
                    slopes = DoubleArray(columns.size) { SLOPE * dice.normal() },
                    curves = DoubleArray(columns.size) { CURVE * dice.normal() },
                    heights = DoubleArray(2 * WAVES) { height / sqrt(WAVES.toDouble()) * dice.normal() },
                ).also { d ->
                    d.bend = Algebra.solve(
                        lower,
                        DoubleArray(runs.size) { r ->
                            val noise = NOISE / sqrt(maxOf(runs[r].weight, LEAST_TRUST)) * dice.normal()
                            runs[r].score - bowl(runs[r].at) - d.height(runs[r].at, wavesAtRuns[r]) - noise
                        },
                    )
                }
            }
            // All of them share the expensive part, so a position is prepared once for all.
            return drawn.map { d ->
                Landscape(this, { at -> Prepared(waves(at), DoubleArray(runs.size) { likeness(at, runs[it].at) }, bowl(at)) }) { at, p ->
                    (p.bowl + d.height(at, p.waves) + Algebra.dot(d.bend, p.likeness)).coerceIn(0.0, 10.0)
                }
            }
        }
    }

    private class Drawn(val level: Double, val slopes: DoubleArray, val curves: DoubleArray, val heights: DoubleArray) {
        lateinit var bend: DoubleArray

        fun height(at: DoubleArray, waves: DoubleArray): Double {
            var sum = level + Algebra.dot(heights, waves)
            for (j in at.indices) sum += slopes[j] * at[j] + curves[j] * at[j] * at[j]
            return sum
        }
    }

    class Prepared(val waves: DoubleArray, val likeness: DoubleArray, val bowl: Double)

    /** One possible landscape. Landscapes with the same [family] can share what [prepare] makes of a position. */
    class Landscape(val family: Any, val prepare: (DoubleArray) -> Prepared, val score: (DoubleArray, Prepared) -> Double)

    private val views = listOf(Hills(2.2, 1.3), Hills(3.5, 1.3), Hills(3.5, 0.7))

    /** ln of how well the landscapes foretold the scores. */
    val evidence: Double = Algebra.logMean(DoubleArray(views.size) { views[it].evidence })

    private val shares = Algebra.shares(DoubleArray(views.size) { views[it].evidence })

    /** The expected score at [at]. */
    fun expected(at: DoubleArray): Double = views.indices.sumOf { shares[it] * views[it].expected(at) }.coerceIn(0.0, 10.0)

    /** [count] landscapes, the likelier views more often. */
    fun landscapes(count: Int, dice: Dice): List<Landscape> {
        val chosen = StorySampler.pick(shares, count, dice)
        return views.flatMapIndexed { i, view -> view.landscapes(chosen.count { it == i }, dice) }
    }

    /** A recipe somebody bothered to write down is rather good, and gets worse far away from it. */
    private fun bowl(at: DoubleArray): Double = LEVEL - DROP * at.indices.sumOf { if (columns[it].knobId == null) 0.0 else at[it] * at[it] }

    private companion object {
        const val NOISE = StoryModel.NOISE
        const val LEVEL = 8.0
        const val LEVEL_SPREAD = 1.5
        const val DROP = 0.1
        const val SLOPE = 0.35
        const val CURVE = 0.1
        const val WAVES = 100
        const val LEAST_TRUST = 0.02
        val HALF_LOG_TWO_PI = 0.5 * ln(2 * Math.PI)
    }
}
